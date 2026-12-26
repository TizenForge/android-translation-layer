//! The players under a [`Player`](crate::player::Player): the player of the TV and a stand-in for the desktop build.

use std::sync::Arc;
use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, AtomicI32, Ordering};
use std::time::{Duration, Instant};

use tizenforge_media::{
    AudioStreamInfo, EsPlayer, EsPlayerEvent, EsStream, PlayerDisplayMode, SecurePacket, Submit, SubmitSecure, VideoColor, VideoStreamInfo,
};

use crate::backend::log;

pub type Result<T> = std::result::Result<T, String>;

/// The state that the events of the player change. The player sends its events on its own threads, which must
/// not wait for the lock of the player.
#[derive(Default)]
pub struct Signals {
    pub prepared: AtomicBool,
    pub eos: AtomicBool,
    pub seek_done: AtomicBool,
    pub error: AtomicI32,
    pub ready: [AtomicBool; 2],
    pub waiting_seek: [AtomicBool; 2],
    pub seek_target: [SeekTarget; 2],
}

/// The position of a seek in ms, or -1. The TV target (armv5te) has no 64-bit atomics.
pub struct SeekTarget(Mutex<i64>);

impl Default for SeekTarget {
    fn default() -> SeekTarget {
        SeekTarget(Mutex::new(-1))
    }
}

impl SeekTarget {
    pub fn get(&self) -> i64 {
        *crate::backend::lock(&self.0)
    }

    pub fn set(&self, ms: i64) {
        *crate::backend::lock(&self.0) = ms;
    }

    pub fn take(&self) -> i64 {
        std::mem::replace(&mut crate::backend::lock(&self.0), -1)
    }
}

/// The errors of a player. An app reads them with `CodecException.getErrorCode`. The player can also give a code of
/// GStreamer.
pub mod error {
    pub const UNKNOWN: i32 = -1;
    pub const PREPARE: i32 = -2;
    pub const NO_VIDEO_STREAM: i32 = -3;
    /// The TV has no software decoder for the format.
    pub const NO_DECODER: i32 = -4;
    /// The packets of a stream gave no sound.
    pub const NO_SOUND: i32 = -5;
    pub const NO_AUDIO_STREAM: i32 = -6;
    pub const SEEK: i32 = -7;
    /// `CodecException.ERROR_RECLAIMED`: another player took a decoder.
    pub const RECLAIMED: i32 = 1101;
}

impl Signals {
    /// Keeps the first error, because the next ones are its results.
    pub fn fail(&self, code: i32) {
        let _ = self.error.compare_exchange(0, code, Ordering::SeqCst, Ordering::SeqCst);
    }

    pub fn new() -> Signals {
        Signals::default()
    }

    pub fn event(&self, event: EsPlayerEvent) {
        match event {
            EsPlayerEvent::Error(code) => {
                log!("media: player error {code}");
                self.fail(if code != 0 { code } else { error::UNKNOWN });
            }
            EsPlayerEvent::EndOfStream => {
                log!("media: eos");
                self.eos.store(true, Ordering::SeqCst);
            }
            EsPlayerEvent::ReadyToPrepare(stream) => {
                log!("media: ready to prepare stream {}", stream as i32);
                self.ready[stream as usize].store(true, Ordering::SeqCst);
            }
            EsPlayerEvent::Prepared => {
                log!("media: prepared");
                self.prepared.store(true, Ordering::SeqCst);
            }
            EsPlayerEvent::ReadyToSeek { stream, position } => {
                log!("media: ready to seek stream {} at {} ms", stream as i32, position.as_millis());
                self.seek_target[stream as usize].set(position.as_millis() as i64);
            }
            EsPlayerEvent::SeekDone => {
                log!("media: seek done");
                self.seek_done.store(true, Ordering::SeqCst);
            }
            EsPlayerEvent::Interrupted => {
                log!("media: another player took a decoder");
                self.fail(error::RECLAIMED);
            }
            EsPlayerEvent::BufferStatus { .. } => {}
        }
    }
}

