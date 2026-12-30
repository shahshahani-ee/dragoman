package com.virgobit.mytranslator.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import com.virgobit.mytranslator.language.LanguagePair
import com.virgobit.mytranslator.talk.Activity
import com.virgobit.mytranslator.talk.Sound
import com.virgobit.mytranslator.talk.TalkProblem
import com.virgobit.mytranslator.talk.Turns

data class TalkView(
    val pair: LanguagePair,
    val turns: Turns = Turns(),
    val activity: Activity = Activity.OFF,
    val sound: Sound = Sound(),
    val problem: TalkProblem? = null,
    /** What is missing on this phone; null if nothing is. */
    val setup: Setup? = null,
    /** The upper box is for somebody who sits opposite. */
    val turnedAround: Boolean = false,
    /** For each box, whether it shows the original under the translation. */
    val originals: List<Boolean> = listOf(true, true),
)

class TalkActions(
    val onMic: () -> Unit = {},
    val onLanguage: (side: Int) -> Unit = {},
    val onDownload: () -> Unit = {},
    val onCancelDownload: () -> Unit = {},
    val onSwitch: (turn: Int) -> Unit = {},
    val onShowOriginal: (side: Int, show: Boolean) -> Unit = { _, _ -> },
    val onTurnAround: () -> Unit = {},
    val onClear: () -> Unit = {},
)

/** The sides of the boxes: what the first person says is read by the second, in the upper box. */
private const val UPPER = 1
private const val LOWER = 0

/** Two boxes, one for each person to read what the other says, and the controls between them. */
@Composable
fun TalkScreen(view: TalkView, actions: TalkActions) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.safeDrawingPadding().padding(12.dp)) {
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    SpeechBox(UPPER, view, actions, Modifier.weight(1f).fillMaxHeight())
                    Controls(view, actions, Modifier.width(196.dp), canTurn = false)
                    SpeechBox(LOWER, view, actions, Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp)) {
                    val turned = if (view.turnedAround) Modifier.rotate(180f) else Modifier
                    SpeechBox(UPPER, view, actions, Modifier.weight(1f).fillMaxWidth().then(turned))
                    Controls(view, actions, Modifier.fillMaxWidth(), canTurn = true)
                    SpeechBox(LOWER, view, actions, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}
