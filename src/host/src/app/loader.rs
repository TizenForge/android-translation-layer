// The ELF loader of TizenForge.Loader binds the tizenforge_* functions when it maps the host, and it shims
// dlopen and dlsym, so they map the glibc builds of ART and ATL from the search folders.
use super::cstring;
use libloading::Library;
use libloading::os::unix;
use std::ffi::{c_char, c_void};

unsafe extern "C" {
    fn tizenforge_add_search_dir(dir: *const c_char);
}

pub fn add_search_dir(dir: &str) {
    unsafe { tizenforge_add_search_dir(cstring(dir).as_ptr()) }
}

// The runtime never unloads a library, because ART and the backend keep pointers into them.
pub fn library(name: &'static str) -> Result<&'static Library, String> {
    let library = unsafe { Library::new(name) }.map_err(|e| format!("{name}: {e}"))?;
    Ok(Box::leak(Box::new(library)))
}

// Bionic and the backend find the functions of these libraries with dlsym(RTLD_DEFAULT), as in the desktop program, which links them.
pub fn global_library(name: &'static str) -> Result<&'static Library, String> {
    let library = unsafe { unix::Library::open(Some(name), unix::RTLD_LAZY | unix::RTLD_GLOBAL) }.map_err(|e| format!("{name}: {e}"))?;
    Ok(Box::leak(Box::new(library.into())))
}

pub fn symbol(library: &Library, name: &str) -> Option<usize> {
    let address = unsafe { library.get::<*mut c_void>(name.as_bytes()) }.ok().map(|symbol| *symbol as usize)?;
    (address != 0).then_some(address)
}
