//! TextToSpeech and SpeechRecognizer on the TTS and STT engines of the TV. The events of the engine come through the event queue of the
//! application, which the app module pumps on the thread of atltv_main, and go to Java through speech_event of the
//! backend. The desktop build has no application, so there each create gives NULL.

use std::collections::HashMap;
use std::ffi::{CString, c_char, c_int, c_void};
use std::sync::atomic::{AtomicPtr, Ordering};
use std::sync::{LazyLock, Mutex, OnceLock};

use tizenforge_app::Application;
use tizenforge_speech::{
    RecognitionType, ResultEvent, SttClient, SttClientId, SttEvent, SttState, SupportedVoice, TtsClient, TtsClientId, TtsEvent, TtsState,
    VoiceType,
};

use crate::backend::{c_text, lock, log, text_of};

static APPLICATION: AtomicPtr<Application> = AtomicPtr::new(std::ptr::null_mut());
static JAVA: LazyLock<Mutex<HashMap<TtsClientId, usize>>> = LazyLock::new(Mutex::default);
static STT_JAVA: LazyLock<Mutex<HashMap<SttClientId, usize>>> = LazyLock::new(Mutex::default);

pub const READY: c_int = 0;
pub const START: c_int = 1;
pub const DONE: c_int = 2;
pub const ERROR: c_int = 3;
pub const STT_READY: c_int = 10;
pub const STT_RECORDING: c_int = 11;
pub const STT_PROCESSING: c_int = 12;
pub const STT_RESULT: c_int = 13;
pub const STT_PARTIAL: c_int = 14;
pub const STT_ERROR: c_int = 15;

// The error codes of android.speech.SpeechRecognizer.
const ERROR_NETWORK_TIMEOUT: c_int = 1;
const ERROR_NETWORK: c_int = 2;
const ERROR_AUDIO: c_int = 3;
const ERROR_CLIENT: c_int = 5;
const ERROR_SPEECH_TIMEOUT: c_int = 6;
const ERROR_NO_MATCH: c_int = 7;
const ERROR_RECOGNIZER_BUSY: c_int = 8;
const ERROR_INSUFFICIENT_PERMISSIONS: c_int = 9;
const ERROR_LANGUAGE_NOT_SUPPORTED: c_int = 12;

/// The app module gives the application for the run of atltv_main and takes it back after.
pub fn set_application(app: Option<&Application>) {
    APPLICATION.store(app.map_or(std::ptr::null_mut(), |a| (a as *const Application).cast_mut()), Ordering::Release);
}

/// The application of the running atltv_main, for the watches that need it.
pub fn application() -> Option<&'static Application> {
    // SAFETY: the app module stores the application only for the run of atltv_main, which outlives the Java calls.
    unsafe { APPLICATION.load(Ordering::Acquire).as_ref() }
}

pub struct Tts {
    client: TtsClient,
    java: usize,
}

fn send(java: usize, kind: c_int, number: c_int, code: c_int, text: &str) {
    let text = c_text(text);
    // SAFETY: the backend frees the weak reference only after destroy took it out of the map.
    unsafe { (crate::backend::backend().speech_event)(java as *mut c_void, kind, number, code, text.as_ptr()) }
}

/// Gives an event of the engine to the TextToSpeech that owns the client.
pub fn on_event(event: TtsEvent) {
    let (client, kind, utterance, code) = match event {
        TtsEvent::StateChanged { client, previous: TtsState::Created, current: TtsState::Ready } => (client, READY, 0, 0),
        TtsEvent::UtteranceStarted { client, utterance } => (client, START, utterance, 0),
        TtsEvent::UtteranceCompleted { client, utterance } => (client, DONE, utterance, 0),
        TtsEvent::Error { client, utterance, code } => {
            log!("tts: engine error {code} for utterance {utterance}");
            (client, ERROR, utterance, code)
        }
        TtsEvent::StateChanged { .. } => return,
    };
    if let Some(&java) = lock(&JAVA).get(&client) {
        send(java, kind, utterance, code, "");
    }
}

