//! The tags and the frames of MediaMetadataRetriever through the metadata extractor of the TV.

use std::ffi::{CStr, c_char, c_int, c_void};
use std::ptr;
use std::sync::atomic::{AtomicBool, Ordering};

use tizenforge_app::ErrorKind;
use tizenforge_media::{ExtractedData, MetadataExtractor, MetadataKey};

use crate::backend::log;

const MAX_MAPPED: i64 = 128 << 20;

static MISSING: AtomicBool = AtomicBool::new(false);

#[repr(C)]
#[derive(Clone, Copy)]
pub struct Info {
    duration_ms: i64,
    width: i64,
    height: i64,
    rotation: i64,
    frames: i64,
    fps: f64,
    video: bool,
    audio: bool,
}

pub struct Metadata {
    extractor: MetadataExtractor,
    info: Info,
}

// An mmap of a part of a file, for a descriptor without a path.
struct Mapping {
    base: *mut c_void,
    length: usize,
    skip: usize,
}

unsafe impl Send for Mapping {}

impl Mapping {
    fn new(fd: c_int, offset: i64, length: i64) -> Option<Mapping> {
        let mut stat = unsafe { std::mem::zeroed::<libc::stat64>() };
        if unsafe { libc::fstat64(fd, &mut stat) } != 0 || offset < 0 || offset >= stat.st_size {
            return None;
        }
        let size = length.min(stat.st_size - offset);
        if size <= 0 || size > MAX_MAPPED {
            return None;
        }
        let page = unsafe { libc::sysconf(libc::_SC_PAGESIZE) } as i64;
        let start = offset & !(page - 1);
        let skip = (offset - start) as usize;
        let length = size as usize + skip;
        let base = unsafe { libc::mmap64(ptr::null_mut(), length, libc::PROT_READ, libc::MAP_PRIVATE, fd, start) };
        (base != libc::MAP_FAILED).then_some(Mapping { base, length, skip })
    }
}

impl AsRef<[u8]> for Mapping {
    fn as_ref(&self) -> &[u8] {
        unsafe { std::slice::from_raw_parts(self.base.cast::<u8>().add(self.skip), self.length - self.skip) }
    }
}

impl Drop for Mapping {
    fn drop(&mut self) {
        unsafe { libc::munmap(self.base, self.length) };
    }
}

/// The number at the start of a value, as atoi and atof read it.
fn leading<T: std::str::FromStr>(value: &str) -> Option<T> {
    let value = value.trim_start();
    let end = value
        .char_indices()
        .find(|&(i, c)| !(c.is_ascii_digit() || c == '.' || (i == 0 && (c == '-' || c == '+'))))
        .map_or(value.len(), |(i, _)| i);
    value[..end].parse().ok()
}

fn info(extractor: &MetadataExtractor) -> Info {
    let value = |key| extractor.value(key).ok().flatten().unwrap_or_default();
    let int = |key| leading::<f64>(&value(key)).map_or(0, |v| v as i64);
    let duration = value(MetadataKey::Duration);
    let duration_ms = if duration.is_empty() { -1 } else { leading::<f64>(&duration).map_or(0, |v| v as i64) };
    let rotate = value(MetadataKey::Rotate);
    let rotation = rotate.find(|c: char| c.is_ascii_digit()).and_then(|i| leading::<i64>(&rotate[i..])).unwrap_or(0) % 360;
    let fps = leading::<f64>(&value(MetadataKey::VideoFps)).unwrap_or(0.0);
    let frames = if fps > 0.0 && duration_ms > 0 { (duration_ms as f64 * fps / 1000.0).round() as i64 } else { 0 };
    Info {
        duration_ms,
        width: int(MetadataKey::VideoWidth),
        height: int(MetadataKey::VideoHeight),
        rotation,
        frames,
        fps,
        video: int(MetadataKey::HasVideo) > 0,
        audio: int(MetadataKey::HasAudio) > 0,
    }
}

