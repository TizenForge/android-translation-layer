// The on-screen keyboard of the TV for the input method of the backend (atltv_keyboard in host.h).
use super::{Ptr, loader};
use libloading::Library;
use std::cell::{Cell, RefCell};
use std::ffi::{CStr, CString, c_char, c_int};
use std::ptr;
use tizenforge_window::Window;
use tizenforge_window::text::{Purpose, ReturnKey, TextEvent, TextInput};

const COMMIT: c_int = 0;
const PREEDIT: c_int = 1;
const DELETE: c_int = 2;
const KEY: c_int = 3;
const PANEL: c_int = 4;

#[repr(C)]
struct Keyboard {
    ctx: Ptr,
    show: unsafe extern "C" fn(Ptr, c_int, c_int),
    hide: unsafe extern "C" fn(Ptr),
    cursor: unsafe extern "C" fn(Ptr, c_int, c_int, c_int, c_int),
    reset: unsafe extern "C" fn(Ptr),
    return_key: unsafe extern "C" fn(Ptr, c_int),
    surrounding: unsafe extern "C" fn(Ptr, *const c_char, c_int),
}

type SetKeyboard = unsafe extern "C" fn(*const Keyboard);
type KeyboardEvent = unsafe extern "C" fn(c_int, *const c_char, c_int, c_int);

thread_local! {
    static INPUT: RefCell<Option<TextInput>> = const { RefCell::new(None) };
    static EVENT: Cell<Option<KeyboardEvent>> = const { Cell::new(None) };
    static SHOWN: Cell<bool> = const { Cell::new(false) };
    static PANEL_TOP: Cell<c_int> = const { Cell::new(0) };
    static BACK_TAKEN: Cell<bool> = const { Cell::new(false) };
    static UP_TAKEN: Cell<bool> = const { Cell::new(false) };
}

// A backend without atltv_set_keyboard keeps the input method of the runtime.
pub fn attach(window: &Window, backend: &Library) {
    let (Some(set), Some(event)) = (loader::symbol(backend, "atltv_set_keyboard"), loader::symbol(backend, "atltv_keyboard_event")) else {
        log!("keyboard: the backend has no host keyboard");
        return;
    };
    let input = match window.text_input() {
        Ok(input) => input,
        Err(e) => {
            log!("keyboard: no text input: {e}");
            return;
        }
    };
    INPUT.with(|i| *i.borrow_mut() = Some(input));
    unsafe {
        EVENT.with(|e| e.set(Some(std::mem::transmute::<usize, KeyboardEvent>(event))));
        let keyboard = Keyboard { ctx: ptr::null_mut(), show, hide, cursor, reset, return_key, surrounding };
        std::mem::transmute::<usize, SetKeyboard>(set)(&keyboard);
    }
}

pub fn detach() {
    EVENT.with(|e| e.set(None));
    SHOWN.with(|s| s.set(false));
    INPUT.with(|i| i.borrow_mut().take());
}

fn with_input(what: &str, action: impl FnOnce(&TextInput) -> tizenforge_window::Result<()>) {
    INPUT.with(|i| {
        if let Some(input) = i.borrow().as_ref()
            && let Err(e) = action(input)
        {
            log!("keyboard: {what}: {e}");
        }
    });
}

fn purpose(value: c_int) -> Purpose {
    match value {
        1 => Purpose::Alpha,
        2 => Purpose::Digits,
        3 => Purpose::Number,
        4 => Purpose::Phone,
        5 => Purpose::Url,
        6 => Purpose::Email,
        7 => Purpose::Name,
        8 => Purpose::Password,
        9 => Purpose::Date,
        10 => Purpose::Time,
        11 => Purpose::DateTime,
        _ => Purpose::Normal,
    }
}

unsafe extern "C" fn show(_: Ptr, kind: c_int, hints: c_int) {
    log!("keyboard: show, purpose {kind}, hints {hints:#x}");
    with_input("show", |i| i.show(purpose(kind), hints as u32));
}

unsafe extern "C" fn hide(_: Ptr) {
    log!("keyboard: hide");
    with_input("hide", TextInput::hide);
}