/// The voices as lines of a language such as `en_US`, a space and the voice type.
fn voice_lines(voices: &[SupportedVoice]) -> String {
    voices.iter().map(|v| format!("{} {}\n", v.language, v.voice_type as c_int)).collect()
}

fn voice_type(value: c_int) -> VoiceType {
    match value {
        1 => VoiceType::Male,
        2 => VoiceType::Female,
        3 => VoiceType::Child,
        _ => VoiceType::Auto,
    }
}

fn text_result(text: String) -> *mut c_char {
    c_text(&text).into_raw()
}

/// Connects a client to the engine. READY comes when the engine can speak. `java` is a weak reference that the
/// backend frees after atltv_tts_destroy. NULL when the TV has no TTS engine or the run has no application.
#[unsafe(no_mangle)]
extern "C" fn atltv_tts_create(java: *mut c_void) -> *mut Tts {
    // SAFETY: the app module clears the pointer before the application ends.
    let Some(app) = (unsafe { APPLICATION.load(Ordering::Acquire).as_ref() }) else {
        return std::ptr::null_mut();
    };
    let client = match TtsClient::new(app) {
        Ok(client) => client,
        Err(e) => {
            log!("tts: no engine: {e}");
            return std::ptr::null_mut();
        }
    };
    lock(&JAVA).insert(client.id(), java as usize);
    let tts = Box::new(Tts { client, java: java as usize });
    if let Err(e) = tts.client.prepare() {
        log!("tts: prepare: {e}");
        // SAFETY: the box is not shared yet.
        unsafe { atltv_tts_destroy(Box::into_raw(tts)) };
        return std::ptr::null_mut();
    }
    Box::into_raw(tts)
}

/// Gives back the weak reference of create, which the caller frees after the events that are on their way.
///
/// # Safety
/// `tts` comes from atltv_tts_create and is not used after this call.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_tts_destroy(tts: *mut Tts) -> *mut c_void {
    // SAFETY: the caller gives up the box.
    let tts = unsafe { Box::from_raw(tts) };
    lock(&JAVA).remove(&tts.client.id());
    let java = tts.java;
    drop(tts);
    java as *mut c_void
}

/// Queues text and starts the engine. `language` is NULL for the voice of the TV setting, `speed` 0 for the
/// default speed of the engine. Gives the number of the utterance in the events, or -1.
///
/// # Safety
/// `tts` comes from atltv_tts_create. `text` is a C string, and `language` is NULL or a C string.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_tts_speak(tts: *const Tts, text: *const c_char, language: *const c_char, voice: c_int, speed: c_int) -> c_int {
    // SAFETY: the caller gives a live client and C strings.
    let (client, text, language) = unsafe { (&(*tts).client, text_of(text), text_of(language)) };
    let language = Some(language.as_str()).filter(|l| !l.is_empty());
    let queued = client.add_text(&text, language, voice_type(voice), u32::try_from(speed).unwrap_or(0));
    let utterance = match queued {
        Ok(utterance) => utterance,
        Err(e) => {
            log!("tts: add text: {e}");
            return -1;
        }
    };
    if matches!(client.state(), Ok(TtsState::Ready | TtsState::Paused))
        && let Err(e) = client.play()
    {
        log!("tts: play: {e}");
        return -1;
    }
    utterance
}

/// Stops the engine and clears its queue.
///
/// # Safety
/// `tts` comes from atltv_tts_create.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_tts_stop(tts: *const Tts) -> bool {
    // SAFETY: the caller gives a live client.
    let client = unsafe { &(*tts).client };
    match client.state() {
        Ok(TtsState::Playing | TtsState::Paused) => client.stop().map_err(|e| log!("tts: stop: {e}")).is_ok(),
        Ok(_) => true,
        Err(e) => {
            log!("tts: state: {e}");
            false
        }
    }
}