/// The calls of the player. The times are in milliseconds.
pub trait Es: Send {
    fn show(&mut self, surface: u32, width: i32, height: i32) -> Result<()>;
    fn set_visible(&mut self, visible: bool) -> Result<()>;
    fn set_video(&mut self, info: &VideoStreamInfo) -> Result<()>;
    fn set_audio(&mut self, info: &AudioStreamInfo) -> Result<()>;
    fn switch_audio(&mut self, info: &AudioStreamInfo) -> Result<()>;
    fn activate(&mut self, stream: EsStream) -> Result<()>;
    fn deactivate(&mut self, stream: EsStream) -> Result<()>;
    fn prepare_async(&mut self) -> Result<()>;
    /// The player then also takes packets in the TrustZone. Call it before the prepare.
    fn set_secure(&mut self) -> Result<()>;
    fn submit(&mut self, stream: EsStream, data: &[u8], pts_ms: u64, duration_ms: u64) -> Result<Submit>;
    /// A frame of VP9 or AV1 with its HDR colors. `hdr10_plus` is empty for a frame without HDR10+ data.
    fn submit_hdr(&mut self, data: &[u8], pts_ms: u64, duration_ms: u64, color: &VideoColor, hdr10_plus: &[u8]) -> Result<Submit>;
    fn submit_secure(&mut self, stream: EsStream, packet: SecurePacket, pts_ms: u64, duration_ms: u64) -> Result<SubmitSecure>;
    fn submit_eos(&mut self, stream: EsStream) -> Result<()>;
    fn start(&mut self) -> Result<()>;
    fn pause(&mut self) -> Result<()>;
    fn resume(&mut self) -> Result<()>;
    fn seek(&mut self, ms: u64) -> Result<()>;
    fn playing_ms(&mut self) -> Result<u64>;
    fn shown_video_frames(&mut self) -> Result<u64>;
    fn set_rate(&mut self, rate: f64) -> Result<()>;
    fn set_volume(&mut self, volume: u32) -> Result<()>;
    fn volume(&mut self) -> Result<u32>;
}

/// True for the TV, and false for the desktop build with its fake player.
pub const TV: bool = cfg!(target_arch = "arm");

/// Opens the player of the TV, or the fake player of the desktop build.
pub fn open(signals: &Arc<Signals>) -> Result<Box<dyn Es>> {
    let signals = signals.clone();
    if !TV {
        return Ok(Box::new(Fake::new(signals)));
    }
    Ok(Box::new(Tv(text(EsPlayer::with_listener(crate::backend::app_id(), move |event| signals.event(event)))?)))
}

/// Starts GStreamer, so that the first video of the app starts faster.
pub fn prewarm() {
    if TV && let Err(e) = EsPlayer::with_listener(crate::backend::app_id(), |_| {}) {
        log!("media: the TV has no player: {e}");
    }
}

struct Tv(EsPlayer);

pub fn text<T>(result: tizenforge_app::Result<T>) -> Result<T> {
    result.map_err(|e| e.to_string())
}

