//! The DRM sessions of android.media.MediaDrm. The service `io.github.tizenforge.system.root.drm` holds the decryption module of the TV and
//! decrypts into the TrustZone, so this process never gets a key or a decrypted packet.

use std::collections::HashMap;
use std::ffi::{c_char, c_int, c_void};
use std::io::{ErrorKind, Read, Write};
use std::sync::mpsc::{Sender, channel};
use std::sync::{Arc, LazyLock, Mutex, OnceLock};
use std::time::{Duration, Instant};

use tizenforge_app::AppControl;
use tizenforge_media::SecurePacket;
use tizenforge_system_drm::{self as service, Decrypted, Event, InitData, Key, KeyStatus, Packet, Session, Subsample, code, key_system};

use crate::backend::{backend, lock, log, text_of};
use crate::codec::bytes;

#[derive(Default)]
struct Sessions {
    last: i32,
    open: HashMap<i32, Opened>,
    /// The session that decrypted the last packet of a group and key ID.
    holders: HashMap<(i64, [u8; 16]), i32>,
}

struct Opened {
    session: Arc<Session>,
    /// The sessions of a group share their keys. 0 is no group.
    group: i64,
}

static SESSIONS: LazyLock<Mutex<Sessions>> = LazyLock::new(Default::default);

type Give = unsafe extern "C" fn(context: *mut c_void, data: *const u8, size: usize);
type GiveKey = unsafe extern "C" fn(context: *mut c_void, id: *const u8, size: usize, status: c_int);

/// The function that decrypts a packet into the TrustZone.
pub trait Decrypt: Send + Sync {
    fn decrypt(&self, packet: &Packet<'_>) -> Result<Decrypted, i32>;
}

impl Decrypt for Session {
    fn decrypt(&self, packet: &Packet<'_>) -> Result<Decrypted, i32> {
        Session::decrypt(self, packet).map_err(|e| {
            // A positive code would look like an answer of the player.
            if e.code() > 0 {
                log!("drm: the decryption module gives {}", e.code());
                return code::UNAVAILABLE;
            }
            e.code()
        })
    }
}

/// The sessions of a MediaDrm with the property `sessionSharing`. Widevine then takes the key from each of them, and an app
/// can give MediaCrypto a session without keys.
struct Shared(i64);

impl Decrypt for Shared {
    fn decrypt(&self, packet: &Packet<'_>) -> Result<Decrypted, i32> {
        let place = (self.0, packet.key_id);
        let known = {
            let sessions = lock(&SESSIONS);
            sessions.holders.get(&place).and_then(|number| sessions.open.get(number)).map(|opened| opened.session.clone())
        };
        if let Some(session) = known {
            let result = Decrypt::decrypt(&*session, packet);
            if !matches!(result, Err(code::NO_KEY)) {
                return result;
            }
        }
        let group: HashMap<_, _> = {
            let sessions = lock(&SESSIONS);
            sessions.open.iter().filter(|(_, o)| o.group == self.0).map(|(number, o)| (*number, o.session.clone())).collect()
        };
        let keys = group.iter().filter_map(|(number, session)| Some((*number, session.keys().ok()?)));
        let number = holder(keys, &packet.key_id).ok_or(code::NO_KEY)?;
        lock(&SESSIONS).holders.insert(place, number);
        Decrypt::decrypt(&*group[&number], packet)
    }
}

/// The newest session with a usable key of this ID, or else the newest session with the key, which then tells the reason.
fn holder(sessions: impl Iterator<Item = (i32, Vec<Key>)>, id: &[u8]) -> Option<i32> {
    sessions
        .filter_map(|(number, keys)| keys.iter().find(|key| key.id == id).map(|key| (key.status == KeyStatus::Usable, number)))
        .max()
        .map(|(_, number)| number)
}

/// The data of MediaCodec.CryptoInfo for one packet.
#[derive(Clone)]
pub struct Crypto {
    pub session: Arc<dyn Decrypt>,
    pub key_id: [u8; 16],
    pub iv: [u8; 16],
    pub subsamples: Vec<Subsample>,
}

impl Crypto {
    /// The number of readable bytes at the start of the packet.
    pub fn clear_start(&self) -> usize {
        self.subsamples.first().map_or(0, |s| s.clear as usize)
    }

