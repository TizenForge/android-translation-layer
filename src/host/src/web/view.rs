//! A WebView on the engine thread: its state, its callbacks and its frames.

use std::cell::{Cell, RefCell};
use std::ffi::{CString, c_char, c_int};
use std::rc::{Rc, Weak};
use std::sync::Arc;
use std::sync::atomic::Ordering;
use std::time::{Duration, Instant};

use tizenforge_webview::{Loop, Timer, View, ViewRef};

use super::bridge::{document_started, on_prompt};
use super::navigation::{on_load_error, on_navigation};
use super::{CONFIG, LOCALS, SCALE, SPARE, Shared, id_of, prefix, web};
use crate::backend::{backend, c_text, lock, log};

/// An arrow key that the page does not cancel, scroll or use for a focus move goes back to Java, as in the Chromium WebView.
const KEY_SHIM: &str = concat!(
    "if(!window.atlKeyHook){window.atlKeyHook=1;addEventListener('keydown',function(e){",
    "var c={38:19,40:20,37:21,39:22}[e.keyCode];if(!c)return;",
    "var t=document.activeElement,s=document.scrollingElement||document.documentElement;",
    "if(t&&(t.isContentEditable||/^(INPUT|TEXTAREA|SELECT)$/.test(t.tagName)))return;",
    "if(c==19?s.scrollTop>0:c==20?s.scrollTop+innerHeight<s.scrollHeight-1:c==21?s.scrollLeft>0:s.scrollLeft+innerWidth<s.scrollWidth-1)return;",
    "setTimeout(function(){if(!e.defaultPrevented&&document.activeElement==t)atlKey.postMessage(String(c));},0);},true);}"
);

/// The width in pixels of the viewport tag of the page, or 0.
const VIEWPORT_WIDTH: &str = "(function(){var m=document.querySelector('meta[name=viewport]'),\
w=m&&/(?:^|[,;\\s])width\\s*=\\s*(\\d+)/.exec(m.content);return w?+w[1]:0})()";

type AfterBlank = Box<dyn FnOnce(&Local)>;

/// The state of a WebView on the engine thread. A callback of the view must not keep a borrow across a call of EWK,
/// because EWK can call another callback in that call.
pub(super) struct Local {
    pub(super) shared: Arc<Shared>,
    pub(super) view: View,
    pub(super) bridge_script: RefCell<String>,
    size: Cell<(i32, i32)>,
    pub(super) app_load: Cell<bool>,
    pub(super) has_page: Cell<bool>,
    pub(super) blank: Cell<bool>,
    pub(super) after_blank: RefCell<Vec<AfterBlank>>,
    pub(super) navigating: Cell<bool>,
    pub(super) loading: Cell<bool>,
    pub(super) failed: Cell<bool>,
    pub(super) allowed: RefCell<(String, Instant)>,
    pub(super) reload: Cell<bool>,
    pub(super) timer: RefCell<Option<Timer>>,
    /// The wide viewport and the overview mode of Android, which fit the width of the viewport tag into the view.
    pub(super) overview: Cell<bool>,
    shots: Cell<u64>,
    shot_time: Cell<Duration>,
}

impl Local {
    pub(super) fn id(&self) -> usize {
        id_of(&self.shared)
    }

    fn resize(&self) {
        let want = (self.shared.want_width.load(Ordering::Relaxed), self.shared.want_height.load(Ordering::Relaxed));
        if want.0 <= 0 || want.1 <= 0 || want == self.size.get() {
            return;
        }
        self.size.set(want);
        let _ = self.view.resize(want.0, want.1);
        log!("webview: view size {}x{}", want.0, want.1);
    }

    /// Zooms a page with a viewport tag wider than the view out, as the overview mode of Android does.
    fn fit(&self, width: f64) {
        let view_width = f64::from(self.size.get().0) / SCALE.get().copied().unwrap_or(1.0);
        let zoom = if width > view_width { view_width / width } else { 1.0 };
        match self.view.set_page_zoom(zoom) {
            Ok(()) => log!("webview: page zoom {zoom:.3} for a viewport of {width}"),
            Err(error) => log!("webview: page zoom not set: {error}"),
        }
    }

