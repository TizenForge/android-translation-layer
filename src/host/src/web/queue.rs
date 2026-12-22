//! The calls of the engine that wait for a Java thread.

use std::collections::VecDeque;
use std::sync::{Condvar, Mutex};

use crate::backend::lock;

pub(super) struct Queue<T> {
    calls: Mutex<VecDeque<T>>,
    added: Condvar,
}

impl<T> Queue<T> {
    pub(super) const fn new() -> Queue<T> {
        Queue { calls: Mutex::new(VecDeque::new()), added: Condvar::new() }
    }

    pub(super) fn push(&self, call: T) {
        lock(&self.calls).push_back(call);
        self.added.notify_one();
    }

    /// Waits for the next call.
    pub(super) fn next(&self) -> T {
        let mut calls = lock(&self.calls);
        loop {
            if let Some(call) = calls.pop_front() {
                return call;
            }
            calls = self.added.wait(calls).unwrap_or_else(|poisoned| poisoned.into_inner());
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn calls_keep_their_order() {
        let queue = Queue::new();
        std::thread::scope(|scope| {
            let reader = scope.spawn(|| [queue.next(), queue.next()]);
            queue.push(1);
            queue.push(2);
            assert_eq!(reader.join().unwrap(), [1, 2]);
        });
    }
}
