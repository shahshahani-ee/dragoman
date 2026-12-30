package com.virgobit.mytranslator.ui

import android.content.ClipData
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.virgobit.mytranslator.R
import com.virgobit.mytranslator.language.Language
import com.virgobit.mytranslator.talk.Turn
import kotlinx.coroutines.launch

/** What the person on [side] reads: what the other one says, in their own language, the newest largest and last. */
@Composable
internal fun SpeechBox(side: Int, view: TalkView, actions: TalkActions, modifier: Modifier) {
    val colors = LocalSides.current[side]
    val reader = view.pair[side]
    val speaker = view.pair[1 - side]
    val turns = view.turns.readBy(side)
    val current = view.turns.all.lastOrNull()
    val speaking = current?.side == side && !current.ended
    Surface(modifier.testTag("box$side"), RoundedCornerShape(28.dp), colors.container, colors.onContainer) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    LanguageChip(reader, colors, Modifier.weight(1f, fill = false)) { actions.onLanguage(side) }
                    if (speaking) {
                        Text(stringResource(R.string.speaking), color = colors.quiet, maxLines = 1, style = MaterialTheme.typography.labelLarge)
                    }
                }
                OriginalSwitch(view.originals[side], colors) { actions.onShowOriginal(side, it) }
            }
            if (turns.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(20.dp), Alignment.Center) {
                    Text(stringResource(R.string.box_empty, speaker.name, reader.name), color = colors.quiet, style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                Spoken(turns, reader, speaker, colors, view.originals[side], actions.onSwitch)
            }
        }
    }
}

/** Whether the box shows what was really said, too. */
@Composable
private fun OriginalSwitch(on: Boolean, colors: SideColors, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(24.dp)).toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp).padding(horizontal = 4.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.original), color = colors.quiet, maxLines = 1, style = MaterialTheme.typography.labelLarge)
        Switch(
            on,
            onCheckedChange = null,
            colors =
                SwitchDefaults.colors(
                    checkedThumbColor = colors.onChip,
                    checkedTrackColor = colors.chip,
                    uncheckedThumbColor = colors.quiet,
                    uncheckedTrackColor = colors.container,
                    uncheckedBorderColor = colors.quiet,
                ),
        )
    }
}

@Composable
private fun LanguageChip(language: Language, colors: SideColors, modifier: Modifier, onClick: () -> Unit) {
    val description = stringResource(R.string.change_language, language.fullName)
    Surface(onClick, modifier.semantics { contentDescription = description }.heightIn(min = 48.dp), shape = RoundedCornerShape(24.dp), color = colors.chip, contentColor = colors.onChip) {
        Row(Modifier.padding(start = 18.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(language.native, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Icon(Icons.Default.ArrowDropDown, null)
        }
    }
}

@Composable
private fun Spoken(turns: List<Turn>, reader: Language, speaker: Language, colors: SideColors, original: Boolean, onSwitch: (Int) -> Unit) {
    val list = rememberLazyListState()
    val newest = turns.last()
    // somebody who scrolled back to read is only taken to the end when somebody speaks anew
    LaunchedEffect(newest.id) { list.animateScrollToItem(0) }
    LazyColumn(
        Modifier.fillMaxSize(),
        list,
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 12.dp),
        reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
    ) {
        items(turns.asReversed(), key = { it.id }) { turn ->
            TurnText(turn, turn === newest, reader, speaker, colors, original) { onSwitch(turn.id) }
        }
    }
}

@Composable
private fun TurnText(turn: Turn, newest: Boolean, reader: Language, speaker: Language, colors: SideColors, original: Boolean, onSwitch: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    // the end of a turn is read aloud by a screen reader, not every word on the way there
    val announced = if (newest && turn.ended) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
    Box {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(enabled = turn.ended) { menu = true }.padding(horizontal = 12.dp, vertical = 8.dp).then(announced)) {
            val type = MaterialTheme.typography
            val large = if (newest) type.headlineMedium.copy(fontWeight = FontWeight.Medium) else type.titleLarge
            // until the first words are translated, there is at least something to see
            Text(
                turn.translation.ifEmpty { "…" },
                Modifier.fillMaxWidth(),
                color = if (newest) colors.onContainer else colors.quiet,
                style = large.copy(textDirection = TextDirection.Content, localeList = LocaleList(reader.code)),
            )
            if (original) {
                Text(
                    turn.said,
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    color = colors.quiet,
                    style = type.bodyMedium.copy(textDirection = TextDirection.Content, localeList = LocaleList(speaker.code)),
                )
            }
            if (turn.doubtful) {
                TextButton(onSwitch, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(stringResource(R.string.was_it_other, reader.name), color = colors.chip)
                }
            }
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.copy)) }, {
                menu = false
                scope.launch { clipboard.setClipEntry(ClipData.newPlainText(null, turn.translation).toClipEntry()) }
            })
            DropdownMenuItem({ Text(stringResource(R.string.was_other, reader.name)) }, {
                menu = false
                onSwitch()
            })
        }
    }
}
