// The ELF loader of TizenForge.Loader binds the tizenforge_* functions when it maps the host, and it shims
// dlopen and dlsym, so they map the glibc builds of ART and ATL from the search folders. Tizen 3 uses the native host
// and the TV glibc, which has no shim; there a bare library name is resolved to an absolute path in the search folders.
use super::cstring;
use crate::paths::find_library;
use libloading::Library;
use libloading::os::unix;
use std::ffi::{c_char, c_void};
use std::sync::{Mutex, OnceLock};

static SEARCH_DIRS: Mutex<Vec<String>> = Mutex::new(Vec::new());

// Tizen 4 and newer export tizenforge_add_search_dir from libtfloader.so. The native host of Tizen 3 does not.
fn add_search_dir_function() -> Option<unsafe extern "C" fn(*const c_char)> {
    static FUNCTION: OnceLock<Option<unsafe extern "C" fn(*const c_char)>> = OnceLock::new();
    *FUNCTION.get_or_init(|| unsafe {
        let global = unix::Library::open(None::<&std::ffi::OsStr>, unix::RTLD_LAZY).ok()?;
        let symbol = global.get::<unsafe extern "C" fn(*const c_char)>(b"tizenforge_add_search_dir\0").ok()?;
        Some(*symbol)
    })
}

pub fn native_host() -> bool {
    add_search_dir_function().is_none()
}

pub fn add_search_dir(dir: &str) {
    if let Ok(mut dirs) = SEARCH_DIRS.lock() {
        dirs.push(dir.to_owned());
    }
    if let Some(add) = add_search_dir_function() {
        unsafe { add(cstring(dir).as_ptr()) }
    }
}

fn library_path(name: &'static str) -> String {
    if name.contains('/') || !native_host() {
        return String::from(name);
    }
    let dirs = SEARCH_DIRS.lock().map(|dirs| dirs.clone()).unwrap_or_default();
    find_library(name, &dirs).unwrap_or_else(|| String::from(name))
}

// The runtime never unloads a library, because ART and the backend keep pointers into them.
pub fn library(name: &'static str) -> Result<&'static Library, String> {
    let path = library_path(name);
    let library = unsafe { Library::new(&path) }.map_err(|e| format!("{name}: {e}"))?;
    Ok(Box::leak(Box::new(library)))
}

// Bionic and the backend find the functions of these libraries with dlsym(RTLD_DEFAULT), as in the desktop program, which links them.
pub fn global_library(name: &'static str) -> Result<&'static Library, String> {
    let path = library_path(name);
    let library =
        unsafe { unix::Library::open(Some(path.as_str()), unix::RTLD_LAZY | unix::RTLD_GLOBAL) }.map_err(|e| format!("{name}: {e}"))?;
    Ok(Box::leak(Box::new(library.into())))
}

pub fn symbol(library: &Library, name: &str) -> Option<usize> {
    let address = unsafe { library.get::<*mut c_void>(name.as_bytes()) }.ok().map(|symbol| *symbol as usize)?;
    (address != 0).then_some(address)
}
