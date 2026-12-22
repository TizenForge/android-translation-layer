//! The power and the panel of the TV. The desktop build shows a message for each action.

use std::ffi::c_int;

use crate::backend::{backend, log};

const OFF: c_int = 0;
const RESTART: c_int = 1;
const SCREEN_OFF: c_int = 2;

#[cfg(target_arch = "arm")]
mod tv {
    use std::ffi::c_int;
    use std::sync::Mutex;

    use tizenforge_system::{Display, TvPower};

    use crate::backend::{lock, log};

    static WATCHED: Mutex<bool> = Mutex::new(false);

    pub fn act(action: c_int) -> Result<(), String> {
        match action {
            super::OFF => TvPower::off(),
            super::RESTART => TvPower::reboot(),
            super::SCREEN_OFF => Display::turn_off(),
            _ => return Err(String::from("unknown action")),
        }
        .map_err(|e| e.to_string())
    }

    pub fn user_activity() {
        tizenforge_window::screensaver::reset();
    }

    pub fn watch() -> Result<(), String> {
        let mut watched = lock(&WATCHED);
        if !*watched {
            let app = crate::speech::application().ok_or("there is no application")?;
            // The watch stays until the process ends.
            std::mem::forget(Display::watch(app).map_err(|e| e.to_string())?);
            *watched = true;
        }
        Ok(())
    }

    /// The app module calls this on the main thread for `SystemEvent::DisplayChanged`.
    pub fn on_display_event() {
        match Display::is_on() {
            Ok(on) => super::display_changed(on),
            Err(e) => log!("power: no state of the display: {e}"),
        }
    }
}
#[cfg(target_arch = "arm")]
pub use tv::on_display_event;
#[cfg(target_arch = "arm")]
use tv::{act, user_activity, watch};

#[cfg(not(target_arch = "arm"))]
mod desktop {
    use std::ffi::c_int;

    pub fn act(action: c_int) -> Result<(), String> {
        let text = match action {
            super::OFF => "The TV turns off",
            super::RESTART => "The TV starts again",
            super::SCREEN_OFF => "The screen turns off",
            _ => return Err(String::from("unknown action")),
        };
        crate::apps::message(text);
        Ok(())
    }

    pub fn user_activity() {}

    #[allow(clippy::unnecessary_wraps)]
    pub fn watch() -> Result<(), String> {
        Ok(())
    }

    /// Simulates a change of the panel in the desktop build.
    #[unsafe(no_mangle)]
    extern "C" fn atltv_desktop_display(on: bool) {
        super::display_changed(on);
    }
}
#[cfg(not(target_arch = "arm"))]
use desktop::{act, user_activity, watch};

fn display_changed(on: bool) {
    log!("power: display on {on}");
    // SAFETY: the backend gives a table of valid functions.
    unsafe { (backend().display_changed)(on) };
}

#[unsafe(no_mangle)]
extern "C" fn atltv_power(action: c_int) -> bool {
    log!("power: action {action}");
    act(action).inspect_err(|e| log!("power: action {action}: {e}")).is_ok()
}

/// Restarts the timer of the TV screen saver.
#[unsafe(no_mangle)]
extern "C" fn atltv_user_activity() {
    log!("power: user activity");
    user_activity();
}

/// Starts a watch of the panel, which calls `display_changed` of the backend.
#[unsafe(no_mangle)]
extern "C" fn atltv_watch_display() -> bool {
    watch().inspect_err(|e| log!("power: no watch: {e}")).is_ok()
}
