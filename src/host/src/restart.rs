//! The restart of an app after a component of another process ends the main process, as ProcessPhoenix does. All
//! components run in one process, so the app manager of the TV starts the app again after it ends. Tizen before 6.5 has no
//! `aul_set_auto_restart`, so an alarm starts the app there. The desktop has no libaul and no alarms.

use std::ffi::{CString, c_char, c_int, c_void};
use std::sync::OnceLock;
use std::time::Duration;

use tizenforge_app::{AlarmManager, AppControl};

use crate::backend::{log, text_of};

/// The extra data of the launch request that the app manager sends for the restart.
pub const RESTART: &str = "atltv_restart";

// The alarm manager counts whole seconds, so the alarm can come one second early.
const ALARM_DELAY: Duration = Duration::from_secs(3);
/// A launch request that finds the old process goes to that process and is lost, so the process ends before the alarm.
#[cfg_attr(not(target_arch = "arm"), allow(dead_code))]
const EXIT_LIMIT: Duration = Duration::from_millis(1500);

type Extra = (&'static str, String);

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
fn extras(intent: Option<&str>) -> Vec<Extra> {
    let mut extras = vec![(RESTART, String::from("1"))];
    if let Some(intent) = intent {
        extras.push((crate::apps::INTENT, intent.replace('\0', "")));
    }
    extras
}

fn set_auto_restart(aul: &Aul, extras: &[Extra]) -> bool {
    // SAFETY: the functions have the types of bundle.h and aul.h, and the texts live until the bundle is freed.
    let status = unsafe {
        let bundle = (aul.create)();
        if bundle.is_null() {
            return false;
        }
        for (key, value) in extras {
            let (key, value) = (CString::new(*key).unwrap_or_default(), CString::new(value.as_str()).unwrap_or_default());
            (aul.add)(bundle, key.as_ptr(), value.as_ptr());
        }
        let status = (aul.set)(bundle);
        (aul.free)(bundle);
        status
    };
    log!("restart: the app starts again after it ends, status {status}");
    status == 0
}

/// Needs the privileges `alarm.set` and `appmanager.launch`.
fn set_alarm(extras: &[Extra]) -> bool {
    let Some(app) = crate::speech::application() else {
        log!("restart: no application");
        return false;
    };
    let mut request = AppControl::new(app.application_id());
    for (key, value) in extras {
        request.extra_data.add(*key, value.as_str());
    }
    if let Err(e) = AlarmManager::create_alarm_after(ALARM_DELAY, &request) {
        log!("restart: no alarm: {e}");
        return false;
    }
    log!("restart: an alarm starts the app again in {} s", ALARM_DELAY.as_secs());
    #[cfg(target_arch = "arm")]
    std::thread::spawn(|| {
        std::thread::sleep(EXIT_LIMIT);
        log!("restart: no end {} ms after the alarm request, exit", EXIT_LIMIT.as_millis());
        // SAFETY: both functions take only plain values and end the process.
        unsafe {
            crate::app::at_exit(0, std::ptr::null_mut());
            libc::_exit(0);
        }
    });
    true
}

fn restart(aul: Option<&Aul>, extras: &[Extra], alarm: impl FnOnce(&[Extra]) -> bool) -> bool {
    match aul {
        Some(aul) => set_auto_restart(aul, extras),
        None => alarm(extras),
    }
}

/// Makes the app manager start this app again when the process ends. The intent is a text of `Intent.toUri` or NULL.
///
/// # Safety
/// `intent` is NULL or a C text.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_restart(intent: *const c_char) -> bool {
    // SAFETY: the caller gives NULL or a C text.
    let intent = (!intent.is_null()).then(|| unsafe { text_of(intent) });
    log!("restart: begins with an intent: {}", intent.is_some());
    restart(aul(), &extras(intent.as_deref()), set_alarm)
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
    use super::*;
    use std::cell::RefCell;

    thread_local! {
        static BUNDLE: RefCell<Vec<String>> = const { RefCell::new(Vec::new()) };
    }

    unsafe extern "C" fn create() -> *mut c_void {
        std::ptr::dangling_mut()
    }

    unsafe extern "C" fn add(_: *mut c_void, key: *const c_char, value: *const c_char) -> c_int {
        // SAFETY: set_auto_restart gives C strings.
        let pair = unsafe { [text_of(key), text_of(value)] }.join("=");
        BUNDLE.with_borrow_mut(|bundle| bundle.push(pair));
        0
    }

    unsafe extern "C" fn done(_: *mut c_void) -> c_int {
        0
    }

    unsafe extern "C" fn unset() -> c_int {
        0
    }

    #[test]
    fn the_automatic_restart_comes_first() {
        let aul = Aul { create, add, free: done, set: done, unset };
        assert!(restart(Some(&aul), &extras(Some("intent:#Intent;end")), |_| panic!("an alarm")));
        assert_eq!(BUNDLE.take(), ["atltv_restart=1", "atltv_intent=intent:#Intent;end"]);
    }

    #[test]
    fn an_alarm_restarts_without_the_automatic_restart() {
        let mut request = Vec::new();
        assert!(restart(None, &extras(Some("intent:#Intent;end")), |extras| {
            request = extras.to_vec();
            true
        }));
        assert_eq!(request, extras(Some("intent:#Intent;end")));
        assert!(!restart(None, &extras(None), |_| false));
    }

    #[test]
    fn the_process_ends_before_the_earliest_alarm() {
        assert!(EXIT_LIMIT < ALARM_DELAY - Duration::from_secs(1));
    }

    #[test]
    fn the_restart_has_the_mark_and_the_intent() {
        let keys = |intent| extras(intent).into_iter().map(|(key, _)| key).collect::<Vec<_>>();
        assert_eq!(keys(None), ["atltv_restart"]);
        assert_eq!(keys(Some("intent:#Intent;end")), ["atltv_restart", "atltv_intent"]);
    }
}