    fn load_changed(&self, view: &ViewRef, state: c_int) {
        let url = view.url().unwrap_or_default();
        log!("webview: load state {state} {}", prefix(&url, 80));
        let url = c_text(&url);
        unsafe { (backend().web_load_changed)(self.shared.java.0, state, url.as_ptr()) }
    }

    /// Sends the list of pages, which the engine also changes for a new title or for a change of the URL without a load.
    fn history_changed(&self, view: &ViewRef) {
        let Ok(history) = view.history() else {
            return;
        };
        let items: Vec<CString> =
            history.items.iter().flat_map(|item| [&item.url, &item.original_url, &item.title]).map(|text| c_text(text)).collect();
        let pointers: Vec<*const c_char> = items.iter().map(|item| item.as_ptr()).collect();
        let current = history.current.map_or(-1, |index| index as c_int);
        unsafe { (backend().web_history)(self.shared.java.0, pointers.as_ptr(), pointers.len(), current, self.reload.get()) }
    }

    /// The script that each document runs first.
    pub(super) fn document_script(&self) -> String {
        format!("{KEY_SHIM}{}", self.bridge_script.borrow())
    }

    /// The old page stays, and EWK can leave out the end of the load.
    fn download_started(&self, view: &ViewRef, url: &str) {
        log!("webview: download {}", prefix(url, 80));
        let url = c_text(url);
        unsafe { (backend().web_download)(self.shared.java.0, url.as_ptr()) }
        self.app_load.set(false);
        self.navigating.set(false);
        if self.loading.replace(false) && !self.failed.replace(true) {
            self.load_changed(view, 3);
        }
    }

    pub(super) fn start_app_load(&self) {
        self.app_load.set(true);
        self.has_page.set(true);
        self.end_blank();
    }

    /// EWK never answers a script in a view without a page, and a new Chromium WebView has an empty page.
    pub(super) fn load_blank(&self) {
        self.start_app_load();
        self.blank.set(true);
        let _ = self.view.load_url("about:blank");
    }

    fn end_blank(&self) {
        self.blank.set(false);
        for task in self.after_blank.take() {
            task(self);
        }
    }

    pub(super) fn stop_frames(&self) {
        self.timer.take();
    }

    /// The EWK window is never shown, so the backend copies a screenshot of the page into the frame of the app.
    pub(super) fn take_screenshot(&self) {
        self.resize();
        let start = Instant::now();
        let (width, height) = self.size.get();
        let shot = match self.view.screenshot(0, 0, width, height, 1.0) {
            Ok(Some(shot)) => shot,
            _ => {
                if self.shots.get().is_multiple_of(100) {
                    log!("webview: no screenshot");
                }
                self.shots.set(self.shots.get() + 1);
                return;
            }
        };
        let (w, h) = shot.size();
        let stride = shot.stride();
        let mut frame = lock(&self.shared.frame);
        if shot.copy_to(&mut frame.pixels) {
            frame.width = w;
            frame.height = h;
        }
        drop(frame);
        drop(shot);
        self.shot_time.set(self.shot_time.get() + start.elapsed());
        self.shots.set(self.shots.get() + 1);
        if self.shots.get() % 300 == 1 {
            let frame = lock(&self.shared.frame);
            let (mut lit, mut opaque) = (0, 0);
            for &pixel in frame.pixels.as_chunks::<4>().0 {
                let pixel = u32::from_ne_bytes(pixel);
                lit += usize::from(pixel & 0xff_ffff != 0);
                opaque += usize::from(pixel >> 24 == 0xff);
            }
            let mean = self.shot_time.get().as_micros() / u128::from(self.shots.get());
            log!("webview: screenshot {w}x{h}, stride {stride}, mean {mean} us, {lit} lit, {opaque} opaque");
        }
        unsafe { (backend().web_invalidate)(self.shared.java.0) }
    }
}

