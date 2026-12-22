//! The load errors and shouldOverrideUrlLoading.

use std::sync::atomic::Ordering;
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant};

use tizenforge_webview::{Decision, LoadError, NavigationType};

use super::{Local, Shared, prefix, web_of};
use crate::backend::{backend, c_text, lock, log};

/// Maps an `Ewk_Error_Code` to the `ERROR_` constant of WebViewClient.
fn android_error(code: i32) -> i32 {
    match code {
        3 => -13,
        4 => -6,
        5 => -2,
        6 | 7 => -11,
        8 => -8,
        9 => -9,
        10 => -15,
        11 => -12,
        12 => -10,
        13 => -4,
        _ => -1,
    }
}

/// Apps compare the description with the names of Chromium.
fn android_description(code: i32, text: String) -> String {
    match code {
        -2 => "net::ERR_NAME_NOT_RESOLVED".into(),
        -6 => "net::ERR_CONNECTION_REFUSED".into(),
        -8 => "net::ERR_CONNECTION_TIMED_OUT".into(),
        _ => text,
    }
}

/// EWK reports the errors of the main frame only, as onReceivedError of the Chromium WebView for a failed page. It can
/// leave out the start and the end of a failed page, which the Chromium WebView always sends.
pub(super) fn on_load_error(local: &Local, error: Option<LoadError>) {
    let Some(error) = error else {
        log!("webview: load error");
        return;
    };
    let canceled = if error.canceled { " (canceled)" } else { "" };
    log!("webview: load error {}{canceled} {} {}", error.code, error.description, prefix(&error.url, 80));
    if error.canceled {
        return;
    }
    let code = android_error(error.code);
    let description = c_text(&android_description(code, error.description));
    let url = c_text(&error.url);
    let started = local.loading.replace(false);
    local.failed.set(true);
    local.reload.set(false);
    local.navigating.set(false);
    unsafe { (backend().web_received_error)(local.shared.java.0, code, description.as_ptr(), url.as_ptr(), started) }
}

#[derive(Default)]
struct Answer {
    started: bool,
    done: bool,
    ignore: bool,
}

/// A call of shouldOverrideUrlLoading on the main thread.
pub struct Question {
    answer: Mutex<Answer>,
    changed: Condvar,
}

/// EWK cannot suspend a navigation decision, so the engine thread waits for the main thread. The limit applies only until
/// shouldOverrideUrlLoading starts: a main thread that waits for a call from the page never starts it, because the engine
/// thread delivers the calls of the page.
const QUESTION_LIMIT: Duration = Duration::from_secs(5);

fn ask_override(shared: &Shared, url: &str, method: &str, redirect: bool) -> bool {
    let question = Arc::new(Question { answer: Mutex::new(Answer::default()), changed: Condvar::new() });
    let (c_url, c_method) = (c_text(url), c_text(method));
    let raw = Arc::into_raw(question.clone());
    unsafe { (backend().web_should_override)(shared.java.0, c_url.as_ptr(), c_method.as_ptr(), redirect, raw.cast()) };
    let answer = lock(&question.answer);
    let (answer, timeout) = question
        .changed
        .wait_timeout_while(answer, QUESTION_LIMIT, |answer| !answer.started)
        .unwrap_or_else(|poisoned| poisoned.into_inner());
    if timeout.timed_out() {
        log!("webview: shouldOverrideUrlLoading not started in 5 s, {} used", prefix(url, 80));
        return false;
    }
    let answer = question.changed.wait_while(answer, |answer| !answer.done).unwrap_or_else(|poisoned| poisoned.into_inner());
    answer.ignore
}

/// The Chromium WebView asks shouldOverrideUrlLoading for the navigations that the page starts and for redirects, but not
/// for loadUrl and loadData of the app, POST, back and forward or reload.
pub(super) fn on_navigation(local: &Local, decision: &mut Decision) {
    if !decision.is_main_frame() {
        return;
    }
    let redirect = local.navigating.get();
    if decision.navigation_type() == NavigationType::Reload {
        local.reload.set(true);
    }
    if local.app_load.replace(false) {
        local.navigating.set(true);
        local.allowed.borrow_mut().0.clear();
        return;
    }
    if !local.shared.override_urls.load(Ordering::Relaxed) {
        return;
    }
    let (url, method) = (decision.url(), decision.method());
    if method.eq_ignore_ascii_case("POST") || matches!(decision.navigation_type(), NavigationType::BackForward | NavigationType::Reload) {
        return;
    }
    // EWK asks again some milliseconds after the answer to a navigation of the page.
    {
        let allowed = local.allowed.borrow();
        if redirect && url == allowed.0 && allowed.1.elapsed() < Duration::from_secs(1) {
            return;
        }
    }
    let ignore = ask_override(&local.shared, &url, &method, redirect);
    local.navigating.set(!ignore);
    *local.allowed.borrow_mut() = (if ignore { String::new() } else { url.clone() }, Instant::now());
    log!("webview: navigation {} {}", if ignore { "ignored" } else { "used" }, prefix(&url, 80));
    let _ = if ignore { decision.ignore() } else { decision.allow() };
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_set_override(id: *const Shared, on: bool) {
    if let Some(shared) = web_of(id as usize) {
        shared.override_urls.store(on, Ordering::Relaxed);
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_question_started(question: *const Question) {
    let question = unsafe { &*question };
    lock(&question.answer).started = true;
    question.changed.notify_all();
}

/// Gives the answer of shouldOverrideUrlLoading and frees the question.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_question_answer(question: *const Question, ignore: bool) {
    let question = unsafe { Arc::from_raw(question) };
    let mut answer = lock(&question.answer);
    answer.started = true;
    answer.done = true;
    answer.ignore = ignore;
    question.changed.notify_all();
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn errors_get_chromium_names() {
        assert_eq!(android_error(5), -2);
        assert_eq!(android_description(-2, "x".into()), "net::ERR_NAME_NOT_RESOLVED");
        assert_eq!(android_description(-1, "x".into()), "x");
    }
}
