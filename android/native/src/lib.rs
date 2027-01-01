//! The speech engine for the Android app (io.github.daryooshborzuei.sedanevis.Native).

#[allow(dead_code)]
#[path = "../../../src/clip.rs"]
mod clip;
#[path = "../../../src/engine.rs"]
mod engine;

use std::io::Read;
use std::sync::Arc;
use std::sync::atomic::Ordering::SeqCst;

use jni::JNIEnv;
use jni::objects::{JClass, JIntArray, JLongArray, JShortArray, JString};
use jni::sys::{jfloat, jint, jlong, jstring};

use clip::Clip;
use engine::{Engine, Lang, Packed};

/// Runs the calling thread on the fastest cores (the threads the engine starts from it follow) and returns how many
/// there are: a slow core that takes part makes every step wait for it.
fn use_big_cores() -> usize {
    let cap: Vec<u32> = (0..64)
        .map_while(|n| std::fs::read_to_string(format!("/sys/devices/system/cpu/cpu{n}/cpu_capacity")).ok())
        .map(|s| s.trim().parse().unwrap_or(0))
        .collect();
    let max = cap.iter().copied().max().unwrap_or(0);
    let all = std::thread::available_parallelism().map_or(2, |n| n.get());
    if max == 0 {
        return (all / 2).clamp(1, 4);
    }
    let big: Vec<usize> = (0..cap.len()).filter(|&n| cap[n] * 10 >= max * 9).collect();
    if big.len() < cap.len() {
        unsafe {
            let mut set: libc::cpu_set_t = std::mem::zeroed();
            big.iter().for_each(|&n| libc::CPU_SET(n, &mut set));
            libc::sched_setaffinity(0, size_of::<libc::cpu_set_t>(), &set);
        }
    }
    big.len().clamp(1, 4)
}

/// A stretch of the APK, read at positions of its own: the four files are read at the same time.
struct Part {
    fd: jint,
    at: i64,
    end: i64,
}

impl Read for Part {
    fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
        let n = buf.len().min((self.end - self.at).max(0) as usize);
        let got = unsafe { libc::pread64(self.fd, buf.as_mut_ptr() as *mut _, n, self.at) };
        if got < 0 {
            return Err(std::io::Error::last_os_error());
        }
        self.at += got as i64;
        Ok(got as usize)
    }
}

fn load(env: &mut JNIEnv, fds: &JIntArray, at: &JLongArray, len: &JLongArray) -> Result<Engine, String> {
    let (mut f, mut a, mut l) = ([0; 4], [0; 4], [0; 4]);
    env.get_int_array_region(fds, 0, &mut f).map_err(|e| e.to_string())?;
    env.get_long_array_region(at, 0, &mut a).map_err(|e| e.to_string())?;
    env.get_long_array_region(len, 0, &mut l).map_err(|e| e.to_string())?;
    let p = |i: usize| Part { fd: f[i], at: a[i], end: a[i] + l[i] };
    let threads = use_big_cores();
    Engine::load(Packed { fa: p(0), en: p(1), vad: p(2), lid: p(3) }, threads)
}

fn fail(env: &mut JNIEnv, e: &str) {
    let _ = env.throw_new("java/lang/IllegalStateException", e);
}

/// Loads the models: descriptors, offsets and lengths of fa, en, vad, lid inside the APK. Returns the engine.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_daryooshborzuei_sedanevis_Native_load(
    mut env: JNIEnv, _: JClass, fds: JIntArray, at: JLongArray, len: JLongArray,
) -> jlong {
    match load(&mut env, &fds, &at, &len) {
        Ok(e) => Box::into_raw(Box::new(e)) as jlong,
        Err(e) => {
            fail(&mut env, &e);
            0
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_daryooshborzuei_sedanevis_Native_free(_: JNIEnv, _: JClass, engine: jlong) {
    if engine != 0 {
        drop(unsafe { Box::from_raw(engine as *mut Engine) });
    }
}

/// A new dictation; give it back with `clipFree`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_daryooshborzuei_sedanevis_Native_clipNew(_: JNIEnv, _: JClass) -> jlong {
    Arc::into_raw(Arc::new(Clip::default())) as jlong
}

fn clip(p: jlong) -> &'static Clip {
    unsafe { &*(p as *const Clip) }
}

/// Adds `n` samples (16 kHz mono) and returns their loudness, 0..1.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_daryooshborzuei_sedanevis_Native_clipPush(
    env: JNIEnv, _: JClass, c: jlong, pcm: JShortArray, n: jint,
) -> jfloat {
    let mut x = vec![0i16; n.max(0) as usize];
    if env.get_short_array_region(&pcm, 0, &mut x).is_err() {
        return 0.0;
    }
    let c = clip(c);
    c.push(&x.iter().map(|&v| v as f32 / 32768.0).collect::<Vec<_>>());
    c.level()
}

/// The recording has ended; `cancelled`: throw it away.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_daryooshborzuei_sedanevis_Native_clipEnd(_: JNIEnv, _: JClass, c: jlong, cancelled: jni::sys::jboolean) {
    let c = clip(c);
    if cancelled != 0 {
        c.cancelled.store(true, SeqCst);
    }
    c.finish();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_daryooshborzuei_sedanevis_Native_clipFree(_: JNIEnv, _: JClass, c: jlong) {
    drop(unsafe { Arc::from_raw(c as *const Clip) });
}

/// Recognizes the dictation, following it while it is recorded: call it on a thread of its own, one at a time.
/// `lang`: "fa", "en" or null to detect it; `words`: the user's own words, one per line. Returns "fa" or "en", a tab
/// and the text (empty: no speech, or cancelled).
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_daryooshborzuei_sedanevis_Native_run(
    mut env: JNIEnv, _: JClass, engine: jlong, c: jlong, lang: JString, words: JString,
) -> jstring {
    let text = |env: &mut JNIEnv, s: &JString| if s.is_null() { None } else { env.get_string(s).ok().map(String::from) };
    let lang = match text(&mut env, &lang).as_deref() {
        Some("fa") => Some(Lang::Fa),
        Some("en") => Some(Lang::En),
        _ => None,
    };
    let words: Vec<String> =
        text(&mut env, &words).unwrap_or_default().lines().map(str::trim).filter(|l| !l.is_empty()).take(500).map(String::from).collect();
    let engine = unsafe { &mut *(engine as *mut Engine) };
    match engine.run(clip(c), lang, &words) {
        Ok((s, l)) => env.new_string(format!("{}\t{s}", l.code())).map_or(std::ptr::null_mut(), |s| s.into_raw()),
        Err(e) => {
            fail(&mut env, &e);
            std::ptr::null_mut()
        }
    }
}
