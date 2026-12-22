//! The JavaScript bridge of WebView.java: the page sends each call as a prompt, and Java answers it.

use std::ffi::{CString, c_char, c_void};
use std::sync::Arc;
use std::sync::atomic::Ordering;

use tizenforge_webview::{ViewId, ViewRef};

use super::queue::Queue;
use super::{BRIDGE_PREFIX, Local, Shared, id_of, local_of, post, web_of, with_local};
use crate::backend::{c_text, text_of};

/// A call of the JavaScript bridge from the page, or without a message, the start of a new document.
pub struct BridgeCall {
    shared: Arc<Shared>,
    view: ViewId,
    message: Option<CString>,
}

static BRIDGE_CALLS: Queue<Box<BridgeCall>> = Queue::new();

/// Tells Java that a new document of the view started.
pub(super) fn document_started(shared: &Arc<Shared>, view: ViewId) {
    BRIDGE_CALLS.push(Box::new(BridgeCall { shared: shared.clone(), view, message: None }));
}

/// A prompt of the page itself gets "", because EWK documents no null reply that cancels the prompt.
pub(super) fn on_prompt(local: &Local, view: &ViewRef, message: &str) {
    if local.shared.bridge.load(Ordering::Relaxed)
        && let Some(message) = message.strip_prefix(BRIDGE_PREFIX)
    {
        BRIDGE_CALLS.push(Box::new(BridgeCall { shared: local.shared.clone(), view: view.id(), message: Some(c_text(message)) }));
        return;
    }
    let (id, view) = (local.id(), view.id());
    post(move |_| {
        if let Some(local) = local_of(id)
            && local.view.id() == view
        {
            let _ = local.view.reply_prompt("");
        }
    });
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_set_bridge_script(id: *const Shared, script: *const c_char) {
    let script = unsafe { text_of(script) };
    if let Some(shared) = web_of(id as usize) {
        shared.bridge.store(true, Ordering::Relaxed);
    }
    with_local(id as usize, move |_, local| *local.bridge_script.borrow_mut() = script);
}

/// Waits for the next call of the bridge.
#[unsafe(no_mangle)]
extern "C" fn atltv_web_next_bridge_call() -> *mut BridgeCall {
    Box::into_raw(BRIDGE_CALLS.next())
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_bridge_view(call: *const BridgeCall) -> *mut c_void {
    unsafe { &*call }.shared.java.0
}

/// The message of the page, or null for the start of a document.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_bridge_message(call: *const BridgeCall) -> *const c_char {
    unsafe { &*call }.message.as_ref().map_or(std::ptr::null(), |message| message.as_ptr())
}

/// Answers the call and frees it.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_web_bridge_reply(call: *mut BridgeCall, reply: *const c_char) {
    let call = unsafe { Box::from_raw(call) };
    if call.message.is_none() {
        return;
    }
    let reply = unsafe { text_of(reply) };
    let (id, view) = (id_of(&call.shared), call.view);
    post(move |_| {
        if let Some(local) = local_of(id)
            && local.view.id() == view
        {
            let _ = local.view.reply_prompt(&reply);
        }
    });
}
