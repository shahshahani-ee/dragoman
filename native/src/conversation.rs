//! Two people, two languages, one microphone: finds out who speaks by the language, and writes it down.
//!
//! Speech is cut into turns at pauses. As soon as tinylid is sure which of the two languages a turn is in, tinyasr
//! writes it down in that one while it is still being spoken. A second of speech is often too little to be sure of a
//! language, so it is asked again as more is heard: a turn that began with the wrong one is begun anew, and when the
//! other person starts to speak without a pause, the turn is cut in two there.

use tinyasr::{Event, Models, Options, SAMPLE_RATE, Session, VadState, Word};

use crate::engine::Ears;

/// What the voice detection hears at a time (32 ms); all lengths below are in these.
const CHUNK: usize = 512;
const fn chunks(ms: usize) -> usize {
    ms * SAMPLE_RATE as usize / 1000 / CHUNK
}

/// Speech begins above the first, and ends below the second.
const VOICED: f32 = 0.5;
const UNVOICED: f32 = 0.35;
/// So much speech is not just a click.
const ONSET: usize = chunks(100);
/// Kept from before the first sound that was surely speech: words begin softly.
const LEAD: usize = chunks(400);
/// A pause that ends a turn.
const PAUSE: usize = chunks(900);
/// Around speech that is also given to tinylid: it hears the edges of words.
const EDGE: usize = chunks(200);
/// Speech needed before the language is asked for the first time, and before it is asked again.
const FIRST_ASKED: usize = chunks(750);
const ASKED_AGAIN: usize = chunks(300);
/// Less speech than this misleads tinylid now and then, also when it is quite sure.
const LITTLE: usize = chunks(1300);
/// How much of the latest speech tells whether somebody else speaks by now.
const LATEST: usize = chunks(3000);
/// Up to here a turn found to be in the other language was so from its start.
const BEGINNING: usize = chunks(4500);
/// Where to look for the place a new speaker began at: the language is asked for windows this long, this far apart.
const LOOK_BACK: usize = chunks(8000);
const LOOK_STEP: usize = chunks(250);
const LOOK_AT: usize = chunks(1500);
/// So much one window can say for a language (log odds): none is to outweigh several others.
const LOOK_MOST: f32 = 4.0;
/// People change between words: a pause this near is where they did.
const LOOK_NEAR: usize = chunks(500);
/// A turn ends at the next short pause after the first, and anyway after the second.
const LONG: usize = chunks(45_000);
const LONGEST: usize = chunks(75_000);
const SHORT_PAUSE: usize = chunks(250);

/// How sure to be of a language: to start writing, to begin a turn anew in the other one, and (twice in a row) to say
/// that somebody else speaks.
const SURE: f32 = 0.9;
const SURE_OF_LITTLE: f32 = 0.98;
const SURE_OF_MISTAKE: f32 = 0.8;
const SURE_OF_CHANGE: f32 = 0.95;

/// One of the two languages.
pub struct Side<'m> {
    pub models: &'m Models,
    /// Its code in the recognizer: "sr_latn".
    pub recognized_as: String,
    /// Its code in tinylid: "sr".
    pub sounds_like: String,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Turn {
    pub id: i32,
    /// 0 or 1; None as long as the language isn't known.
    pub side: Option<usize>,
    /// 0..1, of the language.
    pub sure: f32,
    /// Pieces of text that are final, mostly sentences.
    pub settled: Vec<String>,
    /// Words after them that may still change.
    pub open: String,
}

#[derive(Clone, Debug, PartialEq)]
pub enum Update {
    /// In place of what there was of this turn.
    Speaking(Turn),
    /// The same for the last time, with its sound.
    Ended(Turn, Vec<f32>),
    /// There were no words in it.
    Nothing(i32),
}

/// What is written of a turn.
struct Writing<'m> {
    side: usize,
    sure: f32,
    session: Session<'m>,
    settled: Vec<Vec<Word>>,
    open: Vec<Word>,
}

