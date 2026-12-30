package com.virgobit.mytranslator.talk

import com.virgobit.mytranslator.engine.AudioSource
import com.virgobit.mytranslator.engine.ConversationSink
import com.virgobit.mytranslator.engine.Native
import com.virgobit.mytranslator.language.Language
import com.virgobit.mytranslator.language.LanguagePair
import com.virgobit.mytranslator.language.Packs

/** Hears and translates; tests bring their own. All of it blocks, and throws EngineException if it can't be done. */
interface Engine {
    fun listen(pair: LanguagePair, firstId: Int, source: AudioSource, sink: ConversationSink)

    /** The pieces of a turn, heard as [language]; null if its sound is no longer there. */
    fun writeAgain(language: Language, id: Int): List<String>?

    fun translate(from: Language, to: Language, text: String): String

    fun unload()
}

/** The one on this phone. */
class PhoneEngine(private val packs: Packs) : Engine {
    override fun listen(pair: LanguagePair, firstId: Int, source: AudioSource, sink: ConversationSink) {
        val (first, second) = pair
        Native.listen(
            packs.speechModel(first), first.recognized, first.sound,
            packs.speechModel(second), second.recognized, second.sound,
            firstId, source, sink,
        )
    }

    override fun writeAgain(language: Language, id: Int) = Native.writeAgain(packs.speechModel(language), language.recognized, id)?.let(::pieces)

    override fun translate(from: Language, to: Language, text: String) =
        Native.translate(packs.translationFolder, from.pack, to.pack, to.code, text)

    override fun unload() = Native.unload()
}

/** Pieces of text as the engine tells them, a line each. */
fun pieces(lines: String): List<String> = lines.split('\n').filter { it.isNotBlank() }
