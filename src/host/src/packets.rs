//! The public media player of the TV under a [`Player`](crate::player::Player). It takes each stream only before its
//! prepare, so a new sound format needs a new player, which gets the video again from the last key frame.

use std::collections::VecDeque;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

use tizenforge_media::{
    AudioCodec, AudioStreamInfo, BufferLimit, EsPlayerEvent, EsStream, PacketPlayer, PlayerDisplayMode, SecurePacket, Submit, SubmitSecure,
    VideoColor, VideoStreamInfo,
};

use crate::backend::log;
use crate::es::{Es, Result, Signals, text};
use crate::format::Format;
use crate::video_size::video_size;

const VIDEO: usize = EsStream::Video as usize;
/// A video that needs more memory than this between two key frames starts again only at its next key frame.
const KEPT_BYTES: usize = 48 << 20;
/// An app can queue seconds of packets before it starts the player. The queue of the media player holds less by default.
const VIDEO_QUEUE_BYTES: u64 = 32 << 20;
const AUDIO_QUEUE_BYTES: u64 = 4 << 20;

/// The state of one media player, which its events change.
#[derive(Default)]
struct Opened {
    ready: [AtomicBool; 2],
    prepared: AtomicBool,
    seeking: AtomicBool,
}

impl Opened {
    /// The player refuses a start during a seek.
    fn can_start(&self) -> bool {
        self.prepared.load(Ordering::SeqCst) && !self.seeking.load(Ordering::SeqCst)
    }

    fn event(&self, event: &EsPlayerEvent) {
        match event {
            EsPlayerEvent::ReadyToPrepare(stream) => self.ready[*stream as usize].store(true, Ordering::SeqCst),
            EsPlayerEvent::Prepared { success: true } => self.prepared.store(true, Ordering::SeqCst),
            EsPlayerEvent::SeekDone => self.seeking.store(false, Ordering::SeqCst),
            _ => {}
        }
    }
}

struct Frame {
    data: Vec<u8>,
    pts_ms: u64,
    duration_ms: u64,
    key: bool,
}

/// The video that a new player needs to continue.
#[derive(Default)]
struct Kept {
    frames: VecDeque<Frame>,
    bytes: usize,
    /// The frames before this index are in the player.
    given: usize,
}

impl Kept {
    /// Keeps a frame that the player took. The frames before the last key frame that is not after `clock_ms` go away.
    fn push(&mut self, frame: Frame, clock_ms: u64) {
        if frame.key {
            let start = self.frames.iter().rposition(|old| old.key && old.pts_ms <= clock_ms).unwrap_or(0);
            self.bytes -= self.frames.drain(..start).map(|old| old.data.len()).sum::<usize>();
        } else if self.frames.is_empty() {
            return;
        }
        self.bytes += frame.data.len();
        self.frames.push_back(frame);
        if self.bytes > KEPT_BYTES {
            self.clear();
        }
        self.given = self.frames.len();
    }

    fn clear(&mut self) {
        *self = Kept::default();
    }

    fn next(&self) -> Option<&Frame> {
        self.frames.get(self.given)
    }

    /// Prepares the frames for a new player at `clock_ms`.
    fn rewind(&mut self, clock_ms: u64) {
        let start = self.frames.iter().rposition(|frame| frame.key && frame.pts_ms <= clock_ms).unwrap_or(0);
        self.bytes -= self.frames.drain(..start).map(|old| old.data.len()).sum::<usize>();
        self.given = 0;
    }
}

/// The time of a frame that the decoder needs but that is before the start: 1 ms for each frame of 60 Hz.
fn hurry(pts_ms: u64, duration_ms: u64, start_ms: u64) -> (u64, u64) {
    match start_ms.checked_sub(pts_ms) {
        Some(before) if before > 0 => (start_ms.saturating_sub(before.div_ceil(16)), 1),
        _ => (pts_ms, duration_ms),
    }
}

