// The TV libraries of the app framework load the old /lib/libstdc++.so.6, and glibc then uses that copy for ART too.
// glibc reads LD_LIBRARY_PATH only at the start of a process, so the native host of Tizen 3 starts itself again once.
use super::loader;
use std::ffi::{CStr, OsStr, OsString, c_void};
use std::os::unix::ffi::OsStrExt;
use std::os::unix::process::CommandExt;
use std::path::{Path, PathBuf};
use std::process::Command;
use tizenforge_app::Host;

const LIBRARY_PATH: &str = "LD_LIBRARY_PATH";
// Holds the LD_LIBRARY_PATH of the first start, so the second start can put it back for child processes.
const ORIGINAL: &str = "ATL_ORIGINAL_LIBRARY_PATH";
const LIBRARY_DIRS: [&str; 3] = ["art/lib", "art/lib/art", "atl/lib"];

/// Returns in the process that uses the bundled libraries, or if the restart is not possible.
///
/// # Safety
/// The texts of `host` must be valid C strings, and no other thread may use the environment.
pub unsafe fn start_with_libraries(host: &Host) {
    if !loader::native_host() || host.abi != tizenforge_app::ABI {
        return;
    }
    if let Some(original) = std::env::var_os(ORIGINAL) {
        unsafe {
            std::env::remove_var(ORIGINAL);
            if original.is_empty() {
                std::env::remove_var(LIBRARY_PATH);
            } else {
                std::env::set_var(LIBRARY_PATH, original);
            }
        }
        return;
    }
    let Some(library) = own_path() else { return };
    let Some(root) = library.parent().filter(|root| root.join("art/lib/libstdc++.so.6").is_file()) else { return };
    let text = |pointer| OsStr::from_bytes(unsafe { CStr::from_ptr(pointer) }.to_bytes());
    let app_dir = Path::new(text(host.app_dir));
    // The host gives `res/app` of the package.
    let Some(base) = app_dir.ancestors().nth(2) else { return };
    let original = std::env::var_os(LIBRARY_PATH).unwrap_or_default();
    let mut command = Command::new(base.join("bin/tfhost"));
    command.arg("--library").arg(&library).arg("--base-dir").arg(base).arg("--data-dir").arg(text(host.data_dir)).arg("--");
    for index in 1..usize::try_from(host.argc).unwrap_or(0) {
        command.arg(text(unsafe { *host.argv.add(index) }));
    }
    let error = command.env(LIBRARY_PATH, search_path(root, &original)).env(ORIGINAL, &original).exec();
    // The log of the app does not exist yet. The host sends stderr to host.log.
    eprintln!("atl: cannot start {} again: {error}", base.join("bin/tfhost").display());
}

fn search_path(root: &Path, original: &OsStr) -> OsString {
    let mut dirs: Vec<OsString> = LIBRARY_DIRS.iter().map(|dir| root.join(dir).into_os_string()).collect();
    // glibc reads an empty entry as the current folder.
    if !original.is_empty() {
        dirs.push(original.to_owned());
    }
    dirs.join(OsStr::new(":"))
}

fn own_path() -> Option<PathBuf> {
    unsafe {
        let mut info: libc::Dl_info = std::mem::zeroed();
        if libc::dladdr(own_path as *const c_void, &mut info) == 0 || info.dli_fname.is_null() {
            return None;
        }
        Some(PathBuf::from(OsStr::from_bytes(CStr::from_ptr(info.dli_fname).to_bytes())))
    }
}
