//! The "about" window: what the program is and who made it.

use std::cell::Cell;

use windows_sys::Win32::Foundation::*;
use windows_sys::Win32::Graphics::Dwm::{DWMWA_USE_IMMERSIVE_DARK_MODE, DwmSetWindowAttribute};
use windows_sys::Win32::Graphics::Gdi::*;
use windows_sys::Win32::System::LibraryLoader::GetModuleHandleW;
use windows_sys::Win32::UI::HiDpi::{AdjustWindowRectExForDpi, GetDpiForWindow};
use windows_sys::Win32::UI::Input::KeyboardAndMouse::{TME_LEAVE, TRACKMOUSEEVENT, TrackMouseEvent, VK_ESCAPE, VK_RETURN, VK_SPACE};
use windows_sys::Win32::UI::Shell::ShellExecuteW;
use windows_sys::Win32::UI::WindowsAndMessaging::*;

use crate::overlay::{Rgb, cover};
use crate::wide;

pub const AUTHOR_FA: &str = "داریوش برزوئی";
pub const AUTHOR_EN: &str = "Daryoosh Borzuei";
pub const GITHUB: &str = "github.com/daryooshborzuei";

// the layout, in pixels at 100 %
const W: f32 = 440.0;
const H: f32 = 560.0;
const HEAD: f32 = 226.0;
const BUTTON: [f32; 4] = [70.0, 444.0, 370.0, 490.0];

const TOP: Rgb = [22.0, 128.0, 115.0];
const TOP_END: Rgb = [10.0, 62.0, 66.0];
const BODY: Rgb = [24.0, 27.0, 32.0];
const LINE: Rgb = [44.0, 50.0, 58.0];
const TEAL: Rgb = [69.0, 208.0, 180.0];
const TEAL_HOT: Rgb = [112.0, 228.0, 205.0];
const WHITE: Rgb = [244.0, 247.0, 247.0];
const SOFT: Rgb = [196.0, 204.0, 210.0];
const DIM: Rgb = [140.0, 150.0, 158.0];
const MINT: Rgb = [206.0, 238.0, 232.0];
const DARK: Rgb = [10.0, 46.0, 44.0];

const STYLE: u32 = WS_POPUP | WS_CAPTION | WS_SYSMENU;

thread_local! {
    static WND: Cell<HWND> = const { Cell::new(std::ptr::null_mut()) };
    static FA: Cell<bool> = const { Cell::new(true) };
    static HOT: Cell<bool> = const { Cell::new(false) };
}

/// Shows the window, or brings it to the front.
pub fn show(fa: bool) {
    FA.set(fa);
    HOT.set(false);
    unsafe {
        let title = wide(if fa { "دربارهٔ صدانویس" } else { "About SedaNevis" });
        let old = WND.get();
        if !old.is_null() {
            SetWindowTextW(old, title.as_ptr());
            InvalidateRect(old, std::ptr::null(), 0);
            SetForegroundWindow(old);
            return;
        }
        let inst = GetModuleHandleW(std::ptr::null());
        let class = wide("SedaNevis.About");
        let wc = WNDCLASSW {
            lpfnWndProc: Some(wndproc),
            hInstance: inst,
            lpszClassName: class.as_ptr(),
            hIcon: LoadIconW(inst, 1 as *const u16),
            hCursor: LoadCursorW(std::ptr::null_mut(), IDC_ARROW),
            ..std::mem::zeroed()
        };
        RegisterClassW(&wc); // fails when it is registered already, which is fine
        // on the screen with the mouse, where the menu was
        let mut p = POINT { x: 0, y: 0 };
        GetCursorPos(&mut p);
        let w = CreateWindowExW(WS_EX_TOPMOST, class.as_ptr(), title.as_ptr(), STYLE, p.x, p.y, 10, 10, std::ptr::null_mut(), std::ptr::null_mut(), inst, std::ptr::null());
        if w.is_null() {
            return;
        }
        WND.set(w);
        let dark: i32 = 1;
        DwmSetWindowAttribute(w, DWMWA_USE_IMMERSIVE_DARK_MODE as u32, &dark as *const i32 as *const _, 4);
        let mut mi: MONITORINFO = std::mem::zeroed();
        mi.cbSize = size_of::<MONITORINFO>() as u32;
        GetMonitorInfoW(MonitorFromPoint(p, MONITOR_DEFAULTTONEAREST), &mut mi);
        let (cx, cy) = outer_size(w);
        let (x, y) = ((mi.rcWork.left + mi.rcWork.right - cx) / 2, (mi.rcWork.top + mi.rcWork.bottom - cy) / 2);
        SetWindowPos(w, HWND_NOTOPMOST, x, y.max(mi.rcWork.top), cx, cy, SWP_SHOWWINDOW);
        SetForegroundWindow(w);
    }
}

