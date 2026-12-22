//! The PCM output of AudioTrack and OpenSL ES and the PCM input of AudioRecord, for 16-bit samples with 1 or 2 channels.

use std::ffi::{c_int, c_uint, c_void};
use std::ptr;
use std::sync::atomic::{AtomicI32, AtomicU32, Ordering};
use std::sync::{Mutex, Once};
use std::time::Duration;

use tizenforge_media::{
    AudioCapture, AudioChannel, AudioDevice, AudioDeviceIoDirection, AudioDeviceType, AudioManager, AudioPlayback, AudioPlaybackState,
    AudioSampleType, DeviceWatch,
};

use tizenforge_system::{Vconf, VconfWatch};

use crate::backend::log;

fn status(what: &str, result: tizenforge_app::Result<()>) -> c_int {
    match result {
        Ok(()) => 0,
        Err(e) => {
            log!("media: audio_out {what}: {e}");
            -1
        }
    }
}

unsafe fn output<'a>(out: *const AudioPlayback) -> &'a AudioPlayback {
    unsafe { &*out }
}

#[unsafe(no_mangle)]
extern "C" fn atltv_audio_out_open(rate: c_int, channels: c_int) -> *mut AudioPlayback {
    let channel = match channels {
        1 => AudioChannel::Mono,
        2 => AudioChannel::Stereo,
        _ => return ptr::null_mut(),
    };
    let Ok(rate) = u32::try_from(rate) else { return ptr::null_mut() };
    match AudioPlayback::new(rate, channel, AudioSampleType::S16Le) {
        Ok(playback) => {
            log!("media: audio_out {rate} Hz, {channels} channels");
            Box::into_raw(Box::new(playback))
        }
        Err(e) => {
            // The desktop has no audio-io library, so it logs this once.
            static FAILED: Once = Once::new();
            FAILED.call_once(|| log!("media: audio_out {rate} Hz, {channels} channels: {e}"));
            ptr::null_mut()
        }
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_audio_out_close(out: *mut AudioPlayback) {
    if !out.is_null() {
        drop(unsafe { Box::from_raw(out) });
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_audio_out_unprepare(out: *const AudioPlayback) -> c_int {
    status("unprepare", unsafe { output(out) }.unprepare())
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_audio_out_play(out: *const AudioPlayback, play: bool) -> c_int {
    status(if play { "play" } else { "pause" }, unsafe { output(out) }.set_playing(play))
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_audio_out_prepared(out: *const AudioPlayback) -> bool {
    unsafe { output(out) }.state() != AudioPlaybackState::Idle
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_audio_out_flush(out: *const AudioPlayback) -> c_int {
    status("flush", unsafe { output(out) }.flush())
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_audio_out_write(out: *const AudioPlayback, pcm: *const c_void, bytes: c_uint) -> c_int {
    if pcm.is_null() {
        return -1;
    }
    let samples = unsafe { std::slice::from_raw_parts(pcm.cast::<u8>(), bytes as usize) };
    match unsafe { output(out) }.write(samples) {
        Ok(written) => c_int::try_from(written).unwrap_or(c_int::MAX),
        Err(e) => {
            log!("media: audio_out write: {e}");
            -1
        }
    }
}

/// The rate of the default PulseAudio sink, which the output plays to, or 0 when it is not known.
#[unsafe(no_mangle)]
extern "C" fn atltv_audio_out_sample_rate() -> c_int {
    static RATE: AtomicU32 = AtomicU32::new(0);
    let rate = RATE.load(Ordering::Relaxed);
    if rate != 0 {
        return c_int::try_from(rate).unwrap_or(0);
    }
    match AudioManager::output_sample_rate(Duration::from_secs(2)) {
        Ok(rate) => {
            log!("media: output sample rate {rate}");
            RATE.store(rate, Ordering::Relaxed);
            c_int::try_from(rate).unwrap_or(0)
        }
        Err(e) => {
            log!("media: output sample rate: {e}");
            0
        }
    }
}

/// The frames in one buffer of an output at the output rate, or 0 when it is not known.
#[unsafe(no_mangle)]
extern "C" fn atltv_audio_out_frames_per_buffer() -> c_int {
    static FRAMES: AtomicU32 = AtomicU32::new(0);
    let frames = FRAMES.load(Ordering::Relaxed);
    if frames != 0 {
        return c_int::try_from(frames).unwrap_or(0);
    }
    let Ok(rate) = u32::try_from(atltv_audio_out_sample_rate()) else { return 0 };
    if rate == 0 {
        return 0;
    }
    let size = AudioPlayback::new(rate, AudioChannel::Stereo, AudioSampleType::S16Le).and_then(|out| out.buffer_size());
    match size {
        Ok(bytes) => {
            // 4 bytes for each frame of stereo 16-bit PCM.
            let frames = u32::try_from(bytes / 4).unwrap_or(0);
            log!("media: output buffer {frames} frames");
            FRAMES.store(frames, Ordering::Relaxed);
            c_int::try_from(frames).unwrap_or(0)
        }
        Err(e) => {
            log!("media: output buffer size: {e}");
            0
        }
    }
}

fn channel(channels: c_int) -> Option<AudioChannel> {
    match channels {
        1 => Some(AudioChannel::Mono),
        2 => Some(AudioChannel::Stereo),
        _ => None,
    }
}

/// Gives `None` for a rate or a channel count that the input cannot take.
fn capture(rate: c_int, channels: c_int) -> Option<tizenforge_app::Result<AudioCapture>> {
    Some(AudioCapture::new(u32::try_from(rate).ok()?, channel(channels)?, AudioSampleType::S16Le))
}

#[unsafe(no_mangle)]
extern "C" fn atltv_audio_in_open(rate: c_int, channels: c_int) -> *mut AudioCapture {
    match capture(rate, channels) {
        Some(Ok(input)) => {
            log!("media: audio_in {rate} Hz, {channels} channels");
            Box::into_raw(Box::new(input))
        }
        Some(Err(e)) => {
            log!("media: audio_in {rate} Hz, {channels} channels: {e}");
            ptr::null_mut()
        }
        None => ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_audio_in_close(input: *mut AudioCapture) {
    if !input.is_null() {
        drop(unsafe { Box::from_raw(input) });
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_audio_in_record(input: *const AudioCapture, record: bool) -> c_int {
    let input = unsafe { &*input };
    status(if record { "record" } else { "stop recording" }, if record { input.prepare() } else { input.unprepare() })
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_audio_in_read(input: *const AudioCapture, pcm: *mut c_void, bytes: c_uint) -> c_int {
    if pcm.is_null() {
        return -1;
    }
    let samples = unsafe { std::slice::from_raw_parts_mut(pcm.cast::<u8>(), bytes as usize) };
    match unsafe { &*input }.read(samples) {
        Ok(read) => c_int::try_from(read).unwrap_or(c_int::MAX),
        Err(e) => {
            log!("media: audio_in read: {e}");
            -1
        }
    }
}

/// The bytes of one buffer of the input, or -1 when the TV has no input for the rate and the channels.
#[unsafe(no_mangle)]
extern "C" fn atltv_audio_in_buffer_size(rate: c_int, channels: c_int) -> c_int {
    match capture(rate, channels).map(|input| input.and_then(|input| input.buffer_size())) {
        Some(Ok(bytes)) => c_int::try_from(bytes).unwrap_or(c_int::MAX),
        Some(Err(e)) => {
            log!("media: audio_in buffer size {rate} Hz, {channels} channels: {e}");
            -1
        }
        None => -1,
    }
}

/// The Tizen `sound_device_type_e` value of a device type, which the Java side maps to the Android type.
fn device_type_number(kind: AudioDeviceType) -> c_int {
    use AudioDeviceType::*;
    match kind {
        BuiltinSpeaker => 0,
        BuiltinReceiver => 1,
        BuiltinMic => 2,
        AudioJack => 3,
        BluetoothMedia => 4,
        Hdmi => 5,
        Forwarding => 6,
        UsbAudio => 7,
        BluetoothVoice => 8,
        Network => 9,
        Other(value) => c_int::try_from(value).unwrap_or(-1),
    }
}

/// The Samsung Sound Output setting, a `SOUND_TV_OUTPUT_*` route. The public `sound_manager_get_current_media_playback_device_type`
/// gives the TV speaker while this setting selects another output.
const SPEAKER_SELECTION_KEY: &str = "file/private/sound/feature/SpeakerSelection";

/// The Tizen `sound_device_type_e` that a `SOUND_TV_OUTPUT_*` route plays to, from `RouteValues` of
/// `Tizen.TV.Connectivity.ExternalSpeaker.dll`. The dual routes also play to the TV speaker, so they give the other device.
fn route_device_type(route: i32) -> Option<AudioDeviceType> {
    use AudioDeviceType::*;
    Some(match route {
        0 => BuiltinSpeaker,
        1 | 2 | 8 | 9 | 11 | 12 | 17 | 18 => Hdmi,
        3 | 5 | 6 => BluetoothMedia,
        4 | 10 | 16 => Network,
        13 | 14 => AudioJack,
        15 => UsbAudio,
        _ => return None,
    })
}

fn playback_device_type() -> Result<AudioDeviceType, String> {
    match Vconf::get::<i32>(SPEAKER_SELECTION_KEY) {
        Ok(Some(route)) => route_device_type(route).ok_or_else(|| format!("unknown sound output route {route}")),
        Ok(None) => AudioManager::media_playback_device_type().map_err(|e| e.to_string()),
        Err(e) => AudioManager::media_playback_device_type().map_err(|fallback| format!("{SPEAKER_SELECTION_KEY}: {e}, {fallback}")),
    }
}

/// The Tizen `sound_device_type_e` of the device that plays media, as the Sound Output setting of the TV selects it,
/// or -1 when the TV does not tell it.
#[unsafe(no_mangle)]
extern "C" fn atltv_audio_playback_device_type() -> c_int {
    static LAST: AtomicI32 = AtomicI32::new(i32::MIN);
    let (number, text) = match playback_device_type() {
        Ok(kind) => (device_type_number(kind), format!("{kind:?}")),
        Err(e) => (-1, e),
    };
    if LAST.swap(number, Ordering::Relaxed) != number {
        log!("media: playback device: {text}");
    }
    number
}

/// Writes the id, the Tizen `sound_device_type_e` and the `sound_device_io_direction_e` of each connected sound
/// device as 3 ints to `out`, for at most `max` devices. Gives the count, or -1 when the sound manager is missing.
///
/// # Safety
///
/// `out` must point to `3 * max` ints.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_audio_devices(out: *mut c_int, max: c_int) -> c_int {
    let devices = match AudioManager::devices() {
        Ok(devices) => devices,
        Err(e) => {
            log!("media: sound devices: {e}");
            return -1;
        }
    };
    let mut count = 0;
    for device in devices.iter().take(usize::try_from(max).unwrap_or(0)) {
        let direction = match device.direction {
            AudioDeviceIoDirection::Input => 0,
            AudioDeviceIoDirection::Output => 1,
            AudioDeviceIoDirection::InputAndOutput => 2,
        };
        let at = 3 * count as usize;
        // SAFETY: the caller gives room for 3 * max ints, and count < max.
        unsafe {
            *out.add(at) = device.id;
            *out.add(at + 1) = device_type_number(device.kind);
            *out.add(at + 2) = direction;
        }
        count += 1;
    }
    count
}

static DEVICE_WATCH: Mutex<Option<DeviceWatch>> = Mutex::new(None);
static OUTPUT_WATCH: Mutex<Option<VconfWatch>> = Mutex::new(None);

/// Starts the watch of the sound device connections and of the Sound Output setting. Each change calls
/// `audio_devices_changed` of the backend on the main thread. Gives false when the sound manager or the app is missing.
#[unsafe(no_mangle)]
extern "C" fn atltv_audio_watch_devices() -> bool {
    let mut watch = crate::backend::lock(&DEVICE_WATCH);
    if watch.is_some() {
        return true;
    }
    let Some(app) = crate::speech::application() else {
        return false;
    };
    match Vconf::watch(app, SPEAKER_SELECTION_KEY) {
        Ok(started) => *crate::backend::lock(&OUTPUT_WATCH) = Some(started),
        Err(e) => log!("media: sound output watch: {e}"),
    }
    match AudioManager::watch_devices(app) {
        Ok(started) => {
            *watch = Some(started);
            true
        }
        Err(e) => {
            log!("media: sound device watch: {e}");
            false
        }
    }
}

/// Whether the app module gives `SystemEvent::VconfChanged` of this key to [`output_changed`].
pub fn is_output_key(key: &str) -> bool {
    key == SPEAKER_SELECTION_KEY
}

/// The app module calls this on the main thread when the Sound Output setting changes.
pub fn output_changed() {
    atltv_audio_playback_device_type();
    // SAFETY: the backend table stays valid until the process ends.
    unsafe { (crate::backend::backend().audio_devices_changed)() };
}

/// The app module calls this on the main thread for `MediaEvent::AudioDeviceConnectionChanged`.
pub fn devices_changed(device: &AudioDevice, connected: bool) {
    log!("media: sound device {} {:?} '{}' {}", device.id, device.kind, device.name, if connected { "connected" } else { "removed" });
    // SAFETY: the backend table stays valid until the process ends.
    unsafe { (crate::backend::backend().audio_devices_changed)() };
}
