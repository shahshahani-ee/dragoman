//! The library as Native.kt sees it. Listening runs on the calling thread: it asks the app for audio
//! (AudioSource.next, null at the end) and tells it what is said (ConversationSink). An exception thrown by either stops
//! it and reaches the caller.

use std::collections::VecDeque;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::{Mutex, PoisonError};

use jni::JNIEnv;
use jni::objects::{JClass, JObject, JShortArray, JString, JValue};
use jni::sys::jint;

use crate::conversation::{Conversation, Side, Turn, Update, write_again};
use crate::{engine, translator};

const EXCEPTION: &str = "com/virgobit/mytranslator/engine/EngineException";
/// Separates pieces of text; words never contain it.
const BETWEEN: &str = "\n";
/// The sound of the latest turns is kept, to write them down in the other language: some three minutes.
const SAMPLES_KEPT: usize = 180 * tinyasr::SAMPLE_RATE as usize;

static SPOKEN: Mutex<VecDeque<(i32, Vec<i16>)>> = Mutex::new(VecDeque::new());

enum Failure {
    /// Thrown by the app's own code, and still on its way.
    Thrown,
    Engine(String),
}

impl From<jni::errors::Error> for Failure {
    fn from(e: jni::errors::Error) -> Failure {
        match e {
            jni::errors::Error::JavaException => Failure::Thrown,
            e => Failure::Engine(e.to_string()),
        }
    }
}

impl From<String> for Failure {
    fn from(e: String) -> Failure {
        Failure::Engine(e)
    }
}

type Result<T> = std::result::Result<T, Failure>;

/// Runs `work`, turning failures and panics into exceptions.
fn guarded<'a>(env: &mut JNIEnv<'a>, work: impl FnOnce(&mut JNIEnv<'a>) -> Result<()>) {
    let failure = match catch_unwind(AssertUnwindSafe(|| work(env))) {
        Ok(Ok(()) | Err(Failure::Thrown)) => return,
        Ok(Err(Failure::Engine(message))) => message,
        Err(_) => "the engine panicked".into(),
    };
    if !env.exception_check().unwrap_or(true) {
        // If even throwing fails there is nobody left to tell.
        let _ = env.throw_new(EXCEPTION, failure);
    }
}

fn string(env: &mut JNIEnv, s: &JString) -> Result<String> {
    Ok(env.get_string(s)?.into())
}

/// The next 16 kHz mono audio; None at the end.
fn next_audio(env: &mut JNIEnv, source: &JObject) -> Result<Option<Vec<f32>>> {
    env.with_local_frame(4, |env| {
        let block = JShortArray::from(env.call_method(source, "next", "()[S", &[])?.l()?);
        if block.is_null() {
            return Ok(None);
        }
        let mut samples = vec![0i16; env.get_array_length(&block)? as usize];
        env.get_short_array_region(&block, 0, &mut samples)?;
        Ok(Some(samples.into_iter().map(|s| f32::from(s) / 32768.0).collect()))
    })
}

fn tell(env: &mut JNIEnv, sink: &JObject, update: Update) -> Result<()> {
    match update {
        Update::Speaking(turn) => tell_turn(env, sink, &turn, false),
        Update::Ended(turn, audio) => {
            keep(turn.id, &audio);
            tell_turn(env, sink, &turn, true)
        }
        Update::Nothing(id) => {
            env.call_method(sink, "onNothing", "(I)V", &[JValue::Int(id)])?;
            Ok(())
        }
    }
}

fn tell_turn(env: &mut JNIEnv, sink: &JObject, turn: &Turn, ended: bool) -> Result<()> {
    env.with_local_frame(8, |env| {
        let settled = env.new_string(turn.settled.join(BETWEEN))?;
        let open = env.new_string(&turn.open)?;
        let side = turn.side.map_or(-1, |s| s as jint);
        let arguments = [
            JValue::Int(turn.id),
            JValue::Int(side),
            JValue::Float(turn.sure),
            JValue::Object(&settled),
            JValue::Object(&open),
            JValue::Bool(ended.into()),
        ];
        env.call_method(sink, "onTurn", "(IIFLjava/lang/String;Ljava/lang/String;Z)V", &arguments)?;
        Ok(())
    })
}

