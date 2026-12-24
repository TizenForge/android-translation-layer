//! The functions of the backend that the crate calls, and the process setup that the player of the TV needs.

use std::ffi::{CStr, CString, c_char, c_int, c_void};
use std::sync::atomic::{AtomicPtr, AtomicUsize, Ordering};
use std::sync::{Mutex, MutexGuard, Once};

use tizenforge_app::ffi;

/// The functions of the backend that the crate calls: `struct atltv_backend` of src/backend/host.h. The host is
/// loaded before the backend, so it cannot link them.
#[repr(C)]
pub struct Backend {
    pub media_log: unsafe extern "C" fn(line: *const c_char),
    pub media_data_dir: unsafe extern "C" fn() -> *const c_char,
    pub media_surface: unsafe extern "C" fn(surface: *mut u32, width: *mut c_int, height: *mut c_int),
    pub media_composite: unsafe extern "C" fn(),
    pub media_started: unsafe extern "C" fn(),
    pub media_muted: unsafe extern "C" fn() -> bool,
    pub media_hook_player_log: unsafe extern "C" fn(),
    pub web_load_changed: unsafe extern "C" fn(java: *mut c_void, state: c_int, url: *const c_char),
    pub web_invalidate: unsafe extern "C" fn(java: *mut c_void),
    pub web_unhandled_key: unsafe extern "C" fn(java: *mut c_void, code: c_int),
    pub web_port_message: unsafe extern "C" fn(java: *mut c_void, message: *const c_char),
    pub web_received_error:
        unsafe extern "C" fn(java: *mut c_void, code: c_int, description: *const c_char, url: *const c_char, started: bool),
    pub web_should_override:
        unsafe extern "C" fn(java: *mut c_void, url: *const c_char, method: *const c_char, redirect: bool, question: *const c_void),
    pub web_result: unsafe extern "C" fn(callback: *mut c_void, value: *const c_char),
    pub web_release: unsafe extern "C" fn(java: *mut c_void),
    pub web_progress: unsafe extern "C" fn(java: *mut c_void, percent: c_int),
    pub web_history: unsafe extern "C" fn(java: *mut c_void, items: *const *const c_char, count: usize, current: c_int, reload: bool),
    pub web_text_found: unsafe extern "C" fn(java: *mut c_void, count: c_int),
    pub web_download: unsafe extern "C" fn(java: *mut c_void, url: *const c_char),
    pub speech_event: unsafe extern "C" fn(java: *mut c_void, kind: c_int, number: c_int, code: c_int, text: *const c_char),
    pub audio_devices_changed: unsafe extern "C" fn(),
    pub voice_guide_changed: unsafe extern "C" fn(),
    pub notification_event: unsafe extern "C" fn(number: c_int, event: c_int),
    pub apps_changed: unsafe extern "C" fn(),
    pub home_requested: unsafe extern "C" fn(),
    pub message_shown: unsafe extern "C" fn(text: *const c_char),
    pub inputs_changed: unsafe extern "C" fn(),
    pub display_changed: unsafe extern "C" fn(on: bool),
    pub drm_event: unsafe extern "C" fn(session: c_int, event: c_int),
    pub intent_received: unsafe extern "C" fn(text: *const c_char),
    pub low_memory: unsafe extern "C" fn(warning: c_int),
    pub storages_changed: unsafe extern "C" fn(),
}

static BACKEND: AtomicPtr<Backend> = AtomicPtr::new(std::ptr::null_mut());

/// # Safety
///
/// `calls` must point to a table that stays valid until the process ends.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_set_backend(calls: *const Backend) {
    BACKEND.store(calls.cast_mut(), Ordering::Release);
}

/// The table of the backend, which the backend gives before it calls any other function of the crate.
pub fn backend() -> &'static Backend {
    let calls = BACKEND.load(Ordering::Acquire);
    #[cfg(test)]
    if calls.is_null() {
        return &stubs::BACKEND;
    }
    assert!(!calls.is_null(), "the backend did not call atltv_set_backend");
    // SAFETY: atltv_set_backend requires a table that lives until the process ends.
    unsafe { &*calls }
}