/// The media player knows no channel positions for PCM and refuses more than two channels. The order of the channels is
/// the one of WAVE: left, right, center, low, and then the pairs behind and beside.
fn stereo(data: &[u8], channels: usize) -> Vec<u8> {
    const SIDE: f64 = std::f64::consts::FRAC_1_SQRT_2;
    let samples: Vec<f64> = data.as_chunks().0.iter().map(|sample| i32::from_le_bytes(*sample) as f64).collect();
    let mut out = Vec::with_capacity(samples.len() / channels * 8);
    for frame in samples.chunks_exact(channels) {
        for side in 0..2 {
            let (mut sum, mut weight) = (frame[side], 1.0);
            if channels == 3 || channels > 4 {
                sum += frame[2] * SIDE;
                weight += SIDE;
            }
            let pairs = if channels == 4 { 2 } else { 4 };
            for behind in (pairs + side..channels).step_by(2) {
                sum += frame[behind] * SIDE;
                weight += SIDE;
            }
            out.extend_from_slice(&((sum / weight) as i32).to_le_bytes());
        }
    }
    out
}

/// The ends of the streams. A player with a full queue refuses an end, so it gets the end again later.
#[derive(Default)]
struct Ends {
    reached: [bool; 2],
    due: [bool; 2],
}

impl Ends {
    fn reach(&mut self, stream: EsStream) {
        self.reached[stream as usize] = true;
        self.due[stream as usize] = true;
    }

    fn give(&mut self, stream: EsStream, submit: impl FnOnce() -> Result<Submit>) -> Result<()> {
        let due = &mut self.due[stream as usize];
        if *due {
            *due = submit()? == Submit::Full;
        }
        Ok(())
    }

    fn reopen(&mut self) {
        self.due = self.reached;
    }
}

pub struct Packets {
    player: Option<PacketPlayer>,
    signals: Arc<Signals>,
    opened: Arc<Opened>,
    surface: (u32, i32, i32),
    hidden: bool,
    volume: u32,
    secure: bool,
    video: Option<(VideoStreamInfo<'static>, Option<Format>)>,
    audio: Option<AudioStreamInfo<'static>>,
    audio_config: Vec<u8>,
    /// The channels of the PCM that ATL gives, if the player gets a stereo mix of it.
    mixed: Option<usize>,
    /// `audio` or `video` is not the one that the player has.
    changed: bool,
    prepare_called: bool,
    running: bool,
    started: bool,
    paused: bool,
    /// The player refused the last start. The next call starts it again.
    refused: bool,
    kept: Kept,
    /// The frames before the next key frame have no picture that they refer to.
    needs_key: bool,
    ends: Ends,
    start_ms: u64,
    clock_ms: u64,
}

impl Packets {
    pub fn open(signals: &Arc<Signals>) -> Result<Packets> {
        let mut packets = Packets {
            player: None,
            signals: signals.clone(),
            opened: Arc::default(),
            surface: (0, 0, 0),
            hidden: false,
            volume: 100,
            secure: false,
            video: None,
            audio: None,
            audio_config: Vec::new(),
            mixed: None,
            changed: false,
            prepare_called: false,
            running: false,
            started: false,
            paused: false,
            refused: false,
            kept: Kept::default(),
            needs_key: false,
            ends: Ends::default(),
            start_ms: 0,
            clock_ms: 0,
        };
        packets.create()?;
        Ok(packets)
    }

    fn create(&mut self) -> Result<()> {
        // The TV has few decoders, so the previous player must free its decoder first.
        self.player = None;
        self.opened = Arc::default();
        self.running = false;
        let (signals, opened) = (self.signals.clone(), self.opened.clone());
        let listener = move |event: EsPlayerEvent| {
            opened.event(&event);
            signals.event(event);
        };
        let player = text(PacketPlayer::with_listener(listener))?;
        text(player.set_buffer_limit(EsStream::Video, BufferLimit::Bytes(VIDEO_QUEUE_BYTES)))?;
        text(player.set_buffer_limit(EsStream::Audio, BufferLimit::Bytes(AUDIO_QUEUE_BYTES)))?;
        self.player = Some(player);
        Ok(())
    }

    fn player(&self) -> Result<&PacketPlayer> {
        self.player.as_ref().ok_or_else(|| "no media player".to_owned())
    }

