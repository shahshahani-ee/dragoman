//! The loaded translators: one for each direction of the conversation. The part all languages share is loaded once.

use std::path::Path;
use std::sync::{Arc, Mutex, PoisonError};

use tinytranslate::{SharedCore, TranslateOptions, Translator, ctrl_mask_for_locale};

/// Both directions of one conversation.
const DIRECTIONS: usize = 2;

struct Loaded {
    folder: String,
    from: String,
    to: String,
    translator: Translator,
}

/// Those used last, the latest at the end.
static LOADED: Mutex<Vec<Loaded>> = Mutex::new(Vec::new());

/// Translates `text` with the packs in `folder`. `locale` says how the language of the pack `to` is written ("zh-Hant").
pub fn translate(folder: &str, from: &str, to: &str, locale: &str, text: &str) -> Result<String, String> {
    // held to the end: one translation at a time, as each uses several cores
    let mut loaded = LOADED.lock().unwrap_or_else(PoisonError::into_inner);
    let used = match loaded.iter().position(|l| l.folder == folder && l.from == from && l.to == to) {
        Some(at) => loaded.remove(at),
        None => {
            let core = loaded.iter().find(|l| l.folder == folder).map(|l| l.translator.core.clone());
            while loaded.len() >= DIRECTIONS {
                loaded.remove(0);
            }
            load(folder, from, to, core)?
        }
    };
    let options = TranslateOptions { ctrl_mask: ctrl_mask_for_locale(locale), ..TranslateOptions::default() };
    let translated = used.translator.translate_with_options(text, options);
    loaded.push(used);
    Ok(translated)
}

pub fn unload() {
    LOADED.lock().unwrap_or_else(PoisonError::into_inner).clear();
}

fn load(folder: &str, from: &str, to: &str, core: Option<Arc<SharedCore>>) -> Result<Loaded, String> {
    let pack = |name: &str| Path::new(folder).join(format!("{name}.ttpack"));
    let core = match core {
        Some(core) => core,
        None => SharedCore::from_file(&pack("core"))?.into(),
    };
    let mut translator = Translator::load_with_core(core, pack(from), pack(&format!("{from}_in")), pack(to), pack(&format!("{to}_out")))?;
    translator.set_threads(crate::engine::threads());
    Ok(Loaded { folder: folder.into(), from: from.into(), to: to.into(), translator })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn missing_or_broken_packs_are_an_error() {
        assert!(translate("no/such/folder", "de", "fa", "fa", "Hallo").is_err());
        let folder = std::env::temp_dir().join("mytranslator-broken-packs");
        std::fs::create_dir_all(&folder).unwrap();
        for name in ["core", "de", "de_in", "fa", "fa_out"] {
            std::fs::write(folder.join(format!("{name}.ttpack")), b"TTPACK03 and nothing that belongs there").unwrap();
        }
        assert!(translate(folder.to_str().unwrap(), "de", "fa", "fa", "Hallo").is_err());
    }
}