fn scale(w: HWND) -> f32 {
    (unsafe { GetDpiForWindow(w) } as f32 / 96.0).max(1.0)
}

fn outer_size(w: HWND) -> (i32, i32) {
    let k = scale(w);
    let mut r = RECT { left: 0, top: 0, right: (W * k) as i32, bottom: (H * k) as i32 };
    unsafe { AdjustWindowRectExForDpi(&mut r, STYLE, 0, 0, (k * 96.0) as u32) };
    (r.right - r.left, r.bottom - r.top)
}

fn over_button(w: HWND, lp: LPARAM) -> bool {
    let k = scale(w);
    let (x, y) = ((lp & 0xFFFF) as i16 as f32 / k, (lp >> 16 & 0xFFFF) as i16 as f32 / k);
    (BUTTON[0]..BUTTON[2]).contains(&x) && (BUTTON[1]..BUTTON[3]).contains(&y)
}

fn set_hot(w: HWND, hot: bool) {
    if HOT.replace(hot) != hot {
        unsafe { InvalidateRect(w, std::ptr::null(), 0) };
    }
}

/// The user's browser opens the page; this program itself never connects to anything.
fn open_github(w: HWND) {
    unsafe {
        ShellExecuteW(w, wide("open").as_ptr(), wide(&format!("https://{GITHUB}")).as_ptr(), std::ptr::null(), std::ptr::null(), SW_SHOWNORMAL);
    }
}

unsafe extern "system" fn wndproc(w: HWND, msg: u32, wp: WPARAM, lp: LPARAM) -> LRESULT {
    unsafe {
        match msg {
            WM_PAINT => paint(w),
            WM_ERASEBKGND => return 1,
            WM_MOUSEMOVE => {
                set_hot(w, over_button(w, lp));
                let mut t = TRACKMOUSEEVENT { cbSize: size_of::<TRACKMOUSEEVENT>() as u32, dwFlags: TME_LEAVE, hwndTrack: w, dwHoverTime: 0 };
                TrackMouseEvent(&mut t);
            }
            0x02A3 => set_hot(w, false), // WM_MOUSELEAVE
            WM_SETCURSOR if lp & 0xFFFF == HTCLIENT as isize && HOT.get() => {
                SetCursor(LoadCursorW(std::ptr::null_mut(), IDC_HAND));
                return 1;
            }
            WM_LBUTTONUP if over_button(w, lp) => open_github(w),
            WM_KEYDOWN if wp == VK_ESCAPE as usize => {
                DestroyWindow(w);
            }
            WM_KEYDOWN if wp == VK_RETURN as usize || wp == VK_SPACE as usize => open_github(w),
            WM_DPICHANGED => {
                let r = &*(lp as *const RECT);
                let (cx, cy) = outer_size(w);
                SetWindowPos(w, std::ptr::null_mut(), r.left, r.top, cx, cy, SWP_NOZORDER | SWP_NOACTIVATE);
                InvalidateRect(w, std::ptr::null(), 0);
            }
            WM_DESTROY => WND.set(std::ptr::null_mut()),
            _ => return DefWindowProcW(w, msg, wp, lp),
        }
        0
    }
}

/// A 32-bit bitmap to draw on.
struct Canvas {
    dc: HDC,
    bmp: HBITMAP,
    old: HGDIOBJ,
    bits: *mut [u8; 4],
    w: usize,
    h: usize,
}

impl Canvas {
    unsafe fn new(screen: HDC, w: usize, h: usize) -> Option<Canvas> {
        unsafe {
            let dc = CreateCompatibleDC(screen);
            let bi = BITMAPINFO {
                bmiHeader: BITMAPINFOHEADER {
                    biSize: size_of::<BITMAPINFOHEADER>() as u32,
                    biWidth: w as i32,
                    biHeight: -(h as i32),
                    biPlanes: 1,
                    biBitCount: 32,
                    biCompression: BI_RGB,
                    ..std::mem::zeroed()
                },
                ..std::mem::zeroed()
            };
            let mut bits = std::ptr::null_mut();
            let bmp = CreateDIBSection(dc, &bi, DIB_RGB_COLORS, &mut bits, std::ptr::null_mut(), 0);
            if bmp.is_null() || bits.is_null() {
                DeleteDC(dc);
                return None;
            }
            Some(Canvas { dc, bmp, old: SelectObject(dc, bmp), bits: bits as *mut [u8; 4], w, h })
        }
    }

