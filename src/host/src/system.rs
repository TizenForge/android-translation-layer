//! The panel, the language and the video decoders of the TV for the display, the locale and the codec list of ATL.

use std::ffi::{c_char, c_int};
use std::sync::atomic::{AtomicI32, Ordering};
use std::sync::{Mutex, OnceLock};

use tizenforge_media::{VideoDecoderCodec, video_decoder_codecs};
use tizenforge_system::{
    AddressFamily, ConnectionManager, Information, StorageManager, StorageState, StorageType, StorageWatch, SystemSettings,
    SystemSettingsKey, SystemSettingsWatch, Vconf,
};

use crate::backend::{lock, log, text_of};

#[repr(C)]
pub struct PanelInfo {
    width: c_int,
    height: c_int,
    hdr: bool,
    hdr10_plus: bool,
    nits: c_int,
}

#[repr(C)]
pub struct DecoderCodec {
    name: [c_char; 32],
    width: c_int,
    height: c_int,
    fps: c_int,
}

fn int(value: u32) -> c_int {
    c_int::try_from(value).unwrap_or(c_int::MAX)
}

/// Copies `text` with a NUL at the end into `out` of `size` bytes, cut when it is too long. Gives the length of `text`.
pub(crate) unsafe fn copy_text(text: &str, out: *mut c_char, size: usize) -> usize {
    if !out.is_null() && size > 0 {
        let count = text.len().min(size - 1);
        // SAFETY: the caller gives `size` writable bytes at `out`.
        unsafe {
            std::ptr::copy_nonoverlapping(text.as_ptr().cast::<c_char>(), out, count);
            *out.add(count) = 0;
        }
    }
    text.len()
}

/// Fills the panel fields that the TV gives and keeps the others. Gives false when the TV has no system information.
///
/// # Safety
/// `out` points to a valid `PanelInfo`.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_panel_info(out: *mut PanelInfo) -> bool {
    let panel = match Information::panel() {
        Ok(panel) => panel,
        Err(e) => {
            log!("display: no panel information: {e}");
            return false;
        }
    };
    // SAFETY: the caller gives a valid panel.
    let out = unsafe { &mut *out };
    if let Some((width, height)) = panel.size {
        out.width = int(width);
        out.height = int(height);
    }
    out.hdr = panel.hdr;
    out.hdr10_plus = panel.hdr10_plus;
    out.nits = panel.peak_luminance.map_or(0, int);
    log!("display: Tizen panel {}x{}, HDR {}, HDR10+ {}, {} nits", out.width, out.height, out.hdr, out.hdr10_plus, out.nits);
    true
}

/// The language of the TV menus as a BCP 47 tag, for example `de-DE` from `de_DE.UTF-8`, or an empty text.
fn language_tag() -> String {
    let locale = SystemSettings::locale_language().unwrap_or_default();
    locale.split(['.', '@']).next().unwrap_or_default().replace('_', "-")
}

/// Writes the language tag of the TV into `out` of `size` bytes and gives its length, 0 when the TV gives none.
///
/// # Safety
/// `out` is NULL or has `size` writable bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_language_tag(out: *mut c_char, size: usize) -> usize {
    // SAFETY: the caller gives the buffer.
    unsafe { copy_text(&language_tag(), out, size) }
}

/// The value of a system information key as text, "true" or "false" for a feature key, or an empty text.
fn info_text(key: &str) -> String {
    Information::get::<String>(key)
        .or_else(|_| Information::get::<bool>(key).map(|value| value.to_string()))
        .or_else(|_| Information::get::<i32>(key).map(|value| value.to_string()))
        .unwrap_or_default()
}

/// Writes the value of the system information `key`, for example `http://tizen.org/system/model_name`, into `out`
/// of `size` bytes as text, and gives its length, 0 when the TV does not have the key.
///
/// # Safety
/// `key` is a C text. `out` is NULL or has `size` writable bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_system_info(key: *const c_char, out: *mut c_char, size: usize) -> usize {
    // SAFETY: the caller gives a C text.
    let key = unsafe { text_of(key) };
    let value = if key.is_empty() { String::new() } else { info_text(&key) };
    // SAFETY: the caller gives the buffer.
    unsafe { copy_text(&value, out, size) }
}

/// The settings of the TV that `atltv_system_setting` gives.
const SETTING_DEVICE_NAME: c_int = 0;
const SETTING_COUNTRY: c_int = 1;
const SETTING_TIME_24_HOUR: c_int = 2;
const SETTING_PROXY: c_int = 3;
const SETTING_CAPTIONS: c_int = 4;
const SETTING_VOICE_GUIDE: c_int = 5;

/// The caption switch of the TV menu. The tizen.tvinfo plugin of the TV maps 0 to CAPTION_OFF and 1 to CAPTION_ON.
const CAPTION_KEY: &str = "db/menu/caption/caption";

