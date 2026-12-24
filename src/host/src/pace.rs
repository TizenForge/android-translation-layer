//! The speed that an app wants, from the times at which it releases its video frames. An app that stretches its sound
//! itself does not tell the speed in another way.

/// The media time of one measurement.
const WINDOW_US: i64 = 800_000;
/// A longer gap is a pause, a seek or a stream without data.
const GAP_US: i64 = 300_000;
/// A release time can be a little before the one of the previous frame.
const JITTER_US: i64 = 20_000;
/// The app can move each release time by one frame of the display.
const TOLERANCE: f64 = 0.024;
/// The TV player refuses a higher rate.
pub const MAX_RATE: f64 = 2.0;
/// A smaller difference between the player and the app does not show.
const IN_SYNC_MS: i64 = 60;

#[derive(Clone, Copy)]
struct Frame {
    pts_us: i64,
    at_us: i64,
}

#[derive(Default)]
pub struct Pace {
    first: Option<Frame>,
    last: Option<Frame>,
    candidate: f64,
}

impl Pace {
    /// Gives the speed at the end of each measurement that agrees with the one before it.
    pub fn frame(&mut self, pts_us: i64, at_us: i64) -> Option<f64> {
        let frame = Frame { pts_us, at_us };
        // Two frames of a fast video can have the same place on the display.
        let steady = self
            .last
            .is_some_and(|last| (1..GAP_US).contains(&(pts_us - last.pts_us)) && (-JITTER_US..GAP_US).contains(&(at_us - last.at_us)));
        self.last = Some(frame);
        let Some(first) = self.first.filter(|_| steady) else {
            self.first = Some(frame);
            self.candidate = 0.0;
            return None;
        };
        if pts_us - first.pts_us < WINDOW_US || at_us - first.at_us < WINDOW_US {
            return None;
        }
        self.first = Some(frame);
        let ratio = (pts_us - first.pts_us) as f64 / (at_us - first.at_us) as f64;
        let speed = (ratio * 20.0).round() / 20.0;
        let speed = if (ratio - speed).abs() <= TOLERANCE && (0.25..=4.0).contains(&speed) { speed } else { 0.0 };
        let agrees = speed != 0.0 && speed == self.candidate;
        self.candidate = speed;
        agrees.then_some(speed)
    }
}

#[derive(Debug, PartialEq)]
pub enum CatchUp {
    Rate(f64),
    /// The player cannot go faster, so the sound of the app must wait for this number of milliseconds.
    Hold(i64),
}

/// Brings the player to the app in a few measurements. `behind_ms` is negative for a player that is ahead. It gives `None`
/// for a player that is in sync or cannot be.
pub fn catch_up(speed: f64, behind_ms: i64) -> Option<CatchUp> {
    if behind_ms.abs() <= IN_SYNC_MS || speed > MAX_RATE {
        return None;
    }
    if behind_ms > 0 && speed + 0.05 > MAX_RATE {
        return Some(CatchUp::Hold((behind_ms as f64 / speed) as i64));
    }
    let change = (behind_ms as f64 / 1000.0).clamp(-0.5, 0.5) * speed;
    let step = (change * 20.0).round() / 20.0;
    let step = if step == 0.0 { 0.05_f64.copysign(change) } else { step };
    Some(CatchUp::Rate((speed + step).clamp(0.25, MAX_RATE)))
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The speeds that frames at `fps` give, with release times on a display of 60 Hz.
    fn speeds_at(fps: i64, pace: &mut Pace, from_ms: i64, at_ms: i64, count: i64, speed: f64) -> Vec<f64> {
        let step = 1_000_000 / fps;
        let at = |n: i64| at_ms * 1000 + ((n * step) as f64 / speed / 16_667.0).round() as i64 * 16_667;
        (0..count).filter_map(|n| pace.frame(from_ms * 1000 + n * step, at(n))).collect()
    }

    fn speeds(pace: &mut Pace, from_ms: i64, at_ms: i64, count: i64, speed: f64) -> Vec<f64> {
        speeds_at(25, pace, from_ms, at_ms, count, speed)
    }

    #[test]
    fn the_release_times_give_the_speed() {
        for fps in [25, 60] {
            for speed in [0.5, 1.0, 1.05, 1.25, 1.5, 2.0] {
                let found = speeds_at(fps, &mut Pace::default(), 5000, 90_000, 10 * fps, speed);
                assert!(!found.is_empty() && found.iter().all(|&s| s == speed), "{fps} {speed}: {found:?}");
            }
        }
    }

    #[test]
    fn a_pause_and_a_seek_are_no_speed() {
        let mut pace = Pace::default();
        assert!(speeds(&mut pace, 0, 0, 40, 1.0).iter().all(|&s| s == 1.0));
        assert!(speeds(&mut pace, 1600, 9000, 20, 1.0).is_empty());
        assert!(speeds(&mut pace, 60_000, 9800, 20, 1.0).is_empty());
    }

    #[test]
    fn the_player_catches_up_and_then_keeps_the_speed() {
        for speed in [1.0, 1.5, 1.75, 2.0] {
            for start in [900, -900] {
                let mut behind = start;
                let mut steps = 0;
                while let Some(step) = catch_up(speed, behind) {
                    behind -= match step {
                        CatchUp::Rate(rate) => ((rate - speed) * 800.0) as i64,
                        CatchUp::Hold(ms) => (ms as f64 * speed) as i64,
                    };
                    steps += 1;
                    assert!(steps < 12, "{speed} {behind}");
                }
            }
        }
        assert_eq!(catch_up(2.0, 2700), Some(CatchUp::Hold(1350)));
        assert_eq!(catch_up(2.5, 2700), None);
    }
}