impl<'m> Writing<'m> {
    fn new(sides: &[Side<'m>; 2], side: usize, sure: f32) -> Result<Writing<'m>, String> {
        let session = Session::new(sides[side].models, &sides[side].recognized_as, Options::default())?;
        Ok(Writing { side, sure, session, settled: Vec::new(), open: Vec::new() })
    }

    /// Whether anything changed.
    fn push(&mut self, audio: &[f32]) -> bool {
        let events = self.session.push(audio);
        self.take(events)
    }

    fn finish(&mut self) {
        let events = self.session.finish();
        self.take(events);
        self.open.clear();
    }

    fn take(&mut self, events: Vec<Event>) -> bool {
        let mut changed = false;
        for event in events {
            match event {
                Event::Commit(words) if !words.is_empty() => self.settled.push(words),
                Event::Partial { open, tail } => self.open = open.into_iter().chain(tail).collect(),
                _ => continue,
            }
            changed = true;
        }
        changed
    }

    /// Forgets the words from `seconds` on.
    fn cut(&mut self, seconds: f32) {
        for words in &mut self.settled {
            words.retain(|w| (w.start + w.end) / 2.0 < seconds);
        }
        self.settled.retain(|words| !words.is_empty());
    }
}

/// Words written out.
pub fn text(words: &[Word]) -> String {
    let mut out = String::new();
    for word in words {
        if !out.is_empty() && !word.join {
            out.push(' ');
        }
        out.push_str(word.text.trim());
    }
    out
}

/// Somebody speaks.
struct Speech<'m> {
    id: i32,
    audio: Vec<f32>,
    /// Whether each chunk of it is speech.
    voiced: Vec<bool>,
    speech: usize,
    quiet: usize,
    ask_at: usize,
    writing: Option<Writing<'m>>,
    /// The last time it was asked, somebody else seemed to speak.
    changing: bool,
}

impl Speech<'_> {
    fn new(id: i32) -> Self {
        Speech { id, audio: Vec::new(), voiced: Vec::new(), speech: 0, quiet: 0, ask_at: FIRST_ASKED, writing: None, changing: false }
    }

    fn add(&mut self, audio: &[f32], voiced: bool) {
        self.audio.extend_from_slice(audio);
        self.voiced.push(voiced);
        self.speech += usize::from(voiced);
        self.quiet = if voiced { 0 } else { self.quiet + 1 };
    }

    /// The speech among the chunks `from..to`, without the pauses: what tinylid is to hear.
    fn heard(&self, from: usize, to: usize) -> Vec<f32> {
        let near = |i: usize| self.voiced[i.saturating_sub(EDGE).max(from)..(i + EDGE + 1).min(to)].contains(&true);
        (from..to).filter(|&i| near(i)).flat_map(|i| self.audio[i * CHUNK..(i + 1) * CHUNK].iter().copied()).collect()
    }

    /// The chunk the latest `speech` chunks of speech begin at.
    fn latest(&self, speech: usize) -> usize {
        self.voiced.iter().enumerate().rev().filter(|(_, v)| **v).nth(speech.saturating_sub(1)).map_or(0, |(i, _)| i)
    }

    /// The stretches without speech among the chunks `from..to`, except one that lasts to the end.
    fn pauses(&self, from: usize, to: usize) -> Vec<(usize, usize)> {
        let mut found = Vec::new();
        let mut began = None;
        for i in from..to {
            match (self.voiced[i], began) {
                (false, None) => began = Some(i),
                (true, Some(at)) => {
                    found.push((at, i));
                    began = None;
                }
                _ => {}
            }
        }
        found
    }

    fn turn(&self) -> Turn {
        let (side, sure, settled, open) = match &self.writing {
            Some(w) => (Some(w.side), w.sure, w.settled.iter().map(|s| text(s)).collect(), text(&w.open)),
            None => (None, 0.0, Vec::new(), String::new()),
        };
        Turn { id: self.id, side, sure, settled, open }
    }
}

pub struct Conversation<'m> {
    ears: &'m Ears,
    sides: [Side<'m>; 2],
    vad: VadState,
    /// Sound that doesn't make a whole chunk yet.
    pending: Vec<f32>,
    /// The last moments while nobody speaks.
    lead: Vec<(Vec<f32>, bool)>,
    now: Option<Speech<'m>>,
    next_id: i32,
}

