//! One elementary stream player, which the codecs of an app feed. Each MediaPlayer has its own player. The codecs that
//! give no group (ExoPlayer, the NDK) share one player for their audio and video.

use std::collections::VecDeque;
use std::hash::{DefaultHasher, Hasher};
use std::sync::atomic::{AtomicBool, AtomicI32, Ordering};
use std::sync::{Arc, Mutex, MutexGuard, Weak};
use std::thread::{JoinHandle, ThreadId};
use std::time::{Duration, Instant};

use tizenforge_media::{
    AudioDecoder, AudioStreamInfo, DecodedAudio, EsStream, SecurePacket, Submit, SubmitSecure, VideoColor, VideoStreamInfo,
};
use tizenforge_system_drm::code as drm_code;

use crate::backend::{self, lock, log};
use crate::drm::Crypto;
use crate::es::{self, Closed, Es, Result, Signals, error};
use crate::first_frame::{self, FirstFrame};
use crate::format::{self, ADTS_RATES, Format};
use crate::pace::{self, CatchUp, MAX_RATE, Pace};
use crate::video_size::video_size;

const AUDIO: usize = EsStream::Audio as usize;
const VIDEO: usize = EsStream::Video as usize;

/// The flag of MediaCodec.BufferInfo for the end of the stream.
pub const END_OF_STREAM: i32 = 4;

const MAX_OUTPUTS: usize = 4096;
const DEFAULT_FPS: f32 = 30.0;
const REORDER_WINDOW: usize = 16;
const REORDER_PROBE: Duration = Duration::from_millis(200);

/// The TV player accepts more than 30 s of packets. An Android decoder holds only a few frames.
const FEED_AHEAD_MS: i64 = 5000;
const FEED_STALL: Duration = Duration::from_millis(500);

/// An app can flush both codecs and then give only video, which an Android decoder takes.
const SEEK_AUDIO_WAIT: Duration = Duration::from_secs(5);

/// The first shown frame is this far behind the start of the player when the packets begin long before the target.
const LATE_TARGET_MS: i64 = 500;
/// A 4K video needs less than this for the packets of 12 s.
const KEPT_VIDEO_BYTES: usize = 96 << 20;

/// A prepare of the TV player ends in less than one second when the packets come in time.
const PREPARE_LIMIT: Duration = Duration::from_secs(3);
/// TrueHD needs up to 128 packets until its first sync.
const SILENT_LIMIT: u32 = 256;
/// An app shows the frames that it chose before a pause within this time.
const LATE_FRAME: Duration = Duration::from_millis(300);

static SHARED: Mutex<Option<Arc<Player>>> = Mutex::new(None);
static CLOSING: Mutex<Vec<JoinHandle<()>>> = Mutex::new(Vec::new());
static HOME: Mutex<Home> = Mutex::new(Home { hidden: false, pending: None });

struct Home {
    pending: Option<Weak<Player>>,
    hidden: bool,
}

#[cfg(target_arch = "arm")]
pub fn host_visibility(visible: bool) {
    let mut home = lock(&HOME);
    home.hidden = !visible;
    let pending = if visible { home.pending.take() } else { None };
    drop(home);
    // Release takes the player lock before HOME. Never take them in reverse order.
    if let Some(player) = pending.and_then(|weak| weak.upgrade()) {
        player.lock().resume_deferred();
    }
}

/// The frames of a rejoined video before this position pass at once. The decoder needs them, but nobody waits for them.
#[derive(Default)]
struct Rejoin(Option<i64>);

impl Rejoin {
    /// The time and the duration that a frame has in the player. The outputs of the codec keep their own time.
    fn timing(&mut self, pts: i64, duration: i64) -> (i64, i64) {
        match self.0 {
            // One millisecond for each frame of 60 Hz, rounded to an earlier time.
            Some(target) if pts < target => (target - (target - pts + 15) / 16, 1),
            _ => {
                self.0 = None;
                (pts, duration)
            }
        }
    }
}

/// Limits the packets that the player holds ahead of its clock.
#[derive(Default)]
struct Feed {
    clock: i64,
    since: Option<Instant>,
}

impl Feed {
    /// A running clock that stops can wait for packets after a seek or a timestamp gap, so the limit then ends.
    fn allows(&mut self, last: i64, clock: i64, rate: f64, running: bool, now: Instant) -> bool {
        if !running || self.since.is_none() || clock != self.clock {
            self.clock = clock;
            self.since = Some(now);
        }
        last < 0
            || last - clock <= (FEED_AHEAD_MS as f64 * rate.max(1.0)) as i64
            || self.since.is_some_and(|since| now.duration_since(since) >= FEED_STALL)
    }
}

struct SentPacket {
    pts: i64,
    duration: i64,
    data: Vec<u8>,
    crypto: Option<Crypto>,
    hdr10_plus: Vec<u8>,
}

/// The packets of a stream that the player can still hold. A seek drops them, but a flush of only the video codec must keep
/// the audio.
#[derive(Default)]
struct SentPackets {
    packets: VecDeque<SentPacket>,
    /// The packets at the end of the queue that the player must get again.
    pending: usize,
    eos: bool,
}

impl SentPackets {
    fn push(&mut self, clock: i64, packet: SentPacket) {
        self.drop_before(clock - 1000);
        self.packets.push_back(packet);
    }

    fn drop_before(&mut self, ms: i64) {
        while self.packets.front().is_some_and(|packet| packet.pts + packet.duration <= ms) {
            self.packets.pop_front();
        }
    }

    fn waiting(&self) -> bool {
        self.pending > 0 || self.eos
    }
}

static OPEN_PLAYERS: AtomicI32 = AtomicI32::new(0);
static HIDDEN_PLAYERS: AtomicI32 = AtomicI32::new(0);

pub fn shared() -> Option<Arc<Player>> {
    lock(&SHARED).clone()
}

pub fn media_active() -> bool {
    OPEN_PLAYERS.load(Ordering::SeqCst) > HIDDEN_PLAYERS.load(Ordering::SeqCst)
}

/// The answer of the player to a packet.
enum Sent {
    Accepted,
    /// The buffer of the player is full, or the decryptor is busy.
    Later,
    /// The player refused the packet.
    Failed(String),
    /// The code of the DRM service, which did not decrypt the packet.
    Locked(i32),
}

/// The HDR colors of a VP9 or AV1 video, and the HDR10+ data of its next frame.
#[derive(Default)]
struct Hdr {
    color: Option<VideoColor>,
    hdr10_plus: Vec<u8>,
}

/// The decoder of a format that the player does not have.
struct Software {
    decoder: AudioDecoder,
    /// The sound of the packet that the codec can give again, with the time and the signature of the packet.
    sound: Option<(i64, u64, DecodedAudio)>,
    failed: i32,
}

impl Software {
    fn open(format: Format, codec_data: &[u8]) -> Option<Software> {
        match AudioDecoder::with_codec_data(format.software()?, codec_data) {
            Ok(decoder) => Some(Software { decoder, sound: None, failed: 0 }),
            Err(e) => {
                log!("media: no {} decoder: {e}", format.name());
                None
            }
        }
    }

    /// The codec gives a packet again when the player is full, so the last sound stays.
    /// The sound is empty for a damaged packet, as the sound of a decoder that conceals nothing.
    fn decode(&mut self, pts_us: i64, data: &[u8]) -> &DecodedAudio {
        let mut hash = DefaultHasher::new();
        hash.write(data);
        let hash = hash.finish();
        if !self.sound.as_ref().is_some_and(|(pts, old, _)| (*pts, *old) == (pts_us, hash)) {
            let sound = self.decoder.decode(data).unwrap_or_else(|e| {
                self.failed += 1;
                if self.failed <= 5 {
                    log!("media: the sound at {} ms: {e}", pts_us / 1000);
                }
                DecodedAudio::default()
            });
            self.sound = Some((pts_us, hash, sound));
        }
        &self.sound.as_ref().expect("the sound is set").2
    }

    fn flush(&mut self) {
        self.sound = None;
        if let Err(e) = self.decoder.flush() {
            log!("media: flush of the decoder: {e}");
        }
    }
}

/// `pending` is a decrypted packet that the player did not take, with its time.
fn submit(
    es: &mut dyn Es,
    pending: &mut Option<(i64, SecurePacket)>,
    stream: EsStream,
    data: &[u8],
    crypto: Option<&Crypto>,
    (pts, duration): (i64, i64),
    hdr: Option<(&VideoColor, &[u8])>,
) -> Sent {
    let Some(crypto) = crypto else {
        let submitted = match hdr {
            Some((color, hdr10_plus)) => es.submit_hdr(data, pts as u64, duration as u64, color, hdr10_plus),
            None => es.submit(stream, data, pts as u64, duration as u64),
        };
        return match submitted {
            Ok(Submit::Accepted) => Sent::Accepted,
            Ok(Submit::Full) => Sent::Later,
            Err(e) => Sent::Failed(e),
        };
    };
    let secure = match pending.take() {
        Some((time, secure)) if time == pts && secure.size() as usize == data.len() => secure,
        _ => match crypto.decrypt(data) {
            Ok(secure) => secure,
            Err(drm_code::BUSY) => return Sent::Later,
            Err(code) => return Sent::Locked(code),
        },
    };
    match es.submit_secure(stream, secure, pts as u64, duration as u64) {
        Ok(SubmitSecure::Accepted) => Sent::Accepted,
        Ok(SubmitSecure::Full(secure)) => {
            *pending = Some((pts, secure));
            Sent::Later
        }
        Err(e) => Sent::Failed(e),
    }
}

/// Only the clear start of an encrypted packet has a readable header. Without it, the format functions give one frame.
fn clear_part<'a>(data: &'a [u8], crypto: Option<&Crypto>) -> &'a [u8] {
    crypto.map_or(data, |crypto| &data[..data.len().min(crypto.clear_start())])
}

fn other(stream: EsStream) -> EsStream {
    match stream {
        EsStream::Audio => EsStream::Video,
        EsStream::Video => EsStream::Audio,
    }
}

fn call(what: &str, result: Result<()>) {
    if let Err(e) = result {
        log!("media: {what} -> {e}");
    }
}

