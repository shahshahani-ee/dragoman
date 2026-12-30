package com.virgobit.mytranslator.talk

/**
 * What somebody said without a longer pause. [side]: who, 0 or 1; null while that isn't known. [pieces] are final,
 * mostly sentences; [open] comes after them and may still change.
 */
data class Turn(
    val id: Int,
    val side: Int?,
    val sure: Float = 1f,
    val pieces: List<String> = emptyList(),
    val open: String = "",
    val ended: Boolean = false,
    /** Translations of [pieces]. */
    val translated: Map<String, String> = emptyMap(),
    /** The translation of what was open a moment ago. */
    val openTranslated: Translated? = null,
) {
    data class Translated(val said: String, val text: String)

    /** What was said, as far as it is understood. */
    val said: String get() = (pieces + open).filter { it.isNotBlank() }.joinToString(" ")

    /** The same for the other person to read. May be a little behind. */
    val translation: String
        get() {
            val known = pieces.mapNotNull(translated::get)
            val rest = openTranslated?.text?.takeIf { open.isNotBlank() || known.size < pieces.size }
            return (known + listOfNotNull(rest)).filter { it.isNotBlank() }.joinToString(" ")
        }

    /** Whether somebody should look if the language is right. */
    val doubtful get() = ended && sure < SURE

    private companion object {
        const val SURE = 0.9f
    }
}

/** Something to translate. */
data class Job(val turn: Int, val side: Int, val said: String, val open: Boolean)

/** A conversation, the oldest turn first. */
data class Turns(val all: List<Turn> = emptyList()) {
    val nextId get() = (all.lastOrNull()?.id ?: 0) + 1

    /** What [side] is to read: what the other one said. */
    fun readBy(side: Int): List<Turn> = all.filter { it.side == 1 - side && it.said.isNotEmpty() }

    /** [heard] takes the place of what there was of the same turn. */
    fun hear(heard: Turn): Turns {
        val before = all.find { it.id == heard.id } ?: return Turns((all + heard).takeLast(MOST))
        // translations are of no use any more once it turns out to be the other language
        val now = if (before.side == heard.side) heard.copy(translated = before.translated, openTranslated = before.openTranslated) else heard
        return change(heard.id) { now }
    }

    fun forget(id: Int) = Turns(all.filterNot { it.id == id })

    /** The turn was spoken by the other person after all, and is [pieces]. */
    fun switch(id: Int, pieces: List<String>) =
        change(id) { turn -> if (turn.side == null) turn else Turn(id, 1 - turn.side, pieces = pieces, ended = true) }

    /** What to translate next: final text first, of the newest turn first, as that is what somebody waits for. */
    fun nextSettled(): Job? =
        all.asReversed().firstNotNullOfOrNull { turn ->
            turn.side?.let { side -> turn.pieces.find { it !in turn.translated }?.let { Job(turn.id, side, it, open = false) } }
        }

    fun nextOpen(): Job? {
        val turn = all.lastOrNull() ?: return null
        if (turn.side == null || turn.open.isBlank() || turn.open == turn.openTranslated?.said) return null
        return Job(turn.id, turn.side, turn.open, open = true)
    }

    fun translate(job: Job, text: String) =
        change(job.turn) { turn ->
            when {
                turn.side != job.side -> turn
                job.open -> turn.copy(openTranslated = Turn.Translated(job.said, text))
                else -> turn.copy(translated = turn.translated + (job.said to text))
            }
        }

    private fun change(id: Int, how: (Turn) -> Turn) = Turns(all.map { if (it.id == id) how(it) else it })

    private companion object {
        /** Older ones are forgotten. */
        const val MOST = 200
    }
}
