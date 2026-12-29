//! Texts of the tray menu and window titles, in the Windows display language. English is the fallback.

pub struct Texts {
    pub ready: &'static str,
    pub autostart: &'static str,
    pub open_folder: &'static str,
    pub quit: &'static str,
    pub new_phone: &'static str,
}

const EN: Texts = Texts {
    ready: "Phone Mirror – ready",
    autostart: "Start with Windows",
    open_folder: "Open folder",
    quit: "Quit",
    new_phone: "Phone Mirror – New phone",
};

const DE: Texts = Texts {
    ready: "Phone Mirror – bereit",
    autostart: "Mit Windows starten",
    open_folder: "Ordner öffnen",
    quit: "Beenden",
    new_phone: "Phone Mirror – Neues Handy",
};

/// `lang_id` is a Windows LANGID; its lower 10 bits are the language without the region.
fn for_language(lang_id: u16) -> &'static Texts {
    match lang_id & 0x3ff {
        0x07 => &DE,
        _ => &EN,
    }
}

pub fn texts() -> &'static Texts {
    #[cfg(windows)]
    let id = unsafe { windows_sys::Win32::Globalization::GetUserDefaultUILanguage() };
    #[cfg(not(windows))]
    let id = 0;
    for_language(id)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn german_for_every_german_region() {
        for id in [0x0407, 0x0807, 0x0c07] {
            // Germany, Switzerland, Austria
            assert_eq!(for_language(id).quit, "Beenden");
        }
    }

    #[test]
    fn english_for_everything_else() {
        for id in [0x0409, 0x040c, 0] {
            // US English, French, unknown
            assert_eq!(for_language(id).quit, "Quit");
        }
    }
}
