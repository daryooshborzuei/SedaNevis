//! SedaNevis: hold the hotkey, speak Persian or English, release it, and the text appears at the cursor.
//! Everything runs on this computer; the program has no network code at all.
#![cfg_attr(not(test), windows_subsystem = "windows")]

mod about;
mod audio;
mod clip;
mod config;
mod engine;
mod hook;
mod inject;
mod keys;
mod overlay;

use std::cell::{Cell, RefCell};
use std::collections::VecDeque;
use std::sync::atomic::Ordering::SeqCst;
use std::sync::{Arc, mpsc};
use std::time::{Duration, Instant};

use windows_sys::Win32::Foundation::*;
use windows_sys::Win32::System::LibraryLoader::GetModuleHandleW;
use windows_sys::Win32::System::Registry::*;
use windows_sys::Win32::System::Threading::CreateMutexW;
use windows_sys::Win32::UI::Shell::*;
use windows_sys::Win32::UI::WindowsAndMessaging::*;

use clip::Clip;
use config::Config;
use engine::{Engine, Lang};
use overlay::{Overlay, Show};

const WM_TRAY: u32 = WM_APP + 10;
/// The engine's answer; lparam: Box<Answer>.
const WM_ANSWER: u32 = WM_APP + 11;
/// The engine has loaded; lparam: Box<Result<(), String>>.
const WM_READY: u32 = WM_APP + 12;

const TIMER_FRAME: usize = 1;
const TIMER_HIDE: usize = 2;
const TIMER_INSERT: usize = 3;
const TIMER_CLIPBOARD: usize = 4;

pub fn wide(s: &str) -> Vec<u16> {
    s.encode_utf16().chain([0]).collect()
}

/// The speech models are inside the exe: nothing is installed, downloaded or read from elsewhere.
fn load_engine() -> Result<Engine, String> {
    let files = engine::Packed {
        fa: &include_bytes!("../models/fa.tzf.gz")[..],
        en: &include_bytes!("../models/en-ru-uk.tzf.gz")[..],
        vad: &include_bytes!("../models/silero_vad.onnx.gz")[..],
        lid: &include_bytes!("../models/tinylid.bin.gz")[..],
    };
    // about the physical cores
    Engine::load(files, (std::thread::available_parallelism().map_or(2, |n| n.get()) / 2).clamp(2, 4))
}

struct Job {
    clip: Arc<Clip>,
    lang: Option<Lang>,
}

struct Answer {
    clip: Arc<Clip>,
    result: Result<String, String>,
}

struct App {
    wnd: HWND,
    icon: HICON,
    taskbar_created: u32,
    cfg: RefCell<Config>,
    overlay: RefCell<Overlay>,
    jobs: mpsc::Sender<Job>,
    ready: Cell<bool>,
    failed: Cell<bool>,
    recording: RefCell<Option<Arc<Clip>>>,
    /// Dictations given to the engine and not answered yet.
    waiting: Cell<u32>,
    /// Texts to insert, in the order they were spoken.
    texts: RefCell<VecDeque<String>>,
    insert_since: Cell<Option<Instant>>,
    last: RefCell<String>,
    old_clipboard: RefCell<Option<String>>,
}

