//! The odex files that the TV compiles for an APK without odex files for the installed ATL package. The folder `odex`
//! of the app data has the ART profile `<apk>.prof` and one folder `<apk>-<stamp>-<number>` for each compile: links to
//! the APK and to its splits with dex files, the files of dex2oat and the file `sizes`. `<apk>` is a hash of these APKs
//! and `<stamp>` the `odex-stamp` of the ATL package. One rename publishes a complete folder, so a start of the app never
//! sees a part.

use std::fs::{self, File};
use std::io::{self, Read, Seek, SeekFrom, Write};
use std::os::fd::AsRawFd;
use std::os::unix::ffi::OsStrExt;
use std::os::unix::process::CommandExt;
use std::path::{Path, PathBuf};
use std::process::Command;
use std::time::Duration;

use crate::backend::log;

/// A run of this length shows that the app works with its odex files.
const GOOD_RUN: Duration = Duration::from_secs(20);
/// After this number of starts in a row without a good run, the odex files can be the cause.
const BAD_STARTS: u64 = 3;
const MAX_FAILURES: usize = 3;
/// The profile of a run that did not get past the first screen is not worth a compile.
const MIN_PROFILE: u64 = 2048;
const MIN_FREE: u64 = 200 << 20;
/// Home and the next app start first.
const DELAY_SECONDS: &str = "5";
/// The sizes of the profile and of each odex file. ART ignores a short odex file without a report.
const SIZES: &str = "sizes";

/// The start of the option for the class path of an APK. The parent class loader comes after it.
const CONTEXT: &str = "--class-loader-context=PCL[]";

/// The end of the app closes the pipe at stdin, also after a crash. dex2oat writes its files to the disk before it ends.
/// ART accepts the odex file of a split only with the APKs before it in the stored class path.
const SCRIPT: &str = r#"
compile() {
  files= links= sizes=$size
  IFS=:
  for name in $NAMES; do
    odex=tmp/oat/arm/${name%.apk}.odex link=$FOLDER/$TARGET/$name
    ln -s "$APKS/$name" "tmp/$name" || return
    "$@" --profile-file="$PROFILE" --dex-file="$APKS/$name" --dex-location="$link" --oat-file="$odex" \
      --class-loader-context="PCL[$files]$PARENT" --stored-class-loader-context="PCL[$links]$PARENT" || return
    [ -s "$odex" ] || return
    sizes="$sizes $(wc -c < "$odex")"
    files=$files${files:+:}$APKS/$name links=$links${links:+:}$link
  done
  echo "$sizes" > "tmp/$SIZES"
}
read -r _
sleep "$DELAY"
cd "$FOLDER" || exit
size=$(wc -c < "$PROFILE") || exit
[ "$size" -ge "$MIN_PROFILE" ] || exit
[ ! -e "$TARGET" ] || exit
rm -rf tmp
mkdir -p tmp/oat/arm || exit
echo "compile $TARGET with a profile of $size bytes"
if compile "$@"; then
  mv tmp "$TARGET" && echo "published $TARGET"
else
  echo "dex2oat failed"
  echo "$KEY" >> failures
  rm -rf tmp
fi
"#;

pub struct Odex {
    /// The path of the APK for ART, which looks for `oat/arm` next to it. `None` when the TV has no odex files for it.
    pub apk: Option<PathBuf>,
    /// The file for the profile saver of ART
    pub profile: PathBuf,
    folder: PathBuf,
    package_folder: PathBuf,
    /// The names of the APK and of its splits with dex files, in the order of the class path
    names: Vec<String>,
    key: String,
    number: u32,
    min_profile: u64,
}

