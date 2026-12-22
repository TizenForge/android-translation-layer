//! The popups of the TV for the notifications of the app. The TV allows the calls only with the privilege
//! `http://tizen.org/privilege/notification` in the manifest. The desktop build has no popups and simulates their events.

use std::cell::RefCell;
use std::ffi::{c_char, c_int};

#[cfg(target_arch = "arm")]
use tizenforge_app::{NotificationEvent, NotificationId, PostedNotification as Popup};
#[cfg(target_arch = "arm")]
use tizenforge_packages::ApplicationManager;

use crate::backend::{backend, log, text_of};

#[cfg(target_arch = "arm")]
const DISMISSED: c_int = -1;
#[cfg(target_arch = "arm")]
const ENDED: c_int = -2;

#[cfg(not(target_arch = "arm"))]
struct Popup;

thread_local! {
    /// The visible popups with their numbers, the newest last.
    static POPUPS: RefCell<Vec<(c_int, Popup)>> = const { RefCell::new(Vec::new()) };
}

#[cfg(target_arch = "arm")]
fn post(title: String, content: String, buttons: Vec<String>) -> Result<Popup, String> {
    let app = crate::speech::application().ok_or("there is no application")?;
    // Without an icon the TV shows a bell.
    let icon = match ApplicationManager::installed_application(app.application_id()) {
        Ok(info) => info.map(|info| info.icon_path).filter(|path| path.is_file()),
        Err(e) => {
            log!("notification: no icon: {e}");
            None
        }
    };
    let notification = tizenforge_app::Notification { title, content, icon, buttons, ..Default::default() };
    notification.post(app).map_err(|e| e.to_string())
}

#[cfg(not(target_arch = "arm"))]
fn post(_title: String, _content: String, _buttons: Vec<String>) -> Result<Popup, String> {
    Ok(Popup)
}

#[cfg(target_arch = "arm")]
fn delete(popup: Popup) {
    if let Err(e) = popup.delete() {
        log!("notification: delete: {e}");
    }
}

#[cfg(not(target_arch = "arm"))]
fn delete(_: Popup) {}

/// # Safety
/// The texts are C strings, and `buttons` points to `count` of them.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_notification_show(
    number: c_int,
    title: *const c_char,
    text: *const c_char,
    buttons: *const *const c_char,
    count: c_int,
) -> bool {
    // SAFETY: the caller gives valid C strings.
    let (title, text) = unsafe { (text_of(title), text_of(text)) };
    // SAFETY: the caller gives `count` valid C strings.
    let buttons: Vec<String> = (0..usize::try_from(count).unwrap_or(0)).map(|i| unsafe { text_of(*buttons.add(i)) }).collect();
    let count = buttons.len();
    match post(title, text, buttons) {
        Ok(popup) => {
            log!("notification: popup {number} with {count} buttons");
            POPUPS.with_borrow_mut(|popups| popups.push((number, popup)));
            true
        }
        Err(e) => {
            log!("notification: no popup {number}: {e}");
            false
        }
    }
}

fn take(wanted: impl Fn(c_int, &Popup) -> bool) -> Option<(c_int, Popup)> {
    POPUPS.with_borrow_mut(|popups| {
        let index = popups.iter().position(|(number, popup)| wanted(*number, popup))?;
        Some(popups.remove(index))
    })
}

#[unsafe(no_mangle)]
extern "C" fn atltv_notification_hide(number: c_int) {
    if let Some((_, popup)) = take(|candidate, _| candidate == number) {
        log!("notification: hide popup {number}");
        delete(popup);
    }
}

fn end(number: c_int, popup: Popup, event: c_int) {
    log!("notification: popup {number} ended with {event}");
    // The TV keeps a notification after its popup goes, and the user has no use for it there.
    delete(popup);
    // SAFETY: the backend table stays valid until the process ends.
    unsafe { (backend().notification_event)(number, event) };
}

/// The app module calls this on the main thread for `Event::Notification`.
#[cfg(target_arch = "arm")]
pub fn on_event(id: NotificationId, event: NotificationEvent) {
    let code = match event {
        NotificationEvent::Button(index) => c_int::try_from(index).unwrap_or(ENDED),
        NotificationEvent::HiddenByUser => DISMISSED,
        NotificationEvent::HiddenByTimeout | NotificationEvent::HiddenByTv | NotificationEvent::Deleted => ENDED,
        other => {
            log!("notification: event {other:?}");
            return;
        }
    };
    if let Some((number, popup)) = take(|_, popup| popup.id() == id) {
        end(number, popup, code);
    }
}

/// Simulates the event of the newest popup in the desktop build.
#[cfg(not(target_arch = "arm"))]
#[unsafe(no_mangle)]
extern "C" fn atltv_desktop_notification(event: c_int) {
    match POPUPS.with_borrow_mut(Vec::pop) {
        Some((number, popup)) => end(number, popup, event),
        None => log!("notification: there is no popup"),
    }
}