thread_local!(static APP: Cell<Option<&'static App>> = const { Cell::new(None) });

impl App {
    /// The program's own texts: Persian or English.
    fn tr<'a>(&self, fa: &'a str, en: &'a str) -> &'a str {
        if self.cfg.borrow().ui_fa { fa } else { en }
    }

    fn label(&self, what: &Show) -> String {
        match what {
            // a Bluetooth headset can take a second to start: words spoken before that are lost
            Show::Recording if self.recording.borrow().as_ref().is_none_or(|c| c.len() == 0) => {
                self.tr("روشن شدن میکروفون…", "Starting the microphone…").into()
            }
            Show::Recording => match self.cfg.borrow().lang {
                None => self.tr("صحبت کنید…", "Speak now…"),
                Some(Lang::Fa) => self.tr("فارسی صحبت کنید…", "Speak Persian…"),
                Some(Lang::En) => self.tr("انگلیسی صحبت کنید…", "Speak English…"),
            }
            .into(),
            Show::Working if !self.ready.get() => self.tr("در حال آماده‌سازی…", "Getting ready…").into(),
            Show::Working => self.tr("در حال نوشتن…", "Writing…").into(),
            Show::Message(s) => s.clone(),
        }
    }

    fn show(&self, what: Show) {
        let label = self.label(&what);
        let rtl = self.cfg.borrow().ui_fa;
        let message = matches!(what, Show::Message(_));
        self.overlay.borrow_mut().show(what, &label, rtl);
        unsafe {
            KillTimer(self.wnd, TIMER_HIDE);
            if message {
                KillTimer(self.wnd, TIMER_FRAME);
                SetTimer(self.wnd, TIMER_HIDE, 2600, None);
            } else {
                SetTimer(self.wnd, TIMER_FRAME, 33, None);
            }
        }
    }

    fn say(&self, fa: &str, en: &str) {
        self.show(Show::Message(self.tr(fa, en).to_string()));
    }

    fn hide(&self) {
        unsafe {
            KillTimer(self.wnd, TIMER_FRAME);
            KillTimer(self.wnd, TIMER_HIDE);
        }
        self.overlay.borrow_mut().hide();
    }

    fn start(&self) {
        // the Win or Alt of the hotkey must not open a menu when released
        if keys::unpack(self.cfg.borrow().hotkey).iter().any(|&k| matches!(keys::modifier(k), Some(keys::WIN | keys::ALT))) {
            inject::mask();
        }
        if self.failed.get() {
            return self.say("مدل گفتار بارگذاری نشد", "The speech model could not be loaded");
        }
        self.cancel();
        let clip = Arc::new(Clip::default());
        audio::record(clip.clone());
        let _ = self.jobs.send(Job { clip: clip.clone(), lang: self.cfg.borrow().lang });
        self.waiting.set(self.waiting.get() + 1);
        *self.recording.borrow_mut() = Some(clip);
        self.show(Show::Recording);
    }

    fn stop(&self) {
        if let Some(clip) = self.recording.borrow_mut().take() {
            clip.stop.store(true, SeqCst);
        } else {
            return;
        }
        self.show(Show::Working);
    }

    fn cancel(&self) {
        let Some(clip) = self.recording.borrow_mut().take() else { return };
        clip.cancelled.store(true, SeqCst);
        if self.waiting.get() > 1 { self.show(Show::Working) } else { self.hide() }
    }

    fn answer(&self, a: Answer) {
        self.waiting.set(self.waiting.get().saturating_sub(1));
        let ended = self.recording.borrow().as_ref().is_some_and(|c| Arc::ptr_eq(c, &a.clip));
        if ended {
            self.recording.borrow_mut().take(); // the microphone failed, or the longest recording was reached
        }
        let busy = self.recording.borrow().is_some();
        if a.clip.cancelled.load(SeqCst) {
            return;
        }
        let error = *a.clip.error.lock().unwrap();
        if error.is_some() {
            if !busy {
                self.say("میکروفون در دسترس نیست", "The microphone is not available");
            }
            return;
        }
        match a.result {
            Ok(s) if !s.trim().is_empty() => {
                self.last.replace(s.clone());
                self.texts.borrow_mut().push_back(s + " ");
                self.insert_since.set(None);
                self.insert();
            }
            Ok(_) if !busy => {
                let n = a.clip.len();
                let silent = a.clip.copy(0, n).iter().all(|v| v.abs() < 1e-4);
                if n > clip::RATE / 2 && silent {
                    self.say("صدایی از میکروفون نمی‌رسد", "No sound comes from the microphone")
                } else if n > clip::RATE / 2 {
                    self.say("گفتاری شنیده نشد", "No speech was heard")
                } else {
                    self.say("کلید را نگه دارید و صحبت کنید", "Hold the keys while you speak")
                }
            }
            Err(_) if !busy => self.say("خطا در تشخیص گفتار", "Speech recognition failed"),
            _ => {}
        }
    }

    /// Inserts the texts that wait, once the modifier keys are up: with Ctrl held the letters would be shortcuts.
    fn insert(&self) {
        unsafe { KillTimer(self.wnd, TIMER_INSERT) };
        if self.texts.borrow().is_empty() {
            return;
        }
        let since = self.insert_since.get().unwrap_or_else(Instant::now);
        self.insert_since.set(Some(since));
        if self.recording.borrow().is_some() || (inject::modifiers_down() && since.elapsed() < Duration::from_secs(15)) {
            unsafe { SetTimer(self.wnd, TIMER_INSERT, 30, None) };
            return;
        }
        let text: String = self.texts.borrow_mut().drain(..).collect();
        let ok = if self.cfg.borrow().paste { self.paste(&text) } else { inject::type_text(&text) };
        if !ok {
            inject::set_clipboard(self.wnd, &text);
            self.say("نوشتن ممکن نشد؛ متن در کلیپ‌بورد است", "Could not type; the text is on the clipboard");
        } else if self.waiting.get() == 0 {
            self.hide();
        }
    }

    fn paste(&self, text: &str) -> bool {
        if self.old_clipboard.borrow().is_none() {
            self.old_clipboard.replace(inject::clipboard_text(self.wnd));
        }
        let ok = inject::set_clipboard(self.wnd, text) && inject::press_paste();
        unsafe { SetTimer(self.wnd, TIMER_CLIPBOARD, 600, None) };
        ok
    }

    fn timer(&self, id: usize) {
        match id {
            TIMER_FRAME => {
                let level = self.recording.borrow().as_ref().map_or(0.0, |c| c.level());
                let what = self.overlay.borrow().what().cloned();
                if let Some(what) = what {
                    let (label, rtl) = (self.label(&what), self.cfg.borrow().ui_fa);
                    self.overlay.borrow_mut().tick(level, &label, rtl);
                }
            }
            TIMER_HIDE => self.hide(),
            TIMER_INSERT => self.insert(),
            TIMER_CLIPBOARD => {
                unsafe { KillTimer(self.wnd, TIMER_CLIPBOARD) };
                if let Some(s) = self.old_clipboard.take() {
                    inject::set_clipboard(self.wnd, &s);
                }
            }
            _ => {}
        }
    }

    fn captured(&self, r: u64) {
        match r {
            0 => self.hide(),
            1 => self.say("این کلید مناسب نیست؛ دوباره انتخاب کنید", "These keys can't be used; choose again"),
            c => {
                self.set_hotkey(c);
                let n = keys::name(c);
                self.say(&format!("کلید جدید: \u{200E}{n}\u{200E}"), &format!("New hotkey: {n}"));
            }
        }
    }

    fn set_hotkey(&self, c: keys::Combo) {
        self.change(|cfg| cfg.hotkey = c);
        hook::HOTKEY.store(c, SeqCst);
        self.tray(NIM_MODIFY);
    }

    fn change(&self, f: impl FnOnce(&mut Config)) {
        let mut c = self.cfg.borrow_mut();
        f(&mut c);
        c.save();
    }

    fn tray(&self, action: NOTIFY_ICON_MESSAGE) {
        unsafe {
            let mut d: NOTIFYICONDATAW = std::mem::zeroed();
            d.cbSize = size_of::<NOTIFYICONDATAW>() as u32;
            d.hWnd = self.wnd;
            d.uID = 1;
            d.uFlags = NIF_MESSAGE | NIF_ICON | NIF_TIP;
            d.uCallbackMessage = WM_TRAY;
            d.hIcon = self.icon;
            let n = keys::name(self.cfg.borrow().hotkey);
            let tip = wide(&format!("{} ({n})", self.tr("صدانویس", "SedaNevis")));
            let len = tip.len().min(d.szTip.len() - 1);
            d.szTip[..len].copy_from_slice(&tip[..len]);
            Shell_NotifyIconW(action, &d);
        }
    }

    fn menu(&self) {
        const AUTO: usize = 10;
        const FA: usize = 11;
        const EN: usize = 12;
        const PRESET: usize = 20;
        const CHOOSE: usize = 40;
        const TYPE: usize = 50;
        const PASTE: usize = 51;
        const COPY: usize = 60;
        const WORDS: usize = 61;
        const AUTOSTART: usize = 62;
        const UI_FA: usize = 70;
        const UI_EN: usize = 71;
        const HELP: usize = 80;
        const ABOUT: usize = 82;
        const EXIT: usize = 81;
        let cfg = self.cfg.borrow().clone();
        let has_last = !self.last.borrow().is_empty();
        let auto = autostart();
        // left-to-right marks around key names, and a right-to-left mark at the start of every Persian line
        let rtl = |s: &str| if cfg.ui_fa { format!("\u{200E}{s}\u{200E}") } else { s.to_string() };
        let line_text = |s: &str| wide(&if cfg.ui_fa { format!("\u{200F}{s}") } else { s.to_string() });
        unsafe {
            let add = |m: HMENU, id: usize, text: &str, on: bool, enabled: bool| {
                let f = MF_STRING | if on { MF_CHECKED } else { 0 } | if enabled { 0 } else { MF_GRAYED };
                AppendMenuW(m, f, id, line_text(text).as_ptr());
            };
            let sub = |m: HMENU, s: HMENU, text: &str| {
                AppendMenuW(m, MF_POPUP, s as usize, line_text(text).as_ptr());
            };
            let line = |m: HMENU| {
                AppendMenuW(m, MF_SEPARATOR, 0, std::ptr::null());
            };
            let m = CreatePopupMenu();
            let name = keys::name(cfg.hotkey);
            add(m, 0, &if cfg.ui_fa { format!("برای صحبت نگه دارید: {}", rtl(&name)) } else { format!("Hold {name} and speak") }, false, false);
            line(m);
            let l = CreatePopupMenu();
            add(l, AUTO, self.tr("تشخیص خودکار", "Automatic"), cfg.lang.is_none(), true);
            add(l, FA, self.tr("فقط فارسی", "Persian only"), cfg.lang == Some(Lang::Fa), true);
            add(l, EN, self.tr("فقط انگلیسی", "English only"), cfg.lang == Some(Lang::En), true);
            sub(m, l, self.tr("زبان گفتار", "Spoken language"));
            let h = CreatePopupMenu();
            for (i, &p) in keys::PRESETS.iter().enumerate() {
                add(h, PRESET + i, &rtl(&keys::name(p)), cfg.hotkey == p, true);
            }
            line(h);
            let other = !keys::PRESETS.contains(&cfg.hotkey);
            let choose = self.tr("کلید دلخواه…", "Choose other keys…");
            add(h, CHOOSE, &if other { format!("{choose} ({})", rtl(&name)) } else { choose.into() }, other, true);
            sub(m, h, self.tr("کلید میانبر", "Hotkey"));
            let i = CreatePopupMenu();
            add(i, TYPE, self.tr("تایپ مستقیم", "Type the text"), !cfg.paste, true);
            add(i, PASTE, self.tr("چسباندن (برای برنامه‌هایی که تایپ مستقیم را نمی‌پذیرند)", "Paste it (for programs that refuse typing)"), cfg.paste, true);
            sub(m, i, self.tr("روش نوشتن", "How to insert"));
            line(m);
            add(m, COPY, self.tr("کپی آخرین متن", "Copy the last text"), false, has_last);
            add(m, WORDS, self.tr("واژه‌های اختصاصی…", "My own words…"), false, true);
            add(m, AUTOSTART, self.tr("اجرا با روشن شدن ویندوز", "Start with Windows"), auto, true);
            let u = CreatePopupMenu();
            add(u, UI_FA, "فارسی", cfg.ui_fa, true);
            add(u, UI_EN, "English", !cfg.ui_fa, true);
            sub(m, u, self.tr("زبان برنامه (Language)", "Language (زبان برنامه)"));
            line(m);
            add(m, HELP, self.tr("راهنما", "Help"), false, true);
            add(m, ABOUT, self.tr("دربارهٔ صدانویس…", "About SedaNevis…"), false, true);
            add(m, EXIT, self.tr("خروج", "Exit"), false, true);

            let mut p = POINT { x: 0, y: 0 };
            GetCursorPos(&mut p);
            SetForegroundWindow(self.wnd); // else the menu stays open when clicking elsewhere
            let flags = TPM_RETURNCMD | TPM_NONOTIFY | TPM_RIGHTBUTTON | if cfg.ui_fa { TPM_LAYOUTRTL } else { 0 };
            let id = TrackPopupMenu(m, flags, p.x, p.y, 0, self.wnd, std::ptr::null()) as usize;
            PostMessageW(self.wnd, WM_NULL, 0, 0);
            DestroyMenu(m);
            match id {
                AUTO => self.change(|c| c.lang = None),
                FA => self.change(|c| c.lang = Some(Lang::Fa)),
                EN => self.change(|c| c.lang = Some(Lang::En)),
                PRESET..CHOOSE => self.set_hotkey(keys::PRESETS[id - PRESET]),
                CHOOSE => {
                    hook::CAPTURE.store(true, SeqCst);
                    self.show(Show::Message(self.tr("کلیدهای دلخواه را با هم بگیرید و رها کنید (Esc: انصراف)", "Press the new keys together, then release (Esc: cancel)").into()));
                    KillTimer(self.wnd, TIMER_HIDE);
                }
                TYPE => self.change(|c| c.paste = false),
                PASTE => self.change(|c| c.paste = true),
                COPY => {
                    inject::set_clipboard(self.wnd, &self.last.borrow());
                }
                WORDS => self.edit_words(),
                AUTOSTART => set_autostart(!auto),
                UI_FA | UI_EN => {
                    self.change(|c| c.ui_fa = id == UI_FA);
                    self.tray(NIM_MODIFY);
                }
                HELP => self.help(),
                ABOUT => about::show(cfg.ui_fa),
                EXIT => {
                    DestroyWindow(self.wnd);
                }
                _ => {}
            }
        }
    }

    fn edit_words(&self) {
        let p = config::words_file();
        if !p.exists() {
            let _ = std::fs::create_dir_all(config::dir());
            let _ = std::fs::write(
                &p,
                "\u{FEFF}# واژه‌ها و نام‌های خاص خود را اینجا بنویسید، هر کدام در یک خط، و فایل را ذخیره کنید.\r\n\
                 # Write your own words and names here, one per line, and save the file.\r\n",
            );
        }
        let p: Vec<u16> = p.as_os_str().to_string_lossy().encode_utf16().collect();
        let args: Vec<u16> = [b'"' as u16].into_iter().chain(p).chain([b'"' as u16, 0]).collect();
        unsafe {
            ShellExecuteW(std::ptr::null_mut(), wide("open").as_ptr(), wide("notepad.exe").as_ptr(), args.as_ptr(), std::ptr::null(), SW_SHOWNORMAL);
        }
    }

    fn help(&self) {
        let n = keys::name(self.cfg.borrow().hotkey);
        let text = if self.cfg.borrow().ui_fa {
            format!(
                "صدانویس آماده است.\n\n\
                 ۱. نشانگر را جایی بگذارید که می‌خواهید بنویسید.\n\
                 ۲. کلیدهای \u{200E}{n}\u{200E} را نگه دارید و فارسی یا انگلیسی صحبت کنید.\n\
                 ۳. کلیدها را رها کنید تا متن نوشته شود.\n\n\
                 برای انصراف هنگام صحبت، Esc را بزنید.\n\
                 تنظیمات: کلیک روی آیکون میکروفون کنار ساعت ویندوز.\n\n\
                 همه‌چیز روی همین رایانه پردازش می‌شود و برنامه به اینترنت وصل نمی‌شود.\n\n\
                 ساختهٔ {}", about::AUTHOR_FA
            )
        } else {
            format!(
                "SedaNevis is ready.\n\n\
                 1. Put the cursor where you want to write.\n\
                 2. Hold {n} and speak Persian or English.\n\
                 3. Release the keys and the text is written.\n\n\
                 Press Esc while speaking to cancel.\n\
                 Settings: click the microphone icon next to the Windows clock.\n\n\
                 Everything is processed on this computer; the program never goes online.\n\n\
                 Made by {}", about::AUTHOR_EN
            )
        };
        message(self.tr("صدانویس", "SedaNevis"), &text, self.cfg.borrow().ui_fa);
    }
}

/// A message box on a thread of its own, so the program goes on working behind it.
fn message(title: &str, text: &str, rtl: bool) -> std::thread::JoinHandle<()> {
    // a right-to-left mark starts every line: one that begins with a Latin key name would be laid out the wrong way
    let text = if rtl { text.lines().map(|l| format!("\u{200F}{l}")).collect::<Vec<_>>().join("\n") } else { text.to_string() };
    let (title, text) = (wide(title), wide(&text));
    std::thread::spawn(move || unsafe {
        let f = MB_OK | MB_ICONINFORMATION | MB_SETFOREGROUND | if rtl { MB_RTLREADING | MB_RIGHT } else { 0 };
        MessageBoxW(std::ptr::null_mut(), text.as_ptr(), title.as_ptr(), f);
    })
}

const RUN: &str = "Software\\Microsoft\\Windows\\CurrentVersion\\Run";

fn run_command() -> Vec<u16> {
    wide(&format!("\"{}\"", std::env::current_exe().unwrap_or_default().display()))
}

fn autostart() -> bool {
    let mut buf = [0u16; 1024];
    let mut n = size_of_val(&buf) as u32;
    let rc = unsafe {
        RegGetValueW(HKEY_CURRENT_USER, wide(RUN).as_ptr(), wide("SedaNevis").as_ptr(), RRF_RT_REG_SZ, std::ptr::null_mut(), buf.as_mut_ptr() as *mut _, &mut n)
    };
    rc == 0 && buf[..n as usize / 2] == run_command()[..]
}

fn set_autostart(on: bool) {
    unsafe {
        if on {
            let v = run_command();
            RegSetKeyValueW(HKEY_CURRENT_USER, wide(RUN).as_ptr(), wide("SedaNevis").as_ptr(), REG_SZ, v.as_ptr() as *const _, v.len() as u32 * 2);
        } else {
            RegDeleteKeyValueW(HKEY_CURRENT_USER, wide(RUN).as_ptr(), wide("SedaNevis").as_ptr());
        }
    }
}

fn engine_thread(wnd: isize, jobs: mpsc::Receiver<Job>) {
    let send = |msg: u32, p: LPARAM| unsafe { PostMessageW(wnd as HWND, msg, 0, p) };
    let mut engine = match load_engine() {
        Ok(e) => e,
        Err(e) => {
            send(WM_READY, Box::into_raw(Box::new(Err::<(), String>(e))) as LPARAM);
            return;
        }
    };
    send(WM_READY, Box::into_raw(Box::new(Ok::<(), String>(()))) as LPARAM);
    for job in jobs {
        let result = engine.run(&job.clip, job.lang, &config::words()).map(|r| r.0);
        send(WM_ANSWER, Box::into_raw(Box::new(Answer { clip: job.clip, result })) as LPARAM);
    }
}

unsafe extern "system" fn wndproc(wnd: HWND, msg: u32, wp: WPARAM, lp: LPARAM) -> LRESULT {
    unsafe {
        let Some(app) = APP.get().filter(|a| a.wnd == wnd) else { return DefWindowProcW(wnd, msg, wp, lp) };
        match msg {
            hook::WM_START => app.start(),
            hook::WM_STOP => app.stop(),
            hook::WM_CANCEL => app.cancel(),
            hook::WM_CAPTURED => app.captured(wp as u64),
            WM_ANSWER => app.answer(*Box::from_raw(lp as *mut Answer)),
            WM_READY => {
                let r = *Box::from_raw(lp as *mut Result<(), String>);
                app.ready.set(r.is_ok());
                if let Err(e) = r {
                    app.failed.set(true);
                    app.say(&format!("مدل گفتار بارگذاری نشد: {e}"), &format!("The speech model could not be loaded: {e}"));
                }
            }
            WM_TIMER => app.timer(wp),
            WM_TRAY if matches!(lp as u32, WM_LBUTTONUP | WM_RBUTTONUP) => app.menu(),
            WM_DESTROY => {
                app.tray(NIM_DELETE);
                PostQuitMessage(0);
            }
            m if m == app.taskbar_created => app.tray(NIM_ADD), // Explorer restarted
            _ => return DefWindowProcW(wnd, msg, wp, lp),
        }
        0
    }
}

/// `SedaNevis.exe --transcribe in.wav out.txt [fa|en]`: writes what is said in a 16 kHz mono 16-bit WAV file.
fn transcribe(args: &[String]) -> Result<(), String> {
    let [wav, out, rest @ ..] = args else { return Err("--transcribe in.wav out.txt [fa|en]".into()) };
    let b = std::fs::read(wav).map_err(|e| e.to_string())?;
    let at = b.windows(4).position(|w| w == b"data").ok_or("not a WAV file")? + 8;
    let clip = Clip::default();
    clip.push(&b[at.min(b.len())..].chunks_exact(2).map(|c| i16::from_le_bytes([c[0], c[1]]) as f32 / 32768.0).collect::<Vec<_>>());
    clip.finish();
    let lang = match rest.first().map(|s| s.as_str()) {
        Some("fa") => Some(Lang::Fa),
        Some("en") => Some(Lang::En),
        _ => None,
    };
    let (text, lang) = load_engine()?.run(&clip, lang, &config::words())?;
    std::fs::write(out, format!("{}\t{text}\r\n", lang.code())).map_err(|e| e.to_string())
}

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    if args.first().is_some_and(|a| a == "--transcribe") {
        if let Err(e) = transcribe(&args[1..]) {
            let _ = message("SedaNevis", &e, false).join();
            std::process::exit(1);
        }
        return;
    }
    let cfg = Config::load();
    unsafe {
        CreateMutexW(std::ptr::null(), 0, wide("SedaNevis.running").as_ptr());
        if GetLastError() == ERROR_ALREADY_EXISTS {
            let n = keys::name(cfg.hotkey);
            let t = if cfg.ui_fa {
                format!("صدانویس از قبل در حال اجراست.\n\n\u{200E}{n}\u{200E} را نگه دارید و صحبت کنید. آیکون میکروفون کنار ساعت ویندوز است.")
            } else {
                format!("SedaNevis is already running.\n\nHold {n} and speak. Its microphone icon is next to the Windows clock.")
            };
            let _ = message(if cfg.ui_fa { "صدانویس" } else { "SedaNevis" }, &t, cfg.ui_fa).join();
            return;
        }
        let inst = GetModuleHandleW(std::ptr::null());
        let class = wide("SedaNevis");
        let icon = LoadImageW(inst, 1 as *const u16, IMAGE_ICON, GetSystemMetrics(SM_CXSMICON), GetSystemMetrics(SM_CYSMICON), 0);
        let wc = WNDCLASSW { lpfnWndProc: Some(wndproc), hInstance: inst, lpszClassName: class.as_ptr(), hIcon: icon, ..std::mem::zeroed() };
        RegisterClassW(&wc);
        let wnd = CreateWindowExW(0, class.as_ptr(), class.as_ptr(), WS_POPUP, 0, 0, 0, 0, std::ptr::null_mut(), std::ptr::null_mut(), inst, std::ptr::null());
        let ex = WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_TOPMOST | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE;
        let pill = CreateWindowExW(ex, class.as_ptr(), class.as_ptr(), WS_POPUP, 0, 0, 1, 1, std::ptr::null_mut(), std::ptr::null_mut(), inst, std::ptr::null());

        let (jobs, rx) = mpsc::channel();
        let app: &'static App = Box::leak(Box::new(App {
            wnd,
            icon,
            taskbar_created: RegisterWindowMessageW(wide("TaskbarCreated").as_ptr()),
            overlay: RefCell::new(Overlay::new(pill)),
            jobs,
            ready: Cell::new(false),
            failed: Cell::new(false),
            recording: RefCell::new(None),
            waiting: Cell::new(0),
            texts: RefCell::new(VecDeque::new()),
            insert_since: Cell::new(None),
            last: RefCell::new(String::new()),
            old_clipboard: RefCell::new(None),
            cfg: RefCell::new(cfg),
        }));
        APP.set(Some(app));
        let h = wnd as isize;
        std::thread::spawn(move || engine_thread(h, rx));
        hook::HOTKEY.store(app.cfg.borrow().hotkey, SeqCst);
        hook::start(wnd);
        app.tray(NIM_ADD);
        if app.cfg.borrow().first_run {
            app.change(|_| {}); // writes the settings file: not the first run any more
            app.help();
        }
        let mut m: MSG = std::mem::zeroed();
        while GetMessageW(&mut m, std::ptr::null_mut(), 0, 0) > 0 {
            TranslateMessage(&m);
            DispatchMessageW(&m);
        }
    }
}