impl Es for Tv {
    fn show(&mut self, surface: u32, width: i32, height: i32) -> Result<()> {
        text(self.0.set_display(surface, 0, 0, width, height))?;
        text(self.0.set_display_mode(PlayerDisplayMode::LetterBox))
    }
    fn set_visible(&mut self, visible: bool) -> Result<()> {
        text(self.0.set_display_visible(visible))
    }
    fn set_video(&mut self, info: &VideoStreamInfo) -> Result<()> {
        text(self.0.set_video_stream_info(info))
    }
    fn set_audio(&mut self, info: &AudioStreamInfo) -> Result<()> {
        text(self.0.set_audio_stream_info(info))
    }
    fn switch_audio(&mut self, info: &AudioStreamInfo) -> Result<()> {
        text(self.0.switch_audio_stream(info))
    }
    fn activate(&mut self, stream: EsStream) -> Result<()> {
        text(self.0.activate(stream))
    }
    fn deactivate(&mut self, stream: EsStream) -> Result<()> {
        text(self.0.deactivate(stream))
    }
    fn prepare_async(&mut self) -> Result<()> {
        text(self.0.prepare_async())
    }
    fn submit(&mut self, stream: EsStream, data: &[u8], pts_ms: u64, duration_ms: u64) -> Result<Submit> {
        text(self.0.submit_packet(stream, data, Duration::from_millis(pts_ms), Duration::from_millis(duration_ms)))
    }
    fn submit_hdr(&mut self, data: &[u8], pts_ms: u64, duration_ms: u64, color: &VideoColor, hdr10_plus: &[u8]) -> Result<Submit> {
        let (pts, duration) = (Duration::from_millis(pts_ms), Duration::from_millis(duration_ms));
        text(self.0.submit_video_packet(data, pts, duration, color, hdr10_plus))
    }
    fn set_secure(&mut self) -> Result<()> {
        text(self.0.set_secure_packets())
    }
    fn submit_secure(&mut self, stream: EsStream, packet: SecurePacket, pts_ms: u64, duration_ms: u64) -> Result<SubmitSecure> {
        text(self.0.submit_secure_packet(stream, packet, Duration::from_millis(pts_ms), Duration::from_millis(duration_ms)))
    }
    fn submit_eos(&mut self, stream: EsStream) -> Result<()> {
        text(self.0.submit_end_of_stream(stream))
    }
    fn start(&mut self) -> Result<()> {
        text(self.0.start())
    }
    fn pause(&mut self) -> Result<()> {
        text(self.0.pause())
    }
    fn resume(&mut self) -> Result<()> {
        text(self.0.resume())
    }
    fn seek(&mut self, ms: u64) -> Result<()> {
        text(self.0.seek(Duration::from_millis(ms)))
    }
    fn playing_ms(&mut self) -> Result<u64> {
        text(self.0.playing_time()).map(|time| time.as_millis() as u64)
    }
    fn shown_video_frames(&mut self) -> Result<u64> {
        text(self.0.shown_video_frames())
    }
    fn set_rate(&mut self, rate: f64) -> Result<()> {
        text(self.0.set_playback_rate(rate))
    }
    fn set_volume(&mut self, volume: u32) -> Result<()> {
        text(self.0.set_volume(volume))
    }
    fn volume(&mut self) -> Result<u32> {
        Ok(self.0.volume())
    }
}

/// A closed player, which refuses each call.
pub struct Closed;

macro_rules! refuse {
    ($($name:ident($($argument:ty),*) -> $type:ty;)*) => {
        impl Es for Closed {
            $(fn $name(&mut self, $(_: $argument),*) -> Result<$type> {
                Err("the player is closed".to_owned())
            })*
        }
    };
}

refuse! {
    show(u32, i32, i32) -> ();
    set_visible(bool) -> ();
    set_video(&VideoStreamInfo) -> ();
    set_audio(&AudioStreamInfo) -> ();
    switch_audio(&AudioStreamInfo) -> ();
    activate(EsStream) -> ();
    deactivate(EsStream) -> ();
    prepare_async() -> ();
    set_secure() -> ();
    submit(EsStream, &[u8], u64, u64) -> Submit;
    submit_hdr(&[u8], u64, u64, &VideoColor, &[u8]) -> Submit;
    submit_secure(EsStream, SecurePacket, u64, u64) -> SubmitSecure;
    submit_eos(EsStream) -> ();
    start() -> ();
    pause() -> ();
    resume() -> ();
    seek(u64) -> ();
    playing_ms() -> u64;
    shown_video_frames() -> u64;
    set_rate(f64) -> ();
    set_volume(u32) -> ();
    volume() -> u32;
}