fn keep(id: i32, audio: &[f32]) {
    let samples = audio.iter().map(|s| (s * 32768.0).clamp(-32768.0, 32767.0) as i16).collect();
    let mut spoken = SPOKEN.lock().unwrap_or_else(PoisonError::into_inner);
    spoken.push_back((id, samples));
    while spoken.len() > 1 && spoken.iter().map(|(_, s)| s.len()).sum::<usize>() > SAMPLES_KEPT {
        spoken.pop_front();
    }
}

/// Loads what a conversation needs, so that it can start at once.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_virgobit_mytranslator_engine_Native_load<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, model: JString<'a>) {
    guarded(&mut env, |env| {
        engine::recognizer(&string(env, &model)?)?;
        engine::ears()?;
        Ok(())
    });
}

/// Frees the models, and forgets what was said.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_virgobit_mytranslator_engine_Native_unload<'a>(_: JNIEnv<'a>, _: JClass<'a>) {
    engine::unload();
    translator::unload();
    SPOKEN.lock().unwrap_or_else(PoisonError::into_inner).clear();
}

#[unsafe(no_mangle)]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_virgobit_mytranslator_engine_Native_listen<'a>(
    mut env: JNIEnv<'a>,
    _: JClass<'a>,
    first_model: JString<'a>,
    first_language: JString<'a>,
    first_sound: JString<'a>,
    second_model: JString<'a>,
    second_language: JString<'a>,
    second_sound: JString<'a>,
    first_id: jint,
    source: JObject<'a>,
    sink: JObject<'a>,
) {
    guarded(&mut env, |env| {
        let first = engine::recognizer(&string(env, &first_model)?)?;
        let second = engine::recognizer(&string(env, &second_model)?)?;
        let ears = engine::ears()?;
        let sides = [
            Side { models: &first, recognized_as: string(env, &first_language)?, sounds_like: string(env, &first_sound)? },
            Side { models: &second, recognized_as: string(env, &second_language)?, sounds_like: string(env, &second_sound)? },
        ];
        let mut conversation = Conversation::new(&ears, sides, first_id)?;
        while let Some(audio) = next_audio(env, &source)? {
            for update in conversation.push(&audio)? {
                tell(env, &sink, update)?;
            }
        }
        for update in conversation.finish()? {
            tell(env, &sink, update)?;
        }
        Ok(())
    });
}

/// The turn `id` in another language, piece by piece; null if its sound is no longer there, also with an exception.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_virgobit_mytranslator_engine_Native_writeAgain<'a>(
    mut env: JNIEnv<'a>,
    _: JClass<'a>,
    model: JString<'a>,
    language: JString<'a>,
    id: jint,
) -> JString<'a> {
    let mut written = JString::default();
    guarded(&mut env, |env| {
        let spoken = SPOKEN.lock().unwrap_or_else(PoisonError::into_inner);
        let Some(audio) = spoken.iter().find(|(i, _)| *i == id).map(|(_, s)| s.iter().map(|s| f32::from(*s) / 32768.0).collect::<Vec<_>>()) else {
            return Ok(());
        };
        drop(spoken);
        let models = engine::recognizer(&string(env, &model)?)?;
        let language = string(env, &language)?;
        written = env.new_string(write_again(&models, &language, &audio)?.join(BETWEEN))?;
        Ok(())
    });
    written
}

/// Null together with an exception.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_virgobit_mytranslator_engine_Native_translate<'a>(
    mut env: JNIEnv<'a>,
    _: JClass<'a>,
    folder: JString<'a>,
    from: JString<'a>,
    to: JString<'a>,
    locale: JString<'a>,
    text: JString<'a>,
) -> JString<'a> {
    let mut translated = JString::default();
    guarded(&mut env, |env| {
        let (folder, from, to) = (string(env, &folder)?, string(env, &from)?, string(env, &to)?);
        let (locale, text) = (string(env, &locale)?, string(env, &text)?);
        translated = env.new_string(translator::translate(&folder, &from, &to, &locale, &text)?)?;
        Ok(())
    });
    translated
}
