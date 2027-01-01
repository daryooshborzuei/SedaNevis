//! The small pill at the bottom of the screen: shows that the microphone is on, that speech is being recognized, or a
//! short message. It never takes the focus or the mouse.

use windows_sys::Win32::Foundation::{HWND, POINT, RECT, SIZE};
use windows_sys::Win32::Graphics::Gdi::*;
use windows_sys::Win32::UI::HiDpi::{GetDpiForMonitor, MDT_EFFECTIVE_DPI};
use windows_sys::Win32::UI::WindowsAndMessaging::*;

use crate::wide;

#[derive(Clone, PartialEq)]
pub enum Show {
    Recording,
    Working,
    Message(String),
}

const BARS: usize = 18;

pub struct Overlay {
    wnd: HWND,
    what: Option<Show>,
    levels: [f32; BARS],
    frame: u32,
    scale: f32,
    /// Bottom center of the pill.
    at: POINT,
}

pub type Rgb = [f32; 3];
const BACK: Rgb = [24.0, 27.0, 32.0];
const RED: Rgb = [255.0, 107.0, 94.0];
const TEAL: Rgb = [69.0, 208.0, 180.0];
const WHITE: Rgb = [240.0, 242.0, 244.0];

impl Overlay {
    pub fn new(wnd: HWND) -> Overlay {
        Overlay { wnd, what: None, levels: [0.0; BARS], frame: 0, scale: 1.0, at: POINT { x: 0, y: 0 } }
    }

    pub fn show(&mut self, what: Show, label: &str, rtl: bool) {
        if self.what.is_none() || matches!(what, Show::Recording) {
            self.place();
        }
        if matches!(what, Show::Recording) {
            self.levels = [0.0; BARS];
        }
        self.what = Some(what);
        self.draw(label, rtl);
        unsafe {
            SetWindowPos(self.wnd, HWND_TOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_SHOWWINDOW);
        }
    }

    pub fn hide(&mut self) {
        self.what = None;
        unsafe { ShowWindow(self.wnd, SW_HIDE) };
    }

    pub fn what(&self) -> Option<&Show> {
        self.what.as_ref()
    }

    /// One animation step (~30 a second).
    pub fn tick(&mut self, level: f32, label: &str, rtl: bool) {
        self.frame = self.frame.wrapping_add(1);
        if self.frame % 2 == 0 {
            self.levels.rotate_left(1);
        }
        let db = (20.0 * level.max(1e-5).log10() + 50.0) / 45.0; // -50 dB .. -5 dB
        let l = &mut self.levels[BARS - 1];
        *l = if self.frame % 2 == 0 { db.clamp(0.0, 1.0) } else { l.max(db.clamp(0.0, 1.0)) };
        self.draw(label, rtl);
    }

    /// On the screen of the active window, above the taskbar.
    fn place(&mut self) {
        unsafe {
            let mon = MonitorFromWindow(GetForegroundWindow(), MONITOR_DEFAULTTOPRIMARY);
            let mut mi: MONITORINFO = std::mem::zeroed();
            mi.cbSize = size_of::<MONITORINFO>() as u32;
            GetMonitorInfoW(mon, &mut mi);
            let (mut dx, mut dy) = (96, 96);
            GetDpiForMonitor(mon, MDT_EFFECTIVE_DPI, &mut dx, &mut dy);
            self.scale = (dx as f32 / 96.0).clamp(1.0, 5.0);
            self.at = POINT { x: (mi.rcWork.left + mi.rcWork.right) / 2, y: mi.rcWork.bottom - (28.0 * self.scale) as i32 };
        }
    }

