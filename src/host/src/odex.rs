//! The odex files that the TV compiles for an APK without odex files for the installed ATL package. The folder `odex`
//! of the app data has the ART profile `<apk>.prof` and one folder `<apk>-<stamp>-<number>` for each compile: links to
//! the APK and to its splits with dex files, the files of dex2oat and the file `sizes`. `<apk>` is a hash of these APKs
//! and `<stamp>` the `odex-stamp` of the ATL package. One rename publishes a complete folder, so a start of the app never
//! sees a part. The session field `odex_root` or the environment variable `ATL_ODEX_ROOT` can move the published folders
//! to a USB drive; the profile and the compile always stay in the internal app data folder.
//!
//! The first compile of an app that has no profile yet uses the filter `verify`. The filter needs no profile and only
//! verifies the classes, which is most of the gain of an odex file with a fraction of the time and disk. A later start
//! then uses verified classes. As soon as the profile has 2 KB, the next compile uses `speed-profile` with the profile.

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
/// The profile of a run that did not get past the first screen is not worth a compile with it. Below this size the first
/// compile uses `verify` without a profile.
const MIN_PROFILE: u64 = 2048;
const MIN_FREE: u64 = 200 << 20;
/// Home and the next app start first.
const DELAY_SECONDS: &str = "5";
/// The sizes of the profile and of each odex file. ART ignores a short odex file without a report.
const SIZES: &str = "sizes";
/// The environment variable that overrides the session field `odex_root`.
pub const ODEX_ROOT_ENV: &str = "ATL_ODEX_ROOT";
/// The folder in which Tizen mounts USB drives.
pub const USB_MEDIA_DIR: &str = "/opt/media";
const PROC_MOUNTS: &str = "/proc/mounts";
/// The subfolder of a USB drive for the odex folders of each app.
const USB_ODEX_DIR: &str = "tizenforge-odex";
/// Free space that a USB folder needs before the host selects it.
const MIN_PUBLISH_FREE: u64 = 32 << 20;

/// Where the TV-compiled odex folders go. The session field `odex_root` or the environment variable
/// `ATL_ODEX_ROOT` selects it.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum OdexRoot {
    /// The internal `app-data/odex` folder. This is the default.
    Internal,
    /// The first writable USB drive under `/opt/media/USBDrive*`.
    Usb,
    /// The subfolder of the app in an explicit folder. A relative path resolves against the app data folder.
    Path(PathBuf),
}

impl OdexRoot {
    /// Parses `internal`, `usb`/`auto`/`external`, or a folder path. Missing and empty values are internal.
    pub fn parse(value: Option<&str>) -> Self {
        let Some(value) = value.map(str::trim).filter(|value| !value.is_empty()) else { return OdexRoot::Internal };
        if value.eq_ignore_ascii_case("internal") || value.eq_ignore_ascii_case("app-data") || value.eq_ignore_ascii_case("default") {
            OdexRoot::Internal
        } else if value.eq_ignore_ascii_case("usb") || value.eq_ignore_ascii_case("auto") || value.eq_ignore_ascii_case("external") {
            OdexRoot::Usb
        } else {
            OdexRoot::Path(PathBuf::from(value))
        }
    }
}

/// The effective odex root. A non-empty `ATL_ODEX_ROOT` overrides the session field.
pub fn root_setting(session: Option<&str>, env: Option<&str>) -> OdexRoot {
    let env = env.filter(|value| !value.trim().is_empty());
    let session = session.filter(|value| !value.trim().is_empty());
    OdexRoot::parse(env.or(session))
}

/// The start of the option for the class path of an APK. The parent class loader comes after it.
const CONTEXT: &str = "--class-loader-context=PCL[]";

