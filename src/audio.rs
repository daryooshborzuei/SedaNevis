//! Microphone: the default Windows recording device, 16 kHz mono, open only while the hotkey is held.

use std::sync::Arc;
use std::sync::atomic::Ordering::SeqCst;
use std::time::{Duration, Instant};

use windows_sys::Win32::Foundation::CloseHandle;
use windows_sys::Win32::Media::Audio::*;
use windows_sys::Win32::System::Threading::{CreateEventW, WaitForSingleObject};

use crate::clip::{Clip, RATE};

const BUF: usize = RATE / 20; // 50 ms
const BUFS: usize = 10;
/// Recorded after the release, so that the end of the last word is not cut off.
const TAIL: Duration = Duration::from_millis(200);
const MAX_LEN: usize = RATE * 60 * 10;

pub fn record(clip: Arc<Clip>) {
    std::thread::spawn(move || {
        if let Err(e) = unsafe { run(&clip) } {
            *clip.error.lock().unwrap() = Some(e);
        }
        clip.finish();
    });
}

unsafe fn run(clip: &Clip) -> Result<(), u32> {
    unsafe {
        let fmt = WAVEFORMATEX {
            wFormatTag: WAVE_FORMAT_PCM as u16,
            nChannels: 1,
            nSamplesPerSec: RATE as u32,
            nAvgBytesPerSec: RATE as u32 * 2,
            nBlockAlign: 2,
            wBitsPerSample: 16,
            cbSize: 0,
        };
        let event = CreateEventW(std::ptr::null(), 0, 0, std::ptr::null());
        let mut dev: HWAVEIN = std::ptr::null_mut();
        let rc = waveInOpen(&mut dev, WAVE_MAPPER, &fmt, event as usize, 0, CALLBACK_EVENT);
        if rc != 0 {
            CloseHandle(event);
            return Err(rc);
        }
        let size = size_of::<WAVEHDR>() as u32;
        let mut data = vec![[0i16; BUF]; BUFS];
        let mut hdr: Vec<WAVEHDR> = data
            .iter_mut()
            .map(|d| WAVEHDR { lpData: d.as_mut_ptr() as *mut u8, dwBufferLength: (BUF * 2) as u32, ..std::mem::zeroed() })
            .collect();
        for h in hdr.iter_mut() {
            waveInPrepareHeader(dev, h, size);
            waveInAddBuffer(dev, h, size);
        }
        let rc = waveInStart(dev);

        let mut next = 0; // buffers come back in the order they were given
        let mut stop_at: Option<Instant> = None;
        let mut take = |hdr: &mut [WAVEHDR], again: bool| {
            for _ in 0..BUFS {
                let h = &mut hdr[next];
                // written by the driver; the struct is packed, hence the bytes
                let flags = u32::from_ne_bytes(std::ptr::read_volatile(&raw const h.dwFlags as *const [u8; 4]));
                if flags & WHDR_DONE == 0 {
                    break;
                }
                let n = h.dwBytesRecorded as usize / 2;
                let pcm: Vec<f32> = std::slice::from_raw_parts(h.lpData as *const i16, n).iter().map(|&s| s as f32 / 32768.0).collect();
                clip.push(&pcm);
                h.dwFlags &= !WHDR_DONE;
                h.dwBytesRecorded = 0;
                if again {
                    waveInAddBuffer(dev, h, size);
                }
                next = (next + 1) % BUFS;
            }
        };
        while rc == 0 {
            WaitForSingleObject(event, 20);
            take(&mut hdr, true);
            if clip.cancelled.load(SeqCst) || clip.len() > MAX_LEN {
                break;
            }
            if clip.stop.load(SeqCst) && stop_at.get_or_insert_with(Instant::now).elapsed() >= TAIL {
                break;
            }
        }
        waveInReset(dev); // gives back every buffer, the last one partly filled
        take(&mut hdr, false);
        for h in hdr.iter_mut() {
            waveInUnprepareHeader(dev, h, size);
        }
        waveInClose(dev);
        CloseHandle(event);
        if rc == 0 { Ok(()) } else { Err(rc) }
    }
}