macro_rules! log {
    ($($argument:tt)*) => {
        $crate::backend::write_log(&format!($($argument)*))
    };
}
pub(crate) use log;

/// The process aborts on a panic, so a lock is never poisoned.
pub fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

/// A C string of `value`. A NUL in `value` becomes U+FFFD.
pub fn c_text(value: &str) -> CString {
    CString::new(value.replace('\0', "\u{fffd}")).unwrap_or_default()
}

/// The text of a C string, or "" for null.
///
/// # Safety
///
/// `value` must be null or a NUL-terminated string.
pub unsafe fn text_of(value: *const c_char) -> String {
    if value.is_null() {
        return String::new();
    }
    unsafe { CStr::from_ptr(value) }.to_string_lossy().into_owned()
}

pub fn write_log(line: &str) {
    let line = c_text(line);
    unsafe { (backend().media_log)(line.as_ptr()) }
}

/// The video plane of the window and the size of the window.
pub fn surface() -> (u32, i32, i32) {
    let (mut surface, mut width, mut height) = (0, 0, 0);
    unsafe { (backend().media_surface)(&mut surface, &mut width, &mut height) };
    (surface, width, height)
}

pub fn composite() {
    unsafe { (backend().media_composite)() }
}

pub fn media_started() {
    unsafe { (backend().media_started)() }
}

pub fn muted() -> bool {
    unsafe { (backend().media_muted)() }
}

/// True if the app data folder has the file `name`, which turns on a test mode.
pub fn has_data_file(name: &str) -> bool {
    let folder = unsafe { text_of((backend().media_data_dir)()) };
    std::path::Path::new(&(folder + name)).exists()
}

/// The TV drops platform logs (plog=0 in dlog.conf). A player-log file in the app data folder sends the player messages to
/// the log of the backend.
pub fn hook_player_log() {
    if has_data_file("player-log") {
        unsafe { (backend().media_hook_player_log)() }
    }
}

/// The player and GStreamer read the app ID and the GLib program name. Without them they log assertions.
pub fn app_id() -> &'static str {
    static ID: std::sync::OnceLock<String> = std::sync::OnceLock::new();
    ID.get_or_init(|| {
        let mut id = [0 as c_char; 256];
        let by_pid = unsafe { ffi::aul::aul_app_get_appid_bypid(std::process::id() as c_int, id.as_mut_ptr(), id.len() as c_int) };
        let id = match by_pid {
            Ok(returned) if returned.value == 0 => unsafe { CStr::from_ptr(id.as_ptr()) }.to_string_lossy().into_owned(),
            _ => "io.github.tizenforge.atl".to_owned(),
        };
        if let Ok(name) = CString::new(id.as_str())
            && let Ok(current) = unsafe { ffi::glib::g_get_prgname() }
            && current.value.is_null()
        {
            // GLib keeps the pointer.
            let _ = unsafe { ffi::glib::g_set_prgname(name.into_raw()) };
        }
        id
    })
}

pub static MUTED_ASSERTS: AtomicUsize = AtomicUsize::new(0);

/// Samsung player bugs that fire on every H.264 stream without a subtitle track. The README gives the cause of each.
const KNOWN_ASSERTS: [&[u8]; 8] = [
    b"gst_structure_new_empty: assertion 'gst_structure_validate_name (name)' failed",
    b"gst_event_new_caps: assertion 'gst_caps_is_fixed (caps)' failed",
    b"gst_pad_push_event: assertion 'GST_IS_EVENT (event)' failed",
    b"g_str_has_prefix: assertion 'str != NULL' failed",
    b"gst_caps_get_structure: assertion 'GST_IS_CAPS (caps)' failed",
    b"gst_structure_get_int: assertion 'structure != NULL' failed",
    b"is_repeated_pts: assertion 'sink->is_first_putimage != TRUE' failed",
    b"gst_clock_get_time: assertion 'GST_IS_CLOCK (clock)' failed",
];