    /// Opens a new player at the position of the old one, with the streams that are set now.
    fn reopen(&mut self) -> Result<()> {
        let start = std::time::Instant::now();
        self.start_ms = self.playing_ms().unwrap_or(self.clock_ms).max(self.clock_ms);
        self.clock_ms = self.start_ms;
        self.create()?;
        let player = self.player()?;
        let (surface, width, height) = self.surface;
        text(player.set_display(surface, 0, 0, width, height))?;
        text(player.set_display_mode(PlayerDisplayMode::LetterBox))?;
        if self.hidden {
            text(player.set_display_visible(false))?;
        }
        if self.secure {
            player.set_secure_packets();
        }
        if let Some((video, _)) = &self.video {
            text(player.set_video_stream_info(video))?;
        }
        if let Some(audio) = &self.audio {
            text(player.set_audio_stream_info(&AudioStreamInfo { codec_data: &self.audio_config, ..audio.clone() }))?;
        }
        text(player.prepare_async())?;
        self.changed = false;
        self.ends.reopen();
        self.kept.rewind(self.start_ms);
        self.needs_key = self.kept.frames.is_empty();
        log!(
            "media: a new media player from {} ms with {} video packets after {} ms",
            self.start_ms,
            self.kept.frames.len(),
            start.elapsed().as_millis()
        );
        Ok(())
    }

    /// Gives a new player its old video, and starts it.
    fn advance(&mut self) -> Result<()> {
        if self.opened.ready[VIDEO].load(Ordering::SeqCst) {
            while let Some(frame) = self.kept.next() {
                let (pts, duration) = hurry(frame.pts_ms, frame.duration_ms, self.start_ms);
                let player = self.player()?;
                let time = (Duration::from_millis(pts), Duration::from_millis(duration));
                if text(player.submit_packet(EsStream::Video, &frame.data, time.0, time.1))? == Submit::Full {
                    break;
                }
                self.kept.given += 1;
            }
        }
        for stream in [EsStream::Audio, EsStream::Video] {
            if self.takes(stream) {
                let player = self.player.as_ref().ok_or("no media player")?;
                self.ends.give(stream, || text(player.submit_end_of_stream(stream)))?;
            }
        }
        if self.started && !self.running && self.opened.can_start() {
            text(self.player()?.set_volume(self.volume))?;
            if !self.paused {
                // An error here must not stop a submit, because the app does not give the packet again.
                let answer = text(self.player()?.start());
                self.running = answer.is_ok();
                if let Err(error) = &answer
                    && !self.refused
                {
                    log!("media: the player starts later: {error}");
                }
                self.refused = answer.is_err();
            }
        }
        Ok(())
    }

