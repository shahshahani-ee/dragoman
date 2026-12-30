//! A conversation made of recordings, heard as the app hears the microphone:
//!
//!     cargo run --profile quick --example talk -- <models> <recordings> <pause in s> de00 fa00 de06 ...
//!
//! <models>: fr-de.tzf, fa.tzf and packs/*.ttpack. `de00:0.8` takes only 0.8 s from where speech begins.
mod common;

use std::path::Path;
use std::time::Instant;

use common::{add_noise, wav};
use mytranslator::conversation::{Conversation, Side, Update};
use mytranslator::{engine, translator};

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let (models, recordings, pause) = (Path::new(&args[0]), Path::new(&args[1]), args[2].parse::<f32>().unwrap());
    let ears = engine::ears().unwrap();
    let mut audio = vec![0.0f32; 8000];
    let mut truth = vec![];
    for name in &args[3..] {
        let (file, seconds) = name.split_once(':').map_or((name.as_str(), None), |(f, s)| (f, Some(s.parse::<f32>().unwrap())));
        let x = wav(&recordings.join(format!("{file}.wav")));
        let most = seconds.map_or(x.len(), |s| (s * 16000.0) as usize);
        truth.push((audio.len() as f32 / 16000.0, name.clone()));
        audio.extend(x.iter().take(most));
        audio.extend(std::iter::repeat_n(0.0, (pause * 16000.0) as usize));
    }
    audio.extend(std::iter::repeat_n(0.0, 20_000));
    add_noise(&mut audio);
    let (de, fa) = (engine::recognizer(models.join("fr-de.tzf").to_str().unwrap()).unwrap(), engine::recognizer(models.join("fa.tzf").to_str().unwrap()).unwrap());
    let side = |models, code: &str| Side { models, recognized_as: code.into(), sounds_like: code.into() };
    let mut talk = Conversation::new(&ears, [side(&de, "de"), side(&fa, "fa")], 1).unwrap();
    println!("spoken: {truth:.1?}\n");
    let (started, mut slowest, mut shown) = (Instant::now(), 0.0f64, std::collections::HashMap::new());
    let mut show = |at: f32, updates: Vec<Update>| {
        for u in updates {
            match u {
                Update::Speaking(t) => {
                    let before = shown.insert(t.id, t.side);
                    if before != Some(t.side) {
                        println!("{at:6.1}s  #{} {} ({:.2}) {}", t.id, t.side.map_or("?", |s| ["de", "fa"][s]), t.sure, t.open);
                    }
                }
                Update::Nothing(id) => println!("{at:6.1}s  #{id} nothing"),
                Update::Ended(t, sound) => {
                    let (from, to) = [("de", "fa"), ("fa", "de")][t.side.unwrap()];
                    println!("{at:6.1}s  #{} ENDED {from} ({:.2}), {:.1}s of sound", t.id, t.sure, sound.len() as f32 / 16000.0);
                    for s in &t.settled {
                        let t0 = Instant::now();
                        let translated = translator::translate(models.join("packs").to_str().unwrap(), from, to, to, s).unwrap();
                        println!("           {s}\n        => {translated}   [{} ms]", t0.elapsed().as_millis());
                    }
                }
            }
        }
    };
    for (i, block) in audio.chunks(1600).enumerate() {
        let t0 = Instant::now();
        let updates = talk.push(block).unwrap();
        slowest = slowest.max(t0.elapsed().as_secs_f64());
        show(i as f32 / 10.0, updates);
    }
    show(audio.len() as f32 / 16000.0, talk.finish().unwrap());
    println!("\n{:.1}s of sound in {:.1}s, longest step {:.0} ms", audio.len() as f32 / 16000.0, started.elapsed().as_secs_f32(), slowest * 1000.0);
}
