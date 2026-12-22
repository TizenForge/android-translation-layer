// Counts the frames that the game presents, logs the rate, and saves chosen frames for an offline check.
use super::{Ptr, loader};
use std::ffi::{c_char, c_int, c_uint};
use std::mem::transmute;
use std::sync::Mutex;
use std::sync::atomic::{AtomicPtr, AtomicU32, Ordering};
use std::time::Instant;

const STATS_EVERY: u32 = 600;
const MAX_DUMPS: usize = 8;
const EGL_HEIGHT: c_int = 0x3056;
const EGL_WIDTH: c_int = 0x3057;
const DUMP_STEP: usize = 2;
const GL_RGBA: c_uint = 0x1908;
const GL_UNSIGNED_BYTE: c_uint = 0x1401;

type EglQuerySurface = unsafe extern "C" fn(dpy: Ptr, surface: Ptr, attribute: c_int, value: *mut c_int) -> c_uint;
type EglGetProcAddress = unsafe extern "C" fn(name: *const c_char) -> usize;
type GlReadPixels = unsafe extern "C" fn(x: c_int, y: c_int, width: c_int, height: c_int, format: c_uint, kind: c_uint, data: Ptr);

static FRAMES: AtomicU32 = AtomicU32::new(0);
static LAST_STATS: Mutex<Option<Instant>> = Mutex::new(None);
static DUMPS: [AtomicU32; MAX_DUMPS] = [const { AtomicU32::new(0) }; MAX_DUMPS];
static DUMP_DIR: AtomicPtr<String> = AtomicPtr::new(std::ptr::null_mut());

pub fn configure(dir: &str, frames: &[u32]) {
    DUMP_DIR.store(Box::into_raw(Box::new(String::from(dir))), Ordering::Release);
    for (slot, &frame) in DUMPS.iter().zip(frames) {
        slot.store(frame, Ordering::Relaxed);
    }
}

pub fn count() -> u32 {
    FRAMES.load(Ordering::Relaxed)
}

pub fn before_swap(dpy: Ptr, surface: Ptr) {
    let frame = FRAMES.fetch_add(1, Ordering::Relaxed) + 1;
    if frame == 1 {
        log!("frames: first frame");
        *LAST_STATS.lock().unwrap() = Some(Instant::now());
    }
    if frame.is_multiple_of(STATS_EVERY) {
        let now = Instant::now();
        let elapsed = LAST_STATS.lock().unwrap().replace(now).map_or(0, |last| (now - last).as_micros() as u64);
        log!("frames: {frame}, {} fps", STATS_EVERY as u64 * 10_000_000 / elapsed.max(1) / 10);
    }
    if DUMPS.iter().any(|d| d.load(Ordering::Relaxed) == frame)
        && let Err(e) = unsafe { dump(dpy, surface, &format!("frame-{frame}.ppm")) }
    {
        log!("frames: dump {frame} failed: {e}");
    }
    if let Some(request) = dump_request() {
        if let Err(e) = unsafe { dump(dpy, surface, "frame.ppm") } {
            log!("frames: dump {frame} failed: {e}");
        }
        // tizenforge waits for the end of the request file, and then reads frame.ppm.
        let _ = std::fs::remove_file(request);
    }
}

/// The file `dump` in the data folder asks for the next frame in `frame.ppm`, for the screenshots of `tizenforge run`.
fn dump_request() -> Option<String> {
    let dir = DUMP_DIR.load(Ordering::Acquire);
    if dir.is_null() {
        return None;
    }
    let request = super::join(unsafe { &*dir }, "dump");
    std::path::Path::new(&request).exists().then_some(request)
}

unsafe fn dump(dpy: Ptr, surface: Ptr, name: &str) -> Result<(), String> {
    unsafe {
        let dir = DUMP_DIR.load(Ordering::Acquire);
        if dir.is_null() {
            return Err(String::from("no folder"));
        }
        let egl = loader::library("libEGL.so.1")?;
        let query_surface: EglQuerySurface = transmute(loader::symbol(egl, "eglQuerySurface").ok_or("no eglQuerySurface")?);
        let get_proc_address: EglGetProcAddress = transmute(loader::symbol(egl, "eglGetProcAddress").ok_or("no eglGetProcAddress")?);
        let read_pixels = match get_proc_address(c"glReadPixels".as_ptr()) {
            0 => return Err(String::from("no glReadPixels")),
            address => transmute::<usize, GlReadPixels>(address),
        };
        let (mut width, mut height) = (0, 0);
        query_surface(dpy, surface, EGL_WIDTH, &mut width);
        query_surface(dpy, surface, EGL_HEIGHT, &mut height);
        if width <= 0 || height <= 0 {
            return Err(format!("surface size {width}x{height}"));
        }
        let (w, h) = (width as usize, height as usize);
        let mut pixels = vec![0u8; w * h * 4];
        read_pixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels.as_mut_ptr().cast());
        let (out_w, out_h) = (w / DUMP_STEP, h / DUMP_STEP);
        let mut out: Vec<u8> = format!("P6\n{out_w} {out_h}\n255\n").into_bytes();
        out.reserve(out_w * out_h * 3);
        for y in (0..out_h).rev() {
            let row = y * DUMP_STEP * w * 4;
            for x in 0..out_w {
                let at = row + x * DUMP_STEP * 4;
                out.extend_from_slice(&pixels[at..at + 3]);
            }
        }
        let path = super::join(&*dir, name);
        let partial = format!("{path}.part");
        std::fs::write(&partial, &out).map_err(|e| format!("{partial}: {e}"))?;
        std::fs::rename(&partial, &path).map_err(|e| format!("{path}: {e}"))?;
        log!("frames: saved {path}");
        Ok(())
    }
}