    /// The data for a packet that has `size` more clear bytes at its start.
    pub fn with_header(&self, size: usize) -> Crypto {
        let mut crypto = self.clone();
        if let Some(first) = crypto.subsamples.first_mut() {
            first.clear += size as u32;
        }
        crypto
    }

    pub fn decrypt(&self, data: &[u8]) -> Result<SecurePacket, i32> {
        let packet = Packet { key_id: self.key_id, iv: self.iv, subsamples: self.subsamples.clone(), data };
        self.session.decrypt(&packet).map(|done| SecurePacket::from_raw(done.handle, done.size))
    }
}

/// The session of a number, for a packet.
pub fn session(number: i32) -> Option<Arc<dyn Decrypt>> {
    let sessions = lock(&SESSIONS);
    let opened = sessions.open.get(&number)?;
    Some(if opened.group == 0 { opened.session.clone() } else { Arc::new(Shared(opened.group)) })
}

fn find(number: i32) -> Option<Arc<Session>> {
    lock(&SESSIONS).open.get(&number).map(|opened| opened.session.clone())
}

/// The DRM service is `<PREFIX>.system.root.drm`, a part of the optional package with the root helpers of System.
const PREFIX: &str = "io.github.tizenforge";

fn system_of(uuid: &[u8]) -> Option<&'static str> {
    const WIDEVINE: [u8; 16] = [0xed, 0xef, 0x8b, 0xa9, 0x79, 0xd6, 0x4a, 0xce, 0xa3, 0xc8, 0x27, 0xdc, 0xd5, 0x1d, 0x21, 0xed];
    (uuid == WIDEVINE).then_some(key_system::WIDEVINE)
}

/// A session tells its events on its own reader thread, which must not call the session, so one thread passes them on.
fn events() -> Sender<(i32, Event)> {
    static EVENTS: OnceLock<Mutex<Sender<(i32, Event)>>> = OnceLock::new();
    let sender = EVENTS.get_or_init(|| {
        let (sender, receiver) = channel();
        std::thread::spawn(move || {
            for (number, event) in receiver {
                let kind = match event {
                    Event::MessageNeeded => 0,
                    Event::KeysChanged => 1,
                    Event::Lost => 2,
                };
                // A closed session also ends its connection, and Java must not get an event of it.
                if find(number).is_some() {
                    unsafe { (backend().drm_event)(number, kind) };
                }
            }
        });
        Mutex::new(sender)
    });
    lock(sender).clone()
}

/// Android also takes the data of a PSSH box without the box.
fn boxed(kind: InitData, system: &[u8; 16], data: &[u8]) -> Vec<u8> {
    if kind != InitData::Cenc || data.is_empty() || data.get(4..8) == Some(b"pssh") {
        return data.to_vec();
    }
    let size = data.len() as u32;
    [&(size + 32).to_be_bytes()[..], b"pssh", &[0; 4], system, &size.to_be_bytes(), data].concat()
}

fn status(what: &str, result: Result<(), service::Error>) -> c_int {
    match result {
        Ok(()) => code::OK,
        Err(e) => {
            log!("drm: {what}: {e}");
            e.code()
        }
    }
}

/// Calls `request`, and starts the service when it does not run. The TV does not always start it again after a crash.
fn with_service<T>(mut request: impl FnMut() -> Result<T, service::Error>) -> Result<T, service::Error> {
    const START: Duration = Duration::from_secs(15);
    const PAUSE: Duration = Duration::from_secs(60);
    static FAILED: Mutex<Option<Instant>> = Mutex::new(None);

    let absent = |e: &service::Error| matches!(e, service::Error::Io(e) if e.kind() == ErrorKind::ConnectionRefused);
    let mut result = request();
    if !result.as_ref().is_err_and(absent) {
        return result;
    }
    // Other threads wait here for the same start.
    let mut failed = lock(&FAILED);
    if failed.is_some_and(|at| at.elapsed() < PAUSE) {
        return result;
    }
    let begin = Instant::now();
    if let Err(e) = AppControl::new(format!("{PREFIX}.system.root.drm")).send_launch_request() {
        log!("drm: the service does not start: {e}");
    } else {
        while result.as_ref().is_err_and(absent) && begin.elapsed() < START {
            std::thread::sleep(Duration::from_millis(200));
            result = request();
        }
        log!("drm: waited {} ms for the start of the service", begin.elapsed().as_millis());
    }
    *failed = result.as_ref().is_err_and(absent).then(Instant::now);
    result
}