/// How far the fake player takes packets ahead of its clock.
const FEED_AHEAD_MS: i64 = 2000;

/// A stand-in for the TV player. It keeps a clock, the buffer limits and the refusals, but decodes nothing.
pub struct Fake {
    signals: Arc<Signals>,
    present: [bool; 2],
    fed: [bool; 2],
    eos_sent: [bool; 2],
    last_pts: [i64; 2],
    prepare_called: bool,
    prepare_done: bool,
    started: bool,
    paused: bool,
    eos_done: bool,
    seeking: bool,
    base_ms: i64,
    base_at: Instant,
    rate: f64,
    /// The names of the calls that fail in a test.
    pub fails: &'static [&'static str],
}

impl Fake {
    pub fn new(signals: Arc<Signals>) -> Fake {
        Fake {
            signals,
            present: [false; 2],
            fed: [false; 2],
            eos_sent: [false; 2],
            last_pts: [0; 2],
            prepare_called: false,
            prepare_done: false,
            started: false,
            paused: false,
            eos_done: false,
            seeking: false,
            base_ms: 0,
            base_at: Instant::now(),
            rate: 1.0,
            fails: &[],
        }
    }

    fn now_ms(&self) -> i64 {
        if !self.started || self.paused || self.seeking {
            return self.base_ms;
        }
        self.base_ms + (self.base_at.elapsed().as_micros() as f64 * self.rate) as i64 / 1000
    }

    fn check(&self, name: &str) -> Result<()> {
        if self.fails.contains(&name) { Err(format!("{name} fails")) } else { Ok(()) }
    }

    /// A stream that comes after the start of the preparation stays inactive until `activate`.
    fn set_stream(&mut self, stream: EsStream) -> Result<()> {
        self.present[stream as usize] |= !self.prepare_called;
        Ok(())
    }

    fn takes(&self, stream: EsStream) -> Result<()> {
        let i = stream as usize;
        match (self.present[i], self.eos_sent[i]) {
            (false, _) => Err("the player does not have this stream".to_owned()),
            (_, true) => Err("the stream ended".to_owned()),
            _ => Ok(()),
        }
    }
}

