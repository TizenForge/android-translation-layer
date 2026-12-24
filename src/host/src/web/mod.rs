//! The WebView on the Chromium engine of the TV (EWK), for android.webkit.WebView. The views live on the engine thread of
//! tizenforge-webview. The backend calls the results into Java on the thread of atltv_main.

use std::cell::{OnceCell, RefCell};
use std::collections::HashMap;
use std::ffi::{c_char, c_int, c_void};
use std::rc::Rc;
use std::sync::atomic::{AtomicBool, AtomicI32, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

use tizenforge_webview::{CookiePolicy, Engine, FindOptions, HttpMethod, Key, Loop, View, ViewId, Web};

use crate::backend::{backend, c_text, lock, log, text_of};

mod bridge;
mod engine;
mod intercept;
mod navigation;
mod queue;
mod view;

use view::{Local, create_view, with_script};

/// The bridge script of WebView.java sends each call of the page as a prompt with this prefix.
const BRIDGE_PREFIX: &str = "\u{1}atl-java-bridge\u{1}";

/// A pointer that the backend owns and that any thread can pass on: a JNI weak or global reference.
#[derive(Clone, Copy)]
struct Java(*mut c_void);

// SAFETY: JNI references are valid on every thread.
unsafe impl Send for Java {}
unsafe impl Sync for Java {}

fn prefix(value: &str, chars: usize) -> &str {
    value.char_indices().nth(chars).map_or(value, |(end, _)| &value[..end])
}

/// The state of a WebView that each thread can read.
pub struct Shared {
    java: Java,
    bridge: AtomicBool,
    want_width: AtomicI32,
    want_height: AtomicI32,
    frame: Mutex<Frame>,
    intercept: AtomicBool,
    override_urls: AtomicBool,
    frames: AtomicBool,
    view: Mutex<Option<ViewId>>,
}

#[derive(Default)]
struct Frame {
    pixels: Vec<u8>,
    width: i32,
    height: i32,
}

impl Drop for Shared {
    fn drop(&mut self) {
        unsafe { (backend().web_release)(self.java.0) }
    }
}

static WEBS: Mutex<Vec<Arc<Shared>>> = Mutex::new(Vec::new());

fn id_of(shared: &Arc<Shared>) -> usize {
    Arc::as_ptr(shared) as usize
}

fn web_of(id: usize) -> Option<Arc<Shared>> {
    lock(&WEBS).iter().find(|shared| id_of(shared) == id).cloned()
}

struct Config {
    proxy: String,
    hide_offscreen: bool,
    hide_view_get: bool,
    hide_network_service: bool,
}

static CONFIG: OnceLock<Config> = OnceLock::new();
static STARTED: OnceLock<bool> = OnceLock::new();
/// The number of android.webkit.AtlCookieManager. An app can set it before the engine starts.
static COOKIE_POLICY: AtomicI32 = AtomicI32::new(0);
/// The device scale factor of the engine, which is the size of a CSS pixel in pixels of the view.
static SCALE: OnceLock<f64> = OnceLock::new();

/// The Chromium switches of the property atltv.ewk_args. The Chromium WebView lays out in CSS pixels of the display
/// density, and EWK takes the density only as a switch.
fn arguments(property: &str, density: f32) -> Vec<String> {
    let mut arguments: Vec<String> = property.split(',').filter(|argument| !argument.is_empty()).map(str::to_owned).collect();
    if !arguments.iter().any(|argument| argument.starts_with("--force-device-scale-factor")) {
        arguments.push(format!("--force-device-scale-factor={density}"));
        log!("webview: device scale factor {density}");
    }
    arguments
}

fn scale_of(arguments: &[String]) -> f64 {
    arguments
        .iter()
        .rev()
        .find_map(|argument| argument.strip_prefix("--force-device-scale-factor=")?.parse().ok())
        .filter(|scale: &f64| *scale > 0.0)
        .unwrap_or(1.0)
}

/// The property atltv.ewk_hide names functions of a newer engine, so a new TV can test the code for an older one.
fn hidden(list: &str, name: &str) -> bool {
    let hidden = list.split(',').any(|item| item == name);
    if hidden {
        log!("webview: {name} hidden");
    }
    hidden
}

fn start(property: &str, density: f32, hide: &str, proxy: &str) -> bool {
    *STARTED.get_or_init(|| {
        let _ = CONFIG.set(Config {
            proxy: proxy.to_owned(),
            hide_offscreen: hidden(hide, "ewk_view_offscreen_rendering_enabled_set"),
            hide_view_get: hidden(hide, "ewk_intercept_request_view_get"),
            hide_network_service: hidden(hide, "network_service"),
        });
        let arguments = arguments(property, density);
        let _ = SCALE.set(scale_of(&arguments));
        match Engine::start(&arguments) {
            Ok(_) => {
                log!("webview: EFL thread started");
                true
            }
            Err(error) => {
                log!("webview: no EFL thread: {error}");
                false
            }
        }
    })
}

fn post(task: impl FnOnce(&Loop) + Send + 'static) {
    if let Some(engine) = Engine::get() {
        engine.post(task);
    }
}

/// The started engine on the engine thread, which also sets the proxy at the first call.
fn web(lp: &Loop) -> Option<Web> {
    thread_local! {
        static WEB: OnceCell<Option<Web>> = const { OnceCell::new() };
    }
    WEB.with(|web| {
        *web.get_or_init(|| {
            log!("webview: on the EFL main loop");
            let web = lp.web().map_err(|error| log!("webview: no engine: {error}")).ok()?;
            let proxy = CONFIG.get().map_or("", |config| config.proxy.as_str());
            if !proxy.is_empty()
                && let Err(error) = web.set_proxy(proxy)
            {
                log!("webview: no proxy: {error}");
            }
            set_cookie_file(web);
            set_cookie_policy(web);
            log!("webview: engine ready, proxy {}", if proxy.is_empty() { "none" } else { proxy });
            Some(web)
        })
    })
}

fn cookie_folder() -> String {
    let folder = unsafe { text_of((backend().media_data_dir)()) };
    folder + "app_webview"
}

// The file of Android, so the cookies of the app stay after its end.
fn set_cookie_file(web: Web) {
    let folder = cookie_folder();
    if let Err(error) = std::fs::create_dir_all(&folder) {
        return log!("webview: no cookie folder: {error}");
    }
    if let Err(error) = web.set_cookie_file(&(folder + "/Cookies")) {
        log!("webview: cookies only in the memory: {error}");
    }
}

fn set_cookie_policy(web: Web) {
    let policy = match COOKIE_POLICY.load(Ordering::Relaxed) {
        0 => CookiePolicy::Always,
        1 => CookiePolicy::Never,
        _ => CookiePolicy::NoThirdParty,
    };
    if let Err(error) = web.set_cookie_policy(policy) {
        log!("webview: no cookie policy: {error}");
    }
}

thread_local! {
    static LOCALS: RefCell<HashMap<usize, Rc<Local>>> = RefCell::new(HashMap::new());
    static SPARE: RefCell<Option<View>> = const { RefCell::new(None) };
}

fn local_of(id: usize) -> Option<Rc<Local>> {
    LOCALS.with(|locals| locals.borrow().get(&id).cloned())
}

/// Runs `task` on the engine thread if the WebView has a view there.
fn with_local(id: usize, task: impl FnOnce(&Loop, &Local) + Send + 'static) {
    if web_of(id).is_none() {
        return;
    }
    post(move |on| {
        if let Some(local) = local_of(id) {
            task(on, &local);
        }
    });
}

/// The key name, the text and the hardware code that EFL gives for an Android key code.
fn efl_key(code: i32, unicode: i32) -> Option<(String, Option<String>, u32)> {
    const KEYS: [(i32, &str, u32); 8] = [
        (19, "Up", 111),
        (20, "Down", 116),
        (21, "Left", 113),
        (22, "Right", 114),
        (23, "Return", 36),
        (66, "Return", 36),
        (67, "BackSpace", 22),
        (61, "Tab", 23),
    ];
    if let Some(&(_, name, hardware)) = KEYS.iter().find(|key| key.0 == code) {
        let text = (name == "Return").then(|| "\r".to_owned());
        return Some((name.to_owned(), text, hardware));
    }
    let character = char::from_u32(u32::try_from(unicode).ok().filter(|&unicode| unicode > 0)?)?;
    Some((character.to_string(), Some(character.to_string()), 0))
}

fn result(callback: Java, value: &str) {
    let value = c_text(value);
    unsafe { (backend().web_result)(callback.0, value.as_ptr()) }
}

/// Starts the engine thread once. `arguments` is the comma list of atltv.ewk_args, `hidden` the list of atltv.ewk_hide
/// and `proxy` a proxy URI or "".
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_start(arguments: *const c_char, density: f32, hidden: *const c_char, proxy: *const c_char) -> bool {
    let (arguments, hidden, proxy) = unsafe { (text_of(arguments), text_of(hidden), text_of(proxy)) };
    start(&arguments, density, &hidden, &proxy)
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_used() -> bool {
    Engine::get().is_some()
}

/// The handle of a new WebView for the JNI weak reference `java`, which the WebView keeps until web_release of the backend.
#[unsafe(no_mangle)]
extern "C" fn atltv_web_create(java: *mut c_void) -> *const Shared {
    let shared = Arc::new(Shared {
        java: Java(java),
        bridge: AtomicBool::new(false),
        want_width: AtomicI32::new(0),
        want_height: AtomicI32::new(0),
        frame: Mutex::default(),
        intercept: AtomicBool::new(false),
        override_urls: AtomicBool::new(false),
        frames: AtomicBool::new(false),
        view: Mutex::new(None),
    });
    lock(&WEBS).push(shared.clone());
    let id = Arc::as_ptr(&shared);
    post(move |lp| create_view(lp, shared));
    id
}

/// The engine callbacks and the queued calls can still hold the state, so it goes after the last of them.
#[unsafe(no_mangle)]
extern "C" fn atltv_web_forget(id: *const Shared) {
    let id = id as usize;
    let mut webs = lock(&WEBS);
    let Some(index) = webs.iter().position(|shared| id_of(shared) == id) else {
        return;
    };
    let shared = webs.remove(index);
    drop(webs);
    post(move |_| {
        let local = LOCALS.with(|locals| locals.borrow_mut().remove(&id));
        if let Some(local) = local {
            local.stop_frames();
            drop(local);
            log!("webview: view deleted");
        }
        *lock(&shared.view) = None;
        *lock(&shared.frame) = Frame::default();
    });
}

/// ewk_init takes about 1.3 s on the TV, and the first load of a view also starts the renderer process, which took up
/// to 2.8 s. So an app that plays through a WebView starts the engine and a spare view before the first play.
#[unsafe(no_mangle)]
extern "C" fn atltv_web_prewarm() {
    post(|lp| {
        let Some(web) = web(lp) else {
            return;
        };
        SPARE.with(|spare| {
            if spare.borrow().is_some() {
                return;
            }
            match web.view() {
                Ok(view) => {
                    let _ = view.load_url("about:blank");
                    *spare.borrow_mut() = Some(view);
                }
                Err(error) => log!("webview: no spare view: {error}"),
            }
        });
    });
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_load_url(
    id: *const Shared,
    url: *const c_char,
    method: *const c_char,
    headers: *const *const c_char,
    count: usize,
    body: *const u8,
    size: usize,
) {
    let (url, method) = unsafe { (text_of(url), text_of(method)) };
    let headers: Vec<String> = (0..count).map(|index| unsafe { text_of(*headers.add(index)) }).collect();
    let body = (size > 0).then(|| String::from_utf8_lossy(unsafe { std::slice::from_raw_parts(body, size) }).into_owned());
    log!("webview: loadUrl requested");
    with_local(id as usize, move |_, local| {
        log!("webview: loadUrl sent");
        local.start_app_load();
        if headers.is_empty() && method == "GET" {
            let _ = local.view.load_url(&url);
            return;
        }
        let method = if method == "POST" { HttpMethod::Post } else { HttpMethod::Get };
        let headers: Vec<(&str, &str)> = headers.as_chunks::<2>().0.iter().map(|[name, value]| (name.as_str(), value.as_str())).collect();
        if let Err(error) = local.view.load_request(&url, method, &headers, body.as_deref()) {
            log!("webview: request not sent: {error}");
        }
    });
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_load_data(id: *const Shared, base: *const c_char, data: *const u8, size: usize, mime: *const c_char) {
    let (base, mime) = unsafe { (text_of(base), text_of(mime)) };
    let data = if data.is_null() { Vec::new() } else { unsafe { std::slice::from_raw_parts(data, size) }.to_vec() };
    log!("webview: loadDataWithBaseURL requested, {} bytes, {mime}", data.len());
    with_local(id as usize, move |_, local| {
        log!("webview: loadDataWithBaseURL sent");
        local.start_app_load();
        let base = (!base.is_empty()).then_some(base.as_str());
        if mime != "text/html" {
            match local.view.load_contents(&data, &mime, "UTF-8", base) {
                Ok(()) => return,
                Err(error) => log!("webview: {error}"),
            }
        }
        let script = format!("document.currentScript.remove();{}", local.document_script());
        let _ = local.view.load_html(&with_script(&String::from_utf8_lossy(&data), &script), base);
    });
}

/// Runs `script` and gives its value to `callback`, a JNI global reference, through web_result of the backend.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_evaluate(id: *const Shared, script: *const c_char, callback: *mut c_void) {
    let script = unsafe { text_of(script) };
    let callback = Java(callback);
    let id = id as usize;
    if web_of(id).is_none() {
        result(callback, "null");
        return;
    }
    post(move |_| {
        let Some(local) = local_of(id) else {
            result(callback, "null");
            return;
        };
        let execute = move |local: &Local| {
            if local.view.evaluate_script(&script, move |value| result(callback, value.unwrap_or("null"))).is_err() {
                result(callback, "null");
            }
        };
        if !local.has_page.get() {
            local.load_blank();
        }
        if local.blank.get() {
            local.after_blank.borrow_mut().push(Box::new(execute));
        } else {
            execute(&local);
        }
    });
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_set_frames(id: *const Shared, on: bool) {
    let Some(shared) = web_of(id as usize) else {
        return;
    };
    if shared.frames.swap(on, Ordering::Relaxed) == on {
        return;
    }
    with_local(id as usize, move |lp, local| {
        if !on {
            local.stop_frames();
            return;
        }
        if local.timer.borrow().is_some() {
            return;
        }
        let id = local.id();
        let timer = lp.timer(Duration::from_secs(1) / 30, move || {
            if let Some(local) = local_of(id) {
                local.take_screenshot();
            }
        });
        match timer {
            Ok(timer) => *local.timer.borrow_mut() = Some(timer),
            Err(error) => log!("webview: no frame timer: {error}"),
        }
    });
}

/// Sets the size that the app wants and gives the size of the last frame, the width in the high 32 bits.
#[unsafe(no_mangle)]
extern "C" fn atltv_web_frame_size(id: *const Shared, width: i32, height: i32) -> i64 {
    let Some(shared) = web_of(id as usize) else {
        return 0;
    };
    shared.want_width.store(width, Ordering::Relaxed);
    shared.want_height.store(height, Ordering::Relaxed);
    let frame = lock(&shared.frame);
    (i64::from(frame.width) << 32) | i64::from(frame.height)
}

/// Calls `copy` with the last frame, as premultiplied BGRA rows without padding, while the frame is locked.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_copy_frame(
    id: *const Shared,
    copy: unsafe extern "C" fn(target: *mut c_void, pixels: *const u8, width: c_int, height: c_int),
    target: *mut c_void,
) {
    let Some(shared) = web_of(id as usize) else {
        return;
    };
    let frame = lock(&shared.frame);
    if frame.width > 0 && frame.height > 0 {
        unsafe { copy(target, frame.pixels.as_ptr(), frame.width, frame.height) };
    }
}

/// Gives false for a key that the engine does not get.
#[unsafe(no_mangle)]
extern "C" fn atltv_web_send_key(id: *const Shared, code: c_int, down: bool, unicode: c_int) -> bool {
    if web_of(id as usize).is_none() {
        return false;
    }
    let Some((name, text, keycode)) = efl_key(code, unicode) else {
        return false;
    };
    with_local(id as usize, move |_, local| {
        let _ = local.view.set_focus(true);
        let key = Key { name: &name, string: text.as_deref(), keycode };
        if let Err(error) = local.view.web().feed_key(&key, down) {
            log!("webview: key not sent: {error}");
        }
    });
    true
}

/// Sets the settings of the engine for the next page.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_set_settings(id: *const Shared, user_agent: *const c_char, javascript: bool, overview: bool) {
    let user_agent = unsafe { text_of(user_agent) };
    with_local(id as usize, move |_, local| {
        local.overview.set(overview);
        if let Err(error) = local.view.set_user_agent(&user_agent).and_then(|()| local.view.set_javascript(javascript)) {
            log!("webview: settings not changed: {error}");
        }
    });
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_go(id: *const Shared, steps: c_int) {
    with_local(id as usize, move |_, local| {
        for _ in 0..steps.unsigned_abs() {
            let moved = if steps < 0 { local.view.back() } else { local.view.forward() };
            if !moved.unwrap_or(false) {
                log!("webview: the engine has no page {steps} steps away");
                break;
            }
        }
    });
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_reload(id: *const Shared) {
    with_local(id as usize, |_, local| {
        let _ = local.view.reload();
    });
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_stop(id: *const Shared) {
    with_local(id as usize, |_, local| {
        let _ = local.view.stop();
    });
}

/// Marks the text in the page. An empty text removes the marks.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_find(id: *const Shared, text: *const c_char, forward: bool) {
    let text = unsafe { text_of(text) };
    with_local(id as usize, move |_, local| {
        let options = FindOptions { case_insensitive: true, backwards: !forward, wrap_around: true, highlight_all: true };
        let found = if text.is_empty() { local.view.clear_find() } else { local.view.find_text(&text, options, 1000) };
        if let Err(error) = found {
            log!("webview: text not searched: {error}");
        }
    });
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_set_cookie_policy(policy: c_int) {
    COOKIE_POLICY.store(policy, Ordering::Relaxed);
    if atltv_web_used() {
        post(|lp| {
            if let Some(web) = web(lp) {
                set_cookie_policy(web);
            }
        });
    }
}

fn change_store(what: &'static str, change: fn(Web) -> tizenforge_app::Result<()>) {
    if !atltv_web_used() {
        return;
    }
    post(move |lp| {
        if let Some(Err(error)) = web(lp).map(change) {
            log!("webview: {what} not cleared: {error}");
        }
    });
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_clear_cookies() {
    // Without the engine, only the file has cookies.
    if !atltv_web_used() {
        let _ = std::fs::remove_file(cookie_folder() + "/Cookies");
        return;
    }
    change_store("cookies", |web| web.clear_cookies());
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_clear_cache() {
    change_store("cache", |web| web.clear_cache());
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_clear_form_data() {
    change_store("form data", |web| web.clear_form_data());
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_clear_history(id: *const Shared) {
    with_local(id as usize, |_, local| {
        if let Err(error) = local.view.clear_history() {
            log!("webview: history not cleared: {error}");
        }
    });
}

/// Stops or continues the scripts and the timers of all views, as `WebView.pauseTimers` does.
#[unsafe(no_mangle)]
extern "C" fn atltv_web_pause_timers(paused: bool) {
    if !atltv_web_used() {
        return;
    }
    post(move |_| {
        let views: Vec<Rc<Local>> = LOCALS.with(|locals| locals.borrow().values().cloned().collect());
        for local in views {
            let result = if paused { local.view.suspend() } else { local.view.resume() };
            if let Err(error) = result {
                log!("webview: timers not changed: {error}");
            }
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keys_map_to_efl_names() {
        assert_eq!(efl_key(66, 0), Some(("Return".into(), Some("\r".into()), 36)));
        assert_eq!(efl_key(19, 0), Some(("Up".into(), None, 111)));
        assert_eq!(efl_key(29, 'a' as i32), Some(("a".into(), Some("a".into()), 0)));
        assert_eq!(efl_key(0, 0xd800), None);
        assert_eq!(efl_key(0, 0), None);
    }

    #[test]
    fn arguments_add_the_density_once() {
        assert_eq!(arguments("--a,,--b", 2.0), ["--a", "--b", "--force-device-scale-factor=2"]);
        assert_eq!(arguments("--force-device-scale-factor=1", 2.0), ["--force-device-scale-factor=1"]);
        assert_eq!(arguments("", 1.5), ["--force-device-scale-factor=1.5"]);
    }
}
