//! The low memory warnings of the TV. The desktop build simulates them.

use std::ffi::c_int;

use crate::backend::{backend, log};

#[cfg(target_arch = "arm")]
mod tv {
    use tizenforge_app::event_manager::{EventReceiver, ReceivedEvent, system_events::low_memory};
    use tizenforge_app::{Application, Event};

    use crate::backend::log;

    /// The watch ends with the returned receiver.
    pub fn watch(app: &Application) -> Option<EventReceiver> {
        EventReceiver::new(app, low_memory::EVENT_NAME).inspect_err(|e| log!("memory: no watch: {e}")).ok()
    }

    pub fn on_event(event: &Event) -> bool {
        let Event::EventReceived(ReceivedEvent { name, data }) = event else { return false };
        if name != low_memory::EVENT_NAME {
            return false;
        }
        match data.get(low_memory::KEY).and_then(super::warning_of) {
            Some(warning) => super::low_memory(warning),
            None => log!("memory: unknown state {:?}", data.get(low_memory::KEY)),
        }
        true
    }
}
#[cfg(target_arch = "arm")]
pub use tv::{on_event, watch};

/// The ATLTV_MEMORY_ value of src/backend/host.h for a state of the TV.
#[cfg(any(target_arch = "arm", test))]
fn warning_of(state: &str) -> Option<c_int> {
    use tizenforge_app::event_manager::system_events::low_memory;
    match state {
        low_memory::VALUE_NORMAL => Some(0),
        low_memory::VALUE_SOFT_WARNING => Some(1),
        low_memory::VALUE_HARD_WARNING => Some(2),
        _ => None,
    }
}

fn low_memory(warning: c_int) {
    log!("memory: warning {warning}");
    // SAFETY: the backend gives a table of valid functions.
    unsafe { (backend().low_memory)(warning) };
}

/// Simulates a warning in the desktop build.
#[cfg(not(target_arch = "arm"))]
#[unsafe(no_mangle)]
extern "C" fn atltv_desktop_low_memory(warning: c_int) {
    low_memory(warning);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn each_state_of_the_tv_has_a_warning() {
        assert_eq!(["normal", "soft_warning", "hard_warning", ""].map(warning_of), [Some(0), Some(1), Some(2), None]);
    }
}
