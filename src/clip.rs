//! One dictation: the audio recorded so far and its state, shared by the recorder, the engine and the overlay.

use std::sync::atomic::{AtomicBool, AtomicU32, Ordering::SeqCst};
use std::sync::{Condvar, Mutex};
use std::time::Duration;

pub const RATE: usize = 16_000;

#[derive(Default)]
pub struct Clip {
    pcm: Mutex<Vec<f32>>,
    changed: Condvar,
    /// The hotkey was released: record the short tail and stop.
    pub stop: AtomicBool,
    /// The dictation was cancelled: throw the audio away.
    pub cancelled: AtomicBool,
    done: AtomicBool,
    level: AtomicU32,
    pub error: Mutex<Option<u32>>,
}

impl Clip {
    pub fn push(&self, x: &[f32]) {
        let peak = x.iter().fold(0.0f32, |m, v| m.max(v.abs()));
        self.level.store(peak.to_bits(), SeqCst);
        self.pcm.lock().unwrap().extend_from_slice(x);
    }

    pub fn finish(&self) {
        let _g = self.pcm.lock().unwrap();
        self.done.store(true, SeqCst);
        self.changed.notify_all();
    }

    /// Waits up to `t` for the end of the recording; true once it has ended.
    pub fn wait_done(&self, t: Duration) -> bool {
        let g = self.pcm.lock().unwrap();
        let _ = self.changed.wait_timeout_while(g, t, |_| !self.done.load(SeqCst)).unwrap();
        self.done.load(SeqCst)
    }

    pub fn len(&self) -> usize {
        self.pcm.lock().unwrap().len()
    }

    /// The samples of `range`, cut to what is there.
    pub fn copy(&self, from: usize, to: usize) -> Vec<f32> {
        let g = self.pcm.lock().unwrap();
        let to = to.min(g.len());
        g[from.min(to)..to].to_vec()
    }

    /// Peak of the last ~50 ms, 0..1.
    pub fn level(&self) -> f32 {
        f32::from_bits(self.level.load(SeqCst))
    }
}