    fn pixels(&mut self) -> &mut [[u8; 4]] {
        unsafe {
            GdiFlush();
            std::slice::from_raw_parts_mut(self.bits, self.w * self.h)
        }
    }
}

impl Drop for Canvas {
    fn drop(&mut self) {
        unsafe {
            SelectObject(self.dc, self.old);
            DeleteObject(self.bmp);
            DeleteDC(self.dc);
        }
    }
}

unsafe fn paint(wnd: HWND) {
    unsafe {
        let mut ps: PAINTSTRUCT = std::mem::zeroed();
        let screen = BeginPaint(wnd, &mut ps);
        let k = scale(wnd);
        let (w, h) = ((W * k) as usize, (H * k) as usize);
        if let (Some(mut page), Some(mut line)) = (Canvas::new(screen, w, h), Canvas::new(screen, w, (64.0 * k) as usize)) {
            background(page.pixels(), w, k);
            texts(&mut page, &mut line, k);
            BitBlt(screen, 0, 0, w as i32, h as i32, page.dc, 0, 0, SRCCOPY);
        }
        EndPaint(wnd, &ps);
    }
}

/// Everything but the text.
fn background(px: &mut [[u8; 4]], w: usize, k: f32) {
    let mid = W / 2.0;
    for (i, p) in px.iter_mut().enumerate() {
        let (x, y) = (((i % w) as f32 + 0.5) / k, ((i / w) as f32 + 0.5) / k);
        let mut c;
        // the lower edge of the header is a gentle curve
        let edge = HEAD - 16.0 * ((x - mid) / mid).powi(2);
        let head = ((edge - y) * k + 0.5).clamp(0.0, 1.0);
        c = BODY;
        if head > 0.0 {
            let t = (0.75 * y / HEAD + 0.25 * x / W).clamp(0.0, 1.0);
            let mut g: Rgb = std::array::from_fn(|i| TOP[i] + (TOP_END[i] - TOP[i]) * t);
            // a sound wave behind the microphone
            let n = ((x - mid) / 11.0).round();
            let far = n.abs();
            if far >= 5.0 && far <= 18.0 {
                let tall = (5.0 + 26.0 * (0.5 + 0.5 * (n * 1.35).sin()) * (0.55 + 0.45 * (n * 0.52).cos())) * (1.0 - (far - 5.0) / 16.0);
                mix(&mut g, WHITE, 0.20 * cover((x - mid - n * 11.0) * k, (y - 74.0) * k, 2.0 * k, tall.max(2.5) * k));
            }
            // the microphone in a round badge
            let (dx, dy) = (x - mid, y - 74.0);
            mix(&mut g, WHITE, 0.14 * cover(dx * k, dy * k, 45.0 * k, 45.0 * k));
            mix(&mut g, WHITE, cover(dx * k, dy * k, 37.0 * k, 37.0 * k));
            let body = cover(dx * k, (dy + 8.5) * k, 6.5 * k, 12.5 * k);
            let ring = ((1.6 - ((dx * dx + (dy + 2.0).powi(2)).sqrt() - 12.5).abs()) * k + 0.5).clamp(0.0, 1.0) * ((dy + 2.0) * k + 0.5).clamp(0.0, 1.0);
            let stem = cover(dx * k, (dy - 13.5) * k, 1.6 * k, 4.5 * k);
            let foot = cover(dx * k, (dy - 18.0) * k, 8.0 * k, 1.6 * k);
            mix(&mut g, TOP_END, body.max(ring).max(stem).max(foot));
            mix(&mut c, g, head);
        }
        // a short line under the author's name
        mix(&mut c, TEAL, cover((x - mid) * k, (y - 356.0) * k, 22.0 * k, 1.5 * k));
        let [l, t, r, b] = BUTTON;
        let button = cover((x - (l + r) / 2.0) * k, (y - (t + b) / 2.0) * k, (r - l) / 2.0 * k, (b - t) / 2.0 * k);
        mix(&mut c, if HOT.get() { TEAL_HOT } else { TEAL }, button);
        if (y - 514.0).abs() * k < 0.5 && (40.0..W - 40.0).contains(&x) {
            c = LINE;
        }
        *p = [c[2] as u8, c[1] as u8, c[0] as u8, 255];
    }
}

fn mix(c: &mut Rgb, to: Rgb, a: f32) {
    for i in 0..3 {
        c[i] += (to[i] - c[i]) * a;
    }
}

struct Style {
    size: f32,
    bold: bool,
    color: Rgb,
}

