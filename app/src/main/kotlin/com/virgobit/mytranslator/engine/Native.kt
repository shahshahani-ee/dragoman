package com.virgobit.mytranslator.engine

/** The engine could not do its work; the message is for the log, not for people. */
class EngineException(message: String) : Exception(message)

/** Gives 16 kHz mono audio to the engine. */
interface AudioSource {
    /** The next block, waiting for it if necessary; null at the end. */
    fun next(): ShortArray?
}

/** Hears what is said in a conversation, on the thread that listens. */
interface ConversationSink {
    /**
     * What there is of the turn [id] now, in place of what there was. [side]: 0 or 1, or -1 while the language isn't
     * known; [sure]: how sure that is, up to 1. [settled] are pieces of final text, a line each; [open] may still change.
     */
    fun onTurn(id: Int, side: Int, sure: Float, settled: String, open: String, ended: Boolean)

    /** There were no words in the turn [id]. */
    fun onNothing(id: Int)
}

/**
 * tinyasr, tinylid and tinytranslate (native/src/jni_api.rs). Everything here blocks, and throws [EngineException] or
 * whatever the source or sink threw. Models are files, and stay loaded until others take their place or [unload].
 */
object Native {
    init {
        System.loadLibrary("mytranslator")
    }

    @JvmStatic external fun load(model: String)

    /** Frees the models once nothing uses them any more, and forgets the sound of what was said. */
    @JvmStatic external fun unload()

    /**
     * Listens to two people who speak different languages until [source] ends. For each: the recognizer's file, the
     * language's code in it, and its code in tinylid, which tells the two apart. Turns get numbers from [firstId] on.
     */
    @JvmStatic
    external fun listen(
        firstModel: String,
        firstLanguage: String,
        firstSound: String,
        secondModel: String,
        secondLanguage: String,
        secondSound: String,
        firstId: Int,
        source: AudioSource,
        sink: ConversationSink,
    )

    /** The turn [id] written down in another language, in lines as in [ConversationSink]; null if its sound is gone. */
    @JvmStatic external fun writeAgain(model: String, language: String, id: Int): String?

    /** [text] in another language, with the packs [from] and [to] in [folder]. [locale] says how that language is written. */
    @JvmStatic external fun translate(folder: String, from: String, to: String, locale: String, text: String): String
}