fn opened(result: tizenforge_app::Result<MetadataExtractor>, info_out: *mut Info) -> *mut Metadata {
    let extractor = match result {
        Ok(extractor) => extractor,
        Err(e) => {
            if e.kind() == ErrorKind::Missing {
                MISSING.store(true, Ordering::Relaxed);
            } else {
                log!("media: metadata_extractor: {e}");
            }
            return ptr::null_mut();
        }
    };
    let info = info(&extractor);
    if !info.video && !info.audio {
        return ptr::null_mut();
    }
    if !info_out.is_null() {
        unsafe { *info_out = info };
    }
    Box::into_raw(Box::new(Metadata { extractor, info }))
}

impl Metadata {
    fn frame(&self, mut time_us: i64, accurate: bool) -> Option<ExtractedData> {
        let Info { width, height, duration_ms, fps, video, .. } = self.info;
        if !video {
            return None;
        }
        // The extractor has no frame after the last one; Android then gives the last sync frame.
        if fps > 0.0 && duration_ms > 0 {
            time_us = time_us.min((duration_ms as f64 * 1000.0 - 1_000_000.0 / fps).max(0.0) as i64);
        }
        let at = |accurate| self.extractor.frame_at((time_us / 1000) as u64, accurate);
        let frame = match time_us {
            ..0 => self.extractor.frame(),
            // The S90C cannot decode a frame after the sync frame, so give the sync frame.
            _ if accurate => at(true).or_else(|_| at(false)),
            _ => at(false),
        };
        let frame = frame.inspect_err(|e| log!("media: metadata_extractor frame at {time_us} us: {e}")).ok()?;
        if width <= 0 || height <= 0 || frame.len() as i64 != width * height * 3 {
            log!("media: metadata_extractor frame of {} bytes is not RGB888 {width}x{height}", frame.len());
            return None;
        }
        Some(frame)
    }
}

fn give(data: Option<ExtractedData>, bytes: *mut *const u8, size: *mut usize) -> *mut ExtractedData {
    let Some(data) = data else { return ptr::null_mut() };
    unsafe {
        *bytes = data.as_ptr();
        *size = data.len();
    }
    Box::into_raw(Box::new(data))
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_metadata_open_path(path: *const c_char, info: *mut Info) -> *mut Metadata {
    let Ok(path) = unsafe { CStr::from_ptr(path) }.to_str() else { return ptr::null_mut() };
    opened(MetadataExtractor::open(path), info)
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_metadata_open_fd(fd: c_int, offset: i64, length: i64, info: *mut Info) -> *mut Metadata {
    let Some(mapping) = Mapping::new(fd, offset, length) else { return ptr::null_mut() };
    opened(MetadataExtractor::from_buffer(mapping), info)
}

#[unsafe(no_mangle)]
extern "C" fn atltv_metadata_available() -> bool {
    !MISSING.load(Ordering::Relaxed)
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_metadata_close(metadata: *mut Metadata) {
    if !metadata.is_null() {
        drop(unsafe { Box::from_raw(metadata) });
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_metadata_frame(
    metadata: *const Metadata,
    time_us: i64,
    accurate: bool,
    rgb: *mut *const u8,
    size: *mut usize,
) -> *mut ExtractedData {
    give(unsafe { &*metadata }.frame(time_us, accurate), rgb, size)
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_metadata_artwork(metadata: *const Metadata, bytes: *mut *const u8, size: *mut usize) -> *mut ExtractedData {
    let artwork = unsafe { &*metadata }.extractor.artwork().ok().flatten().map(|(data, _)| data);
    give(artwork, bytes, size)
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_metadata_data_free(data: *mut ExtractedData) {
    if !data.is_null() {
        drop(unsafe { Box::from_raw(data) });
    }
}

#[cfg(test)]
mod tests {
    use super::leading;

    #[test]
    fn values_read_as_atoi_and_atof() {
        assert_eq!(leading::<i64>(" 90"), Some(90));
        assert_eq!(leading::<f64>("29.97 fps"), Some(29.97));
        assert_eq!(leading::<f64>("1"), Some(1.0));
        assert_eq!(leading::<i64>("rotate"), None);
    }
}
