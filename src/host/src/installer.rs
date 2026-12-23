//! The installation and removal of Android apps. On the TV the System service does the work, because it
//! has the signing key. The desktop build runs the program that `ATLTV_INSTALLER` names on the folder `ATLTV_INSTALLED`.

use std::ffi::{c_char, c_int, c_void};

use crate::backend::{c_text, log, text_of};
use crate::system::copy_text;

/// A code and a text with the reason.
type Failure = (String, String);

#[cfg(target_arch = "arm")]
mod tv {
    use std::fs::{self, Permissions};
    use std::os::unix::fs::PermissionsExt;
    use std::path::{Path, PathBuf};
    use std::sync::Mutex;
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::time::{Duration, Instant};

    use tizenforge_system_client::{Apk, InstallRequest, Phase};

    use super::Failure;
    use crate::apps::ask_installer;
    use crate::backend::lock;

    static JOB: Mutex<u64> = Mutex::new(0);
    static CANCELLED: AtomicBool = AtomicBool::new(false);
    /// Another app can use the installer, and it waits up to two minutes for its user.
    const BUSY_LIMIT: Duration = Duration::from_secs(300);
    const POLL: Duration = Duration::from_millis(500);
    /// The service can restart between two questions.
    const LOST_LIMIT: u32 = 5;

    fn request(op: &str, target: &str, sha256: &str, icon: &str) -> Result<InstallRequest, Failure> {
        let package =
            || crate::apps::package_of(target).ok_or_else(|| (String::from("not-installed"), format!("{target} is not installed")));
        Ok(match op {
            "install" => {
                let parts = target.lines().zip(sha256.lines());
                let files = parts.map(|(path, sha256)| Apk { path: path.into(), sha256: sha256.into() }).collect();
                InstallRequest::Install { files, icon: (!icon.is_empty()).then(|| icon.into()) }
            }
            "remove" => InstallRequest::Remove { package: package()? },
            "disable" => InstallRequest::Disable { package: package()? },
            "enable" => InstallRequest::Enable { package: package()? },
            _ => return Err(("invalid".into(), format!("unknown operation {op}"))),
        })
    }

    /// Copies of the files of a request in the folder that each app can read. The drop removes them.
    struct Shared(PathBuf);

    impl Shared {
        fn new(folder: &Path) -> std::io::Result<Shared> {
            let shared = Shared(folder.join("install"));
            // A killed app leaves its copies.
            let _ = fs::remove_dir_all(&shared.0);
            fs::create_dir_all(&shared.0)?;
            fs::set_permissions(&shared.0, Permissions::from_mode(0o755))?;
            Ok(shared)
        }

        fn copy(&self, path: &str, name: &str) -> std::io::Result<String> {
            let target = self.0.join(name);
            fs::copy(path, &target)?;
            fs::set_permissions(&target, Permissions::from_mode(0o644))?;
            Ok(target.to_string_lossy().into_owned())
        }
    }

    impl Drop for Shared {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.0);
        }
    }

    /// Without root, the installer of System cannot read the private files of this app. It tells this before it asks the
    /// user, so the job starts again with copies that it can read.
    pub fn run(op: &str, target: &str, sha256: &str, icon: &str, mut progress: impl FnMut(&str, i32)) -> Result<(), Failure> {
        CANCELLED.store(false, Ordering::Release);
        let result = run_once(op, target, sha256, icon, &mut progress);
        if op != "install" || !result.as_ref().is_err_and(|(code, _)| code == "unreadable") {
            return result;
        }
        let failure = |e: std::io::Error| (String::from("unavailable"), format!("cannot share the APK with the installer: {e}"));
        let app = crate::speech::application().ok_or_else(|| (String::from("unavailable"), String::from("there is no application")))?;
        let shared = Shared::new(&app.directory_info().shared_data).map_err(failure)?;
        let paths = target.lines().enumerate().map(|(number, path)| shared.copy(path, &format!("{number}.apk")));
        let paths = paths.collect::<Result<Vec<_>, _>>().map_err(failure)?;
        let icon = if icon.is_empty() { String::new() } else { shared.copy(icon, "icon.png").map_err(failure)? };
        run_once(op, &paths.join("\n"), sha256, &icon, &mut progress)
    }

    fn run_once(op: &str, target: &str, sha256: &str, icon: &str, progress: &mut impl FnMut(&str, i32)) -> Result<(), Failure> {
        let request = request(op, target, sha256, icon)?;
        let started = Instant::now();
        let mut state = loop {
            match ask_installer(&request) {
                Err(code) if code == "busy" && started.elapsed() < BUSY_LIMIT => {
                    if CANCELLED.load(Ordering::Acquire) {
                        return Err(("cancelled".into(), "the app cancelled the installation".into()));
                    }
                    progress("waiting", 0);
                    std::thread::sleep(POLL * 4);
                }
                Err(code) => {
                    let detail = format!("the System service refused: {code}");
                    return Err((code, detail));
                }
                Ok(state) => break state,
            }
        };
        let job = state.job;
        *lock(&JOB) = job;
        if CANCELLED.load(Ordering::Acquire) {
            cancel();
        }
        let mut lost = 0;
        while !state.phase.is_final() {
            progress(state.phase.name(), i32::from(state.percent));
            std::thread::sleep(POLL);
            match ask_installer(&InstallRequest::Status) {
                Ok(new) => (state, lost) = (new, 0),
                Err(_) if lost < LOST_LIMIT => lost += 1,
                Err(e) => return Err(("unavailable".into(), format!("the System service does not answer: {e}"))),
            }
            if state.job != job {
                return Err(("unavailable".into(), "the System service lost the job".into()));
            }
        }
        *lock(&JOB) = 0;
        if state.phase == Phase::Done { Ok(()) } else { Err((state.error, state.detail)) }
    }

    pub fn cancel() {
        CANCELLED.store(true, Ordering::Release);
        let job = *lock(&JOB);
        if job != 0 {
            std::thread::spawn(move || ask_installer(&InstallRequest::Cancel { job }));
        }
    }
}

