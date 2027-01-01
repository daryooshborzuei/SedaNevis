//! Puts text at the cursor of whatever program has the focus.

use windows_sys::Win32::Foundation::{GlobalFree, HWND};
use windows_sys::Win32::System::DataExchange::*;
use windows_sys::Win32::System::Memory::*;
use windows_sys::Win32::System::Ole::CF_UNICODETEXT;
use windows_sys::Win32::UI::Input::KeyboardAndMouse::*;

use crate::hook::OWN;
use crate::wide;

fn event(vk: u16, scan: u16, flags: u32) -> INPUT {
    INPUT {
        r#type: INPUT_KEYBOARD,
        Anonymous: INPUT_0 { ki: KEYBDINPUT { wVk: vk, wScan: scan, dwFlags: flags, time: 0, dwExtraInfo: OWN } },
    }
}

fn send(ev: &[INPUT]) -> bool {
    unsafe { SendInput(ev.len() as u32, ev.as_ptr(), size_of::<INPUT>() as i32) == ev.len() as u32 }
}

const MODIFIERS: [u16; 8] = [VK_LCONTROL, VK_RCONTROL, VK_LSHIFT, VK_RSHIFT, VK_LMENU, VK_RMENU, VK_LWIN, VK_RWIN];

pub fn modifiers_down() -> bool {
    MODIFIERS.iter().any(|&k| unsafe { GetAsyncKeyState(k as i32) < 0 })
}

/// A press of an unassigned key: keeps the release of a lone Win or Alt from opening the Start or a window's menu.
pub fn mask() {
    send(&[event(0xE8, 0, 0), event(0xE8, 0, KEYEVENTF_KEYUP)]);
}

/// Types the text as Unicode characters, whatever the keyboard layout is.
pub fn type_text(text: &str) -> bool {
    let mut ok = true;
    for part in text.encode_utf16().collect::<Vec<u16>>().chunks(40) {
        let ev: Vec<INPUT> = part
            .iter()
            .flat_map(|&c| [event(0, c, KEYEVENTF_UNICODE), event(0, c, KEYEVENTF_UNICODE | KEYEVENTF_KEYUP)])
            .collect();
        ok &= send(&ev);
        std::thread::sleep(std::time::Duration::from_millis(4)); // slow programs lose characters otherwise
    }
    ok
}

/// Ctrl+V.
pub fn press_paste() -> bool {
    send(&[
        event(VK_CONTROL, 0, 0),
        event(VK_V, 0, 0),
        event(VK_V, 0, KEYEVENTF_KEYUP),
        event(VK_CONTROL, 0, KEYEVENTF_KEYUP),
    ])
}

fn open_clipboard(w: HWND) -> bool {
    (0..20).any(|i| {
        if i > 0 {
            std::thread::sleep(std::time::Duration::from_millis(10)); // another program has it open
        }
        unsafe { OpenClipboard(w) != 0 }
    })
}

pub fn clipboard_text(w: HWND) -> Option<String> {
    unsafe {
        if IsClipboardFormatAvailable(CF_UNICODETEXT as u32) == 0 || !open_clipboard(w) {
            return None;
        }
        let h = GetClipboardData(CF_UNICODETEXT as u32);
        let p = if h.is_null() { std::ptr::null() } else { GlobalLock(h) as *const u16 };
        let mut s = None;
        if !p.is_null() {
            let max = GlobalSize(h) / 2;
            let n = (0..max).take_while(|&i| *p.add(i) != 0).count();
            s = Some(String::from_utf16_lossy(std::slice::from_raw_parts(p, n)));
            GlobalUnlock(h);
        }
        CloseClipboard();
        s
    }
}

pub fn set_clipboard(w: HWND, text: &str) -> bool {
    let t = wide(text);
    unsafe {
        if !open_clipboard(w) {
            return false;
        }
        EmptyClipboard();
        let h = GlobalAlloc(GMEM_MOVEABLE, t.len() * 2);
        let p = if h.is_null() { std::ptr::null_mut() } else { GlobalLock(h) as *mut u16 };
        let mut ok = false;
        if !p.is_null() {
            std::ptr::copy_nonoverlapping(t.as_ptr(), p, t.len());
            GlobalUnlock(h);
            ok = !SetClipboardData(CF_UNICODETEXT as u32, h).is_null();
            if !ok {
                GlobalFree(h);
            }
        }
        CloseClipboard();
        ok
    }
}
