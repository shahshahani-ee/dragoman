package com.virgobit.mytranslator

import com.virgobit.mytranslator.audio.Mic
import com.virgobit.mytranslator.engine.AudioSource
import com.virgobit.mytranslator.engine.ConversationSink
import com.virgobit.mytranslator.engine.EngineException
import com.virgobit.mytranslator.language.Language
import com.virgobit.mytranslator.language.LanguagePair
import com.virgobit.mytranslator.talk.Activity
import com.virgobit.mytranslator.talk.Engine
import com.virgobit.mytranslator.talk.Talk
import com.virgobit.mytranslator.talk.TalkProblem
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkTest {
    private val pair = LanguagePair(realCatalog.language("de")!!, realCatalog.language("fa")!!)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    private class Silence : Mic {
        override fun start() = Unit

        override fun stop() = Unit

        override fun read(block: ShortArray) = Thread.sleep(2)

        override fun release() = Unit
    }

    /** Says the same two things each time. */
    private open class Script : Engine {
        val firstIds = mutableListOf<Int>()

        override fun listen(pair: LanguagePair, firstId: Int, source: AudioSource, sink: ConversationSink) {
            firstIds += firstId
            source.next()
            sink.onTurn(firstId, -1, 0f, "", "", false)
            sink.onTurn(firstId, 0, 0.95f, "", "Guten", false)
            sink.onTurn(firstId, 0, 1f, "Guten Tag.\nWie geht es?", "", true)
            sink.onTurn(firstId + 1, 1, 0.6f, "خوبم.", "", true)
            sink.onNothing(firstId + 2)
            while (source.next() != null) Unit
        }

        override fun writeAgain(language: Language, id: Int): List<String>? = listOf("${language.code}!")

        override fun translate(from: Language, to: Language, text: String) = "${to.code}:$text"

        override fun unload() = Unit
    }

    private fun talk(engine: Engine = Script(), mic: () -> Mic = ::Silence) = Talk(scope, engine) { mic() }.apply { use(pair) }

    private fun <T> soon(work: suspend () -> T): T = runBlocking { withTimeout(5_000) { work() } }

    @After fun end() = scope.cancel()

    @Test
    fun `each person reads the other in their own language`() {
        val talk = talk()
        talk.start()
        val turns = soon { talk.turns.first { turns -> turns.all.size == 2 && turns.all.all { it.ended && it.nextPiece() == null } } }
        assertEquals("fa:Guten Tag. fa:Wie geht es?", turns.readBy(1).single().translation)
        assertEquals("de:خوبم.", turns.readBy(0).single().translation)
        assertEquals(Activity.LISTENING, talk.activity.value)
        talk.stop()
        soon { talk.activity.first { it == Activity.OFF } }
        assertEquals(null, talk.problem.value)
    }

    private fun com.virgobit.mytranslator.talk.Turn.nextPiece() = pieces.find { it !in translated }

    @Test
    fun `numbers of turns never repeat`() {
        val engine = Script()
        val talk = talk(engine)
        repeat(2) {
            talk.start()
            soon { talk.turns.first { turns -> turns.all.size == 2 * (it + 1) } }
            // the last thing the script tells comes after the second turn
            Thread.sleep(50)
            talk.stop()
            soon { talk.activity.first { it == Activity.OFF } }
        }
        assertEquals(listOf(1, 4), engine.firstIds)
    }

    @Test
    fun `a turn can be given to the other person`() {
        val talk = talk()
        talk.start()
        soon { talk.turns.first { turns -> turns.all.size == 2 && turns.all.last().ended } }
        talk.switch(2)
        val turns = soon { talk.turns.first { it.readBy(1).size == 2 && it.readBy(1).last().translation.isNotEmpty() } }
        assertEquals("fa:de!", turns.readBy(1).last().translation)
        talk.stop()
    }

    @Test
    fun `other languages begin a new conversation`() {
        val talk = talk()
        talk.start()
        soon { talk.turns.first { it.all.size == 2 } }
        talk.use(pair.with(1, realCatalog.language("tr")!!))
        assertTrue(talk.turns.value.all.isEmpty())
        soon { talk.activity.first { it == Activity.OFF } }
        assertTrue(talk.turns.value.all.isEmpty())
    }

    @Test
    fun `says when there is no microphone`() {
        val talk = talk(mic = { throw IOException("taken") })
        talk.start()
        assertEquals(TalkProblem.NO_MICROPHONE, soon { talk.problem.first { it != null } })
        soon { talk.activity.first { it == Activity.OFF } }
    }

    @Test
    fun `an engine that fails ends listening`() {
        val broken =
            object : Script() {
                override fun listen(pair: LanguagePair, firstId: Int, source: AudioSource, sink: ConversationSink) = throw EngineException("broken")
            }
        val talk = talk(broken)
        talk.start()
        assertEquals(TalkProblem.FAILED, soon { talk.problem.first { it != null } })
        soon { talk.activity.first { it == Activity.OFF } }
    }

    @Test
    fun `text that can't be translated is not tried for ever`() {
        var tries = 0
        val broken =
            object : Script() {
                override fun translate(from: Language, to: Language, text: String): String {
                    tries++
                    throw EngineException("broken")
                }
            }
        val talk = talk(broken)
        talk.start()
        assertEquals(TalkProblem.NOT_TRANSLATED, soon { talk.problem.first { it != null } })
        Thread.sleep(200)
        assertTrue("$tries", tries in 1..4)
        talk.stop()
    }
}