/// The voices of the engine as text lines, see voice_lines, or NULL before READY. Free the text with
/// atltv_speech_text_free.
///
/// # Safety
/// `tts` comes from atltv_tts_create.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_tts_voices(tts: *const Tts) -> *mut c_char {
    // SAFETY: the caller gives a live client.
    match unsafe { &(*tts).client }.supported_voices() {
        Ok(voices) => text_result(voice_lines(&voices)),
        Err(e) => {
            log!("tts: voices: {e}");
            std::ptr::null_mut()
        }
    }
}

/// The voice of the TTS setting of the TV as one line, see voice_lines, or NULL before READY.
///
/// # Safety
/// `tts` comes from atltv_tts_create.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_tts_default_voice(tts: *const Tts) -> *mut c_char {
    // SAFETY: the caller gives a live client.
    match unsafe { &(*tts).client }.default_voice() {
        Ok(voice) => text_result(voice_lines(std::slice::from_ref(&voice))),
        Err(e) => {
            log!("tts: default voice: {e}");
            std::ptr::null_mut()
        }
    }
}

/// # Safety
/// `text` is NULL or comes from a function of this module.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_speech_text_free(text: *mut c_char) {
    if !text.is_null() {
        // SAFETY: the text comes from CString::into_raw.
        drop(unsafe { CString::from_raw(text) });
    }
}

/// The SpeechRecognizer error of a Tizen STT error.
fn recognizer_error(code: i32) -> c_int {
    match code {
        -100 => ERROR_NETWORK,
        -1073741823 => ERROR_NETWORK_TIMEOUT,
        -16 => ERROR_RECOGNIZER_BUSY,
        -13 => ERROR_INSUFFICIENT_PERMISSIONS,
        -5 => ERROR_AUDIO,
        -49283070 => ERROR_LANGUAGE_NOT_SUPPORTED,
        -49283066 => ERROR_SPEECH_TIMEOUT,
        -49283065 => ERROR_NO_MATCH,
        _ => ERROR_CLIENT,
    }
}

/// Gives an event of the STT engine to the SpeechRecognizer that owns the client.
pub fn on_stt_event(event: SttEvent) {
    let (client, kind, code, text) = match event {
        SttEvent::StateChanged { client, current, previous } => match (previous, current) {
            (SttState::Created, SttState::Ready) => (client, STT_READY, 0, String::new()),
            (_, SttState::Recording) => (client, STT_RECORDING, 0, String::new()),
            (_, SttState::Processing) => (client, STT_PROCESSING, 0, String::new()),
            _ => return,
        },
        SttEvent::RecognitionResult { client, result: ResultEvent::Error, message, .. } => {
            log!("stt: no result: {message}");
            (client, STT_ERROR, ERROR_NO_MATCH, String::new())
        }
        SttEvent::RecognitionResult { client, result, data, .. } => {
            let kind = if result == ResultEvent::PartialResult { STT_PARTIAL } else { STT_RESULT };
            (client, kind, 0, data.join("\n"))
        }
        SttEvent::Error { client, code, message } => {
            log!("stt: engine error {code}: {message}");
            (client, STT_ERROR, recognizer_error(code), String::new())
        }
    };
    if let Some(&java) = lock(&STT_JAVA).get(&client) {
        send(java, kind, 0, code, &text);
    }
}

pub struct Stt {
    client: SttClient,
    java: usize,
}

/// Connects a client to the STT engine. STT_READY comes when the engine can record. NULL as atltv_tts_create.
#[unsafe(no_mangle)]
extern "C" fn atltv_stt_create(java: *mut c_void) -> *mut Stt {
    // SAFETY: the app module clears the pointer before the application ends.
    let Some(app) = (unsafe { APPLICATION.load(Ordering::Acquire).as_ref() }) else {
        return std::ptr::null_mut();
    };
    let client = match SttClient::new(app) {
        Ok(client) => client,
        Err(e) => {
            log!("stt: no engine: {e}");
            return std::ptr::null_mut();
        }
    };
    lock(&STT_JAVA).insert(client.id(), java as usize);
    let stt = Box::new(Stt { client, java: java as usize });
    if let Err(e) = stt.client.prepare() {
        log!("stt: prepare: {e}");
        // SAFETY: the box is not shared yet.
        unsafe { atltv_stt_destroy(Box::into_raw(stt)) };
        return std::ptr::null_mut();
    }
    Box::into_raw(stt)
}

