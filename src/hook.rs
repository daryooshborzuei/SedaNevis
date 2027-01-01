//! Watches the hotkey with a low-level keyboard hook, on a thread of its own so that a busy window never delays the
//! keyboard. The hook only compares key codes with the hotkey: it stores and sends nothing of what is typed.

use std::cell::RefCell;
use std::sync::atomic::{AtomicBool, AtomicIsize, AtomicU64, Ordering::SeqCst};
use std::time::{Duration, Instant};

use windows_sys::Win32::Foundation::{HWND, LPARAM, LRESULT, WPARAM};
use windows_sys::Win32::System::LibraryLoader::GetModuleHandleW;
use windows_sys::Win32::System::Threading::{GetCurrentThread, SetThreadPriority, THREAD_PRIORITY_HIGHEST};
use windows_sys::Win32::UI::Input::KeyboardAndMouse::GetAsyncKeyState;
use windows_sys::Win32::UI::WindowsAndMessaging::*;

use crate::keys::{self, ESC};

/// Messages to the main window.
pub const WM_START: u32 = WM_APP + 1;
pub const WM_STOP: u32 = WM_APP + 2;
pub const WM_CANCEL: u32 = WM_APP + 3;
/// wparam: the chosen hotkey (0: cancelled, 1: not usable).
pub const WM_CAPTURED: u32 = WM_APP + 4;

/// dwExtraInfo of the keys this program sends itself.
pub const OWN: usize = 0x5EDA_4E15;

pub static HOTKEY: AtomicU64 = AtomicU64::new(keys::DEFAULT);
pub static CAPTURE: AtomicBool = AtomicBool::new(false);
static TARGET: AtomicIsize = AtomicIsize::new(0);

/// Another key pressed this soon after a hotkey of modifiers only means a system shortcut (Ctrl+Win+Left ...).
const CHORD: Duration = Duration::from_millis(800);

struct State {
    down: [bool; 256],
    swallowed: [bool; 256],
    active: Option<Instant>,
    captured: Vec<u8>,
    hook: HHOOK,
}

thread_local!(static S: RefCell<State> = const {
    RefCell::new(State { down: [false; 256], swallowed: [false; 256], active: None, captured: Vec::new(), hook: std::ptr::null_mut() })
});

fn post(msg: u32, w: usize) {
    unsafe { PostMessageW(TARGET.load(SeqCst) as HWND, msg, w, 0) };
}

fn really_down(vk: usize) -> bool {
    unsafe { GetAsyncKeyState(vk as i32) < 0 }
}

pub fn start(target: HWND) {
    TARGET.store(target as isize, SeqCst);
    std::thread::spawn(|| unsafe {
        SetThreadPriority(GetCurrentThread(), THREAD_PRIORITY_HIGHEST); // every key press waits for this thread
        install();
        SetTimer(std::ptr::null_mut(), 0, 100, None);
        let mut ticks = 0u32;
        let mut m: MSG = std::mem::zeroed();
        while GetMessageW(&mut m, std::ptr::null_mut(), 0, 0) > 0 {
            if m.message == WM_TIMER {
                ticks += 1;
                S.with_borrow_mut(watch);
                // Windows drops a hook silently (after sleep, or when the PC was overloaded): renew it while idle
                if ticks % 300 == 0 && S.with_borrow(|s| s.active.is_none() && !s.down.contains(&true)) {
                    install();
                }
            }
            DispatchMessageW(&m);
        }
    });
}

unsafe fn install() {
    unsafe {
        let new = SetWindowsHookExW(WH_KEYBOARD_LL, Some(proc), GetModuleHandleW(std::ptr::null()), 0);
        let old = S.with_borrow_mut(|s| std::mem::replace(&mut s.hook, new));
        if !old.is_null() {
            UnhookWindowsHookEx(old);
        }
    }
}

/// The release of a key is lost when the PC is locked meanwhile: notice it here.
fn watch(s: &mut State) {
    if s.active.is_some() {
        let held = |want: u8| keys::modifier(want).is_none() || (0..256).any(|k| keys::matches(want, k as u8) && really_down(k));
        if !keys::unpack(HOTKEY.load(SeqCst)).into_iter().all(held) {
            s.active = None;
            s.down = [false; 256];
            post(WM_STOP, 0);
        }
    }
}

unsafe extern "system" fn proc(code: i32, wp: WPARAM, lp: LPARAM) -> LRESULT {
    unsafe {
        if code == HC_ACTION as i32 {
            let k = &*(lp as *const KBDLLHOOKSTRUCT);
            let pressed = matches!(wp as u32, WM_KEYDOWN | WM_SYSKEYDOWN);
            if k.dwExtraInfo != OWN && k.vkCode < 256 && S.with_borrow_mut(|s| key(s, k.vkCode as u8, pressed)) {
                return 1;
            }
        }
        CallNextHookEx(std::ptr::null_mut(), code, wp, lp)
    }
}

/// Handles one key; true: hide it from other programs.
fn key(s: &mut State, vk: u8, pressed: bool) -> bool {
    let i = vk as usize;
    if CAPTURE.load(SeqCst) {
        return capture(s, vk, pressed);
    }
    let hot = keys::unpack(HOTKEY.load(SeqCst));
    if !pressed {
        s.down[i] = false;
        if s.active.is_some() && hot.iter().any(|&w| keys::matches(w, vk)) {
            s.active = None;
            post(WM_STOP, 0);
        }
        return std::mem::take(&mut s.swallowed[i]);
    }
    let repeat = s.down[i];
    s.down[i] = true;
    if repeat {
        return s.swallowed[i];
    }
    // forget keys whose release never arrived
    for j in 0..256 {
        if j != i && s.down[j] && !s.swallowed[j] && !really_down(j) {
            s.down[j] = false;
        }
    }
    let only_mods = hot.iter().all(|&w| keys::modifier(w).is_some());
    let mine = hot.iter().any(|&w| keys::matches(w, vk));
    if let Some(since) = s.active {
        if vk == ESC || (only_mods && !mine && since.elapsed() < CHORD) {
            s.active = None;
            post(WM_CANCEL, 0);
            s.swallowed[i] = vk == ESC;
        }
        return s.swallowed[i];
    }
    // all of the hotkey's keys are down, and no others (a normal key still down from fast typing doesn't matter to a
    // hotkey that has a normal key itself)
    let all = mine && hot.iter().all(|&w| (0..256).any(|j| s.down[j] && keys::matches(w, j as u8)));
    let extra = (0..256).any(|j| {
        s.down[j] && !hot.iter().any(|&w| keys::matches(w, j as u8)) && (only_mods || keys::modifier(j as u8).is_some())
    });
    if all && !extra {
        s.active = Some(Instant::now());
        post(WM_START, 0);
        s.swallowed[i] = keys::modifier(vk).is_none();
    }
    s.swallowed[i]
}

/// Choosing a hotkey: collects the keys held together until all are released.
fn capture(s: &mut State, vk: u8, pressed: bool) -> bool {
    let i = vk as usize;
    if pressed {
        if !s.down[i] {
            s.down[i] = true;
            s.captured.push(vk);
        }
        s.swallowed[i] = true;
        return true;
    }
    s.down[i] = false;
    let hide = std::mem::take(&mut s.swallowed[i]);
    if hide && !s.swallowed.contains(&true) {
        let held = std::mem::take(&mut s.captured);
        s.down = [false; 256];
        CAPTURE.store(false, SeqCst);
        let r = if held == [ESC] { 0 } else { keys::from_held(&held).unwrap_or(1) };
        post(WM_CAPTURED, r as usize);
    }
    hide
}
