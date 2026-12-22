use super::loader;
use libloading::Library;
use std::ffi::c_int;
use std::sync::{Mutex, PoisonError};
use tizenforge_window::screensaver;

type SetKeepScreenOn = unsafe extern "C" fn(unsafe extern "C" fn(c_int));

static HOLD: Mutex<Option<screensaver::Hold>> = Mutex::new(None);

pub fn attach(backend: &Library) {
    if let Some(set) = loader::symbol(backend, "atltv_set_keep_screen_on") {
        unsafe { std::mem::transmute::<usize, SetKeepScreenOn>(set)(keep_screen_on) };
    }
}

unsafe extern "C" fn keep_screen_on(on: c_int) {
    log!("screensaver: keep screen on {on}");
    let mut hold = HOLD.lock().unwrap_or_else(PoisonError::into_inner);
    *hold = (on != 0).then(|| hold.take().unwrap_or_default());
}
