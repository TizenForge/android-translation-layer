//! The restart of an app after a component of another process ends the main process, as ProcessPhoenix does. All
//! components run in one process, so an alarm of the app manager starts the app again after it ends. The automatic restart
//! of the app manager (`aul_set_auto_restart`) refuses an app without a platform privilege. The desktop has no alarms.

use std::ffi::c_char;
use std::time::Duration;

use tizenforge_app::{AlarmManager, AppControl};

use crate::backend::{log, text_of};

// The alarm manager counts whole seconds, so the alarm can come one second early.
const ALARM_DELAY: Duration = Duration::from_secs(3);
/// A launch request that finds the old process goes to that process and is lost, so the process ends before the alarm.
#[cfg_attr(not(target_arch = "arm"), allow(dead_code))]
const EXIT_LIMIT: Duration = Duration::from_millis(1500);

/// The launch request, with the intent of the first activity.
fn request(app_id: &str, intent: Option<&str>) -> AppControl {
    let mut request = AppControl::new(app_id);
    if let Some(intent) = intent {
        request.extra_data.add(crate::apps::INTENT, intent.replace('\0', ""));
    }
    request
}

/// Makes the app manager start this app again after the process ended. The intent is a text of `Intent.toUri` or NULL.
/// Needs the privileges `alarm.set` and `appmanager.launch`.
///
/// # Safety
/// `intent` is NULL or a C text.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_restart(intent: *const c_char) -> bool {
    // SAFETY: the caller gives NULL or a C text.
    let intent = (!intent.is_null()).then(|| unsafe { text_of(intent) });
    let Some(app) = crate::speech::application() else {
        log!("restart: no application");
        return false;
    };
    if let Err(e) = AlarmManager::create_alarm_after(ALARM_DELAY, &request(app.application_id(), intent.as_deref())) {
        log!("restart: no alarm: {e}");
        return false;
    }
    log!("restart: an alarm starts the app again in {} s, with an intent: {}", ALARM_DELAY.as_secs(), intent.is_some());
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_process_ends_before_the_earliest_alarm() {
        assert!(EXIT_LIMIT < ALARM_DELAY - Duration::from_secs(1));
    }

    #[test]
    fn the_request_has_the_intent() {
        assert!(request("org.example.app", None).extra_data.is_empty());
        let request = request("org.example.app", Some("intent:#Intent;\0end"));
        assert_eq!(request.extra_data.get(crate::apps::INTENT), Some("intent:#Intent;end"));
    }
}
