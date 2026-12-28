//! The C API of android.media.MediaCodec. The JNI code of the backend reads the Java buffers and calls these functions.

use std::ffi::{CStr, c_char};
use std::sync::atomic::{AtomicI32, Ordering};
use std::sync::{Arc, Mutex};

use tizenforge_media::{EsStream, MasteringDisplay, VideoColor};
use tizenforge_system_drm::{Subsample, code};

use crate::backend::{lock, log};
use crate::drm::{self, Crypto};
use crate::format::Format;
use crate::player::{self, Output, Player};
use crate::software;

pub struct Codec {
    format: Format,
    /// The rendered frames since the configure or the last flush. It changes only with the player lock.
    renders: AtomicI32,
    /// The picture size that the app knows. It changes only with the player lock.
    picture: [AtomicI32; 2],
    player: Mutex<Arc<Player>>,
}

impl Codec {
    fn stream(&self) -> EsStream {
        self.format.stream()
    }

    fn player(&self) -> Arc<Player> {
        lock(&self.player).clone()
    }

    /// Another app can take the player while this app is in the background. An app can then configure its stopped codec again.
    fn replace_failed_player(&self) {
        let mut current = lock(&self.player);
        if current.error() == 0 {
            return;
        }
        let Some(new) = player::acquire(None, false) else { return };
        log!("media: a new player after the error {}", current.error());
        let audio = i32::from(self.stream() == EsStream::Audio);
        {
            let (mut old, mut new) = (current.lock(), new.lock());
            old.audio_codecs -= audio;
            new.audio_codecs += audio;
            // The app can keep its AudioTrack.
            new.own_sound = old.own_sound;
        }
        player::release(&std::mem::replace(&mut *current, new));
    }

    /// Gives true when the size is new for the app.
    fn know_picture(&self, (width, height): (i32, i32)) -> bool {
        let old_width = self.picture[0].swap(width, Ordering::Relaxed);
        let old_height = self.picture[1].swap(height, Ordering::Relaxed);
        (old_width, old_height) != (width, height)
    }
}

#[repr(C)]
pub struct CodecOutput {
    pts_us: i64,
    size: i32,
    flags: i32,
    /// The new picture size, or 0 when it is the size of the output before.
    width: i32,
    height: i32,
}