    fn draw(&mut self, label: &str, rtl: bool) {
        let Some(what) = &self.what else { return };
        let k = self.scale;
        unsafe {
            let screen = GetDC(std::ptr::null_mut());
            let dc = CreateCompatibleDC(screen);
            let font = CreateFontW(
                -(15.0 * k) as i32, 0, 0, 0, FW_SEMIBOLD as i32, 0, 0, 0, DEFAULT_CHARSET as u32, OUT_DEFAULT_PRECIS as u32,
                CLIP_DEFAULT_PRECIS as u32, ANTIALIASED_QUALITY as u32, (DEFAULT_PITCH | FF_DONTCARE) as u32, wide("Segoe UI").as_ptr(),
            );
            let old_font = SelectObject(dc, font);
            let mut text: Vec<u16> = label.encode_utf16().collect();
            let len = text.len() as i32;
            let dir = DT_CENTER | if rtl { DT_RTLREADING } else { 0 };
            let mut r = RECT { left: 0, top: 0, right: 0, bottom: 0 };
            DrawTextW(dc, text.as_mut_ptr(), len, &mut r, DT_SINGLELINE | DT_NOPREFIX | DT_CALCRECT | dir);

            let (pad, gap) = (20.0 * k, 14.0 * k);
            let art = match what {
                Show::Recording => 18.0 * k + BARS as f32 * 5.0 * k,
                Show::Working => 44.0 * k,
                Show::Message(_) => 0.0,
            };
            let art_gap = if art > 0.0 { gap } else { 0.0 };
            let (w, h) = ((pad * 2.0 + art + art_gap + r.right as f32).ceil() as i32, (46.0 * k) as i32);

            let bi = BITMAPINFO {
                bmiHeader: BITMAPINFOHEADER {
                    biSize: size_of::<BITMAPINFOHEADER>() as u32,
                    biWidth: w,
                    biHeight: -h,
                    biPlanes: 1,
                    biBitCount: 32,
                    biCompression: BI_RGB,
                    ..std::mem::zeroed()
                },
                ..std::mem::zeroed()
            };
            let mut bits = std::ptr::null_mut();
            let bmp = CreateDIBSection(dc, &bi, DIB_RGB_COLORS, &mut bits, std::ptr::null_mut(), 0);
            if !bmp.is_null() && !bits.is_null() {
                let old_bmp = SelectObject(dc, bmp);
                // the text first, white on black: its brightness is then its coverage
                SetBkMode(dc, TRANSPARENT as i32);
                SetTextColor(dc, 0x00FF_FFFF);
                let x = (pad + art + art_gap) as i32;
                let mut r = RECT { left: x, top: 0, right: w - pad as i32 + 2, bottom: h };
                DrawTextW(dc, text.as_mut_ptr(), len, &mut r, DT_SINGLELINE | DT_NOPREFIX | DT_VCENTER | DT_NOCLIP | dir);
                GdiFlush();
                let px = std::slice::from_raw_parts_mut(bits as *mut [u8; 4], (w * h) as usize);
                self.paint(px, w as usize, h as usize, pad, k, what);

                let size = SIZE { cx: w, cy: h };
                let pos = POINT { x: self.at.x - w / 2, y: self.at.y - h };
                let src = POINT { x: 0, y: 0 };
                let blend = BLENDFUNCTION { BlendOp: AC_SRC_OVER as u8, BlendFlags: 0, SourceConstantAlpha: 245, AlphaFormat: AC_SRC_ALPHA as u8 };
                UpdateLayeredWindow(self.wnd, screen, &pos, &size, dc, &src, 0, &blend, ULW_ALPHA);
                SelectObject(dc, old_bmp);
                DeleteObject(bmp);
            }
            SelectObject(dc, old_font);
            DeleteObject(font);
            DeleteDC(dc);
            ReleaseDC(std::ptr::null_mut(), screen);
        }
    }

    fn paint(&self, px: &mut [[u8; 4]], w: usize, h: usize, pad: f32, k: f32, what: &Show) {
        let (wf, hf) = (w as f32, h as f32);
        let mid = hf / 2.0;
        // shapes: rounded boxes (center, half size, radius, color, opacity)
        let mut shapes: Vec<(f32, f32, f32, f32, Rgb, f32)> = Vec::new();
        match what {
            Show::Recording => {
                let pulse = 0.75 + 0.25 * (self.frame as f32 * 0.15).sin();
                shapes.push((pad + 5.0 * k, mid, 5.0 * k, 5.0 * k, RED, pulse));
                for (i, l) in self.levels.iter().enumerate() {
                    shapes.push((pad + (20.0 + i as f32 * 5.0) * k, mid, 1.5 * k, (1.5 + 11.0 * l) * k, WHITE, 0.45 + 0.55 * l));
                }
            }
            Show::Working => {
                for i in 0..3 {
                    let a = 0.35 + 0.65 * (self.frame as f32 * 0.2 - i as f32 * 0.9).sin().max(0.0);
                    shapes.push((pad + (6.0 + 16.0 * i as f32) * k, mid, 4.5 * k, 4.5 * k, TEAL, a));
                }
            }
            Show::Message(_) => {}
        }
        for y in 0..h {
            for x in 0..w {
                let p = &mut px[y * w + x];
                let (fx, fy) = (x as f32 + 0.5, y as f32 + 0.5);
                let back = cover(fx - wf / 2.0, fy - mid, wf / 2.0 - 0.5, mid - 0.5);
                let mut c = BACK;
                let ink = p[1] as f32 / 255.0;
                let mut mix = |to: Rgb, a: f32| (0..3).for_each(|i| c[i] += (to[i] - c[i]) * a);
                mix(WHITE, ink);
                for &(cx, cy, hx, hy, color, a) in &shapes {
                    if (fx - cx).abs() < hx + 1.0 && (fy - cy).abs() < hy + 1.0 {
                        mix(color, a * cover(fx - cx, fy - cy, hx, hy));
                    }
                }
                // premultiplied BGRA
                *p = [(c[2] * back) as u8, (c[1] * back) as u8, (c[0] * back) as u8, (255.0 * back) as u8];
            }
        }
    }
}

/// How much of a pixel at (x, y) from the center a box with fully round ends covers.
pub fn cover(x: f32, y: f32, hx: f32, hy: f32) -> f32 {
    let r = hx.min(hy);
    let (dx, dy) = ((x.abs() - hx + r).max(0.0), (y.abs() - hy + r).max(0.0));
    (r - (dx * dx + dy * dy).sqrt() + 0.5).clamp(0.0, 1.0)
}
