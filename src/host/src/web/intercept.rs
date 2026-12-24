//! shouldInterceptRequest: the engine thread of a request waits for the answer of a Java thread.

use std::ffi::{CString, c_char, c_int, c_void};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Condvar, Mutex};
use std::time::Duration;

use tizenforge_webview::{InterceptRequest, Response};

use super::queue::Queue;
use super::{CONFIG, Shared, WEBS, engine, post, prefix, web, web_of};
use crate::backend::{c_text, lock, log, text_of};

/// A request of a page that waits for shouldInterceptRequest.
pub struct Intercept {
    shared: Arc<Shared>,
    url: CString,
    method: CString,
    answer: Answer,
}

/// The answer of the Java thread. Without a `Reply`, the request goes to the network.
#[derive(Default)]
struct Answer {
    reply: Mutex<Option<Option<Reply>>>,
    given: Condvar,
}

impl Answer {
    fn give(&self, reply: Option<Reply>) {
        *lock(&self.reply) = Some(reply);
        self.given.notify_all();
    }

    /// Gives `Err` when no answer came before the limit.
    fn wait(&self, limit: Option<Duration>) -> Result<Option<Reply>, ()> {
        let reply = lock(&self.reply);
        let mut reply = match limit {
            None => self.given.wait_while(reply, |reply| reply.is_none()).unwrap_or_else(|poisoned| poisoned.into_inner()),
            Some(limit) => {
                let wait = self.given.wait_timeout_while(reply, limit, |reply| reply.is_none());
                wait.unwrap_or_else(|poisoned| poisoned.into_inner()).0
            }
        };
        reply.take().ok_or(())
    }
}

/// The limit for an engine that waits on its IO thread, where a Java method that needs another request never ends.
const IO_THREAD_LIMIT: Duration = Duration::from_secs(5);

struct Reply {
    status: i32,
    reason: String,
    kind: String,
    headers: Vec<String>,
    body: Vec<u8>,
}

static INTERCEPTS: Queue<Arc<Intercept>> = Queue::new();

/// Before Tizen 7 a request does not name its view, so the owner is known only with one open WebView.
fn web_of_request(request: &InterceptRequest) -> Option<Arc<Shared>> {
    let hide = CONFIG.get().is_some_and(|config| config.hide_view_get);
    let view = if hide { None } else { request.view().ok() };
    let webs = lock(&WEBS);
    if let Some(view) = view {
        return webs.iter().find(|shared| view.is_some() && *lock(&shared.view) == view).cloned();
    }
    let mut open = webs.iter().filter(|shared| lock(&shared.view).is_some());
    let only = open.next()?;
    if open.next().is_some() {
        log!("webview: more than one WebView is open, so the request goes to the network: {}", prefix(&request.url(), 100));
        return None;
    }
    Some(only.clone())
}

/// Runs on an engine thread, which waits for a Java thread to call the WebViewClient.
fn on_intercept(request: InterceptRequest) {
    let Some(shared) = web_of_request(&request).filter(|shared| shared.intercept.load(Ordering::Relaxed)) else {
        request.ignore();
        return;
    };
    let it = Arc::new(Intercept { shared, url: c_text(&request.url()), method: c_text(&request.method()), answer: Answer::default() });
    INTERCEPTS.push(it.clone());
    let io_thread = CONFIG.get().is_some_and(|config| config.hide_network_service) || engine::intercepts_on_io_thread();
    let answer = it.answer.wait(io_thread.then_some(IO_THREAD_LIMIT));
    if answer.is_err() {
        log!("webview: no intercept answer in 5 s, so the request goes to the network: {}", prefix(&it.url.to_string_lossy(), 100));
    }
    let Ok(Some(reply)) = answer else {
        request.ignore();
        return;
    };
    log!("webview: intercept {} {}, {} bytes", reply.status, prefix(&it.url.to_string_lossy(), 100), reply.body.len());
    let mut headers: Vec<(&str, &str)> = Vec::new();
    if !reply.kind.is_empty() {
        headers.push(("Content-Type", &reply.kind));
    }
    headers.extend(reply.headers.as_chunks::<2>().0.iter().map(|[name, value]| (name.as_str(), value.as_str())));
    let response = Response { status: reply.status, reason: &reply.reason, headers: &headers, body: &reply.body };
    if let Err(error) = request.respond(&response) {
        log!("webview: intercept answer: {error}");
    }
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_set_intercept(id: *const Shared, on: bool) {
    static REGISTERED: AtomicBool = AtomicBool::new(false);
    let Some(shared) = web_of(id as usize) else {
        return;
    };
    shared.intercept.store(on, Ordering::Relaxed);
    if on && !REGISTERED.swap(true, Ordering::Relaxed) {
        post(|lp| {
            if let Some(web) = web(lp)
                && let Err(error) = web.set_intercept(on_intercept)
            {
                log!("webview: no intercept: {error}");
            }
        });
    }
}

/// Waits for the next request for shouldInterceptRequest.
#[unsafe(no_mangle)]
extern "C" fn atltv_web_next_intercept() -> *const Intercept {
    Arc::into_raw(INTERCEPTS.next())
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_intercept_view(it: *const Intercept) -> *mut c_void {
    unsafe { &*it }.shared.java.0
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_intercept_url(it: *const Intercept) -> *const c_char {
    unsafe { &*it }.url.as_ptr()
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_intercept_method(it: *const Intercept) -> *const c_char {
    unsafe { &*it }.method.as_ptr()
}

/// Answers the request and frees it. Status 0 sends the request to the network. `headers` has `count` strings, names and
/// values in turn.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_intercept_answer(
    it: *const Intercept,
    status: c_int,
    reason: *const c_char,
    kind: *const c_char,
    headers: *const *const c_char,
    count: usize,
    body: *const u8,
    size: usize,
) {
    let it = unsafe { Arc::from_raw(it) };
    let reply = (status != 0).then(|| {
        let headers = if headers.is_null() { &[][..] } else { unsafe { std::slice::from_raw_parts(headers, count) } };
        Reply {
            status,
            reason: unsafe { text_of(reason) },
            kind: unsafe { text_of(kind) },
            headers: headers.iter().map(|&header| unsafe { text_of(header) }).collect(),
            body: if body.is_null() { Vec::new() } else { unsafe { std::slice::from_raw_parts(body, size) }.to_vec() },
        }
    });
    it.answer.give(reply);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_request_without_an_answer_continues_after_the_limit() {
        let answer = Answer::default();
        assert!(answer.wait(Some(Duration::from_millis(20))).is_err());
        answer.give(None);
        assert!(matches!(answer.wait(Some(Duration::ZERO)), Ok(None)));
    }

    #[test]
    fn a_request_without_a_limit_waits_for_the_answer() {
        let answer = Answer::default();
        std::thread::scope(|scope| {
            let request = scope.spawn(|| answer.wait(None));
            std::thread::sleep(Duration::from_millis(50));
            assert!(!request.is_finished());
            answer.give(None);
            assert!(matches!(request.join().unwrap(), Ok(None)));
        });
    }
}
