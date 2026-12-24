//! The players under a [`Player`](crate::player::Player): the elementary stream player of the TV, the public media player
//! for a TV whose elementary stream player has other functions, and a stand-in for the desktop build.

use std::sync::Arc;
use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, AtomicI32, Ordering};
use std::time::{Duration, Instant};

use tizenforge_media::{
    AudioStreamInfo, EsPlayer, EsPlayerEvent, EsStream, PacketPlayer, PlayerDisplayMode, SecurePacket, Submit, SubmitSecure, VideoColor,
    VideoStreamInfo,
};

use crate::backend::log;

pub type Result<T> = std::result::Result<T, String>;

/// The state that the events of the player change. The player library sends its events on its own thread, which must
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

impl Signals {
    pub fn new() -> Signals {
        Signals::default()
    }

    pub fn event(&self, event: EsPlayerEvent) {
        match event {
            EsPlayerEvent::Error(code) => {
                log!("media: player error {code}");
                self.error.store(if code != 0 { code } else { -1 }, Ordering::SeqCst);
            }
            EsPlayerEvent::EndOfStream => {
                log!("media: eos");
                self.eos.store(true, Ordering::SeqCst);
            }
            EsPlayerEvent::ReadyToPrepare(stream) => {
                log!("media: ready to prepare stream {}", stream as i32);
                self.ready[stream as usize].store(true, Ordering::SeqCst);
            }
            EsPlayerEvent::Prepared { success } => {
                log!("media: prepare done {}", success as i32);
                if success {
                    self.prepared.store(true, Ordering::SeqCst);
                } else {
                    self.error.store(-2, Ordering::SeqCst);
                }
            }
            EsPlayerEvent::ReadyToSeek { stream, position } => {
                log!("media: ready to seek stream {} at {} ms", stream as i32, position.as_millis());
                self.seek_target[stream as usize].set(position.as_millis() as i64);
            }
            EsPlayerEvent::SeekDone => {
                log!("media: seek done");
                self.seek_done.store(true, Ordering::SeqCst);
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
    fn disable_preroll(&mut self) -> Result<()> {
        Ok(())
    }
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
    fn decoded_video_frames(&mut self) -> Result<u64>;
    fn set_rate(&mut self, rate: f64) -> Result<()>;
    fn set_volume(&mut self, volume: u32) -> Result<()>;
    fn volume(&mut self) -> Result<u32>;
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Driver {
    /// `libesplusplayer.so` with the functions of Tizen 6.5 and later.
    Elementary,
    /// The public media player, which takes packets on each TV since Tizen 3.0.
    Packets,
    /// A TV without a player that ATL can use.
    Missing,
    /// The desktop build.
    Fake,
}

/// `force_packets` selects the public media player on a TV that has both, for a test of it.
fn choose(tv: bool, elementary: bool, packets: bool, force_packets: bool) -> Driver {
    match () {
        _ if packets && force_packets => Driver::Packets,
        _ if elementary => Driver::Elementary,
        _ if packets => Driver::Packets,
        _ if tv => Driver::Missing,
        _ => Driver::Fake,
    }
}

fn driver() -> Driver {
    static DRIVER: std::sync::OnceLock<Driver> = std::sync::OnceLock::new();
    *DRIVER.get_or_init(|| {
        // The library of Tizen 5.0 has other names and structures, for example esplusplayer_set_display.
        let elementary = tizenforge_app::ffi::esplusplayer::LIBRARY.has("esplusplayer_set_surface_display");
        let force = crate::backend::has_data_file("packet-player");
        let driver = choose(cfg!(target_arch = "arm"), elementary, PacketPlayer::is_available(), force);
        log!(
            "media: the player is {}",
            match driver {
                Driver::Elementary => "libesplusplayer.so",
                Driver::Packets => "the public media player",
                Driver::Missing => "missing: this TV has no player that ATL can use, so apps get no hardware codecs",
                Driver::Fake => "the fake player",
            }
        );
        driver
    })
}

/// Opens the player of the TV, or the fake player of the desktop build.
pub fn open(signals: &Arc<Signals>) -> Result<Box<dyn Es>> {
    Ok(match driver() {
        Driver::Elementary => {
            let signals = signals.clone();
            Box::new(Tv(text(EsPlayer::with_listener(crate::backend::app_id(), move |event| signals.event(event)))?))
        }
        Driver::Packets => Box::new(crate::packets::Packets::open(signals)?),
        Driver::Missing => return Err("the TV has no player that ATL can use".to_owned()),
        Driver::Fake => Box::new(Fake::new(signals.clone())),
    })
}

pub fn tv_player() -> bool {
    matches!(driver(), Driver::Elementary | Driver::Packets)
}

/// False on a TV without a player that ATL can use. The apps then get no codec that needs it. The variable
/// `ATLTV_NO_PLAYER` simulates such a TV in the desktop build.
pub fn has_codecs() -> bool {
    driver() != Driver::Missing && (cfg!(target_arch = "arm") || std::env::var_os("ATLTV_NO_PLAYER").is_none())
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
    fn disable_preroll(&mut self) -> Result<()> {
        text(self.0.set_low_latency_mode(tizenforge_media::LowLatency::DISABLE_PREROLL))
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
    fn decoded_video_frames(&mut self) -> Result<u64> {
        text(self.0.decoded_video_frames())
    }
    fn set_rate(&mut self, rate: f64) -> Result<()> {
        text(self.0.set_playback_rate(rate))
    }
    fn set_volume(&mut self, volume: u32) -> Result<()> {
        text(self.0.set_volume(volume))
    }
    fn volume(&mut self) -> Result<u32> {
        text(self.0.volume())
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
    decoded_video_frames() -> u64;
    set_rate(f64) -> ();
    set_volume(u32) -> ();
    volume() -> u32;
}

/// How far the fake player takes packets ahead of its clock.
const FEED_AHEAD_MS: i64 = 2000;

/// A stand-in for the TV player. It keeps a clock and the buffer limits, but decodes nothing.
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
        }
    }

    fn now_ms(&self) -> i64 {
        if !self.started || self.paused || self.seeking {
            return self.base_ms;
        }
        self.base_ms + (self.base_at.elapsed().as_micros() as f64 * self.rate) as i64 / 1000
    }

    /// The TV player waits in a set of a stream during its prepare, and adds a stream after its prepare as an inactive
    /// track.
    fn set_stream(&mut self, stream: EsStream) -> Result<()> {
        if self.prepare_called && !self.prepare_done {
            log!("media: fake player: a stream set during the prepare blocks the TV player");
            return Err("blocked".to_owned());
        }
        if !self.prepare_called {
            self.present[stream as usize] = true;
        }
        Ok(())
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
        Err("the fake player has no audio switch".to_owned())
    }
    fn activate(&mut self, stream: EsStream) -> Result<()> {
        self.present[stream as usize] = true;
        Ok(())
    }
    fn deactivate(&mut self, stream: EsStream) -> Result<()> {
        self.present[stream as usize] = false;
        Ok(())
    }
    fn prepare_async(&mut self) -> Result<()> {
        self.prepare_called = true;
        for stream in [EsStream::Audio, EsStream::Video] {
            if self.present[stream as usize] {
                self.signals.event(EsPlayerEvent::ReadyToPrepare(stream));
            }
        }
        Ok(())
    }
    fn submit(&mut self, stream: EsStream, _: &[u8], pts_ms: u64, _: u64) -> Result<Submit> {
        if pts_ms as i64 > self.now_ms() + FEED_AHEAD_MS {
            return Ok(Submit::Full);
        }
        self.fed[stream as usize] = true;
        self.last_pts[stream as usize] = pts_ms as i64;
        let all = (0..2).all(|i| !self.present[i] || self.fed[i]);
        if all && self.prepare_called && !self.prepare_done {
            self.prepare_done = true;
            self.signals.event(EsPlayerEvent::Prepared { success: true });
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
    fn decoded_video_frames(&mut self) -> Result<u64> {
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_functions_of_the_tv_select_the_player() {
        // Tizen 6.5 and later have both players.
        assert_eq!(choose(true, true, true, false), Driver::Elementary);
        assert_eq!(choose(true, true, true, true), Driver::Packets);
        assert_eq!(choose(true, true, false, true), Driver::Elementary);
        assert_eq!(choose(true, false, true, false), Driver::Packets);
        // The fake player would show an empty picture on a TV.
        assert_eq!(choose(true, false, false, false), Driver::Missing);
        assert_eq!(choose(false, false, false, false), Driver::Fake);
    }
}