/// The country of a POSIX locale, for example "DE" from "de_DE.UTF-8".
fn country_of(locale: &str) -> Option<String> {
    let name = locale.split(['.', '@']).next()?;
    let country = name.split('_').nth(1)?;
    (!country.is_empty()).then(|| country.to_owned())
}

fn setting(which: c_int) -> Option<String> {
    match which {
        SETTING_DEVICE_NAME => SystemSettings::device_name().ok(),
        SETTING_COUNTRY => SystemSettings::locale_country().ok().as_deref().and_then(country_of),
        SETTING_TIME_24_HOUR => SystemSettings::locale_time_format_24_hour().ok().map(|on| if on { "24" } else { "12" }.to_owned()),
        SETTING_PROXY => {
            ConnectionManager::new().and_then(|manager| manager.proxy(AddressFamily::IPv4)).ok().filter(|proxy| !proxy.is_empty())
        }
        SETTING_VOICE_GUIDE => voice_guide().map(|on| if on { "1" } else { "0" }.to_owned()),
        SETTING_CAPTIONS => match Vconf::get::<i32>(CAPTION_KEY) {
            Ok(value) => value.map(|on| if on == 1 { "1" } else { "0" }.to_owned()),
            Err(e) => {
                log!("captions: no setting: {e}");
                None
            }
        },
        _ => None,
    }
}

#[cfg(target_arch = "arm")]
fn voice_guide() -> Option<bool> {
    SystemSettings::accessibility_tts().ok()
}

/// The Voice Guide setting that the desktop build simulates, or -1.
#[cfg(not(target_arch = "arm"))]
static DESKTOP_VOICE_GUIDE: AtomicI32 = AtomicI32::new(-1);

#[cfg(not(target_arch = "arm"))]
fn voice_guide() -> Option<bool> {
    match DESKTOP_VOICE_GUIDE.load(Ordering::Acquire) {
        -1 => SystemSettings::accessibility_tts().ok(),
        value => Some(value == 1),
    }
}

/// Simulates a change of the Voice Guide setting in the desktop build.
#[cfg(not(target_arch = "arm"))]
#[unsafe(no_mangle)]
extern "C" fn atltv_desktop_voice_guide(on: bool) {
    DESKTOP_VOICE_GUIDE.store(on.into(), Ordering::Release);
    voice_guide_changed();
}

static VOICE_GUIDE_WATCH: Mutex<Option<SystemSettingsWatch>> = Mutex::new(None);

/// Starts the watch of the Voice Guide setting. Each change calls `voice_guide_changed` of the backend on the main
/// thread. Gives false when the app or the system settings are missing.
#[unsafe(no_mangle)]
extern "C" fn atltv_watch_voice_guide() -> bool {
    let mut watch = lock(&VOICE_GUIDE_WATCH);
    if watch.is_some() {
        return true;
    }
    let Some(app) = crate::speech::application() else {
        log!("voice guide: no watch without an application");
        return false;
    };
    match SystemSettings::watch(app, &[SystemSettingsKey::AccessibilityTts]) {
        Ok(started) => {
            *watch = Some(started);
            true
        }
        Err(e) => {
            log!("voice guide: no watch: {e}");
            false
        }
    }
}

/// The app module calls this on the main thread for `SystemEvent::SystemSettingChanged` of the Voice Guide.
pub fn voice_guide_changed() {
    let state = match voice_guide() {
        Some(true) => "on",
        Some(false) => "off",
        None => "unknown",
    };
    log!("voice guide: changed to {state}");
    // SAFETY: the backend table stays valid until the process ends.
    unsafe { (crate::backend::backend().voice_guide_changed)() };
}

/// Writes the TV setting `which` as text into `out` of `size` bytes and gives its length, 0 when the TV gives none.
///
/// # Safety
/// `out` is NULL or has `size` writable bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_system_setting(which: c_int, out: *mut c_char, size: usize) -> usize {
    // SAFETY: the caller gives the buffer.
    unsafe { copy_text(&setting(which).unwrap_or_default(), out, size) }
}

/// The removable storages of the TV, one line each: the mount folder, a tab and the `Environment.MEDIA_*` state.
fn storage_lines() -> String {
    let storages = match StorageManager::storages() {
        Ok(storages) => storages,
        Err(e) => {
            log!("storage: no list: {e}");
            return String::new();
        }
    };
    let mut lines = String::new();
    for storage in storages.iter().filter(|s| s.kind == StorageType::External) {
        let state = match storage.state {
            StorageState::Mounted => "mounted",
            StorageState::MountedReadOnly => "mounted_ro",
            StorageState::Removed => "removed",
            StorageState::Unmountable => "unmountable",
            StorageState::Other(_) => "unknown",
        };
        lines.push_str(&format!("{}\t{state}\n", storage.root_directory.display()));
    }
    lines
}