impl<'m> Conversation<'m> {
    /// The turns get numbers from `first_id` on.
    pub fn new(ears: &'m Ears, sides: [Side<'m>; 2], first_id: i32) -> Result<Conversation<'m>, String> {
        for side in &sides {
            if !ears.languages.languages().contains(&side.sounds_like) {
                return Err(format!("tinylid doesn't know {}", side.sounds_like));
            }
            Session::new(side.models, &side.recognized_as, Options::default())?;
        }
        Ok(Conversation { ears, sides, vad: VadState::new(), pending: Vec::new(), lead: Vec::new(), now: None, next_id: first_id })
    }

    /// Hears 16 kHz mono audio of any length, and says what changed.
    pub fn push(&mut self, audio: &[f32]) -> Result<Vec<Update>, String> {
        self.pending.extend_from_slice(audio);
        let whole = self.pending.len() / CHUNK * CHUNK;
        let ready: Vec<f32> = self.pending.drain(..whole).collect();
        let mut updates = Vec::new();
        for chunk in ready.chunks_exact(CHUNK) {
            self.hear(chunk, &mut updates)?;
        }
        // several of the same turn: only the latest is of interest
        let latest = |i: usize, u: &Update| match u {
            Update::Speaking(turn) => !updates[i + 1..].iter().any(|later| matches!(later, Update::Speaking(t) if t.id == turn.id)),
            _ => true,
        };
        Ok(updates.iter().enumerate().filter(|(i, u)| latest(*i, u)).map(|(_, u)| u.clone()).collect())
    }

    /// Nobody listens any more: what is being said ends here.
    pub fn finish(&mut self) -> Result<Vec<Update>, String> {
        let mut updates = Vec::new();
        if let Some(speech) = self.now.take() {
            self.end(speech, &mut updates)?;
        }
        Ok(updates)
    }

    fn hear(&mut self, chunk: &[f32], updates: &mut Vec<Update>) -> Result<(), String> {
        let p = self.ears.vad.chunk(&mut self.vad, chunk);
        let Some(mut speech) = self.now.take() else {
            self.wait(chunk, p > VOICED, updates);
            return Ok(());
        };
        let before = speech.voiced.last().copied().unwrap_or(false);
        let voiced = p > if before { UNVOICED } else { VOICED };
        speech.add(chunk, voiced);
        if let Some(writing) = &mut speech.writing
            && writing.push(chunk)
        {
            updates.push(Update::Speaking(speech.turn()));
        }
        let length = speech.voiced.len();
        if speech.quiet >= PAUSE || length >= LONGEST || (length >= LONG && speech.quiet >= SHORT_PAUSE) {
            return self.end(speech, updates);
        }
        if speech.speech >= speech.ask_at {
            speech.ask_at = speech.speech + ASKED_AGAIN;
            speech = self.ask(speech, updates)?;
        }
        self.now = Some(speech);
        Ok(())
    }

    /// Nobody speaks so far.
    fn wait(&mut self, chunk: &[f32], voiced: bool, updates: &mut Vec<Update>) {
        self.lead.push((chunk.to_vec(), voiced));
        if self.lead.len() > LEAD {
            self.lead.remove(0);
        }
        if self.lead.iter().rev().take_while(|(_, v)| *v).count() >= ONSET {
            let mut speech = Speech::new(self.id());
            for (audio, voiced) in self.lead.drain(..) {
                speech.add(&audio, voiced);
            }
            updates.push(Update::Speaking(speech.turn()));
            self.now = Some(speech);
        }
    }

    fn id(&mut self) -> i32 {
        self.next_id += 1;
        self.next_id - 1
    }

    /// The likelier side, and how likely it is (0.5..1).
    fn side_of(&self, audio: &[f32]) -> (usize, f32) {
        let tinylid = &self.ears.languages;
        let codes = [self.sides[0].sounds_like.as_str(), self.sides[1].sounds_like.as_str()];
        let all = tinylid.restrict(&tinylid.predict_parallel(audio, tinyasr::lid::Mode::Fast), &codes);
        let [first, second] = codes.map(|code| tinylid.languages().iter().position(|l| l == code).map_or(0.0, |i| all[i]));
        likelier(first, second)
    }

    /// How much `audio` speaks for the language of `side` and against the other one: the logarithm of the odds.
    fn odds(&self, audio: &[f32], side: usize) -> f32 {
        let (likelier, sure) = self.side_of(audio);
        let odds = odds_of(sure).min(LOOK_MOST);
        if likelier == side { odds } else { -odds }
    }

    /// Asks for the language of what is being said, and goes on with the right one.
    fn ask(&mut self, mut speech: Speech<'m>, updates: &mut Vec<Update>) -> Result<Speech<'m>, String> {
        let end = speech.voiced.len();
        let beginning = speech.speech <= BEGINNING;
        let from = if beginning { 0 } else { speech.latest(LATEST) };
        let (side, sure) = self.side_of(&speech.heard(from, end));
        let Some(writing) = &mut speech.writing else {
            if sure >= if speech.speech < LITTLE { SURE_OF_LITTLE } else { SURE } || !beginning {
                self.write(&mut speech, side, sure)?;
                updates.push(Update::Speaking(speech.turn()));
            }
            return Ok(speech);
        };
        if side == writing.side {
            speech.changing = false;
            if beginning {
                writing.sure = sure;
            }
        } else if beginning {
            if sure >= SURE_OF_MISTAKE {
                if self.began_as(&speech, 1 - side) {
                    let at = self.changed_at(&speech, side);
                    return self.split(speech, side, at, updates);
                }
                self.write(&mut speech, side, sure)?;
                updates.push(Update::Speaking(speech.turn()));
            }
        } else if sure < SURE_OF_CHANGE {
            speech.changing = false;
        } else if !speech.changing {
            speech.changing = true;
        } else {
            let at = self.changed_at(&speech, side);
            return self.split(speech, side, at, updates);
        }
        Ok(speech)
    }

    /// Whether what was said first was surely spoken by `side`: then it was no mistake to think so.
    fn began_as(&self, speech: &Speech, side: usize) -> bool {
        let mut so_far = 0;
        let until = speech.voiced.iter().position(|v| {
            so_far += usize::from(*v);
            so_far == LOOK_AT
        });
        until.is_some_and(|until| self.odds(&speech.heard(0, until + 1), side) >= odds_of(SURE))
    }

    /// Where `side` began a short answer at the very end, if so: mostly after a pause, though not always.
    fn answered_at(&self, speech: &Speech, side: usize) -> Option<usize> {
        let end = speech.voiced.len();
        let after_pause = speech.pauses(speech.latest(LATEST), end).into_iter().filter(|(from, to)| to - from >= SHORT_PAUSE).map(|(_, to)| to);
        let answer = after_pause.filter(|&at| speech.voiced[at..].iter().filter(|v| **v).count() >= FIRST_ASKED).find(|&at| {
            self.odds(&speech.heard(at, end), side) >= odds_of(SURE_OF_LITTLE)
        });
        let last_words = || self.odds(&speech.heard(speech.latest(LOOK_AT), end), side) >= odds_of(SURE_OF_CHANGE);
        answer.or_else(|| last_words().then(|| self.changed_at(speech, side)))
    }

    /// Writes down all that was said so far as spoken by `side`.
    fn write(&self, speech: &mut Speech<'m>, side: usize, sure: f32) -> Result<(), String> {
        let mut writing = Writing::new(&self.sides, side, sure)?;
        writing.push(&speech.audio);
        speech.writing = Some(writing);
        Ok(())
    }

    /// Somebody else began to speak at the chunk `at`, as `side`: ends what was said before, and goes on with the rest.
    fn split(&mut self, mut speech: Speech<'m>, side: usize, at: usize, updates: &mut Vec<Update>) -> Result<Speech<'m>, String> {
        let mut rest = Speech::new(self.id());
        for (audio, voiced) in speech.audio[at * CHUNK..].chunks_exact(CHUNK).zip(&speech.voiced[at..]) {
            rest.add(audio, *voiced);
        }
        rest.ask_at = rest.speech + ASKED_AGAIN;
        speech.audio.truncate(at * CHUNK);
        if let Some(writing) = &mut speech.writing {
            writing.finish();
            writing.cut((at * CHUNK) as f32 / SAMPLE_RATE as f32);
        }
        tell_end(speech, updates);
        self.write(&mut rest, side, SURE_OF_CHANGE)?;
        updates.push(Update::Speaking(rest.turn()));
        Ok(rest)
    }

    /// The chunk at which the other person, speaking as `to`, most likely began: where the most speaks for the one
    /// language before it, and for the other after it.
    fn changed_at(&self, speech: &Speech, to: usize) -> usize {
        let end = speech.voiced.len();
        let first = end.saturating_sub(LOOK_BACK);
        // for each window its middle, and how much it speaks for `to`
        let windows: Vec<(usize, f32)> = (first..=end.saturating_sub(LOOK_AT).max(first))
            .step_by(LOOK_STEP)
            .map(|from| {
                let until = (from + LOOK_AT).min(end);
                let heard = speech.heard(from, until);
                ((from + until) / 2, if heard.len() < LOOK_STEP * CHUNK { 0.0 } else { self.odds(&heard, to) })
            })
            .collect();
        let score = |at: usize| windows.iter().map(|(middle, odds)| if *middle >= at { *odds } else { -odds }).sum::<f32>();
        let best = windows.iter().map(|(middle, _)| *middle).max_by(|a, b| score(*a).total_cmp(&score(*b))).unwrap_or(first);
        let best = best.saturating_sub(LOOK_STEP / 2);
        let near = speech.pauses(best.saturating_sub(LOOK_NEAR), (best + LOOK_NEAR).min(end));
        near.into_iter().max_by_key(|(from, to)| to - from).map_or(best, |(from, to)| (from + to) / 2)
    }

    fn end(&mut self, mut speech: Speech<'m>, updates: &mut Vec<Update>) -> Result<(), String> {
        // a short answer right after somebody spoke is part of their turn so far
        if let Some(now) = speech.writing.as_ref().map(|w| w.side)
            && speech.speech > LOOK_AT + FIRST_ASKED
            && self.began_as(&speech, now)
            && let Some(at) = self.answered_at(&speech, 1 - now)
        {
            speech = self.split(speech, 1 - now, at, updates)?;
        }
        let beginning = speech.speech <= BEGINNING;
        if beginning || speech.writing.is_none() {
            let (side, sure) = self.side_of(&speech.heard(0, speech.voiced.len()));
            match &mut speech.writing {
                Some(writing) if writing.side == side => writing.sure = sure,
                Some(writing) if sure < SURE_OF_MISTAKE => writing.sure = 1.0 - sure,
                _ => self.write(&mut speech, side, sure)?,
            }
        }
        if let Some(writing) = &mut speech.writing {
            writing.finish();
        }
        tell_end(speech, updates);
        Ok(())
    }
}

fn tell_end(speech: Speech, updates: &mut Vec<Update>) {
    let turn = speech.turn();
    updates.push(if turn.settled.is_empty() { Update::Nothing(turn.id) } else { Update::Ended(turn, speech.audio) });
}

fn odds_of(sure: f32) -> f32 {
    (sure / (1.0 - sure).max(1e-6)).ln()
}

fn likelier(first: f32, second: f32) -> (usize, f32) {
    let both = first + second;
    if both <= 0.0 {
        return (0, 0.5);
    }
    if first >= second { (0, first / both) } else { (1, second / both) }
}

/// A turn that was spoken in the other language after all.
pub fn write_again(models: &Models, language: &str, audio: &[f32]) -> Result<Vec<String>, String> {
    let mut session = Session::new(models, language, Options::default())?;
    let mut events = session.push(audio);
    events.extend(session.finish());
    Ok(events
        .into_iter()
        .filter_map(|e| if let Event::Commit(words) = e { Some(text(&words)) } else { None })
        .filter(|t| !t.is_empty())
        .collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn word(text: &str, join: bool) -> Word {
        Word { text: text.into(), start: 0.0, end: 0.0, join }
    }

    #[test]
    fn words_are_written_with_spaces_except_where_joined() {
        assert_eq!(text(&[word("Guten", false), word("Tag.", false)]), "Guten Tag.");
        assert_eq!(text(&[word("你", false), word("好", true)]), "你好");
        assert_eq!(text(&[]), "");
    }

    #[test]
    fn the_likelier_side_is_told_with_its_share_of_the_two() {
        assert_eq!(likelier(0.3, 0.1), (0, 0.75));
        assert_eq!(likelier(0.1, 0.3), (1, 0.75));
        assert_eq!(likelier(0.0, 0.0), (0, 0.5));
    }

    #[test]
    fn the_latest_speech_leaves_out_pauses() {
        let mut speech = Speech::new(1);
        for voiced in [true, true, false, false, true, true] {
            speech.add(&[0.0; CHUNK], voiced);
        }
        assert_eq!((speech.speech, speech.quiet), (4, 0));
        assert_eq!(speech.latest(2), 4);
        assert_eq!(speech.latest(3), 1);
        assert_eq!(speech.latest(100), 0);
    }

    #[test]
    fn pauses_are_found_except_at_the_end() {
        let mut speech = Speech::new(1);
        for voiced in [true, false, false, true, false, true, false] {
            speech.add(&[0.0; CHUNK], voiced);
        }
        assert_eq!(speech.pauses(0, 7), [(1, 3), (4, 5)]);
        assert_eq!(speech.pauses(2, 4), [(2, 3)]);
    }

    #[test]
    fn long_pauses_are_not_given_to_tinylid() {
        let mut speech = Speech::new(1);
        for i in 0..40 {
            speech.add(&[0.0; CHUNK], i == 0 || i == 39);
        }
        assert_eq!(speech.heard(0, 40).len(), 2 * (EDGE + 1) * CHUNK);
    }
}