    fn takes(&self, stream: EsStream) -> bool {
        self.opened.ready[stream as usize].load(Ordering::SeqCst) && (stream == EsStream::Audio || self.kept.next().is_none())
    }
}

impl Es for Packets {
    fn show(&mut self, surface: u32, width: i32, height: i32) -> Result<()> {
        self.surface = (surface, width, height);
        text(self.player()?.set_display(surface, 0, 0, width, height))?;
        text(self.player()?.set_display_mode(PlayerDisplayMode::LetterBox))
    }
    fn set_visible(&mut self, visible: bool) -> Result<()> {
        self.hidden = !visible;
        text(self.player()?.set_display_visible(visible))
    }
    fn set_video(&mut self, info: &VideoStreamInfo) -> Result<()> {
        let format = [Format::H264, Format::Hevc, Format::Vp8, Format::Vp9, Format::Av1];
        let format = format.into_iter().find(|format| format.video() == Some(info.codec));
        // The packets of ATL have the configuration.
        let info = VideoStreamInfo { codec_data: &[], ..*info };
        self.changed = self.prepare_called;
        if !self.changed {
            text(self.player()?.set_video_stream_info(&info))?;
        }
        self.video = Some((info, format));
        self.kept.clear();
        Ok(())
    }
    fn set_audio(&mut self, info: &AudioStreamInfo) -> Result<()> {
        let pcm = matches!(info.codec, AudioCodec::PcmS32) && info.channels > 2;
        self.mixed = pcm.then_some(info.channels as usize);
        self.audio_config = info.codec_data.to_vec();
        let info = AudioStreamInfo { codec_data: &[], channels: if pcm { 2 } else { info.channels }, ..*info };
        self.changed = self.prepare_called;
        if !self.changed {
            text(self.player()?.set_audio_stream_info(&AudioStreamInfo { codec_data: &self.audio_config, ..info.clone() }))?;
        }
        self.audio = Some(info);
        self.ends.reached[EsStream::Audio as usize] = false;
        Ok(())
    }
    fn switch_audio(&mut self, info: &AudioStreamInfo) -> Result<()> {
        self.set_audio(info)?;
        self.activate(EsStream::Audio)
    }
    fn activate(&mut self, stream: EsStream) -> Result<()> {
        if self.changed { self.reopen() } else { text(self.player()?.activate(stream)) }
    }
    fn deactivate(&mut self, stream: EsStream) -> Result<()> {
        // A new player must not wait for packets of a stream that is off.
        match stream {
            EsStream::Audio => self.audio = None,
            EsStream::Video => self.video = None,
        }
        text(self.player()?.deactivate(stream))
    }
    fn prepare_async(&mut self) -> Result<()> {
        self.prepare_called = true;
        text(self.player()?.prepare_async())
    }
    fn submit(&mut self, stream: EsStream, data: &[u8], pts_ms: u64, duration_ms: u64) -> Result<Submit> {
        self.advance()?;
        if !self.takes(stream) {
            return Ok(Submit::Full);
        }
        let duration = Duration::from_millis(duration_ms);
        if stream == EsStream::Audio {
            let mixed = self.mixed.map(|channels| stereo(data, channels));
            return text(self.player()?.submit_packet(stream, mixed.as_deref().unwrap_or(data), Duration::from_millis(pts_ms), duration));
        }
        let format = self.video.as_ref().and_then(|(_, format)| *format);
        let key = format.is_some_and(|format| video_size(format, data).is_some());
        if self.needs_key && !key {
            return Ok(Submit::Accepted);
        }
        let (pts, duration) = hurry(pts_ms, duration_ms, self.start_ms);
        let answer = text(self.player()?.submit_packet(stream, data, Duration::from_millis(pts), Duration::from_millis(duration)))?;
        if answer == Submit::Accepted {
            self.needs_key = false;
            let clock = if key { self.playing_ms().unwrap_or(0) } else { 0 };
            self.kept.push(Frame { data: data.to_vec(), pts_ms, duration_ms, key }, clock);
        }
        Ok(answer)
    }
    fn submit_hdr(&mut self, data: &[u8], pts_ms: u64, duration_ms: u64, _: &VideoColor, _: &[u8]) -> Result<Submit> {
        self.submit(EsStream::Video, data, pts_ms, duration_ms)
    }
    fn set_secure(&mut self) -> Result<()> {
        self.secure = true;
        self.player()?.set_secure_packets();
        Ok(())
    }
    fn submit_secure(&mut self, stream: EsStream, packet: SecurePacket, pts_ms: u64, duration_ms: u64) -> Result<SubmitSecure> {
        self.advance()?;
        if !self.takes(stream) {
            return Ok(SubmitSecure::Full(packet));
        }
        // The player owns a protected frame after it took it, so a new player gets no frames again.
        if stream == EsStream::Video {
            self.kept.clear();
        }
        text(self.player()?.submit_secure_packet(stream, packet, Duration::from_millis(pts_ms), Duration::from_millis(duration_ms)))
    }
    fn submit_eos(&mut self, stream: EsStream) -> Result<()> {
        self.ends.reach(stream);
        self.advance()
    }
    fn start(&mut self) -> Result<()> {
        self.started = true;
        self.paused = false;
        self.advance()
    }
    fn pause(&mut self) -> Result<()> {
        self.paused = true;
        if !std::mem::take(&mut self.running) {
            return Ok(());
        }
        text(self.player()?.pause())
    }
    fn resume(&mut self) -> Result<()> {
        self.start()
    }
    fn seek(&mut self, ms: u64) -> Result<()> {
        self.kept.clear();
        self.ends = Ends::default();
        self.clock_ms = ms;
        self.start_ms = ms;
        if !self.prepare_called {
            return Ok(());
        }
        if self.opened.prepared.load(Ordering::SeqCst) {
            self.start_ms = 0;
            self.opened.seeking.store(true, Ordering::SeqCst);
            let answer = text(self.player()?.seek(Duration::from_millis(ms)));
            if answer.is_err() {
                self.opened.seeking.store(false, Ordering::SeqCst);
            }
            return answer;
        }
        // The player refuses a seek during its prepare, and a new player takes the packets from the target.
        self.reopen()?;
        for (stream, set) in [(EsStream::Audio, self.audio.is_some()), (EsStream::Video, self.video.is_some())] {
            if set {
                self.signals.event(EsPlayerEvent::ReadyToSeek { stream, position: Duration::from_millis(ms) });
            }
        }
        self.signals.event(EsPlayerEvent::SeekDone);
        Ok(())
    }
    fn playing_ms(&mut self) -> Result<u64> {
        self.advance()?;
        // A paused player gives no valid position during a seek.
        if self.running || (self.paused && self.opened.can_start()) {
            self.clock_ms = text(self.player()?.playing_time())?.as_millis() as u64;
        }
        Ok(self.clock_ms.max(self.start_ms))
    }
    fn decoded_video_frames(&mut self) -> Result<u64> {
        Err("the media player does not count frames".to_owned())
    }
    fn set_rate(&mut self, rate: f64) -> Result<()> {
        if rate == 1.0 { Ok(()) } else { text(self.player()?.set_playback_rate(rate)) }
    }
    fn set_volume(&mut self, volume: u32) -> Result<()> {
        self.volume = volume;
        text(self.player()?.set_volume(volume))
    }
    fn volume(&mut self) -> Result<u32> {
        Ok(self.volume)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn frame(pts_ms: u64, key: bool) -> Frame {
        Frame { data: vec![0; 10], pts_ms, duration_ms: 40, key }
    }

    #[test]
    fn a_new_player_gets_the_video_from_the_key_frame_before_the_clock() {
        let mut kept = Kept::default();
        for index in 0..100 {
            kept.push(frame(index * 40, index % 25 == 0), (index * 40).saturating_sub(1500));
        }
        assert!(kept.next().is_none());
        kept.rewind(2100);
        assert_eq!(kept.next().map(|frame| (frame.pts_ms, frame.key)), Some((2000, true)));
        assert_eq!((kept.frames.len(), kept.bytes), (50, 500));
    }

    #[test]
    fn a_large_group_of_pictures_is_not_kept() {
        let mut kept = Kept::default();
        kept.push(Frame { data: vec![0; KEPT_BYTES], ..frame(0, true) }, 0);
        kept.push(frame(40, false), 0);
        assert_eq!((kept.frames.len(), kept.bytes, kept.given), (0, 0, 0));
        kept.push(frame(80, true), 0);
        assert_eq!(kept.frames.len(), 1);
    }

    #[test]
    fn a_full_player_gets_the_end_of_a_stream_again() {
        let mut ends = Ends::default();
        let mut calls = 0;
        let mut give = |ends: &mut Ends, answer| {
            ends.give(EsStream::Audio, || {
                calls += 1;
                Ok(answer)
            })
        };
        give(&mut ends, Submit::Accepted).unwrap();
        ends.reach(EsStream::Audio);
        for answer in [Submit::Full, Submit::Accepted, Submit::Accepted] {
            give(&mut ends, answer).unwrap();
        }
        ends.reopen();
        give(&mut ends, Submit::Accepted).unwrap();
        assert_eq!((calls, ends.due), (3, [false; 2]));
    }

    #[test]
    fn the_frames_before_the_start_take_no_time() {
        assert_eq!(hurry(1000, 40, 0), (1000, 40));
        assert_eq!(hurry(1000, 40, 1000), (1000, 40));
        assert_eq!(hurry(0, 40, 1600), (1500, 1));
        assert_eq!(hurry(1599, 40, 1600), (1599, 1));
    }

    #[test]
    fn a_player_starts_only_after_its_seek() {
        let opened = Opened::default();
        assert!(!opened.can_start());
        opened.event(&EsPlayerEvent::Prepared { success: true });
        assert!(opened.can_start());
        opened.seeking.store(true, Ordering::SeqCst);
        assert!(!opened.can_start());
        opened.event(&EsPlayerEvent::SeekDone);
        assert!(opened.can_start());
    }

    #[test]
    fn a_mix_to_stereo_keeps_the_sides_and_the_level() {
        let bytes = |samples: &[i32]| samples.iter().flat_map(|sample| sample.to_le_bytes()).collect::<Vec<u8>>();
        for channels in [3, 4, 5, 6, 8] {
            // The low channel of 5.1 and 7.1 is not in the mix, as in the mix of ATSC A/52.
            assert_eq!(stereo(&bytes(&vec![1000; channels]), channels), bytes(&[1000, 1000]), "{channels} channels");
        }
        let mixed = stereo(&bytes(&[1_000_000, 0, 0, 500, 1_000_000, 0]), 6);
        assert_eq!(mixed[4..], [0; 4]);
        assert!(i32::from_le_bytes(mixed[..4].try_into().unwrap()) > 700_000);
    }
}