/// Writes the removable storages of the TV as text into `out` of `size` bytes and gives the length of the text.
///
/// # Safety
/// `out` is NULL or has `size` writable bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_storage_volumes(out: *mut c_char, size: usize) -> usize {
    // SAFETY: the caller gives the buffer.
    unsafe { copy_text(&storage_lines(), out, size) }
}

static STORAGE_WATCH: Mutex<Option<StorageWatch>> = Mutex::new(None);

/// Starts the watch of the removable storages. Each change calls `storages_changed` of the backend on the main thread.
#[unsafe(no_mangle)]
extern "C" fn atltv_watch_storages() -> bool {
    let mut watch = lock(&STORAGE_WATCH);
    if watch.is_some() {
        return true;
    }
    let Some(app) = crate::speech::application() else {
        log!("storage: no watch without an application");
        return false;
    };
    match StorageManager::watch(app) {
        Ok(started) => {
            *watch = Some(started);
            true
        }
        Err(e) => {
            log!("storage: no watch: {e}");
            false
        }
    }
}

/// The app module calls this on the main thread for `SystemEvent::StorageChanged`.
pub fn storages_changed() {
    log!("storage: changed");
    // SAFETY: the backend table stays valid until the process ends.
    unsafe { (crate::backend::backend().storages_changed)() };
}

/// The resource categories belong to a family of chips, and a TV with a smaller panel can have a weaker one. Tizen 3.0 also
/// gives a category for an 8K stream on a 4K TV.
fn limit_to_panel(codecs: &mut [VideoDecoderCodec], panel: Option<(u32, u32)>) {
    let limit = match panel {
        Some((width, _)) if width < 3840 => (1920, 1080),
        Some((width, _)) if width < 7680 => (3840, 2160),
        _ => return,
    };
    for codec in codecs {
        (codec.max_width, codec.max_height) = (codec.max_width.min(limit.0), codec.max_height.min(limit.1));
    }
}

/// The codecs for a TV that does not list its decoders. AV1 is not in it, because a TV with an old Tizen can lack its
/// decoder, and an app then takes another format.
fn careful_decoders(panel: Option<(u32, u32)>) -> Vec<VideoDecoderCodec> {
    let codec = |name: &str, (max_width, max_height), max_framerate| VideoDecoderCodec {
        decoder: -1,
        name: name.to_owned(),
        max_width,
        max_height,
        max_framerate,
    };
    let (hd, uhd) = ((1920, 1080), (3840, 2160));
    if panel.is_some_and(|(width, _)| width >= uhd.0) {
        vec![codec("H264", uhd, 30), codec("H264", hd, 60), codec("HEVC", uhd, 60), codec("VP9", uhd, 60)]
    } else {
        vec![codec("H264", hd, 60), codec("HEVC", hd, 60), codec("VP9", hd, 60)]
    }
}

fn decoders() -> &'static [VideoDecoderCodec] {
    static DECODERS: OnceLock<Vec<VideoDecoderCodec>> = OnceLock::new();
    DECODERS.get_or_init(|| {
        let panel = || Information::panel().ok().and_then(|panel| panel.size);
        let mut codecs = video_decoder_codecs().unwrap_or_else(|e| {
            log!("media: no TV decoder list: {e}");
            careful_decoders(panel())
        });
        if codecs.iter().any(|codec| codec.decoder == -1) {
            limit_to_panel(&mut codecs, panel());
        }
        for codec in &codecs {
            log!("media: TV decoder {}, {}x{} at {} fps", codec.name, codec.max_width, codec.max_height, codec.max_framerate);
        }
        codecs
    })
}

/// Gives false for a codec of `MediaCodecList` that this TV does not have.
#[cfg(target_arch = "arm")]
fn has_codec(name: &str) -> bool {
    match name {
        "h264" | "hevc" | "vp9" | "av1" => decoders().iter().any(|codec| codec.name.eq_ignore_ascii_case(name)),
        "opus" => tizenforge_media::EsPlayer::has_opus(),
        _ => true,
    }
}

/// The desktop build has each codec. The variable `ATLTV_NO_CODEC` simulates a TV without one of them.
#[cfg(not(target_arch = "arm"))]
fn has_codec(name: &str) -> bool {
    std::env::var("ATLTV_NO_CODEC").as_deref() != Ok(name)
}

/// # Safety
/// `name` is a C string.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_has_codec(name: *const c_char) -> bool {
    has_codec(&unsafe { text_of(name) })
}