impl Odex {
    /// `splits` has the order of the class path. `seed` is the profile from the build of the wrapper, if it has one.
    pub fn open(folder: &Path, apk: &Path, splits: &[String], stamp: &str, seed: &Path) -> io::Result<Self> {
        let valid = !stamp.is_empty() && stamp.bytes().all(|b| b.is_ascii_alphanumeric());
        if !valid {
            return Err(io::Error::other("no stamp of the ATL package"));
        }
        match fs::create_dir(folder) {
            Err(e) if e.kind() != io::ErrorKind::AlreadyExists => return Err(e),
            _ => {}
        }
        let mut names = vec![file_name(apk)?];
        let mut hash = fnv(FNV_START, &zip_directory(apk)?);
        for split in splits.iter().map(Path::new) {
            let directory = zip_directory(split)?;
            if has_dex(&directory) {
                let name = file_name(split)?;
                hash = fnv(fnv(hash, name.as_bytes()), &directory);
                names.push(name);
            }
        }
        let apk_hash = format!("{hash:016x}");
        let key = format!("{apk_hash}-{stamp}");
        let profile = folder.join(format!("{apk_hash}.prof"));
        if !profile.exists()
            && let Err(e) = fs::copy(seed, &profile)
            && e.kind() != io::ErrorKind::NotFound
        {
            log!("odex: no first profile: {e}");
        }
        let mut odex = Self {
            apk: None,
            profile,
            folder: folder.to_owned(),
            package_folder: apk.parent().unwrap_or(Path::new("")).to_owned(),
            names,
            key,
            number: 0,
            min_profile: MIN_PROFILE,
        };
        odex.find()?;
        Ok(odex)
    }

    fn find(&mut self) -> io::Result<()> {
        for entry in fs::read_dir(&self.folder)? {
            let number = entry?.file_name().to_str().and_then(|name| name.strip_prefix(&self.key)?.strip_prefix('-')?.parse().ok());
            self.number = self.number.max(number.unwrap_or(0));
        }
        if self.number == 0 {
            return Ok(());
        }
        let current = self.target(self.number);
        let starts = self.folder.join("starts");
        if fs::metadata(&starts).map_or(0, |file| file.len()) >= BAD_STARTS {
            self.append("failures", &format!("{}\n", self.key))?;
            fs::remove_file(&starts)?;
            return fs::remove_dir_all(&current);
        }
        let sizes = fs::read_to_string(current.join(SIZES)).unwrap_or_default();
        let sizes: Vec<u64> = sizes.split_whitespace().filter_map(|size| size.parse().ok()).collect();
        let Some((size, odex_sizes)) = sizes.split_first() else { return Ok(()) };
        let complete = |(name, size): (&String, &u64)| {
            let odex = current.join("oat/arm").join(name).with_extension("odex");
            current.join(name).exists() && fs::metadata(odex).is_ok_and(|file| file.len() == *size)
        };
        if odex_sizes.len() != self.names.len() || !self.names.iter().zip(odex_sizes).all(complete) {
            return Ok(());
        }
        self.append("starts", ".")?;
        self.min_profile = size + size / 4;
        self.apk = Some(current.join(&self.names[0]));
        Ok(())
    }

    /// The path of a split for ART
    pub fn split(&self, split: String) -> String {
        let name = split.rsplit('/').next().unwrap_or_default();
        match &self.apk {
            Some(apk) if self.names[1..].iter().any(|other| other == name) => apk.with_file_name(name).to_string_lossy().into_owned(),
            _ => split,
        }
    }

    fn append(&self, name: &str, text: &str) -> io::Result<()> {
        File::options().create(true).append(true).open(self.folder.join(name))?.write_all(text.as_bytes())
    }

    fn target(&self, number: u32) -> PathBuf {
        self.folder.join(format!("{}-{number}", self.key))
    }

    /// Runs `dex2oat` after the end of this process, if the profile is then worth it. The caller gives a thread of its own.
    pub fn watch(self, dex2oat: &[String]) -> io::Result<()> {
        self.clean()?;
        let _app = self.spawn(dex2oat, DELAY_SECONDS)?;
        std::thread::sleep(GOOD_RUN);
        for name in ["starts", "failures"] {
            if self.apk.is_some() {
                let _ = fs::remove_file(self.folder.join(name));
            }
        }
        loop {
            std::thread::park();
        }
    }