/// The end of the app closes the pipe at stdin, also after a crash. dex2oat writes its files to the disk before it ends.
/// ART accepts the odex file of a split only with the APKs before it in the stored class path.
/// `VERIFY=1` when there is no published folder yet: a profile below `MIN_PROFILE` then compiles with the filter
/// `verify` and without `--profile-file`, because dex2oat fails to load an empty profile. `record` is the profile size
/// that `sizes` keeps: `0` for a verify compile, so that the next compile waits for `MIN_PROFILE` bytes again.
const SCRIPT: &str = r#"
compile() {
  if [ "$mode" = verify ]; then
    n=$#
    while [ "$n" -gt 0 ]; do
      arg=$1
      shift
      n=$((n - 1))
      case $arg in
        --compiler-filter=*) arg=--compiler-filter=verify ;;
      esac
      set -- "$@" "$arg"
    done
  fi
  files= links= sizes=$record
  IFS=:
  for name in $NAMES; do
    odex=tmp/oat/arm/${name%.apk}.odex link=$PUBLISH/$TARGET/$name
    ln -s "$APKS/$name" "tmp/$name" || return
    if [ "$mode" = verify ]; then
      "$@" --dex-file="$APKS/$name" --dex-location="$link" --oat-file="$odex" \
        --class-loader-context="PCL[$files]$PARENT" --stored-class-loader-context="PCL[$links]$PARENT" || return
    else
      "$@" --profile-file="$PROFILE" --dex-file="$APKS/$name" --dex-location="$link" --oat-file="$odex" \
        --class-loader-context="PCL[$files]$PARENT" --stored-class-loader-context="PCL[$links]$PARENT" || return
    fi
    [ -s "$odex" ] || return
    sizes="$sizes $(wc -c < "$odex")"
    files=$files${files:+:}$APKS/$name links=$links${links:+:}$link
  done
  echo "$sizes" > "tmp/$SIZES"
}
read -r _
sleep "$DELAY"
cd "$FOLDER" || exit
size=0
[ ! -r "$PROFILE" ] || size=$(wc -c < "$PROFILE") || exit
if [ "$size" -ge "$MIN_PROFILE" ]; then
  mode=profile; record=$size
elif [ "$VERIFY" = 1 ]; then
  mode=verify; record=0
else
  exit
fi
[ ! -e "$TARGET" ] && [ ! -e "$PUBLISH/$TARGET" ] || exit
build() {
  rm -rf tmp
  mkdir -p tmp/oat/arm || exit
  if [ "$mode" = verify ]; then
    echo "verify $TARGET without a profile"
  else
    echo "compile $TARGET with a profile of $size bytes"
  fi
  compile "$@" && return
  echo "dex2oat failed"
  echo "$KEY" >> failures
  rm -rf tmp
  exit 1
}
build "$@"
if [ "$PUBLISH" != "$FOLDER" ]; then
  rm -rf "$PUBLISH/tmp"
  if cp -R -P tmp "$PUBLISH/tmp" 2>/dev/null && sync && mv "$PUBLISH/tmp" "$PUBLISH/$TARGET" 2>/dev/null; then
    rm -rf tmp
    echo "published $TARGET on external storage"
    exit
  fi
  rm -rf "$PUBLISH/tmp" 2>/dev/null
  echo "external publish failed, using internal storage"
  # The odex files have the path of their folder, so ART does not accept them in another one.
  PUBLISH=$FOLDER
  build "$@"
fi
mv tmp "$TARGET" && echo "published $TARGET"
"#;

pub struct Odex {
    /// The path of the APK for ART, which looks for `oat/arm` next to it. `None` when the TV has no odex files for it.
    pub apk: Option<PathBuf>,
    /// The file for the profile saver of ART
    pub profile: PathBuf,
    /// The internal state folder: profile, log, starts, failures and the compile temp folder.
    folder: PathBuf,
    /// The folder that receives the published `<apk>-<stamp>-<number>` folders. It is `folder` unless USB storage
    /// is configured and available.
    publish: PathBuf,
    /// The published folder that `apk` points into.
    current: Option<PathBuf>,
    package_folder: PathBuf,
    /// The names of the APK and of its splits with dex files, in the order of the class path
    names: Vec<String>,
    key: String,
    number: u32,
    min_profile: u64,
}

