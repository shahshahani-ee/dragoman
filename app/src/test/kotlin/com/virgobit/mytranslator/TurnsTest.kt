package com.virgobit.mytranslator

import com.virgobit.mytranslator.talk.Turn
import com.virgobit.mytranslator.talk.Turns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnsTest {
    @Test
    fun `each reads what the other one said`() {
        val turns = Turns().hear(Turn(1, 0, pieces = listOf("Hallo."))).hear(Turn(2, 1, pieces = listOf("سلام."))).hear(Turn(3, null))
        assertEquals(listOf(1), turns.readBy(1).map { it.id })
        assertEquals(listOf(2), turns.readBy(0).map { it.id })
    }

    @Test
    fun `final text is translated before what is still open, the newest first`() {
        var turns = Turns().hear(Turn(1, 0, pieces = listOf("A."))).hear(Turn(2, 1, pieces = listOf("B.", "C."), open = "d"))
        val order = mutableListOf<String>()
        while (true) {
            val job = turns.nextSettled() ?: turns.nextOpen() ?: break
            order += job.said
            turns = turns.translate(job, job.said.lowercase())
        }
        assertEquals(listOf("B.", "C.", "A.", "d"), order)
        assertEquals("b. c. d", turns.all.last().translation)
    }

    @Test
    fun `the translation stays while more is said, and until the final one is there`() {
        var turns = Turns().hear(Turn(1, 0, open = "Guten"))
        turns = turns.translate(turns.nextOpen()!!, "Good")
        turns = turns.hear(Turn(1, 0, open = "Guten Tag"))
        assertEquals("Good", turns.all.single().translation)
        turns = turns.hear(Turn(1, 0, pieces = listOf("Guten Tag."), ended = true))
        assertEquals("Good", turns.all.single().translation)
        assertNull(turns.nextOpen())
        turns = turns.translate(turns.nextSettled()!!, "Hello.")
        assertEquals("Hello.", turns.all.single().translation)
    }

    @Test
    fun `a turn in the other language after all loses its translations`() {
        var turns = Turns().hear(Turn(1, 1, open = "thus"))
        val late = turns.nextOpen()!!
        turns = turns.translate(late, "x").hear(Turn(1, 0, open = "Das"))
        assertEquals("", turns.all.single().translation)
        assertEquals("", turns.translate(late, "x").all.single().translation)
    }

    @Test
    fun `switching gives a turn to the other person`() {
        var turns = Turns().hear(Turn(1, 0, 0.6f, listOf("Ballet."), ended = true))
        assertTrue(turns.all.single().doubtful)
        turns = turns.switch(1, listOf("بله."))
        assertEquals(listOf("بله."), turns.readBy(0).single().pieces)
        assertFalse(turns.all.single().doubtful)
        assertEquals("بله.", turns.nextSettled()!!.said)
    }

    @Test
    fun `forgets turns without words`() = assertTrue(Turns().hear(Turn(1, null)).forget(1).all.isEmpty())
}
