//! The restart of an app after a component of another process ends the main process, as ProcessPhoenix does. All
//! components run in one process, so the app manager of the TV starts the app again after it ends. The desktop has no
//! libaul.

use std::ffi::{CString, c_char, c_int, c_void};
use std::sync::OnceLock;

use crate::backend::{log, text_of};

/// The extra data of the launch request that the app manager sends for the restart.
pub const RESTART: &str = "atltv_restart";

struct Aul {
    create: unsafe extern "C" fn() -> *mut c_void,
    add: unsafe extern "C" fn(*mut c_void, *const c_char, *const c_char) -> c_int,
    free: unsafe extern "C" fn(*mut c_void) -> c_int,
    set: unsafe extern "C" fn(*mut c_void) -> c_int,
    #[cfg_attr(not(target_arch = "arm"), allow(dead_code))]
    unset: unsafe extern "C" fn() -> c_int,
}

fn aul() -> Option<&'static Aul> {
    static AUL: OnceLock<Option<Aul>> = OnceLock::new();
    AUL.get_or_init(|| {
        // SAFETY: the process already uses both libraries, and the runtime never unloads them.
        let (aul, bundle) =
            unsafe { (libc::dlopen(c"libaul.so.0".as_ptr(), libc::RTLD_NOW), libc::dlopen(c"libbundle.so.0".as_ptr(), libc::RTLD_NOW)) };
        if aul.is_null() || bundle.is_null() {
            return None;
        }
        // SAFETY: the handles come from dlopen, and the names are C strings.
        let symbols = unsafe {
            [
                libc::dlsym(bundle, c"bundle_create".as_ptr()),
                libc::dlsym(bundle, c"bundle_add_str".as_ptr()),
                libc::dlsym(bundle, c"bundle_free".as_ptr()),
                libc::dlsym(aul, c"aul_set_auto_restart".as_ptr()),
                libc::dlsym(aul, c"aul_unset_auto_restart".as_ptr()),
            ]
        };
        if symbols.iter().any(|symbol| symbol.is_null()) {
            return None;
        }
        // SAFETY: the symbols have the types of bundle.h and aul.h.
        unsafe {
            Some(Aul {
                create: std::mem::transmute::<*mut c_void, unsafe extern "C" fn() -> *mut c_void>(symbols[0]),
                add: std::mem::transmute::<*mut c_void, unsafe extern "C" fn(*mut c_void, *const c_char, *const c_char) -> c_int>(
                    symbols[1],
                ),
                free: std::mem::transmute::<*mut c_void, unsafe extern "C" fn(*mut c_void) -> c_int>(symbols[2]),
                set: std::mem::transmute::<*mut c_void, unsafe extern "C" fn(*mut c_void) -> c_int>(symbols[3]),
                unset: std::mem::transmute::<*mut c_void, unsafe extern "C" fn() -> c_int>(symbols[4]),
            })
        }
    })
    .as_ref()
}

/// The extra data of the launch request: the restart mark, and the intent of the first activity.
fn extras(intent: Option<&str>) -> Vec<(CString, CString)> {
    let mut extras = vec![(c_string(RESTART), c_string("1"))];
    if let Some(intent) = intent {
        extras.push((c_string(crate::apps::INTENT), c_string(intent)));
    }
    extras
}

fn c_string(text: &str) -> CString {
    CString::new(text.replace('\0', "")).unwrap_or_default()
}

/// Makes the app manager start this app again when the process ends. The intent is a text of `Intent.toUri` or NULL.
///
/// # Safety
/// `intent` is NULL or a C text.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_restart(intent: *const c_char) -> bool {
    // SAFETY: the caller gives NULL or a C text.
    let intent = (!intent.is_null()).then(|| unsafe { text_of(intent) });
    let Some(aul) = aul() else {
        log!("restart: no libaul");
        return false;
    };
    // SAFETY: the functions have the types of bundle.h and aul.h, and the texts live until the bundle is freed.
    let status = unsafe {
        let bundle = (aul.create)();
        if bundle.is_null() {
            return false;
        }
        for (key, value) in &extras(intent.as_deref()) {
            (aul.add)(bundle, key.as_ptr(), value.as_ptr());
        }
        let status = (aul.set)(bundle);
        (aul.free)(bundle);
        status
    };
    log!("restart: the app starts again after it ends, with an intent: {}, status {status}", intent.is_some());
    status == 0
}

/// Ends the restart after the new start, so that a later end of the app is final.
#[cfg(target_arch = "arm")]
pub fn clear() {
    if let Some(aul) = aul() {
        // SAFETY: the function takes no arguments.
        let status = unsafe { (aul.unset)() };
        log!("restart: cleared, status {status}");
    }
}

#[cfg(test)]
mod tests {
    use super::extras;

    #[test]
    fn the_restart_has_the_mark_and_the_intent() {
        let keys = |intent| extras(intent).into_iter().map(|(key, _)| key.into_string().unwrap()).collect::<Vec<_>>();
        assert_eq!(keys(None), ["atltv_restart"]);
        assert_eq!(keys(Some("intent:#Intent;end")), ["atltv_restart", "atltv_intent"]);
    }
}
