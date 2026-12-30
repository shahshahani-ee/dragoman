//! How well a change of speakers without a pause is found:
//!
//!     cargo run --profile quick --example changes -- <models> <recordings> <gap in s> <part> <parts> [seconds of the second]
//!
//! With a gap below 0 each recording is heard alone, whole: nobody else may be found in it.
mod common;

use std::path::Path;

use common::{add_noise, wav};
use mytranslator::conversation::{Conversation, Side, Update};
use mytranslator::engine;

const EACH: usize = 6 * 16000;

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let (models, recordings) = (Path::new(&args[0]), Path::new(&args[1]));
    let (gap, part, parts): (f32, usize, usize) = (args[2].parse().unwrap(), args[3].parse().unwrap(), args[4].parse().unwrap());
    let ears = engine::ears().unwrap();
    let load = |name: &str| engine::recognizer(models.join(name).to_str().unwrap()).unwrap();
    let (de, fa) = (load("fr-de.tzf"), load("fa.tzf"));
    let (mut right, mut all, mut off) = (0, 0, Vec::new());
    for i in (part..28).step_by(parts) {
        let (n, german_first) = (i / 2, i % 2 == 0);
        let most = if gap < 0.0 { 20 * 16000 } else { EACH };
        let first = |name: String| wav(&recordings.join(name)).into_iter().take(most).collect::<Vec<_>>();
        let (g, p) = (first(format!("de{n:02}.wav")), first(format!("fa{:02}.wav", 13 - n)));
        let (a, b) = if german_first { (g, p) } else { (p, g) };
        let change = 8000 + a.len();
        let mut audio = vec![0.0; 8000];
        audio.extend(&a);
        audio.extend(vec![0.0; (gap * 16000.0) as usize]);
        let b = if gap < 0.0 { Vec::new() } else { b };
        let b = &b[..args.get(5).map_or(b.len(), |s| (s.parse::<f32>().unwrap() * 16000.0) as usize).min(b.len())];
        audio.extend(b);
        add_noise(&mut audio);
        let side = |models, code: &str| Side { models, recognized_as: code.into(), sounds_like: code.into() };
        let mut talk = Conversation::new(&ears, [side(&de, "de"), side(&fa, "fa")], 1).unwrap();
        let mut ended = Vec::new();
        for block in audio.chunks(1600) {
            ended.extend(talk.push(block).unwrap());
        }
        ended.extend(talk.finish().unwrap());
        let turns: Vec<_> = ended.iter().filter_map(|u| if let Update::Ended(t, s) = u { Some((t, s)) } else { None }).collect();
        let sides: Vec<usize> = turns.iter().map(|(t, _)| t.side.unwrap()).collect();
        let mut merged = sides.clone();
        merged.dedup();
        all += 1;
        let expected: &[usize] = if german_first { &[0, 1] } else { &[1, 0] };
        let good = merged == expected[..if gap < 0.0 { 1 } else { 2 }];
        right += usize::from(good);
        // the turns before the change, from the end backwards: the last ones are cut there
        let after: usize = turns.iter().rev().take_while(|(t, _)| t.side == sides.last().copied().into()).map(|(_, s)| s.len()).sum();
        let error = (audio.len() as f32 - after as f32 - change as f32) / 16000.0;
        off.push(error.abs());
        println!("{i:2} {sides:?} change off by {error:+.2}s {}", if good { "" } else { "<-- WRONG" });
        if !good || (gap >= 0.0 && error.abs() > 0.7) {
            println!("      A {:.1}s, B {:.1}s", a.len() as f32 / 16000.0, b.len() as f32 / 16000.0);
            turns.iter().for_each(|(t, s)| println!("      {:?} {:.2} {:.1}s {:?}", t.side, t.sure, s.len() as f32 / 16000.0, t.settled));
        }
    }
    off.sort_by(f32::total_cmp);
    println!("TOTAL gap {gap}: {right}/{all} right, off by {:.2}s in the middle, {:.2}s at most", off[off.len() / 2], off[off.len() - 1]);
}
