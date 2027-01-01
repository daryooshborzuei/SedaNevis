//! The hotkey: up to 8 virtual-key codes, packed into a u64. VK_CONTROL, VK_SHIFT, VK_MENU and VK_LWIN stand for both
//! the left and the right key; the codes of one side stand for that side only.

pub const CTRL: u8 = 0x11;
pub const SHIFT: u8 = 0x10;
pub const ALT: u8 = 0x12;
pub const WIN: u8 = 0x5B;
pub const ESC: u8 = 0x1B;

pub type Combo = u64;

pub fn pack(keys: &[u8]) -> Combo {
    keys.iter().take(8).fold(0, |a, &k| a << 8 | k as u64)
}

pub fn unpack(c: Combo) -> Vec<u8> {
    c.to_be_bytes().into_iter().filter(|&b| b != 0).collect()
}

pub const DEFAULT: Combo = (CTRL as u64) << 8 | WIN as u64;
pub const PRESETS: [Combo; 6] =
    [DEFAULT, 0xA3, (CTRL as u64) << 8 | 0x20, (ALT as u64) << 8 | 0xC0, 0x77, 0x78]; // RCtrl, Ctrl+Space, Alt+`, F8, F9

/// The both-sides code of a modifier, None for other keys.
pub fn modifier(vk: u8) -> Option<u8> {
    match vk {
        0x11 | 0xA2 | 0xA3 => Some(CTRL),
        0x10 | 0xA0 | 0xA1 => Some(SHIFT),
        0x12 | 0xA4 | 0xA5 => Some(ALT),
        0x5B | 0x5C => Some(WIN),
        _ => None,
    }
}

/// Does the pressed key `vk` count as the hotkey's key `want`?
pub fn matches(want: u8, vk: u8) -> bool {
    want == vk || (modifier(want) == Some(want) && modifier(vk) == Some(want))
}

/// Turns the keys held together in the "choose a hotkey" step into a hotkey; None when it would get in the way of
/// normal typing.
pub fn from_held(held: &[u8]) -> Option<Combo> {
    match held {
        [] => None,
        // alone: a right-hand modifier, Caps Lock, Pause, Scroll Lock, Insert, Menu, a function or media key
        [k] => matches!(k, 0xA1 | 0xA3 | 0xA5 | 0x5C | 0x14 | 0x13 | 0x91 | 0x2D | 0x5D | 0x70..=0x87 | 0xA6..=0xB7).then(|| pack(&[*k])),
        _ => {
            let mut v: Vec<u8> = Vec::new();
            for m in [CTRL, ALT, SHIFT, WIN] {
                if held.iter().any(|&k| modifier(k) == Some(m)) {
                    v.push(m);
                }
            }
            let mods = v.len();
            v.extend(held.iter().filter(|k| modifier(**k).is_none()));
            // one normal key at most, and not with Shift alone (a capital letter)
            (mods > 0 && v.len() - mods <= 1 && v.len() <= 5 && v.len() > 1 && !(mods == 1 && v[0] == SHIFT && v.len() == 2 && !(0x70..=0x87).contains(&v[1])))
                .then(|| pack(&v))
        }
    }
}

pub fn name(c: Combo) -> String {
    unpack(c).into_iter().map(key_name).collect::<Vec<_>>().join(" + ")
}

fn key_name(vk: u8) -> String {
    match vk {
        CTRL => "Ctrl".into(),
        SHIFT => "Shift".into(),
        ALT => "Alt".into(),
        WIN => "Win".into(),
        0x5C => "Right Win".into(),
        0xA1 => "Right Shift".into(),
        0xA3 => "Right Ctrl".into(),
        0xA5 => "Right Alt".into(),
        0x14 => "Caps Lock".into(),
        0x13 => "Pause".into(),
        0x91 => "Scroll Lock".into(),
        0x2D => "Insert".into(),
        0x5D => "Menu".into(),
        0x20 => "Space".into(),
        0xC0 => "`".into(),
        0x09 => "Tab".into(),
        0x0D => "Enter".into(),
        0x08 => "Backspace".into(),
        0x25 => "Left".into(),
        0x26 => "Up".into(),
        0x27 => "Right".into(),
        0x28 => "Down".into(),
        0x70..=0x87 => format!("F{}", vk - 0x6F),
        0x30..=0x39 | 0x41..=0x5A => (vk as char).to_string(),
        _ => format!("Key {vk:02X}"),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hotkeys() {
        assert_eq!(name(DEFAULT), "Ctrl + Win");
        assert_eq!(unpack(pack(&[CTRL, 0x20])), [CTRL, 0x20]);
        assert_eq!(from_held(&[0xA2, 0x5B]), Some(DEFAULT));
        assert_eq!(from_held(&[0xA3]), Some(0xA3));
        assert_eq!(from_held(&[0xA2]), None); // left Ctrl alone
        assert_eq!(from_held(&[0x41]), None); // the letter A
        assert_eq!(from_held(&[0xA0, 0x41]), None); // Shift + A
        assert_eq!(from_held(&[0xA0, 0x78]), Some(pack(&[SHIFT, 0x78])));
        assert_eq!(from_held(&[0xA2, 0x41, 0x42]), None);
        assert!(matches(CTRL, 0xA3) && matches(WIN, 0x5C) && matches(0xA3, 0xA3));
        assert!(!matches(0xA3, 0xA2) && !matches(0x5C, 0x5B) && !matches(0x20, 0x21));
    }
}