    /// An app that still uses a deleted file keeps its map. A running compile owns `tmp`.
    fn clean(&self) -> io::Result<()> {
        let current = self.apk.as_ref().map(|_| self.target(self.number));
        for entry in fs::read_dir(&self.folder)? {
            let path = entry?.path();
            let keep = ["tmp", "log", "starts", "failures"].iter().any(|name| path.ends_with(name));
            if keep || path == self.profile || Some(&path) == current.as_ref() {
                continue;
            }
            if path.is_dir() { fs::remove_dir_all(&path)? } else { fs::remove_file(&path)? }
        }
        Ok(())
    }

    /// Gives the end of the pipe that this process must keep open.
    fn spawn(&self, dex2oat: &[String], delay: &str) -> io::Result<Option<io::PipeWriter>> {
        let failures = fs::read_to_string(self.folder.join("failures")).unwrap_or_default();
        if failures.lines().filter(|key| *key == self.key).count() >= MAX_FAILURES || free_space(&self.folder)? < MIN_FREE {
            return Ok(None);
        }
        // The log is also the lock. The script and dex2oat keep it until they end.
        let log = File::options().create(true).append(true).open(self.folder.join("log"))?;
        if unsafe { libc::flock(log.as_raw_fd(), libc::LOCK_EX | libc::LOCK_NB) } != 0 {
            return Ok(None);
        }
        log.set_len(0)?;
        let parent = dex2oat.iter().find_map(|option| option.strip_prefix(CONTEXT)).unwrap_or_default();
        let (reader, writer) = io::pipe()?;
        let mut child = Command::new("sh")
            .args(["-c", SCRIPT, "odex"])
            .args(dex2oat.iter().filter(|option| !option.starts_with(CONTEXT)))
            .env_clear()
            .env("PATH", std::env::var_os("PATH").unwrap_or_else(|| "/usr/bin:/bin".into()))
            .env("ANDROID_DATA", &self.folder)
            .env("DELAY", delay)
            .env("FOLDER", &self.folder)
            .env("PROFILE", &self.profile)
            .env("MIN_PROFILE", self.min_profile.to_string())
            .env("SIZES", SIZES)
            .env("TARGET", format!("{}-{}", self.key, self.number + 1))
            .env("KEY", &self.key)
            .env("APKS", &self.package_folder)
            .env("NAMES", self.names.join(":"))
            .env("PARENT", parent)
            .stdin(reader)
            .stdout(log.try_clone()?)
            .stderr(log)
            .process_group(0)
            .spawn()?;
        lower_priority(child.id());
        std::thread::spawn(move || child.wait());
        Ok(Some(writer))
    }
}

/// The script waits for the end of the app, so all processes that it starts get these values.
fn lower_priority(pid: u32) {
    const IOPRIO_WHO_PROCESS: libc::c_int = 1;
    const IOPRIO_IDLE: libc::c_int = 3 << 13;
    unsafe {
        let param: libc::sched_param = std::mem::zeroed();
        libc::sched_setscheduler(pid as libc::pid_t, libc::SCHED_IDLE, &param);
        libc::setpriority(libc::PRIO_PROCESS, pid, 19);
        libc::syscall(libc::SYS_ioprio_set, IOPRIO_WHO_PROCESS, pid as libc::c_int, IOPRIO_IDLE);
    }
}

pub fn free_space(folder: &Path) -> io::Result<u64> {
    let path = std::ffi::CString::new(folder.as_os_str().as_bytes())?;
    unsafe {
        let mut stat: libc::statvfs = std::mem::zeroed();
        if libc::statvfs(path.as_ptr(), &mut stat) != 0 {
            return Err(io::Error::last_os_error());
        }
        #[allow(clippy::unnecessary_cast, reason = "the fields have 32 bits on the TV")]
        Ok(stat.f_bavail as u64 * stat.f_frsize as u64)
    }
}

fn file_name(path: &Path) -> io::Result<String> {
    let name = path.file_name().and_then(|name| name.to_str()).filter(|name| !name.contains(':'));
    name.map(String::from).ok_or_else(|| io::Error::other("the name of the APK is not valid"))
}

const FNV_START: u64 = 0xcbf2_9ce4_8422_2325;

