//! The loaded models. Those of the two languages of the conversation are kept in memory, and what tells them apart.

use std::io::Read;
use std::path::Path;
use std::sync::{Arc, Mutex, PoisonError};

use flate2::read::GzDecoder;
use tinyasr::{Files, Models, Vad, lid};

// Small, needed for every language, and so part of the library.
const VAD: &[u8] = include_bytes!("../assets/silero_vad.onnx.gz");
const LANGUAGE_ID: &[u8] = include_bytes!("../assets/tinylid.bin.gz");

/// More threads than this don't make tinyasr faster (see its `tinyasr_set_threads`).
const MAX_THREADS: usize = 4;
/// How many recognizers stay loaded: one for each side of a conversation.
const SIDES: usize = 2;

/// The recognizers used last, by the path of their file, the latest at the end.
static RECOGNIZERS: Mutex<Vec<(String, Arc<Models>)>> = Mutex::new(Vec::new());
static EARS: Mutex<Option<Arc<Ears>>> = Mutex::new(None);

/// What hears that somebody speaks, and in which language.
pub struct Ears {
    pub vad: Vad,
    pub languages: lid::Model,
}

pub fn recognizer(path: &str) -> Result<Arc<Models>, String> {
    let mut loaded = RECOGNIZERS.lock().unwrap_or_else(PoisonError::into_inner);
    if let Some(at) = loaded.iter().position(|(p, _)| p == path) {
        let used = loaded.remove(at);
        let models = used.1.clone();
        loaded.push(used);
        return Ok(models);
    }
    while loaded.len() >= SIDES {
        loaded.remove(0); // frees it first, unless something still uses it
    }
    let asr = std::fs::read(Path::new(path)).map_err(|e| format!("model file: {e}"))?;
    let mut models = Models::load(Files { asr: &asr, vad: &unzip(VAD)? })?;
    models.set_threads(threads());
    let models = Arc::new(models);
    loaded.push((path.into(), models.clone()));
    Ok(models)
}

pub fn ears() -> Result<Arc<Ears>, String> {
    let mut slot = EARS.lock().unwrap_or_else(PoisonError::into_inner);
    if let Some(ears) = &*slot {
        return Ok(ears.clone());
    }
    let mut languages = lid::Model::from_bytes(&unzip(LANGUAGE_ID)?)?;
    languages.set_threads(threads());
    let ears = Arc::new(Ears { vad: Vad::from_onnx(&unzip(VAD)?)?, languages });
    *slot = Some(ears.clone());
    Ok(ears)
}

/// Frees the models as soon as nothing uses them any more.
pub fn unload() {
    RECOGNIZERS.lock().unwrap_or_else(PoisonError::into_inner).clear();
    *EARS.lock().unwrap_or_else(PoisonError::into_inner) = None;
}

fn unzip(gz: &[u8]) -> Result<Vec<u8>, String> {
    let mut out = Vec::new();
    GzDecoder::new(gz).read_to_end(&mut out).map_err(|e| e.to_string())?;
    Ok(out)
}

/// Half the cores: on phones the other half are the slow ones.
pub fn threads() -> usize {
    let cores = std::thread::available_parallelism().map_or(1, |n| n.get());
    (cores / 2).clamp(1, MAX_THREADS)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_missing_or_broken_model_is_an_error() {
        assert!(recognizer("no/such/file.tzf").is_err());
        assert!(recognizer(concat!(env!("CARGO_MANIFEST_DIR"), "/Cargo.toml")).is_err());
    }

    #[test]
    fn the_built_in_models_load() {
        let ears = ears().unwrap();
        assert!(ears.languages.languages().iter().any(|l| l == "fa"));
    }
}
