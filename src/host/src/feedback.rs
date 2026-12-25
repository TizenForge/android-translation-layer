//! The sound effects of `AudioManager.playSoundEffect` with the sounds of the TV menus. The TV plays nothing when its
//! Sound Feedback setting is off. The desktop has no such sounds.

use std::ffi::c_int;
use std::sync::{LazyLock, Mutex, PoisonError};

use tizenforge_system::{UiSound, UiSounds};

use crate::backend::log;

/// The sound of the TV for an effect of `AudioManager`.
fn sound(effect: c_int) -> Option<UiSound> {
    Some(match effect {
        0 => UiSound::Select,
        1..=4 | 12..=15 => UiSound::Move,
        5 => UiSound::Key,
        6 => UiSound::Space,
        7 => UiSound::Backspace,
        8 => UiSound::Enter,
        9 => UiSound::Blocked,
        10 => UiSound::Back,
        _ => return None,
    })
}

#[unsafe(no_mangle)]
extern "C" fn atltv_sound_effect(effect: c_int) {
    static SOUNDS: LazyLock<Option<Mutex<UiSounds>>> =
        LazyLock::new(|| UiSounds::new().map(Mutex::new).map_err(|e| log!("feedback: {e}")).ok());
    if let (Some(sound), Some(sounds)) = (sound(effect), &*SOUNDS) {
        sounds.lock().unwrap_or_else(PoisonError::into_inner).play(sound);
    }
}

#[cfg(test)]
mod tests {
    use super::sound;

    #[test]
    fn every_effect_of_android_has_a_sound() {
        for effect in (0..=10).chain(12..=15) {
            assert!(sound(effect).is_some(), "{effect}");
        }
        assert!(sound(11).is_none());
        assert!(sound(16).is_none());
    }
}
