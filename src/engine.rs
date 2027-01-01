//! Speech to text with TinyASR. The four official model files are inside the exe; nothing is read from the network.

use std::io::Read;
use std::sync::atomic::Ordering::SeqCst;
use std::time::Duration;

use tinyasr::{DEFAULT_BEAM, Files, Models, Transcription, lid};

use crate::clip::{Clip, RATE};

static FA: &[u8] = include_bytes!("../models/fa.tzf.gz");
static EN: &[u8] = include_bytes!("../models/en-ru-uk.tzf.gz");
static VAD: &[u8] = include_bytes!("../models/silero_vad.onnx.gz");
static LID: &[u8] = include_bytes!("../models/tinylid.bin.gz");

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Lang {
    Fa,
    En,
}

impl Lang {
    pub fn code(self) -> &'static str {
        match self {
            Lang::Fa => "fa",
            Lang::En => "en",
        }
    }
}

/// Below this probability the detected language is not trusted and the last sure one is kept (tinyasr's INTEGRATION.md).
const MIN_P: f32 = 0.4;
/// From this probability on, the language detected in the first `EARLY` samples is final.
const SURE_P: f32 = 0.6;
/// Long dictations are recognized while they are being spoken, from this length on.
const EARLY: usize = 6 * RATE;
/// Language detection hears at most this much from the start: more makes it slower, hardly better.
const LID_MAX: usize = 15 * RATE;
/// Anything shorter is an accidental press.
const MIN_LEN: usize = RATE * 3 / 10;
/// Strength of the user's own words.
const WORD_SCORE: f32 = 1.5;

pub struct Engine {
    fa: Models,
    en: Models,
    lid: lid::Model,
    last: Lang,
}

fn unpack(gz: &[u8]) -> Result<Vec<u8>, String> {
    let mut out = Vec::with_capacity(gz.len() * 5 / 4);
    flate2::read::GzDecoder::new(gz).read_to_end(&mut out).map_err(|e| e.to_string())?;
    Ok(out)
}

impl Engine {
    pub fn load() -> Result<Engine, String> {
        // about the physical cores, at most 4: more threads make these small models no faster
        let threads = (std::thread::available_parallelism().map_or(2, |n| n.get()) / 2).clamp(2, 4);
        let vad = unpack(VAD)?;
        let load = |gz: &[u8]| -> Result<Models, String> {
            let mut m = Models::load(Files { asr: &unpack(gz)?, vad: &vad })?;
            m.set_threads(threads);
            Ok(m)
        };
        let (fa, en) = std::thread::scope(|s| {
            let fa = s.spawn(|| load(FA));
            (fa.join().unwrap_or_else(|_| Err("load".into())), load(EN))
        });
        let mut lid = lid::Model::from_bytes(&unpack(LID)?)?;
        lid.set_vad(&vad)?;
        lid.set_threads(threads);
        Ok(Engine { fa: fa?, en: en?, lid, last: Lang::Fa })
    }

    fn detect(&self, x: &[f32]) -> Option<(Lang, f32)> {
        let (code, p) = self.lid.detect(x, &["fa", "en"])?;
        Some((if code == "en" { Lang::En } else { Lang::Fa }, p))
    }

    fn start(&self, lang: Lang, words: &[String]) -> Result<Transcription<'_>, String> {
        let m = match lang {
            Lang::Fa => &self.fa,
            Lang::En => &self.en,
        };
        let mut t = Transcription::new(m, lang.code(), DEFAULT_BEAM)?;
        let mine: Vec<&str> = words.iter().map(|w| w.as_str()).filter(|w| is_persian(w) == (lang == Lang::Fa)).collect();
        t.set_context_phrases(&mine, WORD_SCORE);
        Ok(t)
    }

    /// Recognizes `clip`, following it while it is still being recorded. `fixed`: the language, or None to detect it.
    /// The text is empty when nothing was said or the dictation was cancelled.
    pub fn run(&mut self, clip: &Clip, fixed: Option<Lang>, words: &[String]) -> Result<(String, Lang), String> {
        let mut out = String::new();
        let mut lang = fixed.unwrap_or(self.last);
        let mut early = None;
        let mut settled = fixed.is_some();
        let mut fed = 0;
        loop {
            let done = clip.wait_done(Duration::from_millis(300));
            if clip.cancelled.load(SeqCst) {
                return Ok((String::new(), lang));
            }
            if done {
                break;
            }
            let n = clip.len();
            if n < EARLY {
                continue;
            }
            if early.is_none() {
                if fixed.is_none() {
                    match self.detect(&clip.copy(0, n.min(LID_MAX))) {
                        Some((l, p)) if p >= MIN_P => {
                            lang = l;
                            settled = p >= SURE_P;
                        }
                        _ => continue,
                    }
                }
                early = Some(self.start(lang, words)?);
            }
            if let Some(t) = &mut early {
                t.push(&clip.copy(fed, n));
                fed = n;
                t.by_ref().for_each(|w| append(&mut out, &w));
            }
        }
        let n = clip.len();
        if n < MIN_LEN {
            return Ok((String::new(), lang));
        }
        let mut sure = fixed.is_none();
        if !settled {
            let was = lang;
            match self.detect(&clip.copy(0, LID_MAX)) {
                None => return Ok((String::new(), lang)),
                Some((l, p)) if p >= MIN_P => lang = l,
                Some(_) => sure = false,
            }
            if lang != was {
                early = None; // the first seconds misled it: start over in the right language
            }
        }
        let mut t = match early {
            Some(t) => t,
            None => {
                fed = 0;
                out.clear();
                self.start(lang, words)?
            }
        };
        t.push(&clip.copy(fed, n));
        t.finish();
        t.by_ref().for_each(|w| append(&mut out, &w));
        drop(t);
        if sure {
            self.last = lang;
        }
        Ok((out, lang))
    }
}

pub fn is_persian(s: &str) -> bool {
    s.chars().any(|c| ('\u{0600}'..='\u{06FF}').contains(&c))
}

fn append(out: &mut String, words: &[tinyasr::Word]) {
    for w in words {
        if !out.is_empty() && !w.join {
            out.push(' ');
        }
        // one line, and the Persian forms of the two letters Arabic writes differently
        out.extend(w.text.chars().map(|c| match c {
            '\n' | '\r' | '\t' => ' ',
            '\u{064A}' | '\u{0649}' => '\u{06CC}',
            '\u{0643}' => '\u{06A9}',
            c => c,
        }));
    }
}