/// # Safety
/// `stt` comes from atltv_stt_create and is not used after this call.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_stt_destroy(stt: *mut Stt) -> *mut c_void {
    // SAFETY: the caller gives up the box.
    let stt = unsafe { Box::from_raw(stt) };
    lock(&STT_JAVA).remove(&stt.client.id());
    let java = stt.java;
    drop(stt);
    java as *mut c_void
}

/// Starts to record in the state STT_READY. `language` is NULL for the default language, or a language such as
/// `en_US`. `partial` asks for partial results. Gives 0 or a SpeechRecognizer error.
///
/// # Safety
/// `stt` comes from atltv_stt_create, and `language` is NULL or a C string.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_stt_start(stt: *const Stt, language: *const c_char, partial: bool) -> c_int {
    // SAFETY: the caller gives a live client and a C string.
    let (client, language) = unsafe { (&(*stt).client, text_of(language)) };
    let language = Some(language.as_str()).filter(|l| !l.is_empty());
    let partial = partial && client.is_recognition_type_supported(RecognitionType::FreePartial).unwrap_or(false);
    let kind = if partial { RecognitionType::FreePartial } else { RecognitionType::Free };
    match client.start(language, kind) {
        Ok(()) => 0,
        Err(e) => {
            log!("stt: start: {e}");
            ERROR_CLIENT
        }
    }
}

/// Ends the recording, and the result comes as STT_RESULT. `cancel` ends it without a result.
///
/// # Safety
/// `stt` comes from atltv_stt_create.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_stt_stop(stt: *const Stt, cancel: bool) -> bool {
    // SAFETY: the caller gives a live client.
    let client = unsafe { &(*stt).client };
    let result = match client.state() {
        Ok(SttState::Recording) if !cancel => client.stop(),
        Ok(SttState::Recording | SttState::Processing) => client.cancel(),
        Ok(_) => Ok(()),
        Err(e) => Err(e),
    };
    result.map_err(|e| log!("stt: stop: {e}")).is_ok()
}

/// Gives true when the TV has an STT engine. The first call in a run with an application connects a client.
#[unsafe(no_mangle)]
extern "C" fn atltv_stt_available() -> bool {
    static AVAILABLE: OnceLock<bool> = OnceLock::new();
    // SAFETY: the app module clears the pointer before the application ends.
    let Some(app) = (unsafe { APPLICATION.load(Ordering::Acquire).as_ref() }) else {
        return false;
    };
    *AVAILABLE.get_or_init(|| SttClient::new(app).map_err(|e| log!("stt: no engine: {e}")).is_ok())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn voices_are_lines_of_language_and_type() {
        let voices = [
            SupportedVoice { language: "en_US".into(), voice_type: VoiceType::Female },
            SupportedVoice { language: "de_DE".into(), voice_type: VoiceType::Male },
        ];
        assert_eq!(voice_lines(&voices), "en_US 2\nde_DE 1\n");
    }

    #[test]
    fn create_without_application_gives_null() {
        set_application(None);
        assert!(atltv_tts_create(std::ptr::null_mut()).is_null());
        assert!(atltv_stt_create(std::ptr::null_mut()).is_null());
    }

    #[test]
    fn stt_errors_become_recognizer_errors() {
        assert_eq!(recognizer_error(-100), ERROR_NETWORK);
        assert_eq!(recognizer_error(-49283065), ERROR_NO_MATCH);
        assert_eq!(recognizer_error(-49283068), ERROR_CLIENT);
    }
}
