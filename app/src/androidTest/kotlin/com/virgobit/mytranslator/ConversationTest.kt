package com.virgobit.mytranslator

import android.graphics.Bitmap
import android.util.Log
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.virgobit.mytranslator.audio.Mic
import com.virgobit.mytranslator.talk.Activity
import com.virgobit.mytranslator.talk.PhoneEngine
import com.virgobit.mytranslator.talk.Talk
import com.virgobit.mytranslator.ui.AppScreens
import com.virgobit.mytranslator.ui.TranslatorTheme
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A German and an Iranian talk, on a real device: the languages are downloaded, the recording comes at the speed of a
 * microphone. Needs a recording, 16 kHz mono 16-bit without a header, and who speaks in it: see tools/talk_on_device.py.
 */
@RunWith(AndroidJUnit4::class)
class ConversationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as TranslatorApp
    private val recording = File("/data/local/tmp/conversation.pcm")
    private val speakers = File("/data/local/tmp/conversation.txt")

    /** Gives out [sound] no faster than somebody speaks. */
    private class Played(private val sound: ShortArray, private val onEnd: () -> Unit) : Mic {
        private var at = 0
        private var began = 0L

        override fun start() {
            began = System.nanoTime()
        }

        override fun stop() = Unit

        override fun read(block: ShortArray) {
            for (i in block.indices) block[i] = sound.getOrElse(at + i) { 0 }
            at += block.size
            val ahead = at * 1_000L / 16 - (System.nanoTime() - began) / 1_000
            if (ahead > 0) Thread.sleep(ahead / 1_000)
            if (at >= sound.size) onEnd()
        }

        override fun release() = Unit
    }

    @Test
    fun twoPeopleTalk() {
        assumeTrue("no recording", recording.exists() && speakers.exists())
        val pair = app.chosen.pair.value
        instrumentation.runOnMainSync { pair.languages.forEach(app.packs::download) }
        runBlocking { withTimeout(DOWNLOAD_MS) { app.packs.state.first { app.packs.ready(pair, it) } } }

        val sound = ShortArray(recording.length().toInt() / 2)
        ByteBuffer.wrap(recording.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(sound)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        lateinit var talk: Talk
        instrumentation.runOnMainSync {
            talk = Talk(scope, PhoneEngine(app.packs)) { Played(sound) { instrumentation.runOnMainSync { talk.stop() } } }.apply { use(pair) }
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { TranslatorTheme { AppScreens(app.packs, app.chosen, talk) } } }
            instrumentation.runOnMainSync { talk.start() }
            Thread.sleep(sound.size / 16L * 6 / 10)
            picture("talking")
            runBlocking { withTimeout(sound.size / 16L + LATE_MS) { talk.activity.first { it == Activity.OFF } } }
            runBlocking { withTimeout(LATE_MS) { talk.turns.first { it.nextSettled() == null } } }
            Thread.sleep(500)
            picture("ended")
        }
        scope.cancel()
        val turns = talk.turns.value.all
        turns.forEach { Log.i(TAG, "${it.id} side ${it.side} ${it.sure}: ${it.said} => ${it.translation}") }
        assertEquals(null, talk.problem.value)
        assertEquals(speakers.readText().trim().map { it.digitToInt() }, turns.map { it.side })
        assertEquals(emptyList<Int>(), turns.filter { it.translation.isBlank() }.map { it.id })
    }

    private fun picture(name: String) {
        val file = File(app.getExternalFilesDir(null), "$name.png")
        file.outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val DOWNLOAD_MS = 600_000L

        /** How far the engine may be behind at the end. */
        const val LATE_MS = 60_000L
    }
}