fn code<T>(result: &Result<T>) -> String {
    match result {
        Ok(_) => "0".to_owned(),
        Err(e) => e.clone(),
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Output {
    pub pts_us: i64,
    pub size: i32,
    pub flags: i32,
    /// The width and the height of the picture. An audio output has no use for them.
    pub picture: (i32, i32),
}

pub struct Stream {
    pub configured: bool,
    pub format: Option<Format>,
    outputs: VecDeque<Output>,
    recent_pts: VecDeque<i64>,
    reorder_depth: usize,
    first_output: Option<Instant>,
    output_size: i32,
    pub first_pts_ms: i64,
    pub config: Vec<u8>,
    /// The last buffer was a part of the configuration.
    config_open: bool,
    adts: [u8; 7],
    duration_ms: i64,
    eos_sent: bool,
    flushed: bool,
    /// The next flush belongs to a seek that the player already did.
    follows_seek: bool,
    width: i32,
    height: i32,
    /// The picture size of the last packet. It changes when the app switches the quality.
    picture: (i32, i32),
    fps: f32,
    sample_rate: i32,
    /// The packets that the player refused.
    rejected: i64,
    locked: i32,
    submitted: i64,
    full: i64,
    last_pts_ms: i64,
    resent_until_ms: i64,
}

impl Default for Stream {
    fn default() -> Stream {
        Stream {
            configured: false,
            format: None,
            outputs: VecDeque::new(),
            recent_pts: VecDeque::new(),
            reorder_depth: 0,
            first_output: None,
            output_size: 1,
            first_pts_ms: -1,
            config: Vec::new(),
            config_open: false,
            adts: [0; 7],
            duration_ms: 0,
            eos_sent: false,
            flushed: false,
            follows_seek: false,
            width: 0,
            height: 0,
            picture: (0, 0),
            fps: DEFAULT_FPS,
            sample_rate: 0,
            rejected: 0,
            locked: 0,
            submitted: 0,
            full: 0,
            last_pts_ms: -1,
            resent_until_ms: -1,
        }
    }
}

impl Stream {
    /// The packets come in decode order, but a decoder returns its frames in presentation order. The depth is the
    /// largest number of earlier packets that a packet overtakes, as num_reorder_pics of H.264 and HEVC.
    fn add_output(&mut self, stream: EsStream, output: Output) {
        if stream != EsStream::Video {
            self.outputs.push_back(output);
            return;
        }
        self.first_output.get_or_insert_with(Instant::now);
        let overtaken = self.recent_pts.iter().filter(|&&pts| pts > output.pts_us).count();
        self.reorder_depth = self.reorder_depth.max(overtaken);
        self.recent_pts.push_back(output.pts_us);
        if self.recent_pts.len() > REORDER_WINDOW {
            self.recent_pts.pop_front();
        }
        let later = self.outputs.iter().rposition(|earlier| earlier.pts_us <= output.pts_us).map_or(0, |at| at + 1);
        self.outputs.insert(later, output);
    }

    fn take_output(&mut self, stream: EsStream) -> Option<Output> {
        let first = *self.outputs.front()?;
        if stream == EsStream::Video && !self.eos_sent {
            // The depth is not known from the first packets, and only the first frame is sure to be in its place.
            let probing = self.submitted <= REORDER_WINDOW as i64 && self.first_output.is_some_and(|at| at.elapsed() < REORDER_PROBE);
            if self.outputs.len() <= self.reorder_depth || (probing && self.recent_pts.front().is_some_and(|&pts| first.pts_us > pts)) {
                return None;
            }
        }
        self.outputs.pop_front()
    }

    fn configure_aac(&mut self, channels: i32) {
        let (header, rate_index) = format::adts_header(&self.config, self.sample_rate, channels);
        self.adts = header;
        let core_rate = ADTS_RATES[rate_index];
        self.duration_ms = 1024 * 1000 / core_rate as i64;
        // With SBR, the decoder puts out 2048 frames for each packet at twice the core rate.
        let frames = if self.sample_rate >= 2 * core_rate { 2048 } else { 1024 };
        self.output_size = frames * channels.min(2) * 2;
    }

    fn clear_outputs(&mut self) {
        self.outputs.clear();
        self.recent_pts.clear();
    }

    /// A new codec takes the stream. A seek that the flush of the last codec asked for is still due.
    fn restart(&mut self) {
        self.clear_outputs();
        (self.last_pts_ms, self.resent_until_ms, self.eos_sent) = (-1, -1, false);
    }
}

struct AudioConfig {
    format: Format,
    channels: i32,
    sample_rate: i32,
}

impl AudioConfig {
    fn info(&self) -> Option<AudioStreamInfo> {
        Some(AudioStreamInfo { codec: self.format.audio()?, channels: self.channels as u32, sample_rate: self.sample_rate as u32 })
    }
}

struct VideoConfig {
    format: Format,
    width: i32,
    height: i32,
    fps: f32,
}

impl VideoConfig {
    /// `config` has the codec configuration of the stream.
    fn info(&self, config: &[u8]) -> Option<VideoStreamInfo> {
        let (width, height) = (self.width as u32, self.height as u32);
        let largest = if format::needs_large_decoder(self.format, config) { (3840, 2160) } else { (0, 0) };
        Some(VideoStreamInfo {
            codec: self.format.video()?,
            width,
            height,
            max_width: width.max(largest.0),
            max_height: height.max(largest.1),
            framerate: format::frame_rate(self.fps),
        })
    }
}

fn no_codec<T>() -> Result<T> {
    Err("the format is not of this stream".to_owned())
}

pub struct Player {
    pub signals: Arc<Signals>,
    state: Mutex<State>,
}

impl Player {
    fn new(es: Box<dyn Es>, signals: Arc<Signals>) -> Arc<Player> {
        Arc::new_cyclic(|player| {
            let mut state = State::new(es, signals.clone());
            state.player = player.clone();
            Player { signals, state: Mutex::new(state) }
        })
    }

    pub fn lock(&self) -> MutexGuard<'_, State> {
        lock(&self.state)
    }

    pub fn track_play(self: &Arc<Self>, play: bool) {
        let mut state = self.lock();
        let hidden = lock(&HOME).hidden;
        if state.track_play(play, hidden) {
            let mut home = lock(&HOME);
            if home.hidden {
                home.pending = Some(Arc::downgrade(self));
            } else {
                drop(home);
                state.resume_deferred();
            }
        }
    }

    pub fn error(&self) -> i32 {
        self.signals.error.load(Ordering::SeqCst)
    }

    #[cfg(test)]
    pub fn fail(&self, error: i32) {
        self.signals.fail(error);
    }
}

/// A codec joins the player `join`, a new player when `own` is set, or else the shared player.
pub fn acquire(join: Option<&Arc<Player>>, own: bool) -> Option<Arc<Player>> {
    let mut shared = lock(&SHARED);
    let player = match join {
        Some(player) => player.clone(),
        None => match shared.as_ref().filter(|player| !own && player.error() == 0) {
            Some(player) => player.clone(),
            None => {
                let player = open()?;
                if !own {
                    *shared = Some(player.clone());
                }
                player
            }
        },
    };
    player.lock().codecs += 1;
    Some(player)
}

pub fn release(player: &Arc<Player>) {
    let mut shared = lock(&SHARED);
    let mut state = player.lock();
    state.codecs -= 1;
    if state.codecs > 0 {
        return;
    }
    if shared.as_ref().is_some_and(|open| Arc::ptr_eq(open, player)) {
        *shared = None;
    }
    close(std::mem::replace(&mut state.es, Box::new(Closed)));
    if state.own_sound && !state.started {
        SOUND_WAITS.store(false, Ordering::SeqCst);
    }
    state.closed = true;
    state.started = false;
    OPEN_PLAYERS.fetch_sub(1, Ordering::SeqCst);
    if state.hidden {
        HIDDEN_PLAYERS.fetch_sub(1, Ordering::SeqCst);
    }
    backend::composite();
}

/// The end of the player waits for its decoders, and the main thread of ExoPlayer waits for a release.
fn close(es: Box<dyn Es>) {
    let thread = std::thread::spawn(move || {
        let start = Instant::now();
        drop(es);
        let muted = backend::MUTED_ASSERTS.swap(0, Ordering::Relaxed);
        log!("media: player closed in {} ms, {muted} known player asserts muted", start.elapsed().as_millis());
    });
    lock(&CLOSING).push(thread);
}

/// The process must not free the window of a player that still closes.
pub fn wait_closed(limit: Duration) {
    let start = Instant::now();
    while lock(&CLOSING).iter().any(|thread| !thread.is_finished()) {
        if start.elapsed() >= limit {
            log!("media: a player still closes after {} ms", limit.as_millis());
            return;
        }
        std::thread::sleep(Duration::from_millis(5));
    }
}

/// Call with the lock of `SHARED`.
fn open() -> Option<Arc<Player>> {
    // The TV has few decoders, so the previous player must free its decoder first.
    let closing = std::mem::take(&mut *lock(&CLOSING));
    for thread in closing {
        let _ = thread.join();
    }
    let signals = Arc::new(Signals::new());
    log!("media: opening player");
    let mut es = match es::open(&signals) {
        Ok(es) => es,
        Err(e) => {
            log!("media: no player, {e}, with {} players open", OPEN_PLAYERS.load(Ordering::SeqCst));
            return None;
        }
    };
    if es::TV {
        backend::mute_known_asserts();
        log!("media: app ID {}", backend::app_id());
        if backend::muted() {
            let set = es.set_volume(0);
            log!("media: set volume 0: {}, volume now {}", code(&set), es.volume().map_or(-1, |volume| volume as i64));
        }
    }
    let (surface, width, height) = backend::surface();
    call("set_display", es.show(surface, width, height));
    log!("media: player opened on surface {surface}");
    OPEN_PLAYERS.fetch_add(1, Ordering::SeqCst);
    backend::composite();
    Some(Player::new(es, signals))
}

pub struct State {
    es: Box<dyn Es>,
    player: Weak<Player>,
    signals: Arc<Signals>,
    pub(crate) codecs: i32,
    pub(crate) audio_codecs: i32,
    pub(crate) streams: [Stream; 2],
    secure: bool,
    hdr: Hdr,
    software: Option<Software>,
    /// The rate and the channels that the player has for the sound of the software decoder.
    pcm: (i32, i32),
    pcm_known: bool,
    /// The packets that gave no sound before the first sound.
    silent: u32,
    pending: [Option<(i64, SecurePacket)>; 2],
    prepare_called: bool,
    pub(crate) start_requested: bool,
    pub(crate) started: bool,
    paused: bool,
    deferred: bool,
    flush_seek: bool,
    seek_wait: Option<Instant>,
    first_queue: Option<Instant>,
    new_video: Option<VideoConfig>,
    late_audio: Option<AudioConfig>,
    /// The sound stream that the player has.
    audio_info: Option<AudioStreamInfo>,
    position_ms: i64,
    audio_reached: bool,
    rejoin: Rejoin,
    feed: Feed,
    sent_audio: SentPackets,
    /// The video packets since the open or the last seek. The app shows its first frame, or it starts the player, and they go.
    sent_video: SentPackets,
    keeps_video: bool,
    kept_video_bytes: usize,
    /// The last frame that the app dropped while the player did not run. It drops the frames before its target.
    dropped_ms: i64,
    /// The first frame that the app shows, or a frame before it. The player must go there.
    shown_ms: Option<i64>,
    floor_ms: i64,
    pub(crate) speed: f64,
    pub(crate) track_speed: f64,
    pub(crate) speed_base_ms: i64,
    pub(crate) speed_media_ms: i64,
    pub(crate) speed_out_ms: f64,
    speed_decoded: i64,
    speed_written: i64,
    speed_window_decoded: i64,
    speed_window_written: i64,
    speed_candidate: f64,
    /// The thread that releases the decoded audio.
    audio_thread: Option<ThreadId>,
    /// The app writes the AudioTrack in another thread, so it decodes ahead by an amount that is not known.
    buffered_track: bool,
    pace: Pace,
    catching_up: bool,
    /// The app decodes its sound itself and plays it as PCM.
    pub(crate) own_sound: bool,
    pub(crate) first_frame: FirstFrame,
    /// The packets of `first_frame` go to the player now.
    replaying: bool,
    /// The position that the player got before its prepare.
    start_ms: i64,
    paused_at: Option<Instant>,
    packet: Vec<u8>,
    last_report: Option<Instant>,
    volume: u32,
    pub(crate) closed: bool,
    hidden: bool,
}

impl State {
    fn new(es: Box<dyn Es>, signals: Arc<Signals>) -> State {
        State {
            es,
            player: Weak::new(),
            signals,
            codecs: 0,
            audio_codecs: 0,
            streams: Default::default(),
            secure: false,
            hdr: Hdr::default(),
            software: None,
            pcm: (0, 0),
            pcm_known: false,
            silent: 0,
            pending: Default::default(),
            prepare_called: false,
            start_requested: false,
            started: false,
            paused: false,
            deferred: false,
            flush_seek: false,
            seek_wait: None,
            first_queue: None,
            new_video: None,
            late_audio: None,
            position_ms: 0,
            audio_reached: false,
            rejoin: Rejoin::default(),
            audio_info: None,
            feed: Feed::default(),
            sent_audio: SentPackets::default(),
            sent_video: SentPackets::default(),
            keeps_video: true,
            kept_video_bytes: 0,
            dropped_ms: -1,
            shown_ms: None,
            floor_ms: -1,
            speed: 1.0,
            track_speed: 1.0,
            speed_base_ms: -1,
            speed_media_ms: 0,
            speed_out_ms: 0.0,
            speed_decoded: 0,
            speed_written: 0,
            speed_window_decoded: 0,
            speed_window_written: 0,
            speed_candidate: 1.0,
            audio_thread: None,
            buffered_track: false,
            pace: Pace::default(),
            catching_up: false,
            own_sound: false,
            first_frame: FirstFrame::default(),
            replaying: false,
            start_ms: -1,
            paused_at: None,
            packet: Vec::new(),
            last_report: None,
            volume: 100,
            closed: false,
            hidden: false,
        }
    }

    fn ready(&self, stream: EsStream) -> bool {
        self.signals.ready[stream as usize].load(Ordering::SeqCst)
    }

    fn waiting_seek(&self, stream: EsStream) -> bool {
        self.signals.waiting_seek[stream as usize].load(Ordering::SeqCst)
    }

    fn prepared(&self) -> bool {
        self.signals.prepared.load(Ordering::SeqCst)
    }

    /// The codec gets encrypted packets.
    pub fn set_secure(&mut self) {
        if self.secure {
            return;
        }
        let set = self.es.set_secure();
        log!("media: secure packets: {}", code(&set));
        self.secure = set.is_ok();
    }

    pub fn set_video_format(&mut self, width: i32, height: i32, fps: f32) {
        let s = &mut self.streams[VIDEO];
        s.width = width;
        s.height = height;
        s.fps = if fps > 0.0 { fps } else { DEFAULT_FPS };
        self.hdr = Hdr::default();
    }

    /// The colors of the container. A stream of H.264 or HEVC has them in its packets.
    pub fn set_video_color(&mut self, color: VideoColor) {
        log!("media: video colors {color:?}");
        self.hdr.color = Some(color);
    }

    pub fn set_hdr10_plus(&mut self, data: &[u8]) {
        self.hdr.hdr10_plus = data.to_vec();
    }

    pub fn configure_audio(&mut self, format: Format, csd: &[u8], sample_rate: i32, channels: i32) {
        if format.audio().is_none() {
            return;
        }
        let s = &mut self.streams[AUDIO];
        let old = if s.configured { s.format } else { None };
        s.restart();
        s.format = Some(format);
        s.sample_rate = sample_rate;
        let frame_bytes = channels.min(2) * 2;
        self.software = None;
        self.pcm = (sample_rate, channels.min(6));
        self.pcm_known = false;
        self.silent = 0;
        match format {
            Format::Opus => {
                s.config = csd.to_vec();
                s.duration_ms = 20;
                s.output_size = 960 * frame_bytes;
            }
            Format::Mp3 => {
                s.config.clear();
                s.duration_ms = 1152 * 1000 / sample_rate.max(1) as i64;
                s.output_size = 1152 * frame_bytes;
            }
            Format::Aac => {
                s.config = csd.to_vec();
                s.configure_aac(channels);
            }
            _ if format.software().is_some() => {
                s.config = csd.to_vec();
                s.duration_ms = 0;
                s.output_size = 0;
                self.software = Software::open(format, csd);
                if self.software.is_none() {
                    self.signals.fail(error::NO_DECODER);
                }
            }
            _ => {
                s.config.clear();
                s.duration_ms = 32;
                s.output_size = 1536 * frame_bytes;
            }
        }
        let config_bytes = s.config.len();
        // The software decoder gives at most 5.1.
        let player_channels = if format.software().is_some() { channels.min(6) } else { channels };
        self.set_audio_info(old, AudioConfig { format, channels: player_channels, sample_rate });
        self.streams[AUDIO].configured = true;
        let config = if matches!(format, Format::Opus | Format::Aac) { format!(", {config_bytes} config bytes") } else { String::new() };
        log!("media: audio {} {sample_rate} Hz, {channels} channels{config}", format.name());
    }

    fn set_audio_info(&mut self, old: Option<Format>, config: AudioConfig) {
        self.sent_audio = SentPackets::default();
        self.pending[AUDIO] = None;
        let s = &mut self.streams[AUDIO];
        if old.is_none() && self.prepare_called {
            (s.last_pts_ms, s.eos_sent) = (-1, false);
            self.late_audio = Some(config);
            self.add_late_streams();
            return;
        }
        let Some(info) = config.info() else { return };
        if old.is_some() && self.prepare_called {
            // A new audio codec during the playback, for example a change of the quality.
            self.switch_audio(&info);
            let s = &mut self.streams[AUDIO];
            (s.last_pts_ms, s.eos_sent) = (-1, false);
        } else {
            call("set_audio_stream_info", self.es.set_audio(&info));
        }
        self.audio_info = Some(info);
    }

    /// The player drops its sound and takes new packets from the playing time.
    fn switch_audio(&mut self, info: &AudioStreamInfo) {
        if let Err(e) = self.es.switch_audio(info) {
            log!("media: switch_audio_stream -> {e}");
            self.signals.fail(error::NO_AUDIO_STREAM);
        }
    }

    /// The next packets have another sound than the packets that the player has.
    fn replace_sound(&mut self) {
        let s = &mut self.streams[AUDIO];
        (s.last_pts_ms, s.resent_until_ms, s.eos_sent) = (-1, -1, false);
        self.sent_audio = SentPackets::default();
        if let Some(info) = self.audio_info.clone() {
            self.switch_audio(&info);
        }
    }

    pub fn configure_video(&mut self, format: Format, config: &[u8]) {
        let s = &mut self.streams[VIDEO];
        s.restart();
        s.format = Some(format);
        s.config = config.to_vec();
        s.picture = video_size(format, config).unwrap_or((s.width, s.height));
        s.duration_ms = (1000.0 / s.fps) as i64;
        let video = VideoConfig { format, width: s.width, height: s.height, fps: s.fps };
        log!("media: video {} {}x{} at {} fps, {} config bytes", format.name(), s.width, s.height, s.fps, s.config.len());
        if self.prepare_called {
            if std::mem::replace(&mut s.configured, true) {
                // The decoder of the player belongs to the old codec.
                call("deactivate", self.es.deactivate(EsStream::Video));
                self.signals.ready[VIDEO].store(false, Ordering::SeqCst);
                self.pending[VIDEO] = None;
                self.sent_video = SentPackets::default();
                (self.kept_video_bytes, self.shown_ms) = (0, None);
            }
            self.new_video = Some(video);
            self.add_late_streams();
            return;
        }
        self.new_video = Some(video);
        self.streams[VIDEO].configured = true;
        self.track_before_codec(*lock(&PCM_TRACK));
    }

    /// The NDK gives the codec configuration later, as packets.
    pub fn configure_ndk_video(&mut self, format: Format, width: i32, height: i32, fps: i32) {
        let s = &mut self.streams[VIDEO];
        s.restart();
        s.width = width;
        s.height = height;
        s.fps = fps.max(1) as f32;
        s.duration_ms = (1000.0 / s.fps) as i64;
        s.format = Some(format);
        s.configured = true;
        self.new_video = Some(VideoConfig { format, width, height, fps: s.fps });
        // Native code also decodes the sound itself.
        self.own_sound = true;
        log!("media: NDK video {} {width}x{height}", format.name());
    }

    /// The decoded sound can have another rate or other channels than the container tells.
    fn know_pcm(&mut self, pcm: (i32, i32)) {
        let Some(format) = self.streams[AUDIO].format else { return };
        self.pcm_known = true;
        if std::mem::replace(&mut self.pcm, pcm) == pcm {
            return;
        }
        log!("media: the decoder gives {} Hz, {} channels", pcm.0, pcm.1);
        self.streams[AUDIO].sample_rate = pcm.0;
        self.set_audio_info(Some(format), AudioConfig { format, channels: pcm.1, sample_rate: pcm.0 });
    }

    /// The player prepares only with sound, so a stream that never decodes must give an error, as a codec of Android does.
    fn silent_packet(&mut self) {
        if self.pcm_known {
            return;
        }
        self.silent += 1;
        if self.silent == SILENT_LIMIT {
            log!("media: {SILENT_LIMIT} packets gave no sound");
            self.signals.fail(error::NO_SOUND);
        }
    }

    /// The codec gives other packets after a seek or a flush.
    pub fn forget_sound(&mut self) {
        if let Some(software) = &mut self.software {
            software.flush();
        }
    }

    fn apply_speed(&mut self) {
        let set = self.es.set_rate(self.speed.min(MAX_RATE));
        log!("media: set_playback_rate {:.2}: {}", self.speed, code(&set));
    }

    fn start(&mut self) {
        self.go_to_shown_frame();
        self.forget_video();
        log!("media: starting player");
        call("start", self.es.start());
        self.started = true;
        SOUND_WAITS.store(false, Ordering::SeqCst);
        let audio = self.streams[AUDIO].first_pts_ms;
        let video = self.streams[VIDEO].first_pts_ms;
        let clock = self.es.playing_ms().ok();
        log!("media: initial PTS audio {audio} video {video} clock {clock:?}");
        backend::media_started();
        if self.own_sound && !self.streams[AUDIO].configured {
            self.speed = *lock(&OWN_SOUND_SPEED);
            self.catching_up = true;
        }
        if self.speed != 1.0 {
            self.apply_speed();
        }
    }

    /// The sound that the app plays itself starts with the player. The app makes no call while it waits for the sound, so a
    /// thread starts the player after its prepare.
    fn sound_waits(&self) {
        SOUND_WAITS.store(true, Ordering::SeqCst);
        let player = self.player.clone();
        std::thread::spawn(move || {
            let begin = Instant::now();
            while let Some(player) = player.upgrade() {
                let mut state = player.lock();
                state.start_if_requested();
                if state.started || state.paused || state.closed {
                    return;
                }
                if begin.elapsed() > PREPARE_LIMIT {
                    log!("media: the sound does not wait longer for the player");
                    SOUND_WAITS.store(false, Ordering::SeqCst);
                    return;
                }
                drop(state);
                drop(player);
                std::thread::sleep(Duration::from_millis(5));
            }
        });
    }

    /// Keeps a packet until the start position is known. Gives false for a packet that goes to the player.
    fn keep_for_first_frame(&mut self, stream: EsStream, data: Option<&[u8]>, crypto: Option<&Crypto>, pts_us: i64) -> bool {
        let Some(data) = data.filter(|_| stream == EsStream::Video && self.own_sound && !self.prepare_called && !self.replaying) else {
            return false;
        };
        if self.streams[AUDIO].configured {
            return false;
        }
        if self.first_frame.packets.is_empty() {
            let player = self.player.clone();
            std::thread::spawn(move || {
                while let Some(player) = player.upgrade()
                    && player.lock().replay_first_frames()
                {
                    drop(player);
                    std::thread::sleep(Duration::from_millis(5));
                }
            });
        }
        let hdr10_plus = std::mem::take(&mut self.hdr.hdr10_plus);
        self.first_frame.push(first_frame::Packet { pts_us, data: data.to_vec(), crypto: crypto.cloned(), hdr10_plus }, Instant::now());
        let s = &mut self.streams[VIDEO];
        if let Some(picture) = s.format.and_then(|format| video_size(format, clear_part(data, crypto))) {
            s.picture = picture;
        }
        let output = Output { pts_us, size: s.output_size, flags: 0, picture: s.picture };
        s.add_output(stream, output);
        true
    }

    /// Gives the kept packets to the player when the start position is known. Gives false when no packet is left.
    fn replay_first_frames(&mut self) -> bool {
        if self.closed || self.first_frame.packets.is_empty() {
            return false;
        }
        if !self.prepare_called {
            let Some(start_us) = self.first_frame.found(Instant::now()) else { return true };
            let first_us = self.first_frame.packets.front().map_or(start_us, |packet| packet.pts_us);
            self.start_ms = start_us / 1000;
            if start_us > first_us {
                log!("media: the packets start at {} ms and the video at {} ms", first_us / 1000, self.start_ms);
                call("seek", self.es.seek(self.start_ms as u64));
            }
        }
        self.replaying = true;
        while let Some(packet) = self.first_frame.packets.pop_front() {
            self.hdr.hdr10_plus = packet.hdr10_plus.clone();
            let status = self.queue_secure(EsStream::Video, Some(&packet.data), packet.crypto.as_ref(), packet.pts_us);
            // The app can give the key of a packet later.
            if status == 1 || status == drm_code::NO_KEY {
                self.first_frame.packets.push_front(packet);
                break;
            }
            if status < 0 {
                self.signals.fail(status);
            }
        }
        self.replaying = false;
        self.hdr.hdr10_plus.clear();
        !self.first_frame.packets.is_empty()
    }

    /// The app made an AudioTrack for PCM after its video codec, so no audio codec follows.
    pub fn plays_own_sound(&mut self) {
        if self.streams[VIDEO].configured && self.audio_codecs == 0 {
            self.own_sound = true;
        }
    }

    /// Cobalt sometimes makes its AudioTrack for PCM a few milliseconds before its video codec.
    fn track_before_codec(&mut self, track: Option<Instant>) {
        if track.is_some_and(|made| made.elapsed() < TRACK_BEFORE_CODEC) {
            self.plays_own_sound();
        }
    }

    fn set_video(&mut self, video: &VideoConfig) -> Result<()> {
        let info = video.info(&self.streams[VIDEO].config);
        info.map_or_else(no_codec, |info| self.es.set_video(&info))
    }

    /// The player takes a stream after its prepare only as an inactive track, which an activate starts.
    fn add_late_streams(&mut self) {
        if !self.prepared() {
            return;
        }
        if let Some(video) = self.new_video.take() {
            let set = self.set_video(&video);
            let on = if set.is_ok() { self.es.activate(EsStream::Video) } else { Err("not set".to_owned()) };
            log!("media: video added after the prepare: set_video_stream_info {}, activate {}", code(&set), code(&on));
            if on.is_ok() {
                self.signals.ready[VIDEO].store(true, Ordering::SeqCst);
            } else {
                self.signals.fail(error::NO_VIDEO_STREAM);
            }
        }
        if let Some(audio) = self.late_audio.take() {
            let set = audio.info().map_or_else(no_codec, |info| self.es.set_audio(&info));
            let on = if set.is_ok() { self.es.activate(EsStream::Audio) } else { Err("not set".to_owned()) };
            log!("media: audio added after the prepare: set_audio_stream_info {}, activate {}", code(&set), code(&on));
            if on.is_ok() {
                self.audio_info = audio.info();
                self.signals.ready[AUDIO].store(true, Ordering::SeqCst);
            } else {
                self.signals.fail(error::NO_AUDIO_STREAM);
            }
        }
    }

    /// The packets of each stream, if the prepare did not end.
    fn late_prepare(&self) -> Option<String> {
        if self.closed || self.prepared() {
            return None;
        }
        let text = [(EsStream::Video, "video"), (EsStream::Audio, "audio")].map(|(stream, name)| {
            let s = &self.streams[stream as usize];
            let (accepted, ready) = (s.submitted - s.rejected, if self.ready(stream) { "ready" } else { "not ready" });
            format!("{name} {ready}, {accepted} packets to {} ms, {} full, {} rejected", s.last_pts_ms, s.full, s.rejected)
        });
        Some(text.join("; "))
    }

    /// ExoPlayer makes no call while it waits for its first frame, so a thread looks for a late prepare.
    fn watch_prepare(&self) {
        let player = self.player.clone();
        std::thread::spawn(move || {
            std::thread::sleep(PREPARE_LIMIT);
            if let Some(player) = player.upgrade()
                && let Some(packets) = player.lock().late_prepare()
            {
                log!("media: the prepare has no end after {} s: {packets}", PREPARE_LIMIT.as_secs());
            }
        });
    }

    pub fn start_if_requested(&mut self) {
        if self.prepared() && self.start_requested && !self.started && !self.paused {
            self.start();
            log!("media: started, first audio packet at {} ms", self.streams[AUDIO].first_pts_ms);
        }
    }

    /// ExoPlayer releases the codec of a stream that the app turns off, and the other stream then plays alone.
    fn drop_stream(&mut self, stream: EsStream) {
        let off = self.es.deactivate(stream);
        log!("media: stream {} dropped: deactivate {}", stream as i32, code(&off));
        *self.sent(stream) = SentPackets::default();
        self.pending[stream as usize] = None;
        let s = &mut self.streams[stream as usize];
        s.restart();
        s.configured = false;
        s.first_pts_ms = -1;
        s.flushed = false;
        self.signals.waiting_seek[stream as usize].store(false, Ordering::SeqCst);
        self.signals.ready[stream as usize].store(false, Ordering::SeqCst);
    }

    fn resume(&mut self) {
        self.go_to_shown_frame();
        self.forget_video();
        call("resume", self.es.resume());
        log!("media: resumed at {} ms", self.playing_ms());
    }

    /// An Android video codec shows each rendered frame without an audio clock. A paused ExoPlayer renders only the first
    /// frame, so a video-only stream plays the player from its second rendered frame since the configure or the last
    /// flush. `renders` counts the rendered frames of the codec.
    pub fn rendered(&mut self, renders: &mut i32) {
        if self.streams[AUDIO].configured && self.audio_codecs == 0 && self.prepare_called {
            self.drop_stream(EsStream::Audio);
        }
        if self.streams[AUDIO].configured {
            return;
        }
        *renders += 1;
        if *renders < 2 {
            return;
        }
        // The app can show a frame that it chose before the pause. Its AudioTrack then resumes the player.
        if self.own_sound && self.paused && self.paused_at.is_some_and(|at| at.elapsed() < LATE_FRAME) {
            return;
        }
        if self.started && self.paused {
            self.resume();
        }
        self.paused = false;
        self.start_requested = true;
        self.start_if_requested();
    }

    /// The player starts when each stream has a packet, and ExoPlayer can queue video before it configures audio.
    fn ready_to_prepare(&mut self) -> bool {
        let configured = self.streams.iter().filter(|s| s.configured).count() as i32;
        let first = *self.first_queue.get_or_insert_with(Instant::now);
        // The first sound of a software decoder gives the true rate and channels, which the player needs before its prepare.
        if self.software.is_some() && !self.pcm_known && first.elapsed() < Duration::from_secs(2) {
            return false;
        }
        if configured == 2 {
            return true;
        }
        configured == self.codecs && (self.own_sound || first.elapsed() > Duration::from_secs(2))
    }

    /// The seek target of the stream that the codec must go to, or -1. The caller then flushes the codec.
    pub fn take_seek(&mut self, stream: EsStream) -> i64 {
        let k = stream as usize;
        let target = if self.waiting_seek(stream) { self.signals.seek_target[k].take() } else { -1 };
        if target >= 0 {
            self.signals.waiting_seek[k].store(false, Ordering::SeqCst);
            self.streams[k].follows_seek = true;
        }
        target
    }

    /// The app moves the player itself, and each codec then follows with `take_seek`.
    pub fn seek_player(&mut self, ms: i64) {
        self.streams.iter_mut().for_each(|s| s.first_pts_ms = -1);
        self.flush_seek = false;
        self.seek(ms);
    }

    fn seek(&mut self, ms: i64) {
        self.rejoin = Rejoin::default();
        self.sent_audio = SentPackets::default();
        self.sent_video = SentPackets::default();
        self.keeps_video = false;
        self.kept_video_bytes = 0;
        self.dropped_ms = -1;
        self.shown_ms = None;
        self.pending = Default::default();
        self.floor_ms = -1;
        self.seek_wait = None;
        for (i, s) in self.streams.iter_mut().enumerate() {
            if !s.configured {
                continue;
            }
            self.signals.waiting_seek[i].store(true, Ordering::SeqCst);
            self.signals.seek_target[i].set(-1);
            s.last_pts_ms = -1;
            s.eos_sent = false;
            s.flushed = false;
            s.follows_seek = false;
        }
        self.signals.eos.store(false, Ordering::SeqCst);
        self.signals.seek_done.store(false, Ordering::SeqCst);
        self.position_ms = ms;
        log!("media: seek to {ms} ms");
        if let Err(e) = self.es.seek(ms as u64) {
            log!("media: seek -> {e}");
            self.signals.fail(error::SEEK);
        }
    }

    /// ExoPlayer seeks with a flush of each codec. Its audio then starts at the target, but its video starts at the keyframe
    /// before the target. The player decodes the frames before its seek position without a delay, so the position must be
    /// the first audio packet. Gives false when the codec must give the packet again later.
    fn seek_after_flush(&mut self, stream: EsStream, ms: i64) -> bool {
        for stream in [EsStream::Audio, EsStream::Video] {
            self.end_flush_seek(stream);
        }
        let seeking = self.flush_seek && (self.waiting_seek(EsStream::Audio) || self.waiting_seek(EsStream::Video));
        // A flushed stream can have only its end after the flush.
        let ended = [AUDIO, VIDEO].map(|k| self.streams[k].flushed && self.streams[k].eos_sent);
        let audio = &self.streams[AUDIO];
        let audio_comes = stream == EsStream::Video && audio.configured && audio.flushed && !ended[AUDIO] && self.audio_codecs > 0;
        if (seeking || audio_comes) && self.seek_wait.get_or_insert_with(Instant::now).elapsed() < SEEK_AUDIO_WAIT {
            return false;
        }
        for s in &mut self.streams {
            s.first_pts_ms = -1;
            // A flushed stream has no output, or only the end of the stream after the flush.
            if !s.flushed {
                s.clear_outputs();
            }
        }
        self.flush_seek = true;
        self.seek(ms);
        self.keeps_video = true;
        for stream in [EsStream::Audio, EsStream::Video] {
            self.streams[stream as usize].eos_sent = ended[stream as usize];
            self.sent(stream).eos = ended[stream as usize];
        }
        true
    }

    /// A quality switch in ExoPlayer flushes only the video codec, and the audio and its clock continue. The player can only
    /// seek both streams, so it goes to its own position and gets the audio again. The video starts at the keyframe before
    /// that position.
    fn rejoin_video(&mut self, pts_ms: i64) {
        let now = if self.started { self.playing_ms() } else { self.position_ms.max(self.streams[AUDIO].first_pts_ms) };
        let target = now.max(pts_ms);
        let mut sent = std::mem::take(&mut self.sent_audio);
        sent.drop_before(target);
        sent.pending = sent.packets.len();
        sent.eos |= self.streams[AUDIO].eos_sent;
        let (last, eos) = (self.streams[AUDIO].last_pts_ms, self.streams[AUDIO].eos_sent);
        self.streams[VIDEO].first_pts_ms = -1;
        self.streams[VIDEO].clear_outputs();
        self.flush_seek = true;
        self.seek(target);
        self.streams[AUDIO].last_pts_ms = last;
        self.streams[AUDIO].eos_sent = eos;
        log!("media: video from {pts_ms} ms joins {} audio packets", sent.pending);
        self.sent_audio = sent;
        self.floor_ms = target;
        self.rejoin = Rejoin(Some(target));
    }

    fn end_flush_seek(&mut self, stream: EsStream) {
        let k = stream as usize;
        if self.flush_seek && self.waiting_seek(stream) && self.signals.seek_target[k].get() >= 0 {
            self.signals.waiting_seek[k].store(false, Ordering::SeqCst);
            self.signals.seek_target[k].set(-1);
            self.flush_seek = self.waiting_seek(other(stream));
        }
    }

    fn runs(&self) -> bool {
        self.started && !self.paused
    }

    /// The app released an output of the video codec. After a seek it drops the frames before its target. The sound can also
    /// begin long before the target, for example at the start of a segment of YouTube, and the player then waits there.
    pub fn video_released(&mut self, pts_us: i64, render: bool) {
        self.first_frame.released(pts_us, render, Instant::now());
        let ms = pts_us / 1000;
        if !render {
            if !self.runs() {
                self.dropped_ms = self.dropped_ms.max(ms);
            }
            return;
        }
        if !self.keeps_video {
            return;
        }
        if self.starts_long_before(ms) {
            self.shown_ms = Some(ms);
            self.keeps_video = false;
            self.go_to_shown_frame();
        } else {
            self.forget_video();
        }
    }

    /// The player waits, and the app dropped the frames from the start of the player to this point.
    fn starts_long_before(&self, ms: i64) -> bool {
        let start = if self.started { self.position_ms } else { self.streams[AUDIO].first_pts_ms };
        self.dropped_ms >= 0
            && start >= 0
            && ms - start > LATE_TARGET_MS
            && !self.runs()
            && self.streams[AUDIO].configured
            && self.rejoin.0.is_none()
    }

    fn forget_video(&mut self) {
        self.keeps_video = false;
        if !self.sent_video.waiting() && self.shown_ms.is_none() {
            self.sent_video = SentPackets::default();
        }
    }

    /// The player goes to the first frame that the app shows, and gets the packets again. It takes a seek only after its prepare.
    fn go_to_shown_frame(&mut self) {
        if !self.prepared() {
            return;
        }
        let Some(target) = self.shown_ms.take() else { return };
        let mut sent = [EsStream::Audio, EsStream::Video].map(|stream| (stream, std::mem::take(self.sent(stream))));
        let ends = [AUDIO, VIDEO].map(|k| (k, self.streams[k].last_pts_ms, self.streams[k].eos_sent));
        let (keeps, bytes, dropped) = (self.keeps_video, self.kept_video_bytes, self.dropped_ms);
        log!("media: the app needs no frame before {target} ms");
        self.flush_seek = true;
        self.seek(target);
        (self.keeps_video, self.kept_video_bytes, self.dropped_ms) = (keeps, bytes, dropped);
        for (k, last, eos) in ends {
            self.streams[k].last_pts_ms = last;
            self.streams[k].eos_sent = eos;
        }
        for (stream, sent) in &mut sent {
            if *stream == EsStream::Audio {
                sent.drop_before(target);
            }
            sent.pending = sent.packets.len();
            sent.eos = self.streams[*stream as usize].eos_sent;
            *self.sent(*stream) = std::mem::take(sent);
        }
    }

    fn sent(&mut self, stream: EsStream) -> &mut SentPackets {
        match stream {
            EsStream::Audio => &mut self.sent_audio,
            EsStream::Video => &mut self.sent_video,
        }
    }

    fn resend(&mut self) {
        for stream in [EsStream::Audio, EsStream::Video] {
            if !self.sent(stream).waiting() {
                continue;
            }
            self.end_flush_seek(stream);
            if self.waiting_seek(stream) {
                continue;
            }
            let mut sent = std::mem::take(self.sent(stream));
            while sent.pending > 0 {
                let packet = &sent.packets[sent.packets.len() - sent.pending];
                let color = self.hdr.color.as_ref().filter(|_| stream == EsStream::Video);
                let hdr = color.map(|color| (color, &packet.hdr10_plus[..]));
                let (time, crypto) = ((packet.pts, packet.duration), packet.crypto.as_ref());
                if let Sent::Later = submit(&mut *self.es, &mut self.pending[stream as usize], stream, &packet.data, crypto, time, hdr) {
                    break;
                }
                sent.pending -= 1;
            }
            if sent.pending == 0 {
                if std::mem::take(&mut sent.eos) {
                    call("submit_eos_packet", self.es.submit_eos(stream));
                }
                if stream == EsStream::Video && !self.keeps_video {
                    sent = SentPackets::default();
                }
            }
            *self.sent(stream) = sent;
        }
    }

    fn report_progress(&mut self) {
        if !self.started || self.last_report.is_some_and(|at| at.elapsed() < Duration::from_secs(1)) {
            return;
        }
        self.last_report = Some(Instant::now());
        let playing = self.es.playing_ms().unwrap_or(0);
        let frames = self.es.shown_video_frames();
        let (a, v) = (&self.streams[AUDIO], &self.streams[VIDEO]);
        log!(
            "media: progress playing {playing} ms, video {} packets to {} ms ({} full), audio {} packets to {} ms ({} full), shown video frames {} ({})",
            v.submitted,
            v.last_pts_ms,
            v.full,
            a.submitted,
            a.last_pts_ms,
            a.full,
            frames.as_ref().map_or(0, |frames| *frames),
            code(&frames)
        );
    }

    fn feed_allows(&mut self, last: i64) -> bool {
        let clock =
            if self.started { self.playing_ms() } else { self.streams.iter().map(|s| s.first_pts_ms).fold(self.start_ms, i64::max) };
        // A prepared player that waits for the start needs no more packets, but a preparation can need them.
        let running = if self.prepared() { self.runs() } else { true };
        // The app needs the packets until its target, also when the player waits long before it.
        let clock = if running { clock } else { clock.max(self.dropped_ms) };
        self.feed.allows(last, clock, self.speed, running, Instant::now())
    }

    /// The configuration that an app queues before its packets. The buffers between two packets are one configuration.
    pub fn queue_config(&mut self, stream: EsStream, data: &[u8]) {
        let channels = self.pcm.1;
        let s = &mut self.streams[stream as usize];
        if stream == EsStream::Audio && s.format != Some(Format::Aac) {
            return;
        }
        if !std::mem::replace(&mut s.config_open, true) {
            s.config.clear();
        }
        s.config.extend_from_slice(data);
        if stream == EsStream::Audio {
            s.configure_aac(channels);
        }
    }

    /// Gives 0 when the player took the packet, or 1 when the codec must give it again later. `None` ends the stream.
    pub fn queue(&mut self, stream: EsStream, data: Option<&[u8]>, pts_us: i64) -> i32 {
        self.queue_secure(stream, data, None, pts_us)
    }

    /// As `queue`, for a packet that can be encrypted. It also gives a negative code of the DRM service, and the player then
    /// did not take the packet.
    pub fn queue_secure(&mut self, stream: EsStream, data: Option<&[u8]>, crypto: Option<&Crypto>, pts_us: i64) -> i32 {
        let k = stream as usize;
        self.streams[k].config_open = false;
        if self.keep_for_first_frame(stream, data, crypto, pts_us) {
            return 0;
        }
        if !self.replaying && !self.first_frame.packets.is_empty() {
            return 1;
        }
        let mut sound = None;
        if stream == EsStream::Audio
            && self.streams[AUDIO].format.is_some_and(|format| format.software().is_some())
            && let Some(data) = data
        {
            if crypto.is_some() {
                return drm_code::UNAVAILABLE;
            }
            let Some(software) = &mut self.software else { return 1 };
            let DecodedAudio { sample_rate, channels, data } = software.decode(pts_us, data);
            // A decoder can wait for more packets before its first sound.
            if data.is_empty() {
                self.silent_packet();
                return 0;
            }
            let pcm = (*sample_rate as i32, *channels as i32);
            sound = Some((pcm, (data.len() / 4 / *channels as usize) as i64));
            self.know_pcm(pcm);
        }
        self.add_late_streams();
        self.start_if_requested();
        if !self.prepare_called {
            if !self.ready_to_prepare() {
                return 1;
            }
            self.prepare_called = true;
            log!("media: requesting prepare");
            if let Some(video) = self.new_video.take() {
                call("set_video_stream_info", self.set_video(&video));
            }
            if let Err(e) = self.es.prepare_async() {
                log!("media: prepare_async -> {e}");
                self.signals.fail(error::PREPARE);
            }
            self.watch_prepare();
        }
        if self.streams[k].flushed && data.is_some() {
            // A seek waits for a packet of each stream, and a stream without a codec gives none.
            if stream == EsStream::Audio && self.streams[VIDEO].configured && self.codecs <= self.audio_codecs {
                self.drop_stream(EsStream::Video);
            }
            let o = other(stream);
            let other_stream = &self.streams[o as usize];
            // A track change in ExoPlayer flushes only the codec of that track, and the other track has already queued far
            // ahead.
            if self.streams[k].first_pts_ms < 0 && !other_stream.flushed {
                // The stream gave no packet since the start or the last seek, so the player is at the correct position.
                self.streams[k].flushed = false;
            } else if stream == EsStream::Audio
                && self.started
                && other_stream.configured
                && !other_stream.flushed
                && self.ready(o)
                && !self.waiting_seek(o)
            {
                let s = &mut self.streams[k];
                s.flushed = false;
                s.first_pts_ms = -1;
                s.resent_until_ms = s.last_pts_ms;
                if s.eos_sent {
                    // The player takes no more packets of a stream after its end.
                    self.replace_sound();
                }
            } else if stream == EsStream::Video
                && other_stream.configured
                && !other_stream.flushed
                && other_stream.first_pts_ms >= 0
                && self.ready(o)
                && !self.waiting_seek(o)
            {
                self.rejoin_video(pts_us / 1000);
            } else if !self.seek_after_flush(stream, pts_us / 1000) {
                return 1;
            }
        }
        self.end_flush_seek(stream);
        self.go_to_shown_frame();
        self.resend();
        if !self.ready(stream) || self.waiting_seek(stream) || self.sent(stream).waiting() {
            return 1;
        }
        let Some(data) = data else {
            if !self.streams[k].eos_sent {
                call("submit_eos_packet", self.es.submit_eos(stream));
            }
            let s = &mut self.streams[k];
            s.eos_sent = true;
            s.outputs.push_back(Output { pts_us: 0, size: 0, flags: END_OF_STREAM, picture: s.picture });
            return 0;
        };
        let pts_ms = (pts_us / 1000).max(0);
        let mut display_pts = pts_ms;
        let mut duration_ms = self.streams[k].duration_ms;
        if stream == EsStream::Video && self.streams[AUDIO].configured {
            (display_pts, duration_ms) = self.rejoin.timing(pts_ms, duration_ms);
        }
        let header = clear_part(data, crypto);
        let s = &self.streams[k];
        let mut output_size = s.output_size;
        match s.format {
            Some(format @ (Format::Ac3 | Format::Eac3)) => {
                let samples = format::dolby_samples(format, header);
                output_size = s.output_size / 1536 * samples;
                duration_ms = samples as i64 / 48;
            }
            Some(Format::Mp3) => {
                let samples = format::mpeg_audio_samples(header);
                output_size = s.output_size / 1152 * samples;
                duration_ms = samples as i64 * 1000 / s.sample_rate.max(1) as i64;
            }
            Some(Format::Opus) => {
                let samples = format::opus_samples(header);
                output_size = s.output_size / 960 * samples;
                duration_ms = samples as i64 / 48;
            }
            _ => {}
        }
        if let Some(((rate, channels), samples)) = sound {
            output_size = samples as i32 * channels.min(2) * 2;
            duration_ms = samples * 1000 / i64::from(rate.max(1));
        }
        let s = &mut self.streams[k];
        if stream == EsStream::Video
            && let Some(picture) = s.format.and_then(|format| video_size(format, header))
        {
            s.picture = picture;
        }
        let output = Output { pts_us, size: output_size, flags: 0, picture: s.picture };
        if s.resent_until_ms >= 0 {
            // The app can use the codec again for the sound of another language.
            let sound = match &self.software {
                Some(Software { sound: Some((_, _, sound)), .. }) => &sound.data[..],
                _ => data,
            };
            let resent = pts_ms <= s.resent_until_ms;
            if resent && self.sent_audio.packets.iter().any(|packet| packet.pts == pts_ms && packet.data.ends_with(sound)) {
                let s = &mut self.streams[k];
                if s.first_pts_ms < 0 {
                    s.first_pts_ms = pts_ms;
                }
                s.add_output(stream, output);
                return 0;
            }
            if resent {
                self.replace_sound();
            }
        }
        let s = &mut self.streams[k];
        s.resent_until_ms = -1;
        let last = s.last_pts_ms;
        if !self.feed_allows(last) {
            return 1;
        }
        let s = &self.streams[k];
        let packet = match s.format {
            Some(Format::Aac) if !format::has_adts_header(header, data.len()) => {
                format::adts_packet(&s.adts, data, &mut self.packet);
                &self.packet[..]
            }
            Some(format) if stream == EsStream::Video => format::video_packet(format, &s.config, data, &mut self.packet),
            _ => match &self.software {
                Some(Software { sound: Some((_, _, sound)), .. }) if stream == EsStream::Audio => &sound.data,
                _ => data,
            },
        };
        let hdr = match &self.hdr.color {
            Some(color) if stream == EsStream::Video => Some((color, &self.hdr.hdr10_plus[..])),
            _ => None,
        };
        let duration = duration_ms.max(0);
        let crypto = crypto.map(|crypto| crypto.with_header(packet.len() - data.len()));
        let status = submit(&mut *self.es, &mut self.pending[k], stream, packet, crypto.as_ref(), (display_pts, duration), hdr);
        if stream == EsStream::Video && (self.keeps_video || self.shown_ms.is_some()) && matches!(status, Sent::Accepted) {
            self.kept_video_bytes += packet.len();
            let (data, hdr10_plus) = (packet.to_vec(), self.hdr.hdr10_plus.clone());
            self.sent_video.packets.push_back(SentPacket { pts: display_pts, duration, data, crypto: crypto.clone(), hdr10_plus });
        }
        if stream == EsStream::Video && !matches!(status, Sent::Later) {
            self.hdr.hdr10_plus.clear();
        }
        if stream == EsStream::Audio && matches!(status, Sent::Accepted) {
            let sent = SentPacket { pts: pts_ms, duration, data: packet.to_vec(), crypto, hdr10_plus: Vec::new() };
            self.sent_audio.push(self.position_ms, sent);
        }
        if self.keeps_video && self.kept_video_bytes > KEPT_VIDEO_BYTES {
            self.forget_video();
        }
        self.report_progress();
        let s = &mut self.streams[k];
        match status {
            Sent::Later => {
                s.full += 1;
                // A full player that waits takes no packet until it goes on.
                if self.keeps_video && self.starts_long_before(self.dropped_ms) {
                    self.shown_ms = Some(self.dropped_ms);
                    self.go_to_shown_frame();
                }
                return 1;
            }
            Sent::Locked(code) => {
                if s.locked < 5 {
                    s.locked += 1;
                    log!("media: the decryption of stream {k} at {pts_ms} ms gives the code {code}");
                }
                return code;
            }
            _ => {}
        }
        s.submitted += 1;
        s.last_pts_ms = pts_ms;
        if let Sent::Failed(e) = &status {
            s.rejected += 1;
            if s.rejected <= 5 {
                log!("media: submit of stream {k} at {} ms answered {e}", pts_us / 1000);
            }
        }
        if s.first_pts_ms < 0 {
            s.first_pts_ms = pts_ms;
        }
        if s.outputs.len() >= MAX_OUTPUTS {
            s.outputs.pop_front();
        }
        if !self.replaying {
            s.add_output(stream, output);
        }
        0
    }

    /// The hardware player decodes and shows the frames. ExoPlayer gets one empty output buffer for each accepted packet,
    /// with its timestamp.
    pub fn dequeue(&mut self, stream: EsStream) -> Option<Output> {
        self.start_if_requested();
        self.resend();
        let output = self.streams[stream as usize].take_output(stream)?;
        if stream == EsStream::Audio {
            self.speed_decoded += output.size as i64;
        } else {
            self.frame_taken(output.pts_us);
        }
        Some(output)
    }

    /// The app got an output of the video codec.
    pub fn frame_taken(&mut self, pts_us: i64) {
        if self.own_sound && !self.prepare_called {
            self.first_frame.taken(pts_us, Instant::now());
        }
    }

    pub fn flush(&mut self, stream: EsStream) {
        self.rejoin = Rejoin::default();
        self.streams[stream as usize].clear_outputs();
        if stream == EsStream::Audio {
            self.speed_window_decoded = self.speed_decoded;
            self.speed_window_written = self.speed_written;
            self.speed_candidate = 0.0;
        }
        self.mark_flushed(stream);
    }

    pub fn mark_flushed(&mut self, stream: EsStream) {
        let own_seek = self.waiting_seek(stream) && !self.flush_seek;
        self.pending[stream as usize] = None;
        if stream == EsStream::Audio {
            self.forget_sound();
        } else {
            self.first_frame = FirstFrame::default();
        }
        let s = &mut self.streams[stream as usize];
        s.flushed = !std::mem::take(&mut s.follows_seek) && !own_seek;
        self.seek_wait = None;
        if self.streams.iter().all(|s| s.flushed || !s.configured) {
            self.streams.iter_mut().for_each(|s| s.eos_sent = false);
        }
    }

    /// A video codec that outputs to a surface that is not on the display (the DummySurface of ExoPlayer) shows nothing,
    /// as on Android.
    pub fn set_visible(&mut self, visible: bool) {
        if self.closed || self.hidden != visible {
            return;
        }
        self.hidden = !visible;
        if self.hidden {
            HIDDEN_PLAYERS.fetch_add(1, Ordering::SeqCst);
        } else {
            HIDDEN_PLAYERS.fetch_sub(1, Ordering::SeqCst);
        }
        let set = self.es.set_visible(visible);
        log!("media: set_display_visible {}: {}", visible as i32, code(&set));
        backend::composite();
    }

    /// The bits: 1 prepared, 2 end of stream, 4 error, 8 seek done since the last call.
    pub fn player_state(&mut self) -> i32 {
        self.add_late_streams();
        if self.prepared() && self.start_requested && !self.started {
            self.start();
            log!("media: started");
        }
        let signals = &self.signals;
        (signals.prepared.load(Ordering::SeqCst) as i32)
            | (signals.eos.load(Ordering::SeqCst) as i32) << 1
            | ((signals.error.load(Ordering::SeqCst) != 0) as i32) << 2
            | (signals.seek_done.swap(false, Ordering::SeqCst) as i32) << 3
    }

    pub fn playing_ms(&mut self) -> i64 {
        if self.started
            && let Ok(ms) = self.es.playing_ms()
        {
            // The player starts again a little before the position that the AudioTrack already reported.
            self.position_ms = (ms as i64).max(self.floor_ms);
            let first = self.streams[AUDIO].first_pts_ms;
            if !self.audio_reached && first >= 0 && self.position_ms >= first {
                self.audio_reached = true;
                log!("media: reached first audio {first} at {ms} ms");
            }
        }
        self.position_ms
    }

    pub fn set_speed(&mut self, speed: f64) {
        if self.closed {
            return;
        }
        if self.speed_base_ms >= 0 {
            let now = self.playing_ms();
            self.speed_out_ms += (now - self.speed_media_ms) as f64 / self.speed;
            self.speed_media_ms = now;
        }
        self.speed = speed;
        log!("media: speed {speed:.2}");
        if self.started {
            self.apply_speed();
        }
    }

    pub fn audio_released(&mut self) {
        self.audio_thread = Some(std::thread::current().id());
    }

    /// The app wants to show the frame at the time `at_us` of the monotonic clock. The speed of ExoPlayer comes from its
    /// AudioTrack.
    pub fn frame_released(&mut self, pts_us: i64, at_us: i64) {
        let video_only = !self.streams[AUDIO].configured;
        if self.closed || !(video_only || self.buffered_track) {
            return;
        }
        let Some(speed) = self.pace.frame(pts_us, at_us) else { return };
        if speed != self.speed {
            self.set_speed(speed);
            self.catching_up = video_only;
            if self.own_sound {
                *lock(&OWN_SOUND_SPEED) = speed;
            }
        }
        // The clock of the AudioTrack follows the player, but without a stream for the sound the player must follow the app.
        if self.catching_up && self.started && !self.paused {
            let wanted_us = pts_us + ((monotonic_us() - at_us) as f64 * self.speed) as i64;
            let behind = wanted_us / 1000 - self.playing_ms();
            let step = pace::catch_up(self.speed, behind);
            self.catching_up = step.is_some();
            log!("media: {behind} ms behind the app: {step:?}");
            if let Some(CatchUp::Hold(ms)) = step {
                SOUND_HOLD.store(ms as i32, Ordering::SeqCst);
            }
            let rate = if let Some(CatchUp::Rate(rate)) = step { rate } else { self.speed.min(MAX_RATE) };
            call("set_playback_rate", self.es.set_rate(rate));
        }
    }

    /// ExoPlayer below API 23 changes the speed only in its Sonic processor, so the speed is the ratio of decoded audio to
    /// the PCM that reaches the AudioTrack.
    pub fn track_written(&mut self, bytes: i64, bytes_per_second: i64, track_rate: f64) {
        if self.closed {
            return;
        }
        self.buffered_track = self.audio_thread.is_some_and(|thread| thread != std::thread::current().id());
        if self.buffered_track {
            return;
        }
        self.speed_written += bytes;
        let window = self.speed_written - self.speed_window_written;
        if window < bytes_per_second {
            return;
        }
        let ratio = (self.speed_decoded - self.speed_window_decoded) as f64 / window as f64;
        let candidate = (ratio * track_rate * 20.0).round() / 20.0;
        self.speed_window_written = self.speed_written;
        self.speed_window_decoded = self.speed_decoded;
        if (0.25..=4.0).contains(&candidate) && candidate == self.speed_candidate && candidate != self.speed {
            self.set_speed(candidate);
        }
        self.speed_candidate = candidate;
    }

    pub fn set_gain(&mut self, gain: f32) {
        if !es::TV || self.closed || backend::muted() {
            return;
        }
        let volume = (gain.clamp(0.0, 1.0) * 100.0).round() as u32;
        if volume != self.volume && self.es.set_volume(volume).is_ok() {
            self.volume = volume;
        }
    }

    // ExoPlayer can briefly play a paused AudioTrack while tearing down its
    // video behind Home. A second pause or release cancels the pending play.
    fn track_play(&mut self, play: bool, hidden: bool) -> bool {
        self.deferred = play && hidden && self.started && self.paused && self.streams[VIDEO].configured && !self.closed;
        if !self.deferred {
            self.play(play);
        }
        self.deferred
    }

    fn resume_deferred(&mut self) {
        if self.deferred {
            self.play(true);
        }
    }

    pub fn play(&mut self, play: bool) {
        self.deferred = false;
        if self.closed {
            return;
        }
        if play {
            if !self.start_requested {
                log!("media: play requested");
            }
            if self.own_sound && !self.started && !self.streams[AUDIO].configured {
                self.sound_waits();
            }
            self.start_requested = true;
            if self.started && self.paused {
                self.resume();
            } else if self.prepared() && !self.started {
                self.start();
                log!("media: started");
            }
            self.paused = false;
        } else if !self.paused {
            self.paused = true;
            self.paused_at = Some(Instant::now());
            SOUND_WAITS.store(false, Ordering::SeqCst);
            if self.started {
                call("pause", self.es.pause());
                log!("media: paused at {} ms", self.playing_ms());
            } else {
                self.start_requested = false;
            }
        }
    }
}

/// The last speed of the sound that the app plays itself. A new player starts with it, for example after a seek.
static OWN_SOUND_SPEED: Mutex<f64> = Mutex::new(1.0);

/// The sound that the app plays itself waits for the start of the player.
static SOUND_WAITS: AtomicBool = AtomicBool::new(false);

/// The time of the newest AudioTrack for PCM that found no video codec.
static PCM_TRACK: Mutex<Option<Instant>> = Mutex::new(None);
// Much longer than the measured time, for a slower TV.
const TRACK_BEFORE_CODEC: Duration = Duration::from_millis(500);

pub fn pcm_track_made() {
    *lock(&PCM_TRACK) = Some(Instant::now());
}

#[unsafe(no_mangle)]
extern "C" fn atltv_player_sound_waits() -> bool {
    SOUND_WAITS.load(Ordering::SeqCst)
}

/// The time for which the sound that the app plays itself must wait for the player.
static SOUND_HOLD: AtomicI32 = AtomicI32::new(0);

#[unsafe(no_mangle)]
extern "C" fn atltv_player_take_sound_hold() -> i32 {
    SOUND_HOLD.swap(0, Ordering::SeqCst)
}

/// The clock of `System.nanoTime`.
fn monotonic_us() -> i64 {
    let mut time = libc::timespec { tv_sec: 0, tv_nsec: 0 };
    // SAFETY: the call writes only to `time`.
    unsafe { libc::clock_gettime(libc::CLOCK_MONOTONIC, &mut time) };
    time.tv_sec as i64 * 1_000_000 + time.tv_nsec as i64 / 1000
}

#[cfg(test)]
mod tests {
    use tizenforge_system_drm::Subsample;

    use super::*;
    use crate::drm::tests::recorder;

    #[test]
    fn the_feed_stops_ahead_of_the_clock_but_not_of_a_stalled_clock() {
        let mut feed = Feed::default();
        let start = Instant::now();
        let at = |ms| start + Duration::from_millis(ms);
        assert!(feed.allows(-1, 0, 1.0, true, at(0)));
        assert!(feed.allows(5000, 0, 1.0, true, at(10)));
        assert!(!feed.allows(5001, 0, 1.0, true, at(10)));
        assert!(feed.allows(10_000, 0, 2.0, true, at(10)));
        assert!(!feed.allows(9000, 100, 1.0, true, at(490)));
        assert!(!feed.allows(9000, 100, 1.0, true, at(980)));
        assert!(feed.allows(9000, 100, 1.0, true, at(990)));
        // A paused clock keeps the limit.
        assert!(!feed.allows(9000, 100, 1.0, false, at(5000)));
    }

    #[test]
    fn a_rejoined_video_passes_the_frames_before_its_target() {
        let mut rejoin = Rejoin(Some(45_994));
        assert_eq!(rejoin.timing(41_233, 16), (45_696, 1));
        assert_eq!(rejoin.timing(45_993, 16), (45_993, 1));
        assert_eq!(rejoin.timing(45_994, 16), (45_994, 16));
        assert_eq!(rejoin.timing(41_233, 16), (41_233, 16));
    }

    fn video_output(pts_us: i64) -> Output {
        Output { pts_us, size: 1, flags: 0, picture: (1280, 720) }
    }

    #[test]
    fn the_outputs_come_in_presentation_order() {
        let mut s = Stream { submitted: 100, ..Stream::default() };
        for pts in [0, 4, 2, 1, 3, 8, 6, 5, 7] {
            s.add_output(EsStream::Video, video_output(pts));
        }
        assert_eq!(s.reorder_depth, 2);
        let mut order = Vec::new();
        while let Some(output) = s.take_output(EsStream::Video) {
            order.push(output.pts_us);
        }
        // The last frames wait for packets that can come before them.
        assert_eq!(order, [0, 1, 2, 3, 4, 5, 6]);
        s.eos_sent = true;
        assert_eq!(s.take_output(EsStream::Video).map(|o| o.pts_us), Some(7));
    }

    fn player() -> Arc<Player> {
        let signals = Arc::new(Signals::new());
        let es = Box::new(es::Fake::new(signals.clone()));
        Player::new(es, signals)
    }

    #[test]
    fn only_a_stream_without_any_sound_gives_an_error() {
        let player = player();
        let mut s = player.lock();
        s.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2);
        for _ in 1..SILENT_LIMIT {
            s.silent_packet();
        }
        assert_eq!(player.error(), 0);
        s.silent_packet();
        assert_eq!(player.error(), error::NO_SOUND);
        player.signals.error.store(0, Ordering::SeqCst);
        s.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2);
        s.know_pcm((44100, 2));
        for _ in 0..2 * SILENT_LIMIT {
            s.silent_packet();
        }
        assert_eq!(player.error(), 0);
    }

    #[test]
    fn a_late_prepare_gives_its_packets() {
        let player = player();
        let mut s = player.lock();
        s.codecs = 2;
        s.configure_video(Format::H264, &[]);
        s.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2);
        assert_eq!(s.queue(EsStream::Video, Some(&[0, 0, 0, 1, 0x65]), 0), 0);
        let text = s.late_prepare().unwrap();
        assert_eq!(text, "video ready, 1 packets to 0 ms, 0 full, 0 rejected; audio ready, 0 packets to -1 ms, 0 full, 0 rejected");
        s.closed = true;
        assert_eq!(s.late_prepare(), None);
    }

    #[test]
    fn a_prepare_that_ends_is_not_late() {
        let player = player();
        let mut s = player.lock();
        s.codecs = 2;
        s.configure_video(Format::H264, &[]);
        s.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2);
        assert_eq!(s.queue(EsStream::Video, Some(&[0, 0, 0, 1, 0x65]), 0), 0);
        assert_eq!(s.queue(EsStream::Audio, Some(&[1, 2, 3]), 0), 0);
        assert_eq!(s.late_prepare(), None);
    }

    #[test]
    fn hidden_track_resume_is_cancelled_by_a_second_pause() {
        let player = player();
        let mut s = player.lock();
        s.started = true;
        s.paused = true;
        s.streams[VIDEO].configured = true;
        assert!(s.track_play(true, true));
        assert!(s.paused);
        assert!(!s.track_play(false, true));
        s.resume_deferred();
        assert!(s.paused);
        assert!(s.track_play(true, true));
        s.resume_deferred();
        assert!(!s.paused);
        s.paused = true;
        s.streams[VIDEO].configured = false;
        assert!(!s.track_play(true, true));
        assert!(!s.paused);
    }

    #[test]
    fn the_fake_player_prepares_plays_and_seeks() {
        let player = player();
        let mut state = player.lock();
        state.codecs = 2;
        state.set_video_format(1280, 720, 25.0);
        state.configure_video(Format::H264, &[0, 0, 0, 1, 0x67]);
        state.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2);
        state.start_requested = true;
        assert_eq!(state.queue(EsStream::Video, Some(&[0, 0, 1, 0x65]), 0), 0);
        assert_eq!(state.player_state() & 1, 0);
        assert_eq!(state.queue(EsStream::Audio, Some(&[1, 2]), 0), 0);
        assert_eq!(state.player_state() & 1, 1);
        assert!(state.started);
        assert_eq!(state.dequeue(EsStream::Audio), Some(Output { pts_us: 0, size: 4096, flags: 0, picture: (0, 0) }));
        // The fake player takes packets up to 2 s ahead of its clock.
        assert_eq!(state.queue(EsStream::Audio, Some(&[1, 2]), 3_000_000), 1);
        state.seek_player(10_000);
        assert_eq!(state.take_seek(EsStream::Video), 10_000);
        assert_eq!(state.take_seek(EsStream::Audio), 10_000);
        flush_both(&mut state);
        assert_eq!(state.player_state() & 8, 8);
        assert_eq!(state.queue(EsStream::Audio, Some(&[1, 2]), 10_000_000), 0);
        assert_eq!(state.queue(EsStream::Video, Some(&[0, 0, 1, 0x65]), 10_000_000), 0);
        assert!(state.playing_ms() >= 10_000);
        assert_eq!(state.queue(EsStream::Audio, None, 0), 0);
        assert_eq!(state.queue(EsStream::Video, None, 0), 0);
        assert_eq!(state.player_state() & 2, 0);
        state.playing_ms();
        assert_eq!(state.player_state() & 2, 2);
    }

    #[test]
    fn a_video_flush_keeps_the_audio_and_the_clock() {
        let player = player();
        let mut state = player.lock();
        state.codecs = 2;
        state.set_video_format(1280, 720, 25.0);
        state.configure_video(Format::H264, &[]);
        state.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2);
        state.start_requested = true;
        state.queue(EsStream::Video, Some(&[1]), 0);
        for pts in (0..=1500).step_by(100) {
            assert_eq!(state.queue(EsStream::Audio, Some(&[1]), pts * 1000), 0);
        }
        state.queue(EsStream::Video, Some(&[1]), 1_000_000);
        std::thread::sleep(Duration::from_millis(250));
        let before = state.playing_ms();
        assert!(before >= 250);
        let outputs = state.streams[AUDIO].outputs.len();
        state.flush(EsStream::Video);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 0), 0);
        assert!(state.rejoin.0.is_some_and(|target| target >= before));
        assert!(!state.sent_audio.waiting());
        assert!(state.playing_ms() >= before);
        let audio = &state.streams[AUDIO];
        assert_eq!((audio.first_pts_ms, audio.last_pts_ms, audio.outputs.len()), (0, 1500, outputs));
        // The clock runs without a new audio packet.
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 1_000_000), 0);
        std::thread::sleep(Duration::from_millis(50));
        assert!(state.playing_ms() >= before + 50);
    }

    fn playing_player() -> Arc<Player> {
        let player = player();
        let mut state = player.lock();
        state.codecs = 2;
        state.audio_codecs = 1;
        state.set_video_format(1280, 720, 25.0);
        state.configure_video(Format::H264, &[]);
        state.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2);
        state.start_requested = true;
        state.queue(EsStream::Video, Some(&[1]), 0);
        state.queue(EsStream::Audio, Some(&[1]), 0);
        drop(state);
        player
    }

    fn flush_both(state: &mut State) {
        state.flush(EsStream::Video);
        state.flush(EsStream::Audio);
    }

    #[test]
    fn a_seek_of_both_codecs_goes_to_the_first_audio_packet() {
        let player = playing_player();
        let mut state = player.lock();
        flush_both(&mut state);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 10_000_000), 1);
        assert_eq!(state.queue(EsStream::Audio, Some(&[2]), 14_000_000), 0);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 10_000_000), 0);
        assert_eq!(state.playing_ms(), 14_000);
        assert_eq!(state.streams[VIDEO].first_pts_ms, 10_000);

        // The next seek can come before the video packet of the last one.
        flush_both(&mut state);
        assert_eq!(state.queue(EsStream::Audio, Some(&[2]), 23_000_000), 0);
        flush_both(&mut state);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 30_000_000), 1);
        assert_eq!(state.queue(EsStream::Audio, Some(&[2]), 31_000_000), 0);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 30_000_000), 0);
        assert_eq!(state.playing_ms(), 31_000);
    }

    #[test]
    fn a_flush_during_the_prepare_seeks_at_once() {
        let player = failing_player(&["prepared"]);
        let mut state = player.lock();
        state.codecs = 1;
        state.own_sound = true;
        state.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2);
        assert_eq!(state.queue(EsStream::Audio, Some(&[1]), 0), 0);
        state.flush(EsStream::Audio);
        assert_eq!(state.queue(EsStream::Audio, Some(&[2]), 10_000_000), 0);
        assert_eq!(state.position_ms, 10_000);
    }

    #[test]
    fn a_seek_with_packets_from_long_before_the_target_goes_to_the_first_shown_frame() {
        let player = playing_player();
        let mut state = player.lock();
        state.play(false);
        flush_both(&mut state);
        let queue = |state: &mut State, ms: i64| {
            [EsStream::Audio, EsStream::Video].iter().all(|&stream| state.queue(stream, Some(&[2]), ms * 1000) == 0)
        };
        // The app drops the frames before its target. It needs the packets after them, but the player waits and gets full.
        for ms in (40_000..46_900).step_by(100) {
            assert!((0..3).any(|_| queue(&mut state, ms)), "{ms} ms");
            state.video_released(ms * 1000, false);
        }
        assert!((0..3).any(|_| queue(&mut state, 46_900)));
        state.video_released(46_900_000, true);
        assert_eq!(state.playing_ms(), 46_900);
        assert!((0..3).any(|_| queue(&mut state, 47_000)));
        assert!(!state.sent_audio.waiting() && !state.sent_video.waiting());
        assert!(state.sent_video.packets.is_empty());
        state.play(true);
        assert!((46_900..47_500).contains(&state.playing_ms()));
    }

    #[test]
    fn a_seek_from_the_key_frame_before_the_target_keeps_its_position() {
        let player = playing_player();
        let mut state = player.lock();
        state.play(false);
        flush_both(&mut state);
        assert_eq!(state.queue(EsStream::Audio, Some(&[2]), 14_000_000), 0);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 10_000_000), 0);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 14_010_000), 0);
        state.video_released(10_000_000, false);
        state.video_released(14_010_000, true);
        assert_eq!(state.playing_ms(), 14_000);
        assert!(state.sent_video.packets.is_empty());
    }

    #[test]
    fn a_track_change_before_the_first_packet_of_a_seek_keeps_the_position() {
        let player = playing_player();
        let mut state = player.lock();
        flush_both(&mut state);
        assert_eq!(state.queue(EsStream::Audio, Some(&[2]), 14_000_000), 0);
        state.flush(EsStream::Video);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 10_000_000), 0);
        assert_eq!(state.playing_ms(), 14_000);
    }

    #[test]
    fn a_new_audio_codec_after_the_end_of_the_first_also_ends() {
        let player = playing_player();
        let mut state = player.lock();
        assert_eq!(state.queue(EsStream::Audio, None, 0), 0);
        while state.dequeue(EsStream::Audio).is_some() {}
        state.configure_audio(Format::Ac3, &[], 48_000, 2);
        assert_eq!(state.queue(EsStream::Audio, Some(&[2]), 40_000), 0);
        assert_eq!(state.queue(EsStream::Audio, None, 0), 0);
        let last = std::iter::from_fn(|| state.dequeue(EsStream::Audio)).last();
        assert_eq!(last.map(|output| output.flags), Some(END_OF_STREAM));
    }

    #[test]
    fn a_codec_that_plays_another_language_replaces_the_sound() {
        let player = playing_player();
        let mut state = player.lock();
        assert_eq!(state.queue(EsStream::Audio, Some(&[1]), 1_000_000), 0);
        state.flush(EsStream::Audio);
        // The same packet comes again, and the player already has it.
        assert_eq!(state.queue(EsStream::Audio, Some(&[1]), 0), 0);
        assert_eq!(state.sent_audio.packets.len(), 2);
        state.flush(EsStream::Audio);
        assert_eq!(state.queue(EsStream::Audio, Some(&[7]), 0), 0);
        assert_eq!(state.sent_audio.packets.len(), 1);
        assert_eq!(state.streams[AUDIO].last_pts_ms, 0);
        assert_eq!(player.error(), 0);
    }

    #[test]
    fn a_new_sound_after_the_video_codec_left_plays_alone() {
        let player = playing_player();
        let mut state = player.lock();
        state.codecs = 1;
        flush_both(&mut state);
        assert_eq!(state.queue(EsStream::Audio, Some(&[2]), 5_000_000), 0);
        assert!(!state.streams[VIDEO].configured);
        assert!(!state.waiting_seek(EsStream::Audio));
        assert_eq!(state.playing_ms(), 5_000);
    }

    #[test]
    fn a_stream_that_only_ends_after_a_seek_stays_at_its_end() {
        let player = playing_player();
        let mut state = player.lock();
        flush_both(&mut state);
        assert_eq!(state.queue(EsStream::Audio, None, 0), 0);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 20_000_000), 0);
        assert_eq!(state.playing_ms(), 20_000);
        assert!(state.streams[AUDIO].eos_sent);
        assert_eq!(state.queue(EsStream::Video, None, 0), 0);
        let end = |state: &mut State, stream| std::iter::from_fn(|| state.dequeue(stream)).filter(|output| output.flags != 0).count();
        assert_eq!((end(&mut state, EsStream::Audio), end(&mut state, EsStream::Video)), (1, 1));
    }

    #[test]
    fn a_seek_without_audio_packets_goes_to_the_video() {
        let player = playing_player();
        let mut state = player.lock();
        flush_both(&mut state);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 10_000_000), 1);
        assert_eq!(state.queue(EsStream::Audio, None, 0), 0);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 10_000_000), 0);
        assert_eq!(state.playing_ms(), 10_000);
        assert!(state.streams[AUDIO].eos_sent);
        assert_eq!(state.dequeue(EsStream::Audio).map(|output| output.flags), Some(END_OF_STREAM));
        // Only the next call that feeds the player gives it the end of the audio again.
        state.queue(EsStream::Video, Some(&[2]), 10_040_000);
        assert!(!state.sent_audio.waiting());

        flush_both(&mut state);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 20_000_000), 1);
        state.seek_wait = Instant::now().checked_sub(SEEK_AUDIO_WAIT);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 20_000_000), 0);
        assert_eq!(state.playing_ms(), 20_000);
    }

    #[test]
    fn a_track_speed_change_shows_in_the_decoded_audio() {
        let player = player();
        let mut state = player.lock();
        for _ in 0..2 {
            state.speed_decoded += 200_000;
            state.track_written(100_000, 100_000, 1.0);
        }
        assert_eq!(state.speed, 2.0);
    }

    #[test]
    fn a_player_for_an_app_with_its_own_sound_prepares_at_once() {
        let player = player();
        let mut state = player.lock();
        state.codecs = 1;
        state.set_video_format(1280, 720, 25.0);
        state.configure_video(Format::H264, &[]);
        assert!(!state.ready_to_prepare());
        state.plays_own_sound();
        assert!(state.ready_to_prepare());
    }

    #[test]
    fn a_track_shortly_before_the_video_codec_is_the_sound_of_the_app() {
        let player = player();
        let mut state = player.lock();
        state.codecs = 1;
        state.set_video_format(1280, 720, 25.0);
        state.configure_video(Format::H264, &[]);
        state.track_before_codec(None);
        state.track_before_codec(Instant::now().checked_sub(Duration::from_secs(1)));
        assert!(!state.ready_to_prepare());
        state.track_before_codec(Some(Instant::now()));
        assert!(state.ready_to_prepare());
    }

    #[test]
    fn a_video_with_own_sound_starts_at_the_first_kept_frame() {
        let player = player();
        let mut state = player.lock();
        state.codecs = 1;
        state.set_video_format(1280, 720, 25.0);
        state.configure_video(Format::H264, &[]);
        state.plays_own_sound();
        for n in 0..20 {
            assert_eq!(state.queue(EsStream::Video, Some(&[1]), n * 40_000), 0);
        }
        assert!(!state.prepare_called);
        let now = Instant::now();
        state.first_frame.taken(0, now);
        state.first_frame.released(0, false, now);
        state.first_frame.released(400_000, true, now);
        while state.replay_first_frames() {}
        assert!(state.prepare_called);
        assert_eq!(state.start_ms, 400);
        assert_eq!(state.streams[VIDEO].submitted, 20);
        assert_eq!(state.streams[VIDEO].outputs.len(), 20);
        state.play(true);
        assert!(state.started);
        assert!((400..500).contains(&state.playing_ms()));
        let mut renders = 5;
        state.play(false);
        state.rendered(&mut renders);
        assert!(state.paused);
    }

    #[test]
    fn a_track_in_another_thread_gives_no_speed() {
        let player = player();
        let other = player.clone();
        std::thread::spawn(move || other.lock().audio_released()).join().unwrap();
        let mut state = player.lock();
        state.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2);
        for _ in 0..4 {
            state.speed_decoded += 120_000;
            state.track_written(100_000, 100_000, 1.0);
        }
        assert_eq!(state.speed, 1.0);
        for n in 0..60 {
            state.frame_released(n * 60_000, 1_000_000 + n * 40_000);
        }
        assert_eq!(state.speed, 1.5);
        assert!(!state.catching_up);
    }

    fn failing_player(fails: &'static [&'static str]) -> Arc<Player> {
        let signals = Arc::new(Signals::new());
        let mut es = es::Fake::new(signals.clone());
        es.fails = fails;
        Player::new(Box::new(es), signals)
    }

    #[test]
    fn a_call_that_fails_gives_the_app_an_error() {
        let start = |state: &mut State| {
            state.codecs = 2;
            state.configure_video(Format::H264, &[]);
            state.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2);
            state.queue(EsStream::Video, Some(&[1]), 0);
            state.queue(EsStream::Audio, Some(&[1]), 0);
        };
        let player = failing_player(&["prepare_async"]);
        start(&mut player.lock());
        assert_eq!(player.error(), error::PREPARE);
        let player = failing_player(&["seek"]);
        start(&mut player.lock());
        assert_eq!(player.error(), 0);
        player.lock().seek(1000);
        assert_eq!(player.error(), error::SEEK);
        let player = failing_player(&["switch_audio", "seek"]);
        start(&mut player.lock());
        player.lock().configure_audio(Format::Ac3, &[], 48_000, 2);
        player.lock().seek(1000);
        // The first error is the reason of the next ones.
        assert_eq!(player.error(), error::NO_AUDIO_STREAM);
    }

    #[test]
    fn a_late_stream_that_fails_gives_the_app_an_error() {
        for (stream, code) in [(EsStream::Audio, error::NO_AUDIO_STREAM), (EsStream::Video, error::NO_VIDEO_STREAM)] {
            let player = failing_player(&["activate"]);
            let mut state = player.lock();
            state.codecs = 1;
            state.own_sound = true;
            let configure = |state: &mut State, stream| match stream {
                EsStream::Video => state.configure_video(Format::H264, &[]),
                EsStream::Audio => state.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2),
            };
            configure(&mut state, other(stream));
            state.replaying = true;
            assert_eq!(state.queue(other(stream), Some(&[1]), 0), 0);
            assert!(state.prepared());
            configure(&mut state, stream);
            assert_eq!(player.error(), code);
        }
    }

    #[test]
    fn a_flush_of_the_sound_after_its_end_takes_new_packets() {
        let player = playing_player();
        let mut state = player.lock();
        assert_eq!(state.queue(EsStream::Audio, None, 0), 0);
        state.flush(EsStream::Audio);
        assert_eq!(state.queue(EsStream::Audio, Some(&[2]), 40_000), 0);
        assert_eq!(state.streams[AUDIO].rejected, 0);
        assert_eq!(state.queue(EsStream::Audio, None, 0), 0);
        let last = std::iter::from_fn(|| state.dequeue(EsStream::Audio)).last();
        assert_eq!(last.map(|output| output.flags), Some(END_OF_STREAM));
    }

    #[test]
    fn a_new_codec_does_not_give_the_outputs_of_the_last_one() {
        let player = playing_player();
        let mut state = player.lock();
        assert_eq!(state.streams[VIDEO].outputs.len(), 1);
        state.queue(EsStream::Video, None, 0);
        state.configure_video(Format::Vp9, &[]);
        assert_eq!(state.dequeue(EsStream::Video), None);
        assert_eq!(state.queue(EsStream::Video, Some(&[1]), 40_000), 0);
        assert_eq!(state.streams[VIDEO].rejected, 0);
        state.streams[AUDIO].resent_until_ms = 5000;
        state.configure_audio(Format::Ac3, &[], 48_000, 2);
        assert_eq!(state.dequeue(EsStream::Audio), None);
        assert_eq!(state.streams[AUDIO].resent_until_ms, -1);
    }

    fn protected_player() -> Arc<Player> {
        let player = player();
        let mut state = player.lock();
        state.codecs = 2;
        state.audio_codecs = 1;
        state.set_secure();
        state.set_video_format(1280, 720, 25.0);
        state.configure_video(Format::H264, &[]);
        state.configure_audio(Format::Aac, &[0x12, 0x10], 44100, 2);
        state.start_requested = true;
        drop(state);
        player
    }

    fn crypto(session: &Arc<crate::drm::tests::Recorder>, clear: u32, encrypted: u32) -> Crypto {
        Crypto { session: session.clone(), key_id: [1; 16], iv: [2; 16], subsamples: vec![Subsample { clear, encrypted }] }
    }

    #[test]
    fn an_encrypted_packet_gets_clear_headers() {
        let player = protected_player();
        let mut state = player.lock();
        let session = recorder();
        let video = [0, 0, 1, 0x65, 9, 9];
        assert_eq!(state.queue_secure(EsStream::Video, Some(&video), Some(&crypto(&session, 4, 2)), 0), 0);
        assert_eq!(state.queue_secure(EsStream::Audio, Some(&[8, 8, 8]), Some(&crypto(&session, 0, 3)), 0), 0);
        let seen = lock(&session.seen);
        assert_eq!(seen[0].0, [Subsample { clear: 10, encrypted: 2 }]);
        assert_eq!(seen[0].1[6..], video);
        assert_eq!(seen[1].0, [Subsample { clear: 7, encrypted: 3 }]);
        assert_eq!(seen[1].1[7..], [8, 8, 8]);
    }

    #[test]
    fn a_protected_video_with_own_sound_waits_for_its_key() {
        let player = player();
        let mut state = player.lock();
        state.codecs = 1;
        state.set_secure();
        state.set_video_format(1280, 720, 25.0);
        state.configure_video(Format::H264, &[]);
        state.plays_own_sound();
        let session = recorder();
        *lock(&session.answer) = drm_code::NO_KEY;
        for n in 0..20 {
            let crypto = crypto(&session, 4, 2);
            assert_eq!(state.queue_secure(EsStream::Video, Some(&[0, 0, 1, 0x65, 9, 9]), Some(&crypto), n * 40_000), 0);
        }
        let now = Instant::now();
        state.first_frame.taken(0, now);
        state.first_frame.released(0, true, now);
        assert!(state.replay_first_frames());
        assert_eq!(state.streams[VIDEO].submitted, 0);
        *lock(&session.answer) = drm_code::OK;
        while state.replay_first_frames() {}
        assert_eq!(state.streams[VIDEO].submitted, 20);
        assert_eq!(player.error(), 0);
    }

    #[test]
    fn a_packet_that_the_service_refuses_stays_with_the_codec() {
        let player = protected_player();
        let mut state = player.lock();
        let session = recorder();
        let data = [0, 0, 1, 0x65];
        for (answer, result) in [(drm_code::BUSY, 1), (drm_code::NO_KEY, drm_code::NO_KEY), (drm_code::OK, 0)] {
            *lock(&session.answer) = answer;
            assert_eq!(state.queue_secure(EsStream::Video, Some(&data), Some(&crypto(&session, 0, 4)), 0), result);
        }
        assert_eq!(state.streams[VIDEO].submitted, 1);
        assert_eq!(state.streams[VIDEO].outputs.len(), 1);
    }

    #[test]
    fn a_full_player_keeps_the_decrypted_packet_until_a_flush() {
        let mut es = es::Fake::new(Arc::new(Signals::new()));
        es.activate(EsStream::Video).unwrap();
        let mut pending = None;
        let session = recorder();
        let crypto = crypto(&session, 0, 2);
        let mut send = |pending: &mut _, pts| submit(&mut es, pending, EsStream::Video, &[1, 2], Some(&crypto), (pts, 40), None);
        assert!(matches!(send(&mut pending, 9000), Sent::Later));
        assert!(matches!(send(&mut pending, 9000), Sent::Later));
        assert_eq!(lock(&session.seen).len(), 1);
        assert!(matches!(send(&mut pending, 0), Sent::Accepted));
        assert!(pending.is_none());
        assert_eq!(lock(&session.seen).len(), 2);
    }

    #[test]
    fn encrypted_audio_is_decrypted_again_after_a_video_flush() {
        let player = protected_player();
        let mut state = player.lock();
        let session = recorder();
        let crypto = crypto(&session, 0, 1);
        state.queue(EsStream::Video, Some(&[1]), 0);
        for pts in 0..4 {
            assert_eq!(state.queue_secure(EsStream::Audio, Some(&[1]), Some(&crypto), pts * 500_000), 0);
        }
        state.flush(EsStream::Video);
        assert_eq!(state.queue(EsStream::Video, Some(&[2]), 0), 0);
        assert!(!state.sent_audio.waiting());
        assert!(lock(&session.seen).len() > 4);
    }

    #[test]
    fn a_configuration_buffer_is_not_a_packet() {
        let player = player();
        let mut state = player.lock();
        state.codecs = 2;
        state.audio_codecs = 1;
        state.set_video_format(1280, 720, 25.0);
        state.configure_video(Format::H264, &[]);
        state.configure_audio(Format::Aac, &[], 44100, 2);
        state.start_requested = true;
        for part in [&[0x12][..], &[0x10]] {
            state.queue_config(EsStream::Audio, part);
        }
        assert_eq!(state.streams[AUDIO].first_pts_ms, -1);
        assert!(state.streams[AUDIO].outputs.is_empty());
        assert_eq!(state.queue(EsStream::Video, Some(&[1]), 100_000), 0);
        assert_eq!(state.queue(EsStream::Audio, Some(&[1, 2, 3]), 100_000), 0);
        assert_eq!(state.streams[AUDIO].config, [0x12, 0x10]);
        assert_eq!(state.streams[AUDIO].first_pts_ms, 100);
        assert_eq!(state.streams[AUDIO].outputs.front().map(|output| output.pts_us), Some(100_000));
        state.queue_config(EsStream::Audio, &[0x11, 0x90]);
        assert_eq!(state.streams[AUDIO].config, [0x11, 0x90]);
    }
}