/// # Safety
/// `ptr` and `size` must give readable memory, or `ptr` must be NULL.
pub(crate) unsafe fn bytes<'a>(ptr: *const u8, size: usize) -> &'a [u8] {
    if ptr.is_null() || size == 0 { &[] } else { unsafe { std::slice::from_raw_parts(ptr, size) } }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_new(name: *const c_char, join: *const Codec, own: bool) -> *mut Codec {
    let Some(format) = unsafe { CStr::from_ptr(name) }.to_str().ok().and_then(Format::of_name) else {
        return std::ptr::null_mut();
    };
    let join = unsafe { join.as_ref() }.map(Codec::player);
    let Some(player) = player::acquire(join.as_ref(), own) else {
        return std::ptr::null_mut();
    };
    if format.stream() == EsStream::Audio {
        player.lock().audio_codecs += 1;
    }
    Box::into_raw(Box::new(Codec { format, renders: AtomicI32::new(0), picture: Default::default(), player: Mutex::new(player) }))
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_release(codec: *mut Codec) {
    if codec.is_null() {
        return;
    }
    let codec = unsafe { Box::from_raw(codec) };
    if codec.stream() == EsStream::Audio {
        codec.player().lock().audio_codecs -= 1;
    }
    player::release(&codec.player());
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_set_video_format(codec: *const Codec, width: i32, height: i32, fps: f32) {
    let codec = unsafe { &*codec };
    if codec.stream() == EsStream::Video {
        codec.replace_failed_player();
        let player = codec.player();
        let mut state = player.lock();
        codec.know_picture((width, height));
        state.set_video_format(width, height, fps);
    }
}

/// The static metadata of HDR10, as `MediaFormat.KEY_HDR_STATIC_INFO` has it: a zero byte and 12 little-endian numbers of
/// 16 bits from CTA-861.3.
fn mastering(info: &[u8]) -> Option<(MasteringDisplay, u32, u32)> {
    let (0, numbers) = info.split_first().map(|(kind, rest)| (*kind, rest))? else { return None };
    let n: Vec<u16> = numbers.as_chunks().0.iter().map(|bytes| u16::from_le_bytes(*bytes)).collect();
    if n.len() < 12 {
        return None;
    }
    let point = |i: usize| (f64::from(n[i]) / 50_000.0, f64::from(n[i + 1]) / 50_000.0);
    let display = MasteringDisplay {
        primaries: [point(0), point(2), point(4)],
        white: point(6),
        max_luminance: f64::from(n[8]),
        min_luminance: f64::from(n[9]) / 10_000.0,
    };
    Some((display, n[10].into(), n[11].into()))
}

/// The colors of `MediaFormat`. Only an HDR video needs them, and only VP9 and AV1 do not have them in each stream.
fn hdr_color(format: Format, standard: i32, transfer: i32, range: i32, info: &[u8]) -> Option<VideoColor> {
    if !matches!(format, Format::Vp9 | Format::Av1) {
        return None;
    }
    // COLOR_TRANSFER_ST2084 and COLOR_TRANSFER_HLG.
    let transfer = match transfer {
        6 => 16,
        7 => 18,
        _ => return None,
    };
    // COLOR_STANDARD_BT709. Each other HDR video has the colors of BT.2020.
    let standard = if standard == 1 { 1 } else { 9 };
    let (mastering, max_content_light, max_frame_light) = mastering(info).map_or((None, 0, 0), |(m, cll, fall)| (Some(m), cll, fall));
    Some(VideoColor {
        matrix: standard,
        transfer,
        primaries: standard,
        full_range: range == 1,
        bits: 10,
        max_content_light,
        max_frame_light,
        mastering,
    })
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_set_video_color(
    codec: *const Codec,
    standard: i32,
    transfer: i32,
    range: i32,
    info: *const u8,
    size: usize,
) {
    let codec = unsafe { &*codec };
    if let Some(color) = hdr_color(codec.format, standard, transfer, range, unsafe { bytes(info, size) }) {
        codec.player().lock().set_video_color(color);
    }
}

/// The HDR10+ data of the next frame.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_set_hdr10_plus(codec: *const Codec, data: *const u8, size: usize) {
    unsafe { &*codec }.player().lock().set_hdr10_plus(unsafe { bytes(data, size) });
}

/// Gives true when the TV or ATL has a decoder on the CPU for a format that the player does not have.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_software_codec(name: *const c_char) -> bool {
    let codec = unsafe { CStr::from_ptr(name) }.to_str().ok().and_then(Format::of_name).and_then(Format::software);
    codec.is_some_and(software::has)
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_configure_audio(codec: *const Codec, csd: *const u8, size: usize, sample_rate: i32, channels: i32) {
    let codec = unsafe { &*codec };
    let csd = unsafe { bytes(csd, size) };
    codec.replace_failed_player();
    codec.player().lock().configure_audio(codec.format, csd, sample_rate, channels);
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_configure_video(codec: *const Codec, config: *const u8, size: usize) {
    let codec = unsafe { &*codec };
    let config = unsafe { bytes(config, size) };
    let player = codec.player();
    let mut state = player.lock();
    codec.renders.store(0, Ordering::Relaxed);
    state.configure_video(codec.format, config);
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_queue(codec: *const Codec, data: *const u8, size: usize, pts_us: i64) -> i32 {
    let codec = unsafe { &*codec };
    let data = (!data.is_null()).then(|| unsafe { bytes(data, size) });
    codec.player().lock().queue(codec.stream(), data, pts_us)
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_queue_config(codec: *const Codec, data: *const u8, size: usize) {
    let codec = unsafe { &*codec };
    codec.player().lock().queue_config(codec.stream(), unsafe { bytes(data, size) });
}

/// The `struct atltv_crypto` of src/backend/host.h. The arrays have `count` elements.
#[repr(C)]
pub struct CryptoInfo {
    session: i32,
    count: i32,
    key_id: [u8; 16],
    iv: [u8; 16],
    clear: *const i32,
    encrypted: *const i32,
}

impl CryptoInfo {
    /// Gives `None` when the sizes are not the sizes of the packet.
    unsafe fn subsamples(&self, size: usize) -> Option<Vec<Subsample>> {
        let mut total = 0;
        let mut subsamples = Vec::new();
        for i in 0..usize::try_from(self.count).ok()? {
            let clear = u32::try_from(unsafe { *self.clear.add(i) }).ok()?;
            let encrypted = u32::try_from(unsafe { *self.encrypted.add(i) }).ok()?;
            total += u64::from(clear) + u64::from(encrypted);
            subsamples.push(Subsample { clear, encrypted });
        }
        (total == size as u64).then_some(subsamples)
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_set_secure(codec: *const Codec) {
    unsafe { &*codec }.player().lock().set_secure();
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_queue_secure(
    codec: *const Codec,
    data: *const u8,
    size: usize,
    crypto: *const CryptoInfo,
    pts_us: i64,
) -> i32 {
    let (codec, info) = unsafe { (&*codec, &*crypto) };
    let data = unsafe { bytes(data, size) };
    let Some(subsamples) = (unsafe { info.subsamples(size) }) else { return code::BAD_REQUEST };
    // A clear packet needs no session, so an app can play the clear start of a stream before it has the keys.
    let crypto = if subsamples.iter().any(|s| s.encrypted > 0) {
        let Some(session) = drm::session(info.session) else { return code::UNAVAILABLE };
        Some(Crypto { session, key_id: info.key_id, iv: info.iv, subsamples })
    } else {
        None
    };
    codec.player().lock().queue_secure(codec.stream(), Some(data), crypto.as_ref(), pts_us)
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_dequeue(codec: *const Codec, out: *mut CodecOutput) -> bool {
    let codec = unsafe { &*codec };
    let player = codec.player();
    let mut state = player.lock();
    let Some(Output { pts_us, size, flags, picture }) = state.dequeue(codec.stream()) else {
        return false;
    };
    let changed = codec.stream() == EsStream::Video && codec.know_picture(picture);
    let (width, height) = if changed { picture } else { (0, 0) };
    unsafe { out.write(CodecOutput { pts_us, size, flags, width, height }) };
    true
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_rendered(codec: *const Codec, render: bool, pts_us: i64, time_ns: i64) {
    let codec = unsafe { &*codec };
    if codec.stream() == EsStream::Audio {
        codec.player().lock().audio_released();
    } else {
        codec.player().lock().video_released(pts_us, render);
    }
    if !render || codec.stream() != EsStream::Video {
        return;
    }
    let player = codec.player();
    let mut state = player.lock();
    let mut renders = codec.renders.load(Ordering::Relaxed);
    state.rendered(&mut renders);
    codec.renders.store(renders, Ordering::Relaxed);
    if time_ns > 0 {
        state.frame_released(pts_us, time_ns / 1000);
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_flush(codec: *const Codec) {
    let codec = unsafe { &*codec };
    let player = codec.player();
    let mut state = player.lock();
    codec.renders.store(0, Ordering::Relaxed);
    state.flush(codec.stream());
}

/// The error that the player gave, or 0. An asynchronous codec reports it with onError.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_error(codec: *const Codec) -> i32 {
    unsafe { codec.as_ref() }.map_or(0, |codec| codec.player().error())
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_set_visible(codec: *const Codec, visible: bool) {
    unsafe { &*codec }.player().lock().set_visible(visible);
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_player_state(codec: *const Codec) -> i32 {
    unsafe { codec.as_ref() }.map_or(4, |codec| codec.player().lock().player_state())
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_play(codec: *const Codec, play: bool) {
    if let Some(codec) = unsafe { codec.as_ref() } {
        codec.player().lock().play(play);
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_seek(codec: *const Codec, ms: i64) {
    if let Some(codec) = unsafe { codec.as_ref() } {
        let player = codec.player();
        let mut state = player.lock();
        state.forget_sound();
        state.seek_player(ms.max(0));
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_set_volume(codec: *const Codec, volume: f32) {
    if let Some(codec) = unsafe { codec.as_ref() } {
        codec.player().lock().set_gain(volume);
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_set_speed(codec: *const Codec, speed: f32) {
    if let Some(codec) = unsafe { codec.as_ref() } {
        codec.player().lock().set_speed(f64::from(speed));
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_take_seek(codec: *const Codec) -> i64 {
    unsafe { codec.as_ref() }.map_or(-1, |codec| codec.player().lock().take_seek(codec.stream()))
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_codec_position(codec: *const Codec) -> i64 {
    unsafe { codec.as_ref() }.map_or(0, |codec| codec.player().lock().playing_ms())
}

#[cfg(test)]
mod tests {
    use super::*;

    // The build for the TV has no fake player.
    #[cfg(not(target_arch = "arm"))]
    #[test]
    fn a_codec_that_lost_its_player_gets_a_new_one_at_its_next_configure() {
        // SAFETY: the name is a C string, and the codec lives until its release.
        unsafe {
            let codec = atltv_codec_new(c"h264".as_ptr(), std::ptr::null(), true);
            let configure = || {
                atltv_codec_set_video_format(codec, 1920, 1080, 30.0);
                atltv_codec_configure_video(codec, std::ptr::null(), 0);
            };
            configure();
            let first = (*codec).player();
            configure();
            assert!(Arc::ptr_eq(&first, &(*codec).player()));
            first.lock().own_sound = true;
            first.fail(crate::es::error::RECLAIMED);
            assert_eq!(atltv_codec_error(codec), crate::es::error::RECLAIMED);
            configure();
            assert!(!Arc::ptr_eq(&first, &(*codec).player()));
            assert_eq!((atltv_codec_error(codec), first.lock().codecs), (0, 0));
            assert!((*codec).player().lock().own_sound);
            atltv_codec_release(codec);
        }
    }

    #[test]
    fn hdr_static_info_becomes_the_colors_of_the_player() {
        let numbers: [u16; 12] = [34000, 16000, 13250, 34500, 7500, 3000, 15635, 16450, 1000, 50, 800, 400];
        let mut info = vec![0];
        info.extend(numbers.iter().flat_map(|n| n.to_le_bytes()));
        let color = hdr_color(Format::Vp9, 6, 6, 2, &info).unwrap();
        assert_eq!((color.matrix, color.transfer, color.primaries, color.full_range, color.bits), (9, 16, 9, false, 10));
        assert_eq!((color.max_content_light, color.max_frame_light), (800, 400));
        let mastering = color.mastering.unwrap();
        assert_eq!(mastering.primaries, [(0.68, 0.32), (0.265, 0.69), (0.15, 0.06)]);
        assert_eq!((mastering.white, mastering.max_luminance, mastering.min_luminance), ((0.3127, 0.329), 1000.0, 0.005));
        assert_eq!(hdr_color(Format::Av1, 6, 7, 0, &[]).unwrap().mastering, None);
        assert_eq!(hdr_color(Format::Vp9, 1, 3, 2, &[]), None);
        assert_eq!(hdr_color(Format::Hevc, 6, 6, 2, &info), None);
    }
}
