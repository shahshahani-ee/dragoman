package com.virgobit.mytranslator

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.virgobit.mytranslator.talk.Turn
import com.virgobit.mytranslator.talk.Turns
import com.virgobit.mytranslator.ui.TalkActions
import com.virgobit.mytranslator.ui.TalkScreen
import com.virgobit.mytranslator.ui.TalkView
import com.virgobit.mytranslator.ui.TranslatorTheme
import org.junit.Rule
import org.junit.Test

class OriginalSwitchTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun switchHidesOnlyTheOriginalOfItsOwnBox() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TranslatorApp
        val turns =
            Turns(
                listOf(
                    Turn(1, 0, pieces = listOf("Guten Tag"), ended = true, translated = mapOf("Guten Tag" to "روز بخیر")),
                    Turn(2, 1, pieces = listOf("سلام"), ended = true, translated = mapOf("سلام" to "Hallo")),
                ),
            )
        compose.setContent {
            var originals by remember { mutableStateOf(listOf(true, true)) }
            TranslatorTheme {
                TalkScreen(
                    TalkView(app.chosen.pair.value, turns, originals = originals),
                    TalkActions(onShowOriginal = { side, show -> originals = originals.mapIndexed { i, was -> if (i == side) show else was } }),
                )
            }
        }
        compose.onNodeWithText("Guten Tag").assertExists()
        // the upper box is the first on the screen
        compose.onAllNodesWithText("Original")[0].performClick()
        compose.onAllNodesWithText("Guten Tag").assertCountEquals(0)
        listOf("روز بخیر", "سلام", "Hallo").forEach { compose.onNodeWithText(it).assertExists() }
    }
}