unsafe extern "C" fn filter_glib_log(domain: *const c_char, level: ffi::glib::GLogLevelFlags, message: *const c_char, data: *mut c_void) {
    if !message.is_null() && KNOWN_ASSERTS.contains(&unsafe { CStr::from_ptr(message) }.to_bytes()) {
        MUTED_ASSERTS.fetch_add(1, Ordering::Relaxed);
        return;
    }
    let _ = unsafe { ffi::glib::g_log_default_handler(domain, level, message, data) };
}

/// gst_init adds its own handler for GStreamer criticals, so this must run after the first player is created.
pub fn mute_known_asserts() {
    static ONCE: Once = Once::new();
    ONCE.call_once(|| unsafe {
        if ffi::glib::g_log_set_default_handler(Some(filter_glib_log), std::ptr::null_mut()).is_err() {
            return;
        }
        let critical = ffi::glib::GLogLevelFlags::G_LOG_LEVEL_CRITICAL;
        let _ = ffi::glib::g_log_set_handler(c"GStreamer".as_ptr(), critical, Some(filter_glib_log), std::ptr::null_mut());
    });
}

#[cfg(test)]
mod stubs {
    use std::ffi::{CStr, c_char, c_int, c_void};

    unsafe extern "C" fn media_log(line: *const c_char) {
        eprintln!("atltv: {}", unsafe { CStr::from_ptr(line) }.to_string_lossy());
    }
    unsafe extern "C" fn media_data_dir() -> *const c_char {
        c"/nonexistent/".as_ptr()
    }
    unsafe extern "C" fn media_surface(_: *mut u32, _: *mut c_int, _: *mut c_int) {}
    unsafe extern "C" fn nothing() {}
    unsafe extern "C" fn message_shown(_: *const c_char) {}
    unsafe extern "C" fn display_changed(_: bool) {}
    unsafe extern "C" fn drm_event(_: c_int, _: c_int) {}
    unsafe extern "C" fn low_memory(_: c_int) {}
    unsafe extern "C" fn media_muted() -> bool {
        false
    }
    unsafe extern "C" fn web_java(_: *mut c_void) {}
    unsafe extern "C" fn web_load_changed(_: *mut c_void, _: c_int, _: *const c_char) {}
    unsafe extern "C" fn web_number(_: *mut c_void, _: c_int) {}
    unsafe extern "C" fn web_history(_: *mut c_void, _: *const *const c_char, _: usize, _: c_int, _: bool) {}
    unsafe extern "C" fn web_text(_: *mut c_void, _: *const c_char) {}
    unsafe extern "C" fn web_received_error(_: *mut c_void, _: c_int, _: *const c_char, _: *const c_char, _: bool) {}
    unsafe extern "C" fn speech_event(_: *mut c_void, _: c_int, _: c_int, _: c_int, _: *const c_char) {}
    unsafe extern "C" fn notification_event(_: c_int, _: c_int) {}
    unsafe extern "C" fn web_should_override(_: *mut c_void, _: *const c_char, _: *const c_char, _: bool, _: *const c_void) {}

    pub static BACKEND: super::Backend = super::Backend {
        media_log,
        media_data_dir,
        media_surface,
        media_composite: nothing,
        media_started: nothing,
        media_muted,
        media_hook_player_log: nothing,
        web_load_changed,
        web_invalidate: web_java,
        web_unhandled_key: web_number,
        web_port_message: web_text,
        web_received_error,
        web_should_override,
        web_result: web_text,
        web_release: web_java,
        web_progress: web_number,
        web_history,
        web_text_found: web_number,
        web_download: web_text,
        speech_event,
        audio_devices_changed: nothing,
        voice_guide_changed: nothing,
        notification_event,
        apps_changed: nothing,
        home_requested: nothing,
        message_shown,
        inputs_changed: nothing,
        display_changed,
        drm_event,
        intent_received: message_shown,
        low_memory,
        storages_changed: nothing,
    };
}