fn fnv(hash: u64, bytes: &[u8]) -> u64 {
    bytes.iter().fold(hash, |hash, byte| (hash ^ u64::from(*byte)).wrapping_mul(0x0100_0000_01b3))
}

fn has_dex(mut directory: &[u8]) -> bool {
    const HEADER: usize = 46;
    while directory.len() >= HEADER && directory.starts_with(b"PK\x01\x02") {
        let field = |at: usize| usize::from(u16::from_le_bytes([directory[at], directory[at + 1]]));
        let (name, rest) = (field(28), field(30) + field(32));
        if directory[HEADER..].get(..name) == Some(b"classes.dex") {
            return true;
        }
        directory = directory.get(HEADER + name + rest..).unwrap_or_default();
    }
    false
}

/// The directory of the ZIP file has the name, the size and the CRC of each file.
fn zip_directory(apk: &Path) -> io::Result<Vec<u8>> {
    const END_SIZE: usize = 22;
    const MAX_COMMENT: u64 = 0xffff;
    let invalid = || io::Error::other("the APK is not a ZIP file");
    let mut file = File::open(apk)?;
    let length = file.metadata()?.len();
    file.seek(SeekFrom::Start(length.saturating_sub(END_SIZE as u64 + MAX_COMMENT)))?;
    let mut tail = Vec::new();
    file.read_to_end(&mut tail)?;
    let end = tail.windows(END_SIZE).rposition(|end| end.starts_with(b"PK\x05\x06")).ok_or_else(invalid)?;
    let field = |at: usize| u64::from(u32::from_le_bytes(tail[end + at..end + at + 4].try_into().unwrap()));
    let (size, offset) = (field(12), field(16));
    if offset + size > length {
        return Err(invalid());
    }
    file.seek(SeekFrom::Start(offset))?;
    let mut directory = vec![0; size as usize];
    file.read_exact(&mut directory)?;
    Ok(directory)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::{Mutex, MutexGuard, PoisonError};
    use std::time::Instant;

    /// A child of another test has a copy of each open file until its exec, and so also of the lock.
    static SERIAL: Mutex<()> = Mutex::new(());

    const DEX2OAT_OK: &str = r#"for arg; do case $arg in --oat-file=*) echo code > "${arg#*=}";; esac; done"#;

    struct Folder(PathBuf, #[allow(dead_code, reason = "it is a guard")] MutexGuard<'static, ()>);

    impl Folder {
        fn new(name: &str) -> Self {
            let serial = SERIAL.lock().unwrap_or_else(PoisonError::into_inner);
            let path = std::env::temp_dir().join(format!("atl-odex-{name}-{}", std::process::id()));
            let _ = fs::remove_dir_all(&path);
            fs::create_dir(&path).unwrap();
            let folder = Self(path, serial);
            folder.write_apk("one");
            folder
        }

        fn write_apk(&self, directory: &str) {
            self.write_zip("app.apk", directory.as_bytes());
        }

        fn write_split(&self, name: &str, file: &str, crc: u8) {
            let mut directory = b"PK\x01\x02".to_vec();
            directory.resize(46, 0);
            directory[16] = crc;
            directory[28] = file.len() as u8;
            directory.extend(file.as_bytes());
            self.write_zip(name, &directory);
        }

        fn write_zip(&self, name: &str, directory: &[u8]) {
            let mut apk = directory.to_vec();
            apk.extend(b"PK\x05\x06\0\0\0\0\0\0\0\0");
            apk.extend((directory.len() as u32).to_le_bytes());
            apk.extend([0; 6]);
            fs::write(self.0.join(name), apk).unwrap();
        }

        fn open(&self, stamp: &str) -> Odex {
            let splits = ["split_a.apk", "split_b.apk", "split_c.apk"].map(|name| self.0.join(name));
            let splits: Vec<_> = splits.iter().filter(|split| split.exists()).map(|split| split.to_str().unwrap().to_owned()).collect();
            Odex::open(&self.0.join("odex"), &self.0.join("app.apk"), &splits, stamp, &self.0.join("build.prof")).unwrap()
        }

        /// One run of the app: the profile grows to `profile` bytes, then the app ends.
        fn run(&self, stamp: &str, profile: usize, dex2oat: &str) -> Odex {
            let odex = self.open(stamp);
            odex.clean().unwrap();
            fs::write(&odex.profile, vec![0; profile]).unwrap();
            let command = ["sh", "-c", dex2oat, "dex2oat", "--class-loader-context=PCL[];PCL[framework.jar]"].map(String::from);
            drop(odex.spawn(&command, "0").unwrap());
            self.wait();
            odex
        }

        fn wait(&self) {
            let log = File::options().create(true).append(true).open(self.0.join("odex/log")).unwrap();
            // A busy build machine can need much longer than the compile itself.
            let end = Instant::now() + Duration::from_secs(120);
            while unsafe { libc::flock(log.as_raw_fd(), libc::LOCK_EX | libc::LOCK_NB) } != 0 {
                assert!(Instant::now() < end, "the compile does not end");
                std::thread::sleep(Duration::from_millis(5));
            }
        }
    }

    impl Drop for Folder {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.0);
        }
    }

    #[test]
    fn the_next_start_uses_the_files_of_the_compile() {
        let folder = Folder::new("next");
        assert!(folder.run("a", 4000, DEX2OAT_OK).apk.is_none());
        let apk = folder.open("a").apk.unwrap();
        assert_eq!(fs::read_link(&apk).unwrap(), folder.0.join("app.apk"));
        assert_eq!(fs::read_to_string(apk.with_file_name("oat/arm/app.odex")).unwrap(), "code\n");
    }

    #[test]
    fn a_split_with_dex_files_compiles_after_the_apks_before_it() {
        let folder = Folder::new("split");
        folder.write_split("split_a.apk", "classes.dex", 1);
        folder.write_split("split_b.apk", "resources.arsc", 1);
        folder.write_split("split_c.apk", "classes.dex", 1);
        let contexts = r#"for arg; do case $arg in --oat-file=*) out=${arg#*=};; *class-loader-context=*) all="$all$arg
";; esac; done; printf %s "$all" > "$out""#;
        folder.run("a", 4000, contexts);
        let odex = folder.open("a");
        let apk = odex.apk.clone().unwrap();
        let split = |name: &str| odex.split(folder.0.join(name).to_str().unwrap().to_owned());
        let package = folder.0.to_str().unwrap();
        let published = apk.parent().unwrap().to_str().unwrap();
        assert_eq!(split("split_a.apk"), format!("{published}/split_a.apk"));
        assert_eq!(split("split_b.apk"), format!("{package}/split_b.apk"));
        assert_eq!(fs::read_link(split("split_c.apk")).unwrap(), folder.0.join("split_c.apk"));
        let context = |name: &str| fs::read_to_string(apk.with_file_name("oat/arm").join(name)).unwrap();
        let parent = "PCL[framework.jar]";
        assert_eq!(context("app.odex"), format!("--class-loader-context=PCL[];{parent}\n--stored-class-loader-context=PCL[];{parent}\n"));
        let files = |folder: &str| format!("PCL[{folder}/app.apk:{folder}/split_a.apk];{parent}");
        let (files, links) = (files(package), files(published));
        assert_eq!(context("split_c.odex"), format!("--class-loader-context={files}\n--stored-class-loader-context={links}\n"));
    }

    #[test]
    fn a_changed_split_compiles_again() {
        let folder = Folder::new("changed-split");
        folder.write_split("split_a.apk", "classes.dex", 1);
        folder.write_split("split_b.apk", "resources.arsc", 1);
        folder.run("a", 4000, DEX2OAT_OK);
        folder.write_split("split_b.apk", "resources.arsc", 2);
        let apk = folder.open("a").apk.unwrap();
        fs::write(apk.with_file_name("oat/arm/split_a.odex"), "co").unwrap();
        assert!(folder.open("a").apk.is_none());
        folder.run("a", 4000, DEX2OAT_OK);
        assert!(folder.open("a").apk.is_some());
        folder.write_split("split_a.apk", "classes.dex", 2);
        assert!(folder.open("a").apk.is_none());
    }

    #[test]
    fn a_failed_split_publishes_nothing() {
        let folder = Folder::new("failed-split");
        folder.write_split("split_a.apk", "classes.dex", 1);
        folder.run("a", 4000, &format!("{DEX2OAT_OK}; case $* in *split_a.odex*) exit 1;; esac"));
        assert!(folder.open("a").apk.is_none());
    }

    #[test]
    fn another_apk_or_atl_package_does_not_use_the_files() {
        let folder = Folder::new("other");
        folder.run("a", 4000, DEX2OAT_OK);
        let profile = folder.open("a").profile;
        let other = folder.open("b");
        assert!(other.apk.is_none());
        assert_eq!(other.profile, profile);
        folder.write_apk("two");
        let other = folder.open("a");
        assert!(other.apk.is_none());
        assert!(other.profile != profile);
        other.clean().unwrap();
        assert!(!profile.exists());
        folder.write_apk("one");
        assert!(folder.open("a").apk.is_none());
    }

    #[test]
    fn only_a_larger_profile_compiles_again() {
        let folder = Folder::new("larger");
        assert!(folder.run("a", 100, DEX2OAT_OK).apk.is_none());
        assert!(folder.open("a").apk.is_none());
        folder.run("a", 4000, DEX2OAT_OK);
        let first = folder.run("a", 4100, DEX2OAT_OK).apk.unwrap();
        fs::remove_file(folder.0.join("odex/starts")).unwrap();
        assert_eq!(folder.run("a", 6000, DEX2OAT_OK).apk.unwrap(), first);
        let second = folder.open("a");
        assert!(second.apk.as_ref().unwrap() != &first);
        second.clean().unwrap();
        assert!(!first.exists() && second.apk.unwrap().exists());
    }

    #[test]
    fn a_failed_or_interrupted_compile_publishes_nothing() {
        let folder = Folder::new("failed");
        folder.run("a", 4000, &format!("{DEX2OAT_OK}; kill -9 $PPID"));
        assert!(folder.open("a").apk.is_none());
        for _ in 0..MAX_FAILURES {
            folder.run("a", 4000, &format!("{DEX2OAT_OK}; exit 1"));
        }
        folder.run("a", 4000, DEX2OAT_OK);
        assert!(folder.open("a").apk.is_none());
        folder.run("b", 4000, DEX2OAT_OK);
        assert!(folder.open("b").apk.is_some());
    }

    #[test]
    fn short_runs_in_a_row_remove_the_files() {
        let folder = Folder::new("short");
        folder.run("a", 4000, DEX2OAT_OK);
        for _ in 0..BAD_STARTS {
            assert!(folder.open("a").apk.is_some());
        }
        assert!(folder.open("a").apk.is_none());
        folder.run("a", 4000, DEX2OAT_OK);
        assert!(folder.open("a").apk.is_some());
    }

    #[test]
    fn a_file_with_another_size_compiles_again() {
        let folder = Folder::new("size");
        folder.run("a", 4000, DEX2OAT_OK);
        let odex = folder.open("a").apk.unwrap().with_file_name("oat/arm/app.odex");
        fs::write(&odex, "co").unwrap();
        assert!(folder.run("a", 4000, DEX2OAT_OK).apk.is_none());
        assert!(!odex.exists());
        assert!(folder.open("a").apk.is_some());
    }

    #[test]
    fn one_compile_runs_at_a_time() {
        let folder = Folder::new("lock");
        let odex = folder.open("a");
        let app = odex.spawn(&[], "0").unwrap();
        assert!(app.is_some());
        assert!(odex.spawn(&[], "0").unwrap().is_none());
    }

    #[test]
    fn the_profile_of_the_build_is_the_first_profile() {
        let folder = Folder::new("seed");
        fs::write(folder.0.join("build.prof"), "seed").unwrap();
        assert_eq!(fs::read_to_string(folder.open("a").profile).unwrap(), "seed");
    }
}
