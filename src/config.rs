//! Settings, in %LOCALAPPDATA%\SedaNevis: config.ini and words.txt.

use std::path::PathBuf;

use crate::engine::Lang;
use crate::keys::{self, Combo};

#[derive(Clone)]
pub struct Config {
    pub hotkey: Combo,
    /// None: detect it.
    pub lang: Option<Lang>,
    /// Insert through the clipboard and Ctrl+V instead of typing.
    pub paste: bool,
    /// The program's own language: Persian, else English.
    pub ui_fa: bool,
    pub first_run: bool,
}

pub fn dir() -> PathBuf {
    std::env::var_os("LOCALAPPDATA").map(PathBuf::from).unwrap_or_else(std::env::temp_dir).join("SedaNevis")
}

fn file() -> PathBuf {
    dir().join("config.ini")
}

pub fn words_file() -> PathBuf {
    dir().join("words.txt")
}

impl Config {
    pub fn load() -> Config {
        let mut c = Config { hotkey: keys::DEFAULT, lang: None, paste: false, ui_fa: true, first_run: true };
        let Ok(s) = std::fs::read_to_string(file()) else { return c };
        c.first_run = false;
        for (k, v) in s.lines().filter_map(|l| l.split_once('=')).map(|(k, v)| (k.trim(), v.trim())) {
            match k {
                "hotkey" => {
                    let v: Option<Vec<u8>> = v.split('+').map(|x| u8::from_str_radix(x.trim(), 16).ok().filter(|&b| b != 0)).collect();
                    if let Some(v) = v.filter(|v| v.len() <= 8) {
                        c.hotkey = keys::pack(&v);
                    }
                }
                "language" => {
                    c.lang = match v {
                        "fa" => Some(Lang::Fa),
                        "en" => Some(Lang::En),
                        _ => None,
                    }
                }
                "insert" => c.paste = v == "paste",
                "ui" => c.ui_fa = v != "en",
                _ => {}
            }
        }
        c
    }

    pub fn save(&self) {
        let hotkey: Vec<String> = keys::unpack(self.hotkey).iter().map(|k| format!("{k:02X}")).collect();
        let s = format!(
            "hotkey={}\r\nlanguage={}\r\ninsert={}\r\nui={}\r\n",
            hotkey.join("+"),
            self.lang.map_or("auto", Lang::code),
            if self.paste { "paste" } else { "type" },
            if self.ui_fa { "fa" } else { "en" }
        );
        let _ = std::fs::create_dir_all(dir());
        let _ = std::fs::write(file(), s);
    }
}

/// The user's own words and names, one per line; `#` starts a comment.
pub fn words() -> Vec<String> {
    parse_words(&std::fs::read_to_string(words_file()).unwrap_or_default())
}

fn parse_words(s: &str) -> Vec<String> {
    s.trim_start_matches('\u{FEFF}')
        .lines()
        .map(|l| l.split('#').next().unwrap_or("").trim())
        .filter(|l| !l.is_empty())
        .take(500)
        .map(String::from)
        .collect()
}

#[cfg(test)]
mod tests {
    #[test]
    fn words() {
        assert_eq!(super::parse_words("\u{FEFF}# مثال\r\nاگزرژی\r\n\r\n  TRNSYS # software\r\n"), ["اگزرژی", "TRNSYS"]);
    }
}
