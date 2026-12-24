// Runs an APK with ART, the ATL Java framework and the Skia backend inside the signed .NET process.
// The ELF loader of TizenForge.Loader maps the glibc builds of ART and ATL into anonymous memory.
macro_rules! log {
    ($($arg:tt)*) => { ::log::info!($($arg)*) };
}

mod art;
mod atl;
mod devices;
mod frames;
mod keyboard;
mod loader;
mod screen;

pub use art::at_exit;
use serde_json::Value;
use std::error::Error;
use std::ffi::{CString, c_int, c_void};
use std::sync::atomic::{AtomicBool, Ordering};
use tizenforge_app::Application;
use tizenforge_window::{HEIGHT, WIDTH};

pub type Ptr = *mut c_void;

static DONE: AtomicBool = AtomicBool::new(false);

tizenforge_app::app_main!(main);

fn main(app: &Application) -> Result<(), Box<dyn Error>> {
    let dirs = app.directory_info();
    let data_dir = dirs.data.to_str().ok_or("the path of the data folder is not UTF-8")?;
    let resource_dir = dirs.resource.to_str().ok_or("the path of the resource folder is not UTF-8")?;
    let waker = app.waker();
    // The backend may wait in poll or not return at all, so a terminate must reach atl::stop at once.
    std::thread::spawn(move || {
        waker.wait_stopped();
        if !DONE.load(Ordering::Acquire) {
            atl::stop();
        }
    });
    let result = start(app, data_dir, resource_dir);
    DONE.store(true, Ordering::Release);
    result.map_err(Into::into)
}

fn start(app: &Application, data_dir: &str, resource_dir: &str) -> Result<(), String> {
    let mut session = read_session(&join(resource_dir, "session.json"))?.unwrap_or_else(|| Value::Object(Default::default()));
    // Relative paths of the wrapper point into its package, so the wrapper still works when an installer gives it another ID.
    rebase(&mut session, resource_dir);
    // A wrapper has its session in the package; a test run adds keys of its own in the data folder.
    // Its options come after the options of the wrapper, and ART takes the last value of an option.
    let test_path = join(data_dir, "session.json");
    let test = read_session(&test_path);
    // An interrupted test run leaves its file, and the next start by a person must not repeat the test.
    let _ = std::fs::remove_file(&test_path);
    if let Some(Value::Object(mut extra)) = test?
        && let Value::Object(base) = &mut session
    {
        if let (Some(Value::Array(options)), Some(Value::Array(more))) = (base.get_mut("options"), extra.get_mut("options")) {
            more.splice(0..0, options.drain(..));
        }
        base.extend(extra);
    }
    // The launch time of atltv-tv-run.sh comes from /proc/uptime, which counts on a clock other than the log.
    let uptime = std::fs::read_to_string("/proc/uptime").unwrap_or_default();
    log!("app_main: uptime {}", uptime.split(' ').next().unwrap_or("?"));
    atl::run(app, data_dir, resource_dir, &session, WIDTH, HEIGHT)
}

fn rebase(session: &mut Value, dir: &str) {
    let Value::Object(keys) = session else { return };
    for (key, value) in keys.iter_mut() {
        let paths: Vec<&mut Value> = match (key.as_str(), value) {
            ("apk" | "app_lib" | "atl_dir" | "art_root" | "framework", value) => vec![value],
            ("class_path" | "bionic_dirs", Value::Array(list)) => list.iter_mut().collect(),
            _ => continue,
        };
        for path in paths {
            if let Value::String(text) = path {
                *text = join(dir, text);
            }
        }
    }
}

fn read_session(path: &str) -> Result<Option<Value>, String> {
    match std::fs::read_to_string(path) {
        Ok(text) => serde_json::from_str(&text).map(Some).map_err(|e| format!("{path}: {e}")),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(None),
        Err(e) => Err(format!("{path}: {e}")),
    }
}

pub fn join(dir: &str, path: &str) -> String {
    if path.starts_with('/') || dir.is_empty() {
        return String::from(path);
    }
    let (mut dir, mut path) = (dir.trim_end_matches('/'), path);
    // ART compares the path of an APK with the path in its odex file, so the result has no `..`.
    while let Some((rest, (parent, _))) = path.strip_prefix("../").zip(dir.rsplit_once('/')) {
        (dir, path) = (parent, rest);
    }
    format!("{dir}/{path}")
}

pub fn cstring(text: &str) -> CString {
    CString::new(text).unwrap_or_default()
}

pub fn items(value: &Value) -> &[Value] {
    value.as_array().map_or(&[], Vec::as_slice)
}

pub fn errno() -> c_int {
    unsafe { *libc::__errno_location() }
}

#[cfg(test)]
mod tests {
    use super::join;

    #[test]
    fn a_relative_path_leaves_the_folder() {
        assert_eq!(join("/a/res/app", "lib/x"), "/a/res/app/lib/x");
        assert_eq!(join("/a/res/app/", "../../shared/x"), "/a/shared/x");
        assert_eq!(join("/a", "/b"), "/b");
    }
}
