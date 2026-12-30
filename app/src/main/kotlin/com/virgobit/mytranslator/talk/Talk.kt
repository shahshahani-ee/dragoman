package com.virgobit.mytranslator.talk

import android.util.Log
import com.virgobit.mytranslator.TAG
import com.virgobit.mytranslator.audio.Mic
import com.virgobit.mytranslator.engine.ConversationSink
import com.virgobit.mytranslator.engine.EngineException
import com.virgobit.mytranslator.language.LanguagePair
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class Activity { OFF, LISTENING, FINISHING }

/**
 * A conversation between two people: listens, and translates what each says for the other. Neither sound nor words are
 * stored. Use from the main thread.
 */
class Talk(
    private val scope: CoroutineScope,
    private val engine: Engine,
    private val work: CoroutineDispatcher = Dispatchers.Default,
    private val openMic: (onSilenced: (Boolean) -> Unit) -> Mic,
) {
    private val _turns = MutableStateFlow(Turns())
    val turns: StateFlow<Turns> = _turns.asStateFlow()

    private val _activity = MutableStateFlow(Activity.OFF)
    val activity: StateFlow<Activity> = _activity.asStateFlow()

    private val _sound = MutableStateFlow(Sound())
    val sound: StateFlow<Sound> = _sound.asStateFlow()

    private val _problem = MutableStateFlow<TalkProblem?>(null)
    val problem: StateFlow<TalkProblem?> = _problem.asStateFlow()

    private var pair: LanguagePair? = null
    private var listening: Listening? = null

    /** Counts conversations: what comes late from an earlier one is not for this one. */
    @Volatile private var conversation = 0
    private var nextId = 1

    init {
        scope.launch { translateAll() }
    }

    /** The languages from now on. What was said in others is forgotten. */
    fun use(languages: LanguagePair) {
        if (languages == pair) return
        clear()
        pair = languages
    }

    fun start() {
        val pair = pair ?: return
        if (_activity.value != Activity.OFF) return
        _problem.value = null
        _activity.value = Activity.LISTENING
        val run = Listening(openMic, { source, sink -> engine.listen(pair, nextId, source, sink) }, sinkOf(conversation), _sound::update)
        listening = run
        scope.launch {
            val problem = run.run()
            // the numbers of turns never repeat, also not those of forgotten ones
            nextId = maxOf(nextId, highest + 1)
            listening = null
            _activity.value = Activity.OFF
            if (problem != null) _problem.value = problem
        }
    }

    @Volatile private var highest = 0

    private fun sinkOf(mine: Int) =
        object : ConversationSink {
            override fun onTurn(id: Int, side: Int, sure: Float, settled: String, open: String, ended: Boolean) {
                highest = maxOf(highest, id)
                val turn = Turn(id, side.takeIf { it >= 0 }, sure, pieces(settled), open, ended)
                _turns.update { if (mine == conversation) it.hear(turn) else it }
            }

            override fun onNothing(id: Int) {
                highest = maxOf(highest, id)
                _turns.update { if (mine == conversation) it.forget(id) else it }
            }
        }

    /** The last words still come. */
    fun stop() {
        listening?.stop() ?: return
        if (_activity.value == Activity.LISTENING) _activity.value = Activity.FINISHING
    }

    /** Forgets what was said, and stops listening. */
    fun clear() {
        stop()
        conversation++
        _turns.value = Turns()
        _problem.value = null
    }

    fun forgetProblem() {
        _problem.value = null
    }

    /** The turn [id] was spoken by the other person: writes it down again in their language. */
    fun switch(id: Int) {
        val pair = pair ?: return
        val side = _turns.value.all.find { it.id == id && it.ended }?.side ?: return
        val mine = conversation
        scope.launch {
            try {
                val pieces = withContext(work) { engine.writeAgain(pair[1 - side], id) }
                if (mine != conversation) return@launch
                if (pieces.isNullOrEmpty()) _problem.value = TalkProblem.SOUND_GONE else _turns.update { it.switch(id, pieces) }
            } catch (e: EngineException) {
                Log.e(TAG, "turn not written again", e)
                _problem.value = TalkProblem.FAILED
            }
        }
    }

    /** Frees memory while nobody talks. */
    fun rest() {
        if (_activity.value == Activity.OFF) scope.launch(work) { engine.unload() }
    }

    private suspend fun translateAll() {
        while (true) {
            val now = _turns.first { it.nextSettled() != null || it.nextOpen() != null }
            val job = now.nextSettled() ?: now.nextOpen() ?: continue
            val languages = pair ?: continue
            val mine = conversation
            val text =
                try {
                    withContext(work) { engine.translate(languages[job.side], languages[1 - job.side], job.said) }
                } catch (e: EngineException) {
                    Log.e(TAG, "not translated", e)
                    _problem.value = TalkProblem.NOT_TRANSLATED
                    "" // not tried again
                }
            _turns.update { if (mine == conversation) it.translate(job, text) else it }
            // it changes with every word: not each of them is worth the battery. Final text doesn't wait.
            if (job.open) withTimeoutOrNull(PAUSE_MS) { _turns.first { it.nextSettled() != null } }
        }
    }

    private companion object {
        const val PAUSE_MS = 700L
    }
}
