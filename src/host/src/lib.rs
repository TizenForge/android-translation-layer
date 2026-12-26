//! The host of ATL on the TV, `libatl_host.so`. The module `app` starts ART and the backend in the signed .NET
//! process. The other modules are the link of the backend to the TV: the media codecs on the elementary stream player,
//! the PCM output, SoundPool, the metadata extractor, the WebView, the panel, the language and the video decoders. The
//! backend calls them through src/backend/host.h. The desktop build has no `app`.

#[cfg(target_arch = "arm")]
mod app;
mod apps;
mod audio;
mod backend;
mod clock;
mod codec;
mod drm;
mod es;
mod feedback;
mod first_frame;
mod format;
mod inputs;
mod installer;
#[cfg(any(target_arch = "arm", test))]
mod log_process;
mod memory;
mod metadata;
mod ndk;
mod notification;
mod nsd;
#[cfg(any(target_arch = "arm", test))]
mod odex;
mod pace;
#[cfg(any(target_arch = "arm", test))]
mod paths;
mod player;
mod power;
mod restart;
mod software;
mod sound_pool;
mod speech;
mod system;
mod video_size;
mod web;

use std::ffi::{c_int, c_void};

use tizenforge_media::{VideoSource, capture_video};

#[unsafe(no_mangle)]
extern "C" fn atltv_media_tv_player() -> bool {
    es::TV
}

#[unsafe(no_mangle)]
extern "C" fn atltv_media_prewarm() {
    es::prewarm();
}

#[unsafe(no_mangle)]
extern "C" fn atltv_media_active() -> bool {
    player::media_active()
}

/// # Safety
/// `picture` takes the pixels of the call and `ctx`.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_video_picture(
    width: c_int,
    height: c_int,
    picture: unsafe extern "C" fn(ctx: *mut c_void, rgba: *const u8, width: c_int, height: c_int),
    ctx: *mut c_void,
) -> bool {
    if !player::media_active() {
        return false;
    }
    match capture_video(VideoSource::Main, width.max(0) as u32, height.max(0) as u32) {
        Ok(frame) => {
            // SAFETY: the caller gives the pair of the function and its context.
            unsafe { picture(ctx, frame.rgba.as_ptr(), frame.width as c_int, frame.height as c_int) };
            true
        }
        Err(e) => {
            backend::log!("media: no video picture: {e}");
            false
        }
    }
}

/// The desktop devices have no host event node, so they report no battery.
#[cfg(not(target_arch = "arm"))]
#[unsafe(no_mangle)]
extern "C" fn atltv_input_battery(_id: c_int, _capacity: *mut c_int, _status: *mut c_int) -> bool {
    false
}