impl Es for Fake {
    fn show(&mut self, _: u32, _: i32, _: i32) -> Result<()> {
        Ok(())
    }
    fn set_visible(&mut self, _: bool) -> Result<()> {
        Ok(())
    }
    fn set_video(&mut self, _: &VideoStreamInfo) -> Result<()> {
        self.set_stream(EsStream::Video)
    }
    fn set_audio(&mut self, _: &AudioStreamInfo) -> Result<()> {
        self.set_stream(EsStream::Audio)
    }
    fn switch_audio(&mut self, _: &AudioStreamInfo) -> Result<()> {
        self.check("switch_audio")?;
        self.eos_sent[EsStream::Audio as usize] = false;
        Ok(())
    }
    fn activate(&mut self, stream: EsStream) -> Result<()> {
        self.check("activate")?;
        self.present[stream as usize] = true;
        (self.fed[stream as usize], self.eos_sent[stream as usize]) = (false, false);
        Ok(())
    }
    fn deactivate(&mut self, stream: EsStream) -> Result<()> {
        self.present[stream as usize] = false;
        Ok(())
    }
    fn prepare_async(&mut self) -> Result<()> {
        self.check("prepare_async")?;
        self.prepare_called = true;
        for stream in [EsStream::Audio, EsStream::Video] {
            if self.present[stream as usize] {
                self.signals.event(EsPlayerEvent::ReadyToPrepare(stream));
            }
        }
        Ok(())
    }
    fn submit(&mut self, stream: EsStream, _: &[u8], pts_ms: u64, _: u64) -> Result<Submit> {
        self.takes(stream)?;
        if pts_ms as i64 > self.now_ms() + FEED_AHEAD_MS {
            return Ok(Submit::Full);
        }
        self.fed[stream as usize] = true;
        self.last_pts[stream as usize] = pts_ms as i64;
        let all = (0..2).all(|i| !self.present[i] || self.fed[i]);
        if all && self.prepare_called && !self.prepare_done && self.check("prepared").is_ok() {
            self.prepare_done = true;
            self.signals.event(EsPlayerEvent::Prepared);
        }
        // After a seek, the TV player plays only when each stream has a packet near the target.
        if all && self.seeking {
            self.seeking = false;
            self.base_at = Instant::now();
        }
        Ok(Submit::Accepted)
    }
    fn submit_hdr(&mut self, data: &[u8], pts_ms: u64, duration_ms: u64, _: &VideoColor, _: &[u8]) -> Result<Submit> {
        self.submit(EsStream::Video, data, pts_ms, duration_ms)
    }
    fn set_secure(&mut self) -> Result<()> {
        if self.prepare_called {
            return Err("the player is prepared".to_owned());
        }
        Ok(())
    }
    fn submit_secure(&mut self, stream: EsStream, packet: SecurePacket, pts_ms: u64, duration_ms: u64) -> Result<SubmitSecure> {
        Ok(match self.submit(stream, &[], pts_ms, duration_ms)? {
            Submit::Accepted => SubmitSecure::Accepted,
            Submit::Full => SubmitSecure::Full(packet),
        })
    }
    fn submit_eos(&mut self, stream: EsStream) -> Result<()> {
        self.takes(stream)?;
        self.eos_sent[stream as usize] = true;
        Ok(())
    }
    fn start(&mut self) -> Result<()> {
        self.started = true;
        self.paused = false;
        self.base_at = Instant::now();
        Ok(())
    }
    fn pause(&mut self) -> Result<()> {
        self.base_ms = self.now_ms();
        self.paused = true;
        Ok(())
    }
    fn resume(&mut self) -> Result<()> {
        self.paused = false;
        self.base_at = Instant::now();
        Ok(())
    }
    fn seek(&mut self, ms: u64) -> Result<()> {
        self.check("seek")?;
        self.base_ms = ms as i64;
        self.base_at = Instant::now();
        self.eos_done = false;
        self.seeking = true;
        for stream in [EsStream::Audio, EsStream::Video] {
            let i = stream as usize;
            self.eos_sent[i] = false;
            self.fed[i] = false;
            self.last_pts[i] = ms as i64;
            if self.present[i] {
                self.signals.event(EsPlayerEvent::ReadyToSeek { stream, position: Duration::from_millis(ms) });
            }
        }
        self.signals.event(EsPlayerEvent::SeekDone);
        Ok(())
    }
    fn playing_ms(&mut self) -> Result<u64> {
        let mut now = self.now_ms();
        let mut end = 0;
        let mut all_eos = true;
        for i in 0..2 {
            if !self.present[i] {
                continue;
            }
            all_eos &= self.eos_sent[i];
            end = end.max(self.last_pts[i]);
            // A stream that has no packets stops the clock, as an underrun of the TV player.
            if !self.eos_sent[i] && self.started && !self.paused && now > self.last_pts[i] {
                now = self.base_ms.max(self.last_pts[i]);
                self.base_ms = now;
                self.base_at = Instant::now();
            }
        }
        if all_eos && self.started && now >= end && !self.eos_done {
            self.eos_done = true;
            self.signals.event(EsPlayerEvent::EndOfStream);
        }
        Ok(now.max(0) as u64)
    }
    fn shown_video_frames(&mut self) -> Result<u64> {
        Err("the fake player decodes nothing".to_owned())
    }
    fn set_rate(&mut self, rate: f64) -> Result<()> {
        self.base_ms = self.now_ms();
        self.base_at = Instant::now();
        self.rate = rate;
        Ok(())
    }
    fn set_volume(&mut self, _: u32) -> Result<()> {
        Ok(())
    }
    fn volume(&mut self) -> Result<u32> {
        Ok(100)
    }
}