/// The engine has no overview mode, and a page zoom below 1 gives the layout the width of the viewport tag.
fn load_finished(local: &Local, weak: &Weak<Local>, view: &ViewRef) {
    local.loading.set(false);
    if local.blank.get() {
        local.end_blank();
        return;
    }
    if local.overview.get() {
        let weak = weak.clone();
        let _ = view.evaluate_script(VIEWPORT_WIDTH, move |width| {
            if let Some(local) = weak.upgrade() {
                local.fit(width.and_then(|width| width.parse().ok()).unwrap_or(0.0));
            }
        });
    }
    if !local.failed.replace(false) {
        local.load_changed(view, 3);
    }
}

fn add_callbacks(view: &mut View, weak: &Weak<Local>) {
    fn with(weak: &Weak<Local>, call: impl Fn(&Local, &ViewRef) + 'static) -> impl FnMut(&ViewRef) + 'static {
        let weak = weak.clone();
        move |view| {
            if let Some(local) = weak.upgrade() {
                call(&local, view);
            }
        }
    }
    let results = [
        view.on_history_changed(with(weak, |local, view| {
            if !local.blank.get() {
                local.history_changed(view);
            }
        })),
        {
            let mut changed = with(weak, |local, view| {
                if !local.blank.get() {
                    local.history_changed(view);
                }
            });
            view.on_title_changed(move |view, _| changed(view))
        },
        {
            let mut changed = with(weak, |local, view| {
                if !local.blank.get() && !local.loading.get() {
                    local.history_changed(view);
                }
            });
            view.on_url_changed(move |view, _| changed(view))
        },
        {
            let weak = weak.clone();
            view.on_progress(move |_, progress| {
                if let Some(local) = weak.upgrade().filter(|local| !local.blank.get()) {
                    unsafe { (backend().web_progress)(local.shared.java.0, (progress * 100.0) as c_int) }
                }
            })
        },
        {
            let weak = weak.clone();
            view.on_text_found(move |_, count| {
                if let Some(local) = weak.upgrade() {
                    unsafe { (backend().web_text_found)(local.shared.java.0, count as c_int) }
                }
            })
        },
        view.on_load_started(with(weak, |local, view| {
            local.loading.set(true);
            local.failed.set(false);
            if !local.blank.get() {
                local.load_changed(view, 0);
            }
        })),
        view.on_load_committed(with(weak, |local, view| {
            local.app_load.set(false);
            local.navigating.set(false);
            if local.shared.bridge.load(Ordering::Relaxed) {
                document_started(&local.shared, view.id());
            }
            let _ = view.execute_script(&local.document_script());
            if !local.blank.get() {
                local.history_changed(view);
                local.reload.set(false);
                local.load_changed(view, 2);
            }
        })),
        {
            let weak = weak.clone();
            view.on_load_finished(move |view| {
                if let Some(local) = weak.upgrade() {
                    load_finished(&local, &weak, view);
                }
            })
        },
        {
            let weak = weak.clone();
            view.on_load_error(move |_, error| {
                if let Some(local) = weak.upgrade() {
                    on_load_error(&local, error);
                }
            })
        },
        {
            let weak = weak.clone();
            view.on_navigation(move |_, decision| {
                if let Some(local) = weak.upgrade() {
                    on_navigation(&local, decision);
                }
            })
        },
        {
            let weak = weak.clone();
            view.on_download(move |view, url| {
                if let Some(local) = weak.upgrade() {
                    local.download_started(view, url);
                }
            })
        },
        {
            let weak = weak.clone();
            view.add_message_handler("atlKey", move |_, body| {
                if let Some(local) = weak.upgrade() {
                    let code = body.trim().parse().unwrap_or(0);
                    unsafe { (backend().web_unhandled_key)(local.shared.java.0, code) }
                }
            })
        },
        {
            // The message ports and the visual state callbacks of WebView.java.
            let weak = weak.clone();
            view.add_message_handler("atlPort", move |_, body| {
                if let Some(local) = weak.upgrade() {
                    let body = c_text(body);
                    unsafe { (backend().web_port_message)(local.shared.java.0, body.as_ptr()) }
                }
            })
        },
    ];
    for result in results {
        if let Err(error) = result {
            log!("webview: callback not added: {error}");
        }
    }
    let weak = weak.clone();
    if let Err(error) = view.on_prompt(move |view, message, _| {
        if let Some(local) = weak.upgrade() {
            on_prompt(&local, view, message);
        }
    }) {
        log!("webview: {error}, so the JavaScript bridge does not work");
    }
}

pub(super) fn create_view(lp: &Loop, shared: Arc<Shared>) {
    let Some(web) = web(lp) else {
        return;
    };
    let spare = SPARE.with(|spare| spare.borrow_mut().take());
    log!("webview: ewk_view_add, spare {}", spare.is_some());
    let mut view = match spare.map_or_else(|| web.view(), Ok) {
        Ok(view) => view,
        Err(error) => {
            log!("webview: {error}");
            return;
        }
    };
    let id = id_of(&shared);
    let local = Rc::new_cyclic(|weak| {
        add_callbacks(&mut view, weak);
        Local {
            shared,
            view,
            bridge_script: RefCell::default(),
            size: Cell::default(),
            app_load: Cell::default(),
            has_page: Cell::default(),
            blank: Cell::default(),
            after_blank: RefCell::default(),
            navigating: Cell::default(),
            loading: Cell::default(),
            failed: Cell::default(),
            allowed: RefCell::new((String::new(), Instant::now())),
            reload: Cell::default(),
            timer: RefCell::default(),
            shots: Cell::default(),
            shot_time: Cell::default(),
            overview: Cell::default(),
        }
    });
    let shared = &local.shared;
    let _ = shared.want_width.compare_exchange(0, 1920, Ordering::Relaxed, Ordering::Relaxed);
    let _ = shared.want_height.compare_exchange(0, 1080, Ordering::Relaxed, Ordering::Relaxed);
    local.resize();
    let view = &local.view;
    let _ = view.show();
    // The window is never shown, so the engine draws a black page unless it renders offscreen.
    let hide_offscreen = CONFIG.get().is_some_and(|config| config.hide_offscreen);
    if hide_offscreen || view.set_offscreen_rendering(true).is_err() {
        // Without offscreen rendering (Tizen 4.0), the engine draws only into a shown window, so it goes below the app window.
        let (width, height) = local.size.get();
        if let Err(error) = web.show_window_below(width, height) {
            log!("webview: {error}");
        }
        log!("webview: no offscreen rendering, window shown below the app");
    }
    let _ = view.set_visible(true);
    let _ = view.set_focus(true);
    *lock(&shared.view) = Some(view.id());
    log!("webview: view {:?} created", view.id());
    LOCALS.with(|locals| locals.borrow_mut().insert(id, local));
}

/// With a doctype first, the script goes after it, so the document keeps the standards mode. The page scripts can call
/// the interfaces at once, so the script goes into the document.
pub(super) fn with_script(html: &str, script: &str) -> String {
    let html = html.replace('\0', "\u{fffd}");
    let body = html.strip_prefix('\u{feff}').unwrap_or(&html);
    let start = html.len() - body.trim_start_matches([' ', '\t', '\r', '\n', '\x0c']).len();
    let doctype = html.as_bytes().get(start..start + 9).is_some_and(|tag| tag.eq_ignore_ascii_case(b"<!doctype"));
    let at = if doctype { html[start..].find('>').map_or(0, |end| start + end + 1) } else { 0 };
    format!("{}<script>{script}</script>{}", &html[..at], &html[at..])
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn script_goes_after_the_doctype() {
        assert_eq!(with_script("<!DOCTYPE html><p>", "s"), "<!DOCTYPE html><script>s</script><p>");
        assert_eq!(with_script("\u{feff} \n<!doctype html>x", "s"), "\u{feff} \n<!doctype html><script>s</script>x");
        assert_eq!(with_script("<p>a\0b", "s"), "<script>s</script><p>a\u{fffd}b");
        assert_eq!(with_script("<!doctype", "s"), "<script>s</script><!doctype");
    }
}