/// # Safety
///
/// `uuid` must point to 16 bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_drm_supported(uuid: *const u8) -> bool {
    let Some(system) = system_of(unsafe { bytes(uuid, 16) }) else { return false };
    with_service(|| service::supported(PREFIX, system)).unwrap_or_else(|e| {
        log!("drm: no DRM service: {e}");
        false
    })
}

/// The sessions of the same `group` share their keys. 0 is no group.
///
/// # Safety
///
/// `uuid` must point to 16 bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_drm_open(uuid: *const u8, group: i64) -> c_int {
    let Some(system) = system_of(unsafe { bytes(uuid, 16) }) else { return code::UNAVAILABLE };
    let number = {
        let mut sessions = lock(&SESSIONS);
        sessions.last += 1;
        sessions.last
    };
    let sender = events();
    let opened = with_service(|| {
        let sender = sender.clone();
        Session::open(PREFIX, system, move |event| {
            let _ = sender.send((number, event));
        })
    });
    match opened {
        Ok(session) => {
            lock(&SESSIONS).open.insert(number, Opened { session: Arc::new(session), group });
            log!("drm: session {number} of {system}");
            number
        }
        Err(e) => -status("open", Err(e)).abs(),
    }
}

#[unsafe(no_mangle)]
extern "C" fn atltv_drm_close(number: c_int) {
    let session = {
        let mut sessions = lock(&SESSIONS);
        sessions.holders.retain(|_, holder| *holder != number);
        sessions.open.remove(&number)
    };
    if session.is_some() {
        log!("drm: session {number} closed");
    }
}

/// # Safety
///
/// `data` must point to `size` bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_drm_set_certificate(number: c_int, data: *const u8, size: usize) -> c_int {
    let Some(session) = find(number) else { return code::UNAVAILABLE };
    status("certificate", session.set_certificate(unsafe { bytes(data, size) }))
}

/// # Safety
///
/// `uuid` must point to 16 bytes and `data` to `size` bytes. `mime` must be null or a C string.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_drm_key_request(
    number: c_int,
    uuid: *const u8,
    data: *const u8,
    size: usize,
    mime: *const c_char,
    kind: *mut c_int,
    give: Give,
    context: *mut c_void,
) -> c_int {
    let Some(session) = find(number) else { return code::UNAVAILABLE };
    let init = if unsafe { text_of(mime) }.contains("webm") { InitData::WebM } else { InitData::Cenc };
    let mut system = [0; 16];
    system.copy_from_slice(unsafe { bytes(uuid, 16) });
    match session.key_request(init, &boxed(init, &system, unsafe { bytes(data, size) })) {
        Ok(request) => {
            unsafe { kind.write(request.kind.into()) };
            unsafe { give(context, request.data.as_ptr(), request.data.len()) };
            code::OK
        }
        Err(e) => status("key request", Err(e)),
    }
}

/// # Safety
///
/// `data` must point to `size` bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_drm_update(number: c_int, data: *const u8, size: usize) -> c_int {
    let Some(session) = find(number) else { return code::UNAVAILABLE };
    status("key response", session.update(unsafe { bytes(data, size) }))
}

/// # Safety
///
/// `give` must accept `context`.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_drm_keys(number: c_int, give: GiveKey, context: *mut c_void) -> c_int {
    let Some(session) = find(number) else { return code::UNAVAILABLE };
    match session.keys() {
        Ok(keys) => {
            for key in keys {
                unsafe { give(context, key.id.as_ptr(), key.id.len(), key.status as c_int) };
            }
            code::OK
        }
        Err(e) => status("keys", Err(e)),
    }
}

