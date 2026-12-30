package com.virgobit.mytranslator.talk

import android.util.Log
import com.virgobit.mytranslator.TAG
import com.virgobit.mytranslator.audio.Mic
import com.virgobit.mytranslator.audio.SAMPLE_RATE
import com.virgobit.mytranslator.engine.AudioSource
import com.virgobit.mytranslator.engine.ConversationSink
import com.virgobit.mytranslator.engine.EngineException
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import kotlin.math.log10
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

enum class TalkProblem { NO_MICROPHONE, FAILED, NOT_TRANSLATED, SOUND_GONE }

/** What the microphone hears right now. [silenced]: another app has it, such as a call, and only silence arrives. */
data class Sound(val hearing: Boolean = false, val level: Float = 0f, val silenced: Boolean = false)

/** Listens once, from [run] until [stop]: the microphone fills a queue on one thread, the engine empties it on another. */
class Listening(
    private val openMic: (onSilenced: (Boolean) -> Unit) -> Mic,
    private val hear: (AudioSource, ConversationSink) -> Unit,
    private val sink: ConversationSink,
    private val onSound: ((Sound) -> Sound) -> Unit,
) {
    @Volatile private var stopping = false

    /** When something was said last, in samples. */
    @Volatile private var spokenAt = 0L
    @Volatile private var samples = 0L
    private val queue = LinkedBlockingQueue<ShortArray>(MOST_BEHIND)

    /** The last words still come. */
    fun stop() {
        stopping = true
    }

    /** Returns why it ended, if not because of [stop] or a long silence. */
    suspend fun run(): TalkProblem? {
        var problem: TalkProblem? = null
        coroutineScope {
            launch(Dispatchers.IO) {
                try {
                    capture()
                } catch (e: IOException) {
                    Log.w(TAG, "no microphone", e)
                    problem = TalkProblem.NO_MICROPHONE
                } catch (e: IllegalStateException) { // AudioRecord
                    Log.w(TAG, "no microphone", e)
                    problem = TalkProblem.NO_MICROPHONE
                } finally {
                    onSound { Sound() }
                    queue.put(END)
                }
            }
            launch(Dispatchers.Default) {
                try {
                    hear(source, noting)
                } catch (e: EngineException) {
                    Log.e(TAG, "listening failed", e)
                    problem = TalkProblem.FAILED
                    stopping = true
                    queue.clear() // nobody takes from it any more
                }
            }
        }
        return problem
    }

    private val source =
        object : AudioSource {
            private var ended = false

            override fun next(): ShortArray? {
                if (ended) return null // it comes only once
                val block = queue.take()
                ended = block === END
                return block.takeUnless { ended }
            }
        }

    private val noting =
        object : ConversationSink {
            override fun onTurn(id: Int, side: Int, sure: Float, settled: String, open: String, ended: Boolean) {
                spokenAt = samples
                sink.onTurn(id, side, sure, settled, open, ended)
            }

            override fun onNothing(id: Int) = sink.onNothing(id)
        }

    private fun capture() {
        val mic = openMic { silenced -> onSound { it.copy(silenced = silenced) } }
        try {
            mic.start()
            while (!stopping && samples - spokenAt < LONGEST_SILENCE) {
                val block = ShortArray(BLOCK)
                mic.read(block)
                if (!queue.offer(block)) {
                    // hopelessly behind: what is said now matters more than what was said half a minute ago
                    Log.w(TAG, "the engine is behind, leaving out ${queue.size} blocks")
                    queue.clear()
                    queue.offer(block)
                }
                samples += block.size
                val level = loudness(block)
                onSound { it.copy(hearing = true, level = level) }
            }
        } finally {
            mic.release()
        }
    }

    companion object {
        /** A tenth of a second at a time. */
        private const val BLOCK = SAMPLE_RATE / 10

        /** In blocks: half a minute. */
        private const val MOST_BEHIND = 300

        /** A forgotten phone must not listen for ever: ten minutes. */
        private const val LONGEST_SILENCE = 10L * 60 * SAMPLE_RATE
        private val END = ShortArray(0)

        private const val QUIETEST_DB = -55f
        private const val LOUDEST_DB = -15f

        /** 0..1, as loud as it seems to people. */
        fun loudness(block: ShortArray): Float {
            val mean = block.sumOf { (it / 32768.0) * (it / 32768.0) } / block.size.coerceAtLeast(1)
            val db = 20 * log10(sqrt(mean).coerceAtLeast(1e-6)).toFloat()
            return ((db - QUIETEST_DB) / (LOUDEST_DB - QUIETEST_DB)).coerceIn(0f, 1f)
        }
    }
}
