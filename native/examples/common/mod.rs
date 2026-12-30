//! Recordings for the examples: 32-bit float WAV files at 16 kHz, mono.
use std::path::Path;

/// The recording from where it gets loud, at an even loudness.
pub fn wav(path: &Path) -> Vec<f32> {
    let bytes = std::fs::read(path).unwrap_or_else(|e| panic!("{}: {e}", path.display()));
    let at = bytes.windows(4).position(|w| w == b"data").expect("a WAV file") + 8;
    let sound: Vec<f32> = bytes[at..].chunks_exact(4).map(|c| f32::from_le_bytes(c.try_into().unwrap())).collect();
    let peak = sound.iter().fold(0.0f32, |peak, s| peak.max(s.abs())).max(1e-6);
    let from = sound.iter().position(|s| s.abs() > peak * 0.1).unwrap_or(0);
    sound[from..].iter().map(|s| s / peak * 0.4).collect()
}

/// A little noise, as every microphone has; the same each time.
pub fn add_noise(sound: &mut [f32]) {
    let mut seed = 1u32;
    for s in sound {
        seed = seed.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
        *s += 0.002 * (seed as f32 / u32::MAX as f32 * 2.0 - 1.0);
    }
}