impl Odex {
    /// `splits` has the order of the class path. `seed` is the profile from the build of the wrapper, if it has one.
    /// The published folders go into `publish`, and the profile and the state stay in `folder`.
    pub fn open_with_publish(folder: &Path, publish: &Path, apk: &Path, splits: &[String], stamp: &str, seed: &Path) -> io::Result<Self> {
        let valid = !stamp.is_empty() && stamp.bytes().all(|b| b.is_ascii_alphanumeric());
        if !valid {
            return Err(io::Error::other("no stamp of the ATL package"));
        }
        for dir in [folder, publish] {
            if let Err(e) = fs::create_dir_all(dir)
                && e.kind() != io::ErrorKind::AlreadyExists
            {
                return Err(e);
            }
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
            publish: publish.to_owned(),
            current: None,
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
        let mut number = 0u32;
        for dir in self.dirs() {
            let Ok(entries) = fs::read_dir(dir) else { continue };
            for entry in entries {
                let found = entry?.file_name().to_str().and_then(|name| name.strip_prefix(&self.key)?.strip_prefix('-')?.parse().ok());
                number = number.max(found.unwrap_or(0));
            }
        }
        self.number = number;
        if self.number == 0 {
            return Ok(());
        }
        let starts = self.folder.join("starts");
        if fs::metadata(&starts).map_or(0, |file| file.len()) >= BAD_STARTS {
            self.append("failures", &format!("{}\n", self.key))?;
            fs::remove_file(&starts)?;
            for dir in self.dirs() {
                let _ = fs::remove_dir_all(dir.join(format!("{}-{}", self.key, self.number)));
            }
            self.current = None;
            return Ok(());
        }
        let candidates: Vec<PathBuf> = if self.publish != self.folder {
            vec![self.publish_target(self.number), self.target(self.number)]
        } else {
            vec![self.target(self.number)]
        };
        for current in candidates {
            let Some(size) = self.complete_size(&current) else { continue };
            self.append("starts", ".")?;
            // The first token of `sizes` is the profile size at the compile. A verify compile writes 0 there, so the
            // next compile with the profile waits for `MIN_PROFILE` bytes.
            self.min_profile = (size + size / 4).max(MIN_PROFILE);
            self.apk = Some(current.join(&self.names[0]));
            self.current = Some(current);
            return Ok(());
        }
        self.current = None;
        Ok(())
    }

    fn dirs(&self) -> Vec<&Path> {
        if self.publish == self.folder { vec![&self.folder] } else { vec![&self.folder, &self.publish] }
    }

    /// The profile size for which `current` holds a complete set of odex files, if it does.
    fn complete_size(&self, current: &Path) -> Option<u64> {
        let sizes = fs::read_to_string(current.join(SIZES)).unwrap_or_default();
        let sizes: Vec<u64> = sizes.split_whitespace().filter_map(|size| size.parse().ok()).collect();
        let (size, odex_sizes) = sizes.split_first()?;
        let complete = |(name, size): (&String, &u64)| {
            let odex = current.join("oat/arm").join(name).with_extension("odex");
            current.join(name).exists() && fs::metadata(odex).is_ok_and(|file| file.len() == *size)
        };
        (odex_sizes.len() == self.names.len() && self.names.iter().zip(odex_sizes).all(complete)).then_some(*size)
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

    fn publish_target(&self, number: u32) -> PathBuf {
        self.publish.join(format!("{}-{number}", self.key))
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
        self.clean_folder(&self.folder, &["tmp", "log", "starts", "failures"], true)?;
        if self.publish != self.folder {
            // A problem of the drive must not stop the compile and the count of the good runs.
            if let Err(e) = self.clean_folder(&self.publish, &["tmp"], false) {
                log!("odex: cannot clean {}: {e}", self.publish.display());
            }
        }
        Ok(())
    }

    fn clean_folder(&self, folder: &Path, keep: &[&str], keep_profile: bool) -> io::Result<()> {
        let Ok(entries) = fs::read_dir(folder) else { return Ok(()) };
        for entry in entries {
            let path = entry?.path();
            if keep.iter().any(|name| path.ends_with(name))
                || (keep_profile && path == self.profile)
                || self.current.as_deref() == Some(path.as_path())
            {
                continue;
            }
            if path.is_dir() {
                fs::remove_dir_all(&path)?;
            } else {
                fs::remove_file(&path)?;
            }
        }
        Ok(())
    }

    /// Gives the end of the pipe that this process must keep open.
    fn spawn(&self, dex2oat: &[String], delay: &str) -> io::Result<Option<io::PipeWriter>> {
        let failures = fs::read_to_string(self.folder.join("failures")).unwrap_or_default();
        if failures.lines().filter(|key| *key == self.key).count() >= MAX_FAILURES || free_space(&self.folder)? < MIN_FREE {
            return Ok(None);
        }
        // Without a published folder of this key, the compile is the first one for the APK: a profile below
        // `MIN_PROFILE` compiles with the filter `verify` and without a profile file.
        let verify = if self.apk.is_some() { "0" } else { "1" };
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
            .env("PUBLISH", &self.publish)
            .env("PROFILE", &self.profile)
            .env("MIN_PROFILE", self.min_profile.to_string())
            .env("VERIFY", verify)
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

/// A safe folder name for the app on a USB drive shared by all apps.
pub fn app_key(app_data: &str) -> String {
    let components: Vec<String> = Path::new(app_data).components().map(|part| part.as_os_str().to_string_lossy().into_owned()).collect();
    for (index, component) in components.iter().enumerate() {
        if (component == "apps_rw" || component == "apps")
            && let Some(name) = components.get(index + 1)
        {
            let valid = !name.is_empty()
                && name.len() <= 127
                && name != "."
                && name != ".."
                && name.bytes().all(|byte| byte.is_ascii_alphanumeric() || matches!(byte, b'.' | b'_' | b'-'));
            if valid {
                return name.clone();
            }
        }
    }
    format!("app-{:016x}", fnv(FNV_START, app_data.as_bytes()))
}

fn unescape_mount(text: &str) -> String {
    let bytes = text.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut index = 0;
    while index < bytes.len() {
        let octal = bytes.get(index + 1..index + 4);
        if bytes[index] == b'\\' && octal.is_some_and(|digits| digits.iter().all(|byte| (b'0'..=b'7').contains(byte))) {
            let digits = octal.unwrap();
            let value = u16::from(digits[0] - b'0') * 64 + u16::from(digits[1] - b'0') * 8 + u16::from(digits[2] - b'0');
            out.push(value as u8);
            index += 4;
        } else {
            out.push(bytes[index]);
            index += 1;
        }
    }
    String::from_utf8_lossy(&out).into_owned()
}

/// The mounted, writable USB drives under `media` in name order, checked against `mounts`.
fn mounted_writable_roots(media: &Path, mounts: &Path) -> Vec<PathBuf> {
    let Ok(text) = fs::read_to_string(mounts) else { return Vec::new() };
    let mut mounted = Vec::new();
    for line in text.lines() {
        let fields: Vec<&str> = line.split_whitespace().collect();
        if fields.len() < 4 {
            continue;
        }
        let (file_system, options) = (fields[2], fields[3]);
        let mut writable = false;
        let mut read_only = false;
        for option in options.split(',') {
            writable |= option == "rw";
            read_only |= option == "ro";
        }
        if !writable || read_only || matches!(file_system, "vdfs" | "vdfs4" | "tmpfs" | "rootfs") {
            continue;
        }
        let path = PathBuf::from(unescape_mount(fields[1]));
        let name = path.file_name().and_then(|name| name.to_str()).unwrap_or_default();
        if name.starts_with("USBDrive") && path.parent() == Some(media) {
            mounted.push(path);
        }
    }
    let Ok(entries) = fs::read_dir(media) else { return Vec::new() };
    let mut roots: Vec<PathBuf> = entries
        .flatten()
        .filter(|entry| entry.file_name().to_str().is_some_and(|name| name.starts_with("USBDrive")))
        .map(|entry| entry.path())
        .filter(|path| path.is_dir() && mounted.iter().any(|mount| mount == path))
        .collect();
    roots.sort();
    roots.dedup();
    roots
}

fn usable(folder: &Path) -> bool {
    if fs::create_dir_all(folder).is_err() {
        return false;
    }
    let probe = folder.join(format!(".probe-{}", std::process::id()));
    let _ = fs::remove_file(&probe);
    let written = File::options().write(true).create_new(true).open(&probe).and_then(|mut file| file.write_all(b"1")).is_ok();
    let _ = fs::remove_file(&probe);
    written && free_space(folder).is_ok_and(|bytes| bytes >= MIN_PUBLISH_FREE)
}

/// Chooses the folder for published odex folders. It falls back to `state` when the configured root is missing,
/// read-only or full. `media` and `mounts` are arguments so tests can use temporary files.
pub fn publish_folder(state: &Path, root: &OdexRoot, app_data: &str, media: &Path, mounts: &Path) -> PathBuf {
    match root {
        OdexRoot::Internal => state.to_owned(),
        OdexRoot::Usb => {
            for drive in mounted_writable_roots(media, mounts) {
                let folder = drive.join(USB_ODEX_DIR).join(app_key(app_data));
                if usable(&folder) {
                    log!("odex: odex folders on {}", folder.display());
                    return folder;
                }
            }
            log!("odex: no writable USB drive, using internal storage");
            state.to_owned()
        }
        OdexRoot::Path(path) => {
            // The host deletes all other files in its folder, so it never uses the folder of the user itself.
            let folder = Path::new(app_data).join(path).join(USB_ODEX_DIR).join(app_key(app_data));
            if usable(&folder) {
                log!("odex: odex folders on {}", folder.display());
                folder
            } else {
                log!("odex: cannot write to {}, using internal storage", folder.display());
                state.to_owned()
            }
        }
    }
}

/// [`publish_folder`] with the USB media folder and the mount table of the TV.
pub fn select_publish_folder(state: &Path, root: &OdexRoot, app_data: &str) -> PathBuf {
    publish_folder(state, root, app_data, Path::new(USB_MEDIA_DIR), Path::new(PROC_MOUNTS))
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
            self.open_with(stamp, &self.0.join("odex"))
        }

        fn open_with(&self, stamp: &str, publish: &Path) -> Odex {
            let splits = ["split_a.apk", "split_b.apk", "split_c.apk"].map(|name| self.0.join(name));
            let splits: Vec<_> = splits.iter().filter(|split| split.exists()).map(|split| split.to_str().unwrap().to_owned()).collect();
            Odex::open_with_publish(&self.0.join("odex"), publish, &self.0.join("app.apk"), &splits, stamp, &self.0.join("build.prof"))
                .unwrap()
        }

        /// One run of the app: the profile grows to `profile` bytes, then the app ends.
        fn run(&self, stamp: &str, profile: usize, dex2oat: &str) -> Odex {
            self.run_with(stamp, profile, dex2oat, &self.0.join("odex"))
        }

        fn run_with(&self, stamp: &str, profile: usize, dex2oat: &str, publish: &Path) -> Odex {
            let odex = self.open_with(stamp, publish);
            odex.clean().unwrap();
            fs::write(&odex.profile, vec![0; profile]).unwrap();
            let command = dex2oat_command(dex2oat);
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

    /// The command that `art::dex2oat` gives the script: the binary, the filter of `deviceOptions` and the parent context
    /// that the host takes out of the options.
    fn dex2oat_command(script: &str) -> Vec<String> {
        ["sh", "-c", script, "dex2oat", "--class-loader-context=PCL[];PCL[framework.jar]", "--compiler-filter=speed-profile"]
            .map(String::from)
            .to_vec()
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
    fn a_small_profile_compiles_with_verify_without_a_profile_file() {
        let folder = Folder::new("verify");
        let args = folder.0.join("args");
        let record = format!(
            r#"for arg; do case $arg in --oat-file=*) echo code > "${{arg#*=}}";; esac; done; printf '%s\n' "$@" > "{}""#,
            args.display()
        );
        let list = |args: &Path| fs::read_to_string(args).unwrap();
        let has = |args: &str, line: &str| args.lines().any(|value| value == line);
        let first_line =
            |path: &Path| fs::read_to_string(path.with_file_name("sizes")).unwrap().split_whitespace().next().map(String::from);

        // A first run below 2 KB has no profile for speed-profile, so the compile verifies the classes.
        folder.run("a", 100, &record);
        let listed = list(&args);
        assert!(has(&listed, "--compiler-filter=verify"));
        assert!(!listed.lines().any(|value| value.starts_with("--profile-file=")));
        let first = folder.open("a").apk.unwrap();
        assert_eq!(first_line(&first).as_deref(), Some("0"));

        // A later small profile does not compile again.
        folder.run("a", 150, &record);
        assert_eq!(folder.open("a").apk.unwrap(), first);

        // With 2 KB the next compile uses the profile and speed-profile.
        fs::remove_file(&args).unwrap();
        folder.run("a", 4000, &record);
        let listed = list(&args);
        assert!(has(&listed, "--compiler-filter=speed-profile"));
        let profile = folder.open("a").profile;
        assert!(has(&listed, &format!("--profile-file={}", profile.display())));
        let second = folder.open("a").apk.unwrap();
        assert!(second != first);
        assert_eq!(first_line(&second).as_deref(), Some("4000"));
    }

    #[test]
    fn a_missing_profile_compiles_with_verify() {
        let folder = Folder::new("no-profile");
        let odex = folder.open("a");
        odex.clean().unwrap();
        assert!(!odex.profile.exists());
        drop(odex.spawn(&dex2oat_command(DEX2OAT_OK), "0").unwrap());
        folder.wait();
        assert!(folder.open("a").apk.is_some());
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

    #[test]
    fn odex_root_settings_keep_the_internal_default_and_read_keywords() {
        assert_eq!(OdexRoot::parse(None), OdexRoot::Internal);
        assert_eq!(OdexRoot::parse(Some("")), OdexRoot::Internal);
        assert_eq!(OdexRoot::parse(Some("  ")), OdexRoot::Internal);
        assert_eq!(OdexRoot::parse(Some(" internal ")), OdexRoot::Internal);
        assert_eq!(OdexRoot::parse(Some("app-data")), OdexRoot::Internal);
        assert_eq!(OdexRoot::parse(Some("default")), OdexRoot::Internal);
        assert_eq!(OdexRoot::parse(Some("usb")), OdexRoot::Usb);
        assert_eq!(OdexRoot::parse(Some("AUTO")), OdexRoot::Usb);
        assert_eq!(OdexRoot::parse(Some("external")), OdexRoot::Usb);
        assert_eq!(OdexRoot::parse(Some("/opt/media/USBDriveA1/odex")), OdexRoot::Path(PathBuf::from("/opt/media/USBDriveA1/odex")));
        assert_eq!(root_setting(None, None), OdexRoot::Internal);
        assert_eq!(root_setting(Some("usb"), None), OdexRoot::Usb);
        assert_eq!(root_setting(Some("usb"), Some("internal")), OdexRoot::Internal);
        assert_eq!(root_setting(Some("usb"), Some("   ")), OdexRoot::Usb);
        assert_eq!(root_setting(None, Some("/tmp/odex")), OdexRoot::Path(PathBuf::from("/tmp/odex")));
    }

    #[test]
    fn app_key_uses_the_package_name_or_a_stable_hash() {
        assert_eq!(app_key("/opt/usr/home/owner/apps_rw/org.jellyfin.androidtv/data/app-data"), "org.jellyfin.androidtv");
        assert_eq!(app_key("/opt/usr/apps/org.example.app/data/app-data"), "org.example.app");
        assert_eq!(app_key("/opt/usr/home/owner/apps_rw/.."), app_key("/opt/usr/home/owner/apps_rw/.."));
        assert!(app_key("/some/other/path").starts_with("app-"));
        assert_ne!(app_key("/some/other/path"), app_key("/some/other/path2"));
    }

    #[test]
    fn mount_escapes_decode() {
        assert_eq!(unescape_mount("/opt/media/USBDriveA1"), "/opt/media/USBDriveA1");
        assert_eq!(unescape_mount(r"/opt/my\040drive"), "/opt/my drive");
        assert_eq!(unescape_mount(r"/opt/back\134slash"), r"/opt/back\slash");
    }

    #[test]
    fn usb_discovery_uses_rw_mounts_under_media_in_name_order() {
        let folder = Folder::new("discover");
        let media = folder.0.join("media");
        let mounts = folder.0.join("mounts");
        for name in ["USBDriveB1", "USBDriveA1", "USBDriveC1", "USBDriveD1", "Other"] {
            fs::create_dir_all(media.join(name)).unwrap();
        }
        let mounts_path = |path: &Path| path.to_str().unwrap().to_owned();
        fs::write(
            &mounts,
            format!(
                "tmpfs {} tmpfs rw 0 0\n\
                 /dev/sdb1 {} exfat rw,nosuid,noexec 0 0\n\
                 /dev/sda1 {} exfat ro,nosuid 0 0\n\
                 /dev/sdc1 {} vfat rw 0 0\n\
                 /dev/sde1 {} exfat rw 0 0\n\
                 /dev/sdf1 {} exfat rw 0 0\n",
                mounts_path(&media),
                mounts_path(&media.join("USBDriveB1")),
                mounts_path(&media.join("USBDriveA1")),
                mounts_path(&media.join("USBDriveC1")),
                mounts_path(&media.join("USBDriveD1")),
                mounts_path(&media.join("Other")),
            ),
        )
        .unwrap();
        let roots = mounted_writable_roots(&media, &mounts);
        let expected: Vec<PathBuf> = ["USBDriveB1", "USBDriveC1", "USBDriveD1"].map(|name| media.join(name)).to_vec();
        assert_eq!(roots, expected);
    }

    #[test]
    fn publish_folder_skips_unwritable_roots_and_falls_back_to_internal() {
        let folder = Folder::new("publish-choice");
        let media = folder.0.join("media");
        let mounts = folder.0.join("mounts");
        let app_data = "/opt/usr/home/owner/apps_rw/org.example/data/app-data";
        let state = folder.0.join("state");
        let write_mounts = |lines: &str| {
            fs::write(&mounts, lines).unwrap();
            fs::create_dir_all(&media).unwrap();
        };
        fs::write(&mounts, "").unwrap();
        assert_eq!(publish_folder(&state, &OdexRoot::Usb, app_data, &media, &mounts), state);

        let media_path = |name: &str| media.join(name).to_str().unwrap().to_owned();
        for name in ["USBDriveA1", "USBDriveB1"] {
            fs::create_dir_all(media.join(name)).unwrap();
        }
        write_mounts(&format!(
            "/dev/sda1 {} exfat rw 0 0\n/dev/sdb1 {} exfat rw 0 0\n",
            media_path("USBDriveA1"),
            media_path("USBDriveB1"),
        ));
        // A file blocks the app folder on the first drive, so the second drive wins.
        fs::create_dir_all(media.join("USBDriveA1/tizenforge-odex")).unwrap();
        fs::write(media.join("USBDriveA1/tizenforge-odex/org.example"), "file").unwrap();
        let expected = media.join("USBDriveB1/tizenforge-odex/org.example");
        assert_eq!(publish_folder(&state, &OdexRoot::Usb, app_data, &media, &mounts), expected);
        assert!(expected.is_dir());

        // A file blocks both drives, so the internal folder wins.
        let blocked = folder.0.join("blocked");
        fs::write(&blocked, "file").unwrap();
        fs::remove_dir(media.join("USBDriveB1/tizenforge-odex/org.example")).unwrap();
        fs::write(media.join("USBDriveB1/tizenforge-odex/org.example"), "file").unwrap();
        assert_eq!(publish_folder(&state, &OdexRoot::Usb, app_data, &media, &mounts), state);
        assert_eq!(publish_folder(&state, &OdexRoot::Path(blocked.join("odex")), app_data, &media, &mounts), state);

        let explicit = folder.0.join("explicit");
        assert_eq!(
            publish_folder(&state, &OdexRoot::Path(explicit.clone()), app_data, &media, &mounts),
            explicit.join("tizenforge-odex/org.example")
        );
        assert_eq!(publish_folder(&state, &OdexRoot::Internal, app_data, &media, &mounts), state);
    }

    #[test]
    fn published_folders_go_to_the_usb_folder() {
        let folder = Folder::new("external");
        let publish = folder.0.join("usb/odex");
        fs::create_dir_all(&publish).unwrap();
        folder.run_with("a", 4000, DEX2OAT_OK, &publish);
        // The internal state folder has no published directory, only its files.
        let state = folder.0.join("odex");
        assert!(fs::read_dir(&state).unwrap().all(|entry| entry.unwrap().path().is_file()));
        let odex = folder.open_with("a", &publish);
        let apk = odex.apk.unwrap();
        assert!(apk.starts_with(&publish));
        assert_eq!(fs::read_link(&apk).unwrap(), folder.0.join("app.apk"));
        assert_eq!(fs::read_to_string(apk.with_file_name("oat/arm/app.odex")).unwrap(), "code\n");
        assert!(fs::read_to_string(state.join("log")).unwrap().contains("on external storage"));
    }

    #[test]
    fn external_publish_stores_the_usb_class_path() {
        let folder = Folder::new("external-split");
        let publish = folder.0.join("usb/odex");
        fs::create_dir_all(&publish).unwrap();
        folder.write_split("split_a.apk", "classes.dex", 1);
        folder.write_split("split_b.apk", "resources.arsc", 1);
        folder.write_split("split_c.apk", "classes.dex", 1);
        let contexts = r#"for arg; do case $arg in --oat-file=*) out=${arg#*=};; *class-loader-context=*) all="$all$arg
";; esac; done; printf %s "$all" > "$out""#;
        folder.run_with("a", 4000, contexts, &publish);
        let odex = folder.open_with("a", &publish);
        let apk = odex.apk.clone().unwrap();
        let split_of = |name: &str| odex.split(folder.0.join(name).to_str().unwrap().to_owned());
        let package = folder.0.to_str().unwrap();
        let published = apk.parent().unwrap().to_str().unwrap();
        assert!(apk.starts_with(&publish));
        assert_eq!(split_of("split_a.apk"), format!("{published}/split_a.apk"));
        assert_eq!(split_of("split_b.apk"), format!("{package}/split_b.apk"));
        let context = fs::read_to_string(apk.with_file_name("oat/arm/split_c.odex")).unwrap();
        let parent = "PCL[framework.jar]";
        let files = format!("PCL[{package}/app.apk:{package}/split_a.apk];{parent}");
        let links = format!("PCL[{published}/app.apk:{published}/split_a.apk];{parent}");
        assert_eq!(context, format!("--class-loader-context={files}\n--stored-class-loader-context={links}\n"));
    }

    #[test]
    fn a_failed_external_publish_keeps_the_internal_folder() {
        let folder = Folder::new("publish-fails");
        let publish = folder.0.join("usb/odex");
        fs::create_dir_all(&publish).unwrap();
        let odex = folder.open_with("a", &publish);
        odex.clean().unwrap();
        fs::write(&odex.profile, vec![0; 4000]).unwrap();
        fs::remove_dir_all(&publish).unwrap();
        let command = dex2oat_command(DEX2OAT_OK);
        drop(odex.spawn(&command, "0").unwrap());
        folder.wait();
        assert!(fs::read_to_string(folder.0.join("odex/log")).unwrap().contains("using internal storage"));
        let next = folder.open("a");
        let apk = next.apk.unwrap();
        assert!(apk.starts_with(folder.0.join("odex")));
        assert_eq!(fs::read_link(&apk).unwrap(), folder.0.join("app.apk"));
    }

    #[test]
    fn stale_usb_folders_are_removed_but_the_current_folder_stays() {
        let folder = Folder::new("usb-clean");
        let publish = folder.0.join("usb/odex");
        fs::create_dir_all(&publish).unwrap();
        folder.run_with("a", 4000, DEX2OAT_OK, &publish);
        let odex = folder.open_with("a", &publish);
        let apk = odex.apk.clone().unwrap();
        fs::create_dir_all(publish.join("old-folder")).unwrap();
        fs::write(publish.join("old-file"), "old").unwrap();
        odex.clean().unwrap();
        assert!(!publish.join("old-folder").exists());
        assert!(!publish.join("old-file").exists());
        assert!(apk.exists());
        assert!(apk.with_file_name("oat/arm/app.odex").exists());
    }

    #[test]
    fn a_missing_usb_stick_compiles_in_internal_storage_again() {
        let folder = Folder::new("usb-missing");
        let publish = folder.0.join("usb/odex");
        fs::create_dir_all(&publish).unwrap();
        folder.run_with("a", 4000, DEX2OAT_OK, &publish);
        assert!(folder.open_with("a", &publish).apk.is_some());
        // The next start does not find the USB folder and selects the internal state folder.
        let media = folder.0.join("empty-media");
        fs::create_dir_all(&media).unwrap();
        let mounts = folder.0.join("empty-mounts");
        fs::write(&mounts, "").unwrap();
        let state = folder.0.join("odex");
        let selected = publish_folder(&state, &OdexRoot::Usb, "/opt/usr/apps/app/data/app-data", &media, &mounts);
        assert_eq!(selected, state);
        assert!(folder.open_with("a", &selected).apk.is_none());
        folder.run_with("a", 4000, DEX2OAT_OK, &selected);
        let apk = folder.open_with("a", &selected).apk.unwrap();
        assert!(apk.starts_with(&state));
        assert_eq!(fs::read_link(&apk).unwrap(), folder.0.join("app.apk"));
    }

    #[test]
    fn a_folder_path_keeps_the_other_files_of_the_user() {
        let folder = Folder::new("user-files");
        let drive = folder.0.join("drive");
        fs::create_dir_all(drive.join("Movies")).unwrap();
        fs::write(drive.join("Movies/film.mkv"), "film").unwrap();
        fs::write(drive.join("notes.txt"), "notes").unwrap();
        let none = folder.0.join("none");
        let app_data = "/home/owner/apps_rw/org.example/data/app-data";
        let publish = publish_folder(&folder.0.join("odex"), &OdexRoot::Path(drive.clone()), app_data, &none, &none);
        folder.run_with("a", 4000, DEX2OAT_OK, &publish);
        folder.run_with("a", 4000, DEX2OAT_OK, &publish);
        assert!(folder.open_with("a", &publish).apk.unwrap().starts_with(&drive));
        assert_eq!(fs::read_to_string(drive.join("Movies/film.mkv")).unwrap(), "film");
        assert_eq!(fs::read_to_string(drive.join("notes.txt")).unwrap(), "notes");
    }

    /// ART finds the code of an APK only by the path from the compile.
    #[test]
    fn a_failed_copy_to_the_drive_compiles_again_for_the_internal_path() {
        let folder = Folder::new("failed-copy");
        let publish = folder.0.join("drive");
        fs::create_dir(&publish).unwrap();
        // The drive gets a file with the name of the copy during the compile, and a folder cannot replace it.
        let dex2oat = format!(
            r#"rm -rf "{0}" && : > "{0}"; for arg; do case $arg in --dex-location=*) link=${{arg#*=}};; --oat-file=*) out=${{arg#*=}};; esac; done; printf %s "$link" > "$out""#,
            publish.display()
        );
        folder.run_with("a", 4000, &dex2oat, &publish);
        let apk = folder.open("a").apk.unwrap();
        assert!(apk.starts_with(folder.0.join("odex")));
        assert_eq!(fs::read_to_string(apk.with_file_name("oat/arm/app.odex")).unwrap(), apk.to_str().unwrap());
    }
}
