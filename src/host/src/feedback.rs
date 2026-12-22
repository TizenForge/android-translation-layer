//! The sound effects of `AudioManager.playSoundEffect` with the sounds of the TV menus. libfeedback of the TV plays
//! them, and it plays nothing when the Sound Feedback setting of the TV is off. The desktop has no libfeedback.

use std::ffi::{CStr, c_char, c_int, c_void};
use std::sync::OnceLock;

use crate::backend::log;

type Play = unsafe extern "C" fn(kind: *const c_char, pattern: *const c_char) -> c_int;

const SOUND: &CStr = c"FEEDBACK_TYPE_SOUND";

/// The libfeedback pattern for an effect of `AudioManager`.
fn pattern(effect: c_int) -> Option<&'static CStr> {
    Some(match effect {
        0 => c"FEEDBACK_PATTERN_SELECT",
        1..=4 | 12..=15 => c"FEEDBACK_PATTERN_MOVE_NAVIGATION",
        5 => c"FEEDBACK_PATTERN_OSK_KEYPAD",
        6 => c"FEEDBACK_PATTERN_OSK_SPACE",
        7 => c"FEEDBACK_PATTERN_OSK_BACKSPACE",
        8 => c"FEEDBACK_PATTERN_OSK_ENTER",
        9 => c"FEEDBACK_PATTERN_MOVE_NOKEY",
        10 => c"FEEDBACK_PATTERN_MOVE_BACK",
        _ => return None,
    })
}

fn symbol(library: *mut c_void, name: &CStr) -> *mut c_void {
    // SAFETY: the library handle comes from dlopen, and the name is a C string.
    unsafe { libc::dlsym(library, name.as_ptr()) }
}

fn player() -> Option<Play> {
    static PLAY: OnceLock<Option<Play>> = OnceLock::new();
    *PLAY.get_or_init(|| {
        // SAFETY: libfeedback has no constructor with requirements, and the runtime never unloads it.
        let library = unsafe { libc::dlopen(c"libfeedback.so.0".as_ptr(), libc::RTLD_NOW) };
        if library.is_null() {
            return None;
        }
        let (initialize, play) = (symbol(library, c"feedback_initialize"), symbol(library, c"feedback_play_type_by_name"));
        if initialize.is_null() || play.is_null() {
            return None;
        }
        // SAFETY: the symbols have the types of feedback.h.
        let initialize: unsafe extern "C" fn() -> c_int = unsafe { std::mem::transmute(initialize) };
        let status = unsafe { initialize() };
        if status != 0 {
            log!("feedback: initialize: {status}");
            return None;
        }
        Some(unsafe { std::mem::transmute::<*mut c_void, Play>(play) })
    })
}

#[unsafe(no_mangle)]
extern "C" fn atltv_sound_effect(effect: c_int) -> bool {
    let (Some(pattern), Some(play)) = (pattern(effect), player()) else {
        return false;
    };
    // SAFETY: both names are C strings.
    let status = unsafe { play(SOUND.as_ptr(), pattern.as_ptr()) };
    if status != 0 {
        log!("feedback: {pattern:?}: {status}");
    }
    status == 0
}

#[cfg(test)]
mod tests {
    use super::pattern;

    #[test]
    fn every_effect_of_android_has_a_sound() {
        for effect in (0..=10).chain(12..=15) {
            assert!(pattern(effect).is_some(), "{effect}");
        }
        assert!(pattern(11).is_none());
        assert!(pattern(16).is_none());
    }
}
