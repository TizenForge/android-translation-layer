//! The clock of an AudioTrack next to an audio MediaCodec. The sound comes from the hardware player, and the track only
//! gives ExoPlayer the clock of that player.

use std::sync::Mutex;

use crate::player::{self, State};

const AUDIO: usize = tizenforge_media::EsStream::Audio as usize;

pub struct Clock(Mutex<Fields>);

struct Fields {
    rate: i32,
    speed: f64,
    offset: i64,
    base_ms: i64,
    counting: bool,
}

impl State {
    /// The frames that the player put out since the start of the stream, at the output rate.
    fn out_frames(&mut self, clock: &mut Fields) -> i64 {
        if self.closed {
            return 0;
        }
        let mut base = self.streams[AUDIO].first_pts_ms;
        let now = self.playing_ms();
        if base < 0 {
            clock.base_ms = -1;
        }
        if !self.started || base < 0 {
            return 0;
        }
        if now < base / 2 {
            base = 0;
        }
        if self.speed_base_ms != base {
            self.speed_base_ms = base;
            self.speed_media_ms = base;
            self.speed_out_ms = 0.0;
        }
        if clock.base_ms != base {
            clock.base_ms = base;
            clock.offset = 0;
        }
        let out_ms = self.speed_out_ms + (now - self.speed_media_ms) as f64 / self.speed;
        out_ms.max(0.0) as i64 * clock.rate as i64 / 1000
    }
}

/// Locks the shared player before the clock, as the other functions do.
fn with<T>(clock: *const Clock, f: impl FnOnce(&mut State, &mut Fields) -> T) -> Option<T> {
    let player = player::shared()?;
    let mut state = player.lock();
    let clock = unsafe { &*clock };
    let mut fields = crate::backend::lock(&clock.0);
    Some(f(&mut state, &mut fields))
}

/// The player speed keeps the Sonic speed of ExoPlayer and the speed of the newest track, and a new track starts at speed 1.
#[unsafe(no_mangle)]
extern "C" fn atltv_player_clock_new(rate: i32) -> *mut Clock {
    let Some(player) = player::shared() else {
        player::pcm_track_made();
        return std::ptr::null_mut();
    };
    let mut state = player.lock();
    if !state.streams[AUDIO].configured {
        player::pcm_track_made();
        state.plays_own_sound();
        return std::ptr::null_mut();
    }
    if state.track_speed != 1.0 {
        let speed = state.speed / state.track_speed;
        state.set_speed(speed);
        state.track_speed = 1.0;
    }
    let rate = if rate > 0 { rate } else { 48000 };
    Box::into_raw(Box::new(Clock(Mutex::new(Fields { rate, speed: 1.0, offset: 0, base_ms: -1, counting: false }))))
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_player_clock_free(clock: *mut Clock) {
    if !clock.is_null() {
        drop(unsafe { Box::from_raw(clock) });
    }
}

/// At a track speed other than 1, the track consumes its frames at that speed.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_player_clock_played(clock: *const Clock, frames: *mut i64) -> bool {
    let played = with(clock, |state, t| {
        if !t.counting {
            return 0;
        }
        let out = state.out_frames(t);
        ((out as f64 * t.speed) as i64 + t.offset).max(0)
    });
    if let Some(played) = played {
        unsafe { frames.write(played) };
    }
    played.is_some()
}

/// As AudioTrack::start, the position starts at 0 at the first play and at the first play after a stop or a flush.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_player_clock_start(clock: *const Clock) {
    with(clock, |state, t| {
        if !t.counting {
            t.counting = true;
            let out = state.out_frames(t);
            t.offset = -((out as f64 * t.speed) as i64);
        }
    });
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_player_clock_flush(clock: *const Clock) {
    with(clock, |_, t| {
        t.counting = false;
        t.offset = 0;
        t.base_ms = -1;
    });
}

/// The player cannot change the pitch.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_player_clock_set_speed(clock: *const Clock, speed: f64, pitch: f64) -> i32 {
    let set = with(clock, |state, t| {
        let player_speed = state.speed / state.track_speed * speed;
        if pitch != 1.0 || !(0.25..=4.0).contains(&player_speed) {
            return false;
        }
        let out = state.out_frames(t) as f64;
        t.offset += (out * t.speed) as i64 - (out * speed) as i64;
        t.speed = speed;
        state.track_speed = speed;
        state.set_speed(player_speed);
        true
    });
    set.map_or(-1, i32::from)
}

#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_player_clock_written(clock: *const Clock, bytes: i64, bytes_per_second: i64, gain: f32) {
    with(clock, |state, t| {
        state.track_written(bytes, bytes_per_second, t.speed);
        state.set_gain(gain);
    });
}

#[unsafe(no_mangle)]
extern "C" fn atltv_player_play(play: bool) {
    if let Some(player) = player::shared() {
        player.track_play(play);
    }
}
