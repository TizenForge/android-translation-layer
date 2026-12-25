//! The C API of the NDK MediaCodec of libmediandk, for apps that decode in native code (VLC). It feeds the same player as
//! the Java MediaCodec.

use std::collections::VecDeque;
use std::ffi::{CStr, c_char, c_long};
use std::sync::atomic::{AtomicBool, AtomicI32, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use tizenforge_media::EsStream;

use crate::backend::log;
use crate::format::Format;
use crate::player::{self, Player, State};

const MAX_BACKLOG: usize = 90;
const OUTPUT_INDICES: usize = 32;
const REORDER_DEPTH: usize = 4;
const INPUT_BYTES: usize = 4 << 20;
const OUTPUT_BYTES: usize = 16;
const TRY_AGAIN: c_long = -1;
const FORMAT_CHANGED: c_long = -2;
/// `AMEDIA_ERROR_UNKNOWN`
const UNKNOWN_ERROR: c_long = -10000;
const FLAG_CODEC_CONFIG: u32 = 2;
const FLAG_END_OF_STREAM: u32 = 4;

struct Packet {
    data: Vec<u8>,
    pts_us: i64,
    eos: bool,
}

#[derive(Default)]
struct Queues {
    width: i32,
    height: i32,
    format_sent: bool,
    config_done: bool,
    backlog: VecDeque<Packet>,
    /// The timestamps of the outputs and their end of stream flag, in presentation order.
    outputs: VecDeque<(i64, bool)>,
    next_output: usize,
    /// The timestamps of the outputs that the app has, by index. The end of the stream has none.
    taken: [Option<i64>; OUTPUT_INDICES],
    renders: i32,
}

pub struct NdkCodec {
    format: Format,
    player: Arc<Player>,
    /// The app writes the input between AMediaCodec_getInputBuffer and AMediaCodec_queueInputBuffer.
    input: *mut [u8],
    output: *mut [u8],
    flushes: AtomicI32,
    stopped: AtomicBool,
    queues: Mutex<Queues>,
}

impl Drop for NdkCodec {
    fn drop(&mut self) {
        drop(unsafe { Box::from_raw(self.input) });
        drop(unsafe { Box::from_raw(self.output) });
    }
}

impl NdkCodec {
    /// Locks the queues before the player. Nothing locks the queues with the player lock held.
    fn lock(&self) -> (std::sync::MutexGuard<'_, Queues>, std::sync::MutexGuard<'_, State>) {
        (crate::backend::lock(&self.queues), self.player.lock())
    }
}

fn submit_backlog(state: &mut State, queues: &mut Queues) {
    state.start_if_requested();
    while let Some(packet) = queues.backlog.front() {
        let data = (!packet.eos).then_some(packet.data.as_slice());
        if state.queue(EsStream::Video, data, packet.pts_us) != 0 {
            break;
        }
        queues.backlog.pop_front();
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_new(name: *const c_char) -> *mut NdkCodec {
    let name = unsafe { CStr::from_ptr(name) }.to_string_lossy();
    log!("media: NDK codec {name}");
    let Some(format) = Format::of_name(&name).filter(|format| format.stream() == EsStream::Video) else {
        return std::ptr::null_mut();
    };
    let Some(player) = player::acquire(None, false) else {
        return std::ptr::null_mut();
    };
    let input = Box::into_raw(vec![0u8; INPUT_BYTES].into_boxed_slice());
    let output = Box::into_raw(vec![0u8; OUTPUT_BYTES].into_boxed_slice());
    let queues = Queues { config_done: true, ..Queues::default() };
    let codec =
        NdkCodec { format, player, input, output, flushes: AtomicI32::new(0), stopped: AtomicBool::new(false), queues: Mutex::new(queues) };
    Box::into_raw(Box::new(codec))
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_delete(codec: *mut NdkCodec) {
    if codec.is_null() {
        return;
    }
    let codec = unsafe { Box::from_raw(codec) };
    player::release(&codec.player);
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_configure(codec: *const NdkCodec, width: i32, height: i32, fps: i32) {
    let codec = unsafe { &*codec };
    let (mut queues, mut state) = codec.lock();
    queues.width = width;
    queues.height = height;
    state.configure_ndk_video(codec.format, width, height, fps);
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_start(codec: *const NdkCodec) {
    unsafe { &*codec }.stopped.store(false, Ordering::SeqCst);
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_stop(codec: *const NdkCodec) {
    unsafe { &*codec }.stopped.store(true, Ordering::SeqCst);
}

/// VLC waits for the first decoded picture before it starts its clock, so each input gets its output at once, and the
/// player takes the packets from a backlog.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_dequeue_input(codec: *const NdkCodec, timeout_us: i64) -> c_long {
    let codec = unsafe { &*codec };
    let timeout = if timeout_us < 0 { Duration::from_secs(1) } else { Duration::from_micros(timeout_us as u64) };
    let deadline = Instant::now() + timeout;
    loop {
        if codec.player.error() != 0 {
            return UNKNOWN_ERROR;
        }
        {
            let (mut queues, mut state) = codec.lock();
            submit_backlog(&mut state, &mut queues);
            if queues.backlog.len() < MAX_BACKLOG && queues.outputs.len() < MAX_BACKLOG {
                return 0;
            }
        }
        if Instant::now() >= deadline {
            return TRY_AGAIN;
        }
        std::thread::sleep(Duration::from_millis(5));
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_input(codec: *const NdkCodec, size: *mut usize) -> *mut u8 {
    let codec = unsafe { &*codec };
    unsafe { size.write(codec.input.len()) };
    codec.input.cast()
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_output(codec: *const NdkCodec, size: *mut usize) -> *mut u8 {
    let codec = unsafe { &*codec };
    unsafe { size.write(codec.output.len()) };
    codec.output.cast()
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_queue_input(codec: *const NdkCodec, offset: usize, size: usize, pts_us: i64, flags: u32) {
    let codec = unsafe { &*codec };
    if offset.checked_add(size).is_none_or(|end| end > codec.input.len()) {
        log!("media: NDK input {offset}+{size} is out of the buffer");
        return;
    }
    let (mut queues, mut state) = codec.lock();
    let data = unsafe { std::slice::from_raw_parts(codec.input.cast::<u8>().add(offset), size) };
    if flags & FLAG_CODEC_CONFIG != 0 {
        let config = &mut state.streams[EsStream::Video as usize].config;
        if queues.config_done {
            config.clear();
        }
        config.extend_from_slice(data);
        queues.config_done = false;
        return;
    }
    queues.config_done = true;
    let eos = flags & FLAG_END_OF_STREAM != 0;
    queues.backlog.push_back(Packet { data: data.to_vec(), pts_us, eos });
    let at = if eos {
        queues.outputs.len()
    } else {
        queues.outputs.iter().position(|&(pts, eos)| eos || pts > pts_us).unwrap_or(queues.outputs.len())
    };
    queues.outputs.insert(at, (pts_us, eos));
    submit_backlog(&mut state, &mut queues);
}

/// VLC waits without a timeout and stops its output thread on a try again, so only a flush or a stop ends that wait.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_dequeue_output(codec: *const NdkCodec, pts_us: *mut i64, eos: *mut bool, timeout_us: i64) -> c_long {
    let codec = unsafe { &*codec };
    let deadline = (timeout_us >= 0).then(|| Instant::now() + Duration::from_micros(timeout_us as u64));
    let flushes = codec.flushes.load(Ordering::SeqCst);
    loop {
        if codec.player.error() != 0 {
            return UNKNOWN_ERROR;
        }
        {
            let (mut queues, mut state) = codec.lock();
            submit_backlog(&mut state, &mut queues);
            // A decoder gives the frames in presentation order, so a few stay back to sort the B-frames.
            if queues.outputs.len() > REORDER_DEPTH || queues.outputs.back().is_some_and(|&(_, eos)| eos) {
                if !queues.format_sent {
                    queues.format_sent = true;
                    return FORMAT_CHANGED;
                }
                let (pts, end) = queues.outputs.pop_front().unwrap_or_default();
                unsafe {
                    pts_us.write(pts);
                    eos.write(end);
                }
                let index = queues.next_output % OUTPUT_INDICES;
                queues.taken[index] = (!end).then_some(pts);
                state.frame_taken(pts);
                queues.next_output += 1;
                return index as c_long;
            }
        }
        if codec.flushes.load(Ordering::SeqCst) != flushes
            || codec.stopped.load(Ordering::SeqCst)
            || deadline.is_some_and(|deadline| Instant::now() >= deadline)
        {
            return TRY_AGAIN;
        }
        std::thread::sleep(Duration::from_millis(2));
    }
}

/// VLC drops the frames before the target of a seek, and it gives a time for each frame that it shows.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_release_output(codec: *const NdkCodec, index: usize, render: bool, time_ns: i64) {
    let codec = unsafe { &*codec };
    let (mut queues, mut state) = codec.lock();
    let Some(pts_us) = queues.taken.get_mut(index).and_then(Option::take) else { return };
    state.video_released(pts_us, render);
    if render {
        state.rendered(&mut queues.renders);
        if time_ns > 0 {
            state.frame_released(pts_us, time_ns / 1000);
        }
    }
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_flush(codec: *const NdkCodec) {
    let codec = unsafe { &*codec };
    let (mut queues, mut state) = codec.lock();
    queues.backlog.clear();
    queues.outputs.clear();
    queues.taken = [None; OUTPUT_INDICES];
    queues.renders = 0;
    codec.flushes.fetch_add(1, Ordering::SeqCst);
    state.mark_flushed(EsStream::Video);
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_ndk_codec_size(codec: *const NdkCodec, width: *mut i32, height: *mut i32) {
    let queues = crate::backend::lock(&unsafe { &*codec }.queues);
    unsafe {
        width.write(queues.width);
        height.write(queues.height);
    }
}