/// Writes up to `capacity` codecs of the video decoders of the TV into `out` and gives their total number.
///
/// # Safety
/// `out` is NULL or has room for `capacity` entries.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_video_decoders(out: *mut DecoderCodec, capacity: usize) -> usize {
    let codecs = decoders();
    let room = if out.is_null() { 0 } else { capacity };
    for (index, codec) in codecs.iter().enumerate().take(room) {
        // SAFETY: the caller gives room for `capacity` entries.
        let entry = unsafe { &mut *out.add(index) };
        // SAFETY: the name array is writable.
        unsafe { copy_text(&codec.name, entry.name.as_mut_ptr(), entry.name.len()) };
        entry.width = int(codec.max_width);
        entry.height = int(codec.max_height);
        entry.fps = int(codec.max_framerate);
    }
    codecs.len()
}

/// The newest OpenGL ES version of the driver in the 0xMMMMmmmm form of `ConfigurationInfo`, or 0 before the host knows it.
static GLES_VERSION: AtomicI32 = AtomicI32::new(0);

/// The version from a `GL_VERSION` text, for example 0x30002 from "OpenGL ES 3.2 v1.r20p0".
pub fn gles_version_of(text: &str) -> Option<i32> {
    let number = text.strip_prefix("OpenGL ES ")?.split_whitespace().next()?;
    let (major, minor) = number.split_once('.')?;
    let (major, minor) = (major.parse::<i32>().ok()?, minor.parse::<i32>().ok()?);
    Some(major << 16 | minor)
}

pub fn set_gles_version(version: i32) {
    GLES_VERSION.store(version, Ordering::Release);
}

/// Gives the newest OpenGL ES version of the driver in the 0xMMMMmmmm form, or 0 when the host does not know it.
#[unsafe(no_mangle)]
extern "C" fn atltv_gles_version() -> c_int {
    GLES_VERSION.load(Ordering::Acquire)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn gles_version_comes_from_the_version_text() {
        assert_eq!(gles_version_of("OpenGL ES 3.2 v1.r20p0-01rel0"), Some(0x30002));
        assert_eq!(gles_version_of("OpenGL ES 2.0"), Some(0x20000));
        assert_eq!(gles_version_of("4.6.0 NVIDIA"), None);
    }

    #[test]
    fn a_tv_without_a_decoder_list_has_no_av1() {
        let limits = |panel| {
            let codecs = careful_decoders(panel);
            assert!(codecs.iter().all(|codec| codec.name != "AV1"));
            codecs.iter().map(|codec| (codec.name.clone(), codec.max_width, codec.max_framerate)).collect::<Vec<_>>()
        };
        let uhd = limits(Some((3840, 2160)));
        assert!(uhd.contains(&("HEVC".into(), 3840, 60)) && uhd.contains(&("H264".into(), 3840, 30)));
        assert_eq!(limits(Some((7680, 4320))), uhd);
        assert!(limits(Some((1920, 1080))).iter().all(|limit| limit.1 == 1920));
        assert_eq!(limits(None), limits(Some((1366, 768))));
    }

    #[test]
    fn the_panel_limits_the_decoders_of_the_categories() {
        let width = |panel| {
            let mut codecs = careful_decoders(Some((3840, 2160)));
            codecs[0].max_width = 7680;
            limit_to_panel(&mut codecs, panel);
            codecs[0].max_width
        };
        assert_eq!([Some((1920, 1080)), Some((3840, 2160)), Some((7680, 4320)), None].map(width), [1920, 3840, 7680, 7680]);
    }

    #[test]
    fn copy_text_cuts_and_ends_with_nul() {
        let mut out = [1 as c_char; 4];
        assert_eq!(unsafe { copy_text("en-US", out.as_mut_ptr(), out.len()) }, 5);
        assert_eq!(out, [b'e' as c_char, b'n' as c_char, b'-' as c_char, 0]);
    }

    #[test]
    fn country_of_takes_the_territory() {
        assert_eq!(country_of("de_DE.UTF-8").as_deref(), Some("DE"));
        assert_eq!(country_of("sr_RS@latin").as_deref(), Some("RS"));
        assert_eq!(country_of("en_GB").as_deref(), Some("GB"));
        assert_eq!(country_of("C"), None);
        assert_eq!(country_of("en_.UTF-8"), None);
    }
}

/// Opens the URI in the app that the TV chooses for it, for example the browser. Gives 0 when the TV accepted the request.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_open_uri(uri: *const c_char) -> c_int {
    let uri = unsafe { text_of(uri) };
    #[cfg(target_arch = "arm")]
    {
        use tizenforge_app::{AppControl, operations};
        let request = AppControl { operation: Some(operations::VIEW.into()), uri: Some(uri.clone()), ..AppControl::default() };
        match request.send_launch_request() {
            Ok(()) => {
                log!("open uri: {uri}");
                0
            }
            Err(error) => {
                log!("open uri {uri}: {error}");
                -1
            }
        }
    }
    #[cfg(not(target_arch = "arm"))]
    {
        log!("open uri {uri}: the desktop has no app for it");
        -1
    }
}