/// One line of text, its middle at height `y`. It is drawn white on black on `line` first and its real extent is
/// centered: the measured width of joined Persian letters is not reliable on every system.
fn text(page: &mut Canvas, line: &mut Canvas, k: f32, y: f32, s: &str, style: Style) {
    let Style { size, bold, color } = style;
    line.pixels().fill([0; 4]);
    let rtl = crate::engine::is_persian(s);
    unsafe {
        let weight = if bold { FW_BOLD } else { FW_NORMAL } as i32;
        let font = CreateFontW(
            -(size * k).round() as i32, 0, 0, 0, weight, 0, 0, 0, DEFAULT_CHARSET as u32, OUT_DEFAULT_PRECIS as u32,
            CLIP_DEFAULT_PRECIS as u32, ANTIALIASED_QUALITY as u32, (DEFAULT_PITCH | FF_DONTCARE) as u32, wide("Segoe UI").as_ptr(),
        );
        let old = SelectObject(line.dc, font);
        SetBkMode(line.dc, TRANSPARENT as i32);
        SetTextColor(line.dc, 0x00FF_FFFF);
        let mut t: Vec<u16> = s.encode_utf16().collect();
        let mut r = RECT { left: 0, top: 0, right: line.w as i32, bottom: line.h as i32 };
        let f = DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX | DT_NOCLIP | if rtl { DT_RTLREADING } else { 0 };
        DrawTextW(line.dc, t.as_mut_ptr(), t.len() as i32, &mut r, f);
        SelectObject(line.dc, old);
        DeleteObject(font);
    }
    let (w, h, page_h) = (line.w, line.h, page.h);
    let ink = line.pixels();
    let used = |x: &usize| (0..h).any(|y| ink[y * w + x][1] > 40);
    let (Some(l), Some(r)) = ((0..w).find(used), (0..w).rev().find(used)) else { return };
    let dx = w as isize / 2 - (l + r + 1) as isize / 2;
    let top = (y * k) as isize - h as isize / 2;
    let px = page.pixels();
    for iy in 0..h {
        for ix in 0..w {
            let a = ink[iy * w + ix][1];
            let (x, y) = (ix as isize + dx, iy as isize + top);
            if a > 0 && (0..w as isize).contains(&x) && (0..page_h as isize).contains(&y) {
                let p = &mut px[y as usize * w + x as usize];
                let mut c = [p[2] as f32, p[1] as f32, p[0] as f32];
                mix(&mut c, color, a as f32 / 255.0);
                *p = [c[2] as u8, c[1] as u8, c[0] as u8, 255];
            }
        }
    }
}

fn texts(page: &mut Canvas, line: &mut Canvas, k: f32) {
    let fa = FA.get();
    let version = concat!(env!("CARGO_PKG_VERSION_MAJOR"), ".", env!("CARGO_PKG_VERSION_MINOR"));
    let mut put = |y: f32, s: &str, size: f32, bold: bool, color: Rgb| text(page, line, k, y, s, Style { size, bold, color });
    if fa {
        let version: String = version.chars().map(|c| c.to_digit(10).map_or('٫', |d| char::from_u32(0x6F0 + d).unwrap())).collect();
        put(144.0, "صدانویس", 27.0, true, WHITE);
        put(178.0, &format!("کیبورد صوتی آفلاین فارسی و انگلیسی  •  نسخهٔ {version}"), 13.5, false, MINT);
        put(262.0, "ایده، طراحی و ساخت", 14.0, false, TEAL);
        put(298.0, AUTHOR_FA, 33.0, true, WHITE);
        put(334.0, AUTHOR_EN, 14.0, false, DIM);
        put(387.0, "با این باور که نوشتن باید به سادگیِ حرف زدن باشد؛", 15.0, false, SOFT);
        put(411.0, "رایگان، متن‌باز و بدون نیاز به اینترنت.", 15.0, false, SOFT);
    } else {
        put(144.0, "SedaNevis", 27.0, true, WHITE);
        put(178.0, &format!("Offline voice keyboard for Persian and English  •  {version}"), 13.5, false, MINT);
        put(262.0, "Idea, design and development", 14.0, false, TEAL);
        put(298.0, AUTHOR_EN, 31.0, true, WHITE);
        put(334.0, AUTHOR_FA, 15.0, false, DIM);
        put(387.0, "Writing should be as easy as speaking:", 15.0, false, SOFT);
        put(411.0, "free, open source, and without the internet.", 15.0, false, SOFT);
    }
    put((BUTTON[1] + BUTTON[3]) / 2.0, GITHUB, 15.5, true, DARK);
    put(535.0, "Speech recognition: TinyASR  •  Apache License 2.0", 12.0, false, DIM);
}