#[cfg(not(target_arch = "arm"))]
mod desktop {
    use std::io::{BufRead, BufReader};
    use std::process::{Command, Stdio};
    use std::sync::Mutex;

    use super::Failure;
    use crate::backend::lock;

    static CHILD: Mutex<Option<std::process::Child>> = Mutex::new(None);

    pub fn run(op: &str, target: &str, sha256: &str, _icon: &str, mut progress: impl FnMut(&str, i32)) -> Result<(), Failure> {
        let failure = |e: std::io::Error| (String::from("unavailable"), e.to_string());
        let (Some(program), Some(folder)) = (std::env::var_os("ATLTV_INSTALLER"), std::env::var_os("ATLTV_INSTALLED")) else {
            return Err(("unavailable".into(), "this build has no installer".into()));
        };
        let mut command = Command::new(program);
        command.arg(folder).args([op, target]).stdout(Stdio::piped());
        if op == "install" {
            command.arg(sha256);
        }
        // The program uses the C library of the system, and the folders of bionic-translation are not for it.
        command.env_remove("LD_LIBRARY_PATH");
        let mut child = command.spawn().map_err(failure)?;
        let output = child.stdout.take();
        *lock(&CHILD) = Some(child);
        let mut result = Err(("cancelled".into(), "the app cancelled the installation".into()));
        for line in output.into_iter().flat_map(|output| BufReader::new(output).lines()).map_while(Result::ok) {
            let fields: Vec<&str> = line.splitn(3, '\t').collect();
            match fields[..] {
                ["done"] => result = Ok(()),
                ["failed", code, detail] => result = Err((code.into(), detail.into())),
                [phase, percent] => progress(phase, percent.parse().unwrap_or(0)),
                _ => {}
            }
        }
        if let Some(mut child) = lock(&CHILD).take() {
            child.wait().map_err(failure)?;
        }
        if result.is_ok() {
            crate::apps::changed();
        }
        result
    }

    pub fn cancel() {
        if let Some(child) = lock(&CHILD).as_mut() {
            let _ = child.kill();
        }
    }
}

#[cfg(not(target_arch = "arm"))]
use desktop as job;
#[cfg(target_arch = "arm")]
use tv as job;

/// Runs one job and waits for its end. `host.h` describes the arguments.
///
/// # Safety
/// The texts are NULL or C texts, `progress` is a function that takes `data`, and `out` is NULL or has `size` writable bytes.
#[unsafe(no_mangle)]
#[allow(clippy::too_many_arguments)]
unsafe extern "C" fn atltv_install(
    op: *const c_char,
    target: *const c_char,
    sha256: *const c_char,
    icon: *const c_char,
    progress: unsafe extern "C" fn(*mut c_void, *const c_char, c_int),
    data: *mut c_void,
    out: *mut c_char,
    size: usize,
) -> usize {
    // SAFETY: the caller gives C texts.
    let (op, target, sha256, icon) = unsafe { (text_of(op), text_of(target), text_of(sha256), text_of(icon)) };
    log!("installer: {op} {target}");
    let result = job::run(&op, &target, &sha256, &icon, |phase, percent| {
        // SAFETY: the function is on the thread of the caller.
        unsafe { progress(data, c_text(phase).as_ptr(), percent) };
    });
    let text = match result {
        Ok(()) => String::new(),
        Err((code, detail)) => format!("{code}\t{detail}"),
    };
    log!("installer: {op} {target}: {}", if text.is_empty() { "done" } else { &text });
    // SAFETY: the caller gives the buffer.
    unsafe { copy_text(&text, out, size) }
}

#[unsafe(no_mangle)]
extern "C" fn atltv_install_cancel() {
    job::cancel();
}
