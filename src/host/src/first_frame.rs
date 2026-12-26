//! The start position of a video that has no sound in the player. After a seek, the packets start at the key frame before
//! the target, and only the app knows the target: it drops the frames before it. So the first packets wait here until the
//! app keeps a frame.

use std::collections::VecDeque;
use std::time::{Duration, Instant};

use crate::drm::Crypto;

/// An app drops a frame well within this time.
const KEPT: Duration = Duration::from_millis(30);
/// The player must start also for an app that gives no answer.
const LIMIT: Duration = Duration::from_secs(1);

pub struct Packet {
    pub pts_us: i64,
    pub data: Vec<u8>,
    pub crypto: Option<Crypto>,
    pub hdr10_plus: Vec<u8>,
}

#[derive(Default)]
pub struct FirstFrame {
    pub packets: VecDeque<Packet>,
    since: Option<Instant>,
    /// The frames that the app has, with the time at which it got them.
    taken: VecDeque<(i64, Instant)>,
    rendered: Option<i64>,
}

impl FirstFrame {
    pub fn push(&mut self, packet: Packet, now: Instant) {
        self.since.get_or_insert(now);
        self.packets.push_back(packet);
    }

    pub fn taken(&mut self, pts_us: i64, now: Instant) {
        self.taken.push_back((pts_us, now));
    }

    pub fn released(&mut self, pts_us: i64, render: bool, now: Instant) {
        if render {
            self.rendered.get_or_insert(pts_us);
        } else if self.since.is_some() {
            // The app still looks for its first frame.
            self.since = Some(now);
        }
        self.taken.retain(|(pts, _)| *pts != pts_us);
    }

    /// Gives the time of the first frame that the app keeps, or of the first packet when the app gives no answer.
    pub fn found(&self, now: Instant) -> Option<i64> {
        let first = self.packets.front()?.pts_us;
        let kept = self.taken.front().filter(|(_, at)| now.duration_since(*at) >= KEPT).map(|(pts, _)| *pts);
        let late = self.since.is_some_and(|since| now.duration_since(since) >= LIMIT);
        self.rendered.or(kept).or(late.then_some(first))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_first_kept_frame_is_the_start() {
        let start = Instant::now();
        let at = |ms| start + Duration::from_millis(ms);
        let mut first = FirstFrame::default();
        for n in 0..6 {
            first.push(Packet { pts_us: n * 1000, data: Vec::new(), crypto: None, hdr10_plus: Vec::new() }, at(0));
        }
        for n in 0..3 {
            first.taken(n * 1000, at(n as u64));
            first.released(n * 1000, false, at(n as u64));
        }
        assert_eq!(first.found(at(500)), None);
        first.taken(3000, at(500));
        first.taken(4000, at(501));
        assert_eq!(first.found(at(510)), None);
        assert_eq!(first.found(at(530)), Some(3000));
        first.released(3000, true, at(530));
        assert_eq!(first.found(at(531)), Some(3000));
    }

    #[test]
    fn an_app_that_still_drops_frames_gets_more_time() {
        let start = Instant::now();
        let mut first = FirstFrame::default();
        first.push(Packet { pts_us: 0, data: Vec::new(), crypto: None, hdr10_plus: Vec::new() }, start);
        let dropped = start + Duration::from_millis(900);
        first.taken(0, dropped);
        first.released(0, false, dropped);
        assert_eq!(first.found(start + LIMIT), None);
        assert_eq!(first.found(dropped + LIMIT), Some(0));
    }

    #[test]
    fn an_app_without_an_answer_gets_the_first_packet() {
        let start = Instant::now();
        let mut first = FirstFrame::default();
        assert_eq!(first.found(start), None);
        first.push(Packet { pts_us: 7000, data: Vec::new(), crypto: None, hdr10_plus: Vec::new() }, start);
        assert_eq!(first.found(start + Duration::from_millis(900)), None);
        assert_eq!(first.found(start + LIMIT), Some(7000));
    }
}
