//! The sound pool of the TV for `android.media.SoundPool`.

use std::ffi::{CStr, c_char, c_float, c_int, c_uint};
use std::path::Path;

use tizenforge_media::{SoundPool, SoundStreamState};

use crate::backend::log;

pub struct PoolHandle(SoundPool);

fn result(call: tizenforge_app::Result<()>) -> c_int {
    match call {
        Ok(()) => 0,
        Err(e) => {
            log!("soundpool: {e}");
            e.code().and_then(|code| c_int::try_from(code).ok()).filter(|code| *code < 0).unwrap_or(-1)
        }
    }
}

/// # Safety
/// `text` is a valid C string.
unsafe fn text<'a>(text: *const c_char) -> &'a str {
    // SAFETY: the caller gives a valid C string.
    unsafe { CStr::from_ptr(text) }.to_str().unwrap_or_default()
}

#[unsafe(no_mangle)]
extern "C" fn atltv_sound_pool_open() -> *mut PoolHandle {
    match SoundPool::new() {
        Ok(pool) => Box::into_raw(Box::new(PoolHandle(pool))),
        Err(e) => {
            log!("soundpool: create: {e}");
            std::ptr::null_mut()
        }
    }
}

/// # Safety
/// `pool` comes from `atltv_sound_pool_open`, and no other call uses it.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_sound_pool_close(pool: *mut PoolHandle) {
    if !pool.is_null() {
        // SAFETY: the pool comes from Box::into_raw.
        drop(unsafe { Box::from_raw(pool) });
    }
}

/// # Safety
/// `pool` is open, and `path` and `tag` are valid C strings.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_sound_pool_load(pool: *const PoolHandle, path: *const c_char, tag: *const c_char) -> c_int {
    // SAFETY: the caller gives an open pool and valid strings.
    unsafe { result((*pool).0.load(Path::new(text(path)), text(tag))) }
}

/// # Safety
/// `pool` is open, and `tag` is a valid C string.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_sound_pool_unload(pool: *const PoolHandle, tag: *const c_char) -> c_int {
    // SAFETY: the caller gives an open pool and a valid string.
    unsafe { result((*pool).0.unload(text(tag))) }
}

/// Plays `passes` passes of the sound, or without an end for 0, and writes the stream ID into `id`.
///
/// # Safety
/// `pool` is open, `tag` is a valid C string, and `id` is writable.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_sound_pool_play(
    pool: *const PoolHandle,
    tag: *const c_char,
    passes: c_uint,
    volume: c_float,
    id: *mut c_uint,
) -> c_int {
    // SAFETY: the caller gives an open pool, a valid string and a writable ID.
    unsafe { result((*pool).0.play(text(tag), passes, volume, 0).map(|stream| *id = stream)) }
}

/// # Safety
/// `pool` is open.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_sound_pool_pause(pool: *const PoolHandle, id: c_uint) -> c_int {
    // SAFETY: the caller gives an open pool.
    result(unsafe { &*pool }.0.pause(id))
}

/// # Safety
/// `pool` is open.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_sound_pool_resume(pool: *const PoolHandle, id: c_uint) -> c_int {
    // SAFETY: the caller gives an open pool.
    result(unsafe { &*pool }.0.resume(id))
}

/// # Safety
/// `pool` is open.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_sound_pool_stop(pool: *const PoolHandle, id: c_uint) -> c_int {
    // SAFETY: the caller gives an open pool.
    result(unsafe { &*pool }.0.stop(id))
}

/// # Safety
/// `pool` is open.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_sound_pool_set_volume(pool: *const PoolHandle, id: c_uint, volume: c_float) -> c_int {
    // SAFETY: the caller gives an open pool.
    result(unsafe { &*pool }.0.set_volume(id, volume))
}

/// Tells whether the TV did not stop or finish the stream.
///
/// # Safety
/// `pool` is open.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_sound_pool_active(pool: *const PoolHandle, id: c_uint) -> bool {
    // SAFETY: the caller gives an open pool.
    unsafe { &*pool }.0.state(id).is_ok_and(|state| !matches!(state, SoundStreamState::Stopped | SoundStreamState::Finished))
}