/// Gives the connected and the maximum HDCP level in the words of the module.
///
/// # Safety
///
/// `uuid` must point to 16 bytes, and `give` must accept `context`.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_drm_hdcp(number: c_int, uuid: *const u8, give: Give, context: *mut c_void) -> c_int {
    let levels = match find(number) {
        Some(session) => session.hdcp(),
        None => {
            let Some(system) = system_of(unsafe { bytes(uuid, 16) }) else { return code::UNAVAILABLE };
            with_service(|| Session::open(PREFIX, system, |_| {})).and_then(|session| session.hdcp())
        }
    };
    match levels {
        Ok(levels) => {
            for text in [levels.connected, levels.max] {
                unsafe { give(context, text.as_ptr(), text.len()) };
            }
            code::OK
        }
        Err(e) => status("HDCP", Err(e)),
    }
}

/// A random ID of this app, which stays the same until the app loses its data. Android also has one ID for each app.
///
/// # Safety
///
/// `out` must have space for 32 bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_drm_device_id(out: *mut u8) -> bool {
    static FILE: Mutex<()> = Mutex::new(());
    let _file = lock(&FILE);
    let path = unsafe { text_of((backend().media_data_dir)()) } + "drm-device-id";
    let id = std::fs::read(&path).ok().and_then(|id| <[u8; 32]>::try_from(id).ok()).map_or_else(|| new_id(&path), Ok);
    match id {
        Ok(id) => {
            unsafe { out.copy_from_nonoverlapping(id.as_ptr(), id.len()) };
            true
        }
        Err(e) => {
            log!("drm: no device ID: {e}");
            false
        }
    }
}

fn new_id(path: &str) -> std::io::Result<[u8; 32]> {
    let mut id = [0; 32];
    std::fs::File::open("/dev/urandom")?.read_exact(&mut id)?;
    std::fs::File::create(path)?.write_all(&id)?;
    Ok(id)
}

#[cfg(test)]
pub mod tests {
    use super::*;

    /// Records the packets and gives `answer`.
    pub struct Recorder {
        pub answer: Mutex<i32>,
        pub seen: Mutex<Vec<(Vec<Subsample>, Vec<u8>)>>,
    }

    impl Decrypt for Recorder {
        fn decrypt(&self, packet: &Packet<'_>) -> Result<Decrypted, i32> {
            lock(&self.seen).push((packet.subsamples.clone(), packet.data.to_vec()));
            match *lock(&self.answer) {
                code::OK => Ok(Decrypted { handle: 1, size: packet.data.len() as u32 }),
                code => Err(code),
            }
        }
    }

    pub fn recorder() -> Arc<Recorder> {
        Arc::new(Recorder { answer: Mutex::new(code::OK), seen: Mutex::default() })
    }

    #[test]
    fn a_group_takes_the_newest_usable_key() {
        let key = |id: u8, status| Key { id: vec![id; 16], status };
        let sessions = || {
            [
                (1, vec![]),
                (2, vec![key(1, KeyStatus::Usable), key(2, KeyStatus::OutputNotAllowed)]),
                (3, vec![key(1, KeyStatus::Usable), key(3, KeyStatus::Usable)]),
                (4, vec![key(3, KeyStatus::Expired)]),
            ]
            .into_iter()
        };
        assert_eq!(holder(sessions(), &[1; 16]), Some(3));
        assert_eq!(holder(sessions(), &[2; 16]), Some(2));
        assert_eq!(holder(sessions(), &[3; 16]), Some(3));
        assert_eq!(holder(sessions(), &[4; 16]), None);
    }

    #[test]
    fn raw_init_data_gets_a_box() {
        let system = [7; 16];
        let full = boxed(InitData::Cenc, &system, &[1, 2, 3]);
        assert_eq!(full.len(), 35);
        assert_eq!(&full[..8], &[0, 0, 0, 35, b'p', b's', b's', b'h']);
        assert_eq!(&full[28..], &[0, 0, 0, 3, 1, 2, 3]);
        assert_eq!(boxed(InitData::Cenc, &system, &full), full);
        assert_eq!(boxed(InitData::WebM, &system, &[1]), [1]);
        assert!(boxed(InitData::Cenc, &system, &[]).is_empty());
    }
}