unsafe extern "C" fn cursor(_: Ptr, x: c_int, y: c_int, width: c_int, height: c_int) {
    with_input("cursor", |i| i.set_cursor_rectangle(x, y, width, height));
}

unsafe extern "C" fn reset(_: Ptr) {
    with_input("reset", TextInput::reset);
}

unsafe extern "C" fn return_key(_: Ptr, kind: c_int) {
    let key = match kind {
        1 => ReturnKey::Done,
        2 => ReturnKey::Go,
        3 => ReturnKey::Join,
        4 => ReturnKey::Login,
        5 => ReturnKey::Next,
        6 => ReturnKey::Search,
        7 => ReturnKey::Send,
        8 => ReturnKey::SignIn,
        _ => ReturnKey::Default,
    };
    log!("keyboard: return key {key:?}");
    with_input("return key", |i| i.set_return_key(key));
}

unsafe extern "C" fn surrounding(_: Ptr, text: *const c_char, cursor: c_int) {
    if text.is_null() {
        return;
    }
    let text = unsafe { CStr::from_ptr(text) }.to_string_lossy();
    INPUT.with(|i| {
        if let Some(input) = i.borrow().as_ref() {
            input.set_surrounding_text(&text, cursor.max(0) as usize);
        }
    });
}

// The typed text is not logged, because it can be a password.
pub fn on_event(event: TextEvent) {
    let Some(send) = EVENT.with(Cell::get) else {
        return;
    };
    let text = |s: String| CString::new(s).unwrap_or_default();
    unsafe {
        match event {
            TextEvent::Commit(s) => send(COMMIT, text(s).as_ptr(), 0, 0),
            TextEvent::Preedit { text: s, cursor } => send(PREEDIT, text(s).as_ptr(), cursor.map_or(-1, |c| c as c_int), 0),
            TextEvent::DeleteSurrounding { index, length } => send(DELETE, ptr::null(), index, length as c_int),
            TextEvent::Key { sym, pressed } => send(KEY, ptr::null(), sym as c_int, pressed as c_int),
            TextEvent::Panel(shown) => {
                SHOWN.with(|s| s.set(shown));
                log!("keyboard: panel {}", if shown { "shown" } else { "hidden" });
                send(PANEL, ptr::null(), shown as c_int, if shown { PANEL_TOP.with(Cell::get) } else { 0 })
            }
            TextEvent::PanelGeometry { y, height, .. } => {
                let top = if height > 0 { y as c_int } else { 0 };
                PANEL_TOP.with(|t| t.set(top));
                log!("keyboard: panel top {top}");
                if SHOWN.with(Cell::get) {
                    send(PANEL, ptr::null(), 1, top)
                }
            }
        }
    }
}

// The panel keeps the remote keys after another app covers the window. A pending show has not set SHOWN yet.
pub fn on_hidden() {
    with_input("hide", TextInput::hide);
    if SHOWN.with(|s| s.replace(false))
        && let Some(send) = EVENT.with(Cell::get)
    {
        unsafe { send(PANEL, ptr::null(), 0, 0) };
    }
}

// The panel lets the Back key through to the app. As on Android, Back closes the panel and the app does not get it.
pub fn takes_back(pressed: bool) -> bool {
    if !pressed {
        return BACK_TAKEN.with(|t| t.replace(false));
    }
    if !SHOWN.with(|s| s.replace(false)) {
        return false;
    }
    log!("keyboard: Back closes the panel");
    BACK_TAKEN.with(|t| t.set(true));
    with_input("hide", TextInput::hide);
    if let Some(send) = EVENT.with(Cell::get) {
        unsafe { send(PANEL, ptr::null(), 0, 0) };
    }
    true
}

// The panel lets the Up key of its top row through to the app. An Android keyboard keeps it, and a text field moves its cursor with it.
pub fn takes_up(pressed: bool) -> bool {
    if pressed {
        UP_TAKEN.with(|t| t.set(SHOWN.with(Cell::get)))
    }
    UP_TAKEN.with(Cell::get)
}
