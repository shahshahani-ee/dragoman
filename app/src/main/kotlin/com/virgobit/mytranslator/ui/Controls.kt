package com.virgobit.mytranslator.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.virgobit.mytranslator.R
import com.virgobit.mytranslator.language.Download
import com.virgobit.mytranslator.language.DownloadProblem
import com.virgobit.mytranslator.language.Language
import com.virgobit.mytranslator.language.LanguagePair
import com.virgobit.mytranslator.language.Packs
import com.virgobit.mytranslator.language.PacksState
import com.virgobit.mytranslator.talk.Activity
import com.virgobit.mytranslator.talk.TalkProblem
import kotlin.math.roundToInt

/** What has to be downloaded before two people can talk. */
data class Setup(val languages: List<Part>, val megabytes: Int) {
    data class Part(val language: Language, val installed: Boolean, val download: Download?)

    val running get() = languages.any { it.download is Download.Running }
    val problem get() = languages.firstNotNullOfOrNull { (it.download as? Download.Failed)?.problem }
}

internal fun setupOf(packs: Packs, pair: LanguagePair, state: PacksState): Setup? {
    if (packs.ready(pair, state)) return null
    val parts = pair.languages.map { Setup.Part(it, packs.installed(it, state), state.downloads[it.code]) }
    return Setup(parts, megabytes(packs.missingBytes(pair.languages, state)))
}

internal fun megabytes(bytes: Long) = (bytes / 1_000_000.0).roundToInt().coerceAtLeast(1)

internal val DownloadProblem.explanation
    get() =
        when (this) {
            DownloadProblem.NETWORK -> R.string.download_network
            DownloadProblem.DAMAGED -> R.string.download_damaged
            DownloadProblem.NO_SPACE -> R.string.download_no_space
            DownloadProblem.STORAGE -> R.string.download_storage
        }

private val TalkProblem.explanation
    get() =
        when (this) {
            TalkProblem.NO_MICROPHONE -> R.string.problem_microphone
            TalkProblem.FAILED -> R.string.problem_failed
            TalkProblem.NOT_TRANSLATED -> R.string.problem_translation
            TalkProblem.SOUND_GONE -> R.string.problem_sound
        }

@Composable
internal fun Controls(view: TalkView, actions: TalkActions, modifier: Modifier, canTurn: Boolean) {
    if (view.setup != null) SetupCard(view.setup, actions, modifier) else TalkBar(view, actions, modifier, canTurn)
}

@Composable
private fun TalkBar(view: TalkView, actions: TalkActions, modifier: Modifier, canTurn: Boolean) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            if (canTurn) {
                IconButton(actions.onTurnAround) { Icon(painterResource(R.drawable.ic_turn), stringResource(R.string.turn_box), tint = soft) }
            } else {
                Box(Modifier.size(48.dp))
            }
            MicButton(view, actions.onMic)
            val something = view.turns.all.isNotEmpty()
            Box(Modifier.size(48.dp)) {
                if (something) IconButton(actions.onClear) { Icon(Icons.Default.Delete, stringResource(R.string.clear), tint = soft) }
            }
        }
        val status =
            when {
                view.problem != null -> view.problem.explanation
                view.activity == Activity.OFF -> R.string.status_off
                view.activity == Activity.FINISHING -> R.string.status_finishing
                view.sound.silenced -> R.string.status_silenced
                view.sound.hearing -> R.string.status_listening
                else -> R.string.status_starting
            }
        Text(
            stringResource(status),
            Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = if (view.problem != null) MaterialTheme.colorScheme.error else soft,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}

/** Round while it waits, square while it listens; a ring around it moves with the loudness. */
@Composable
private fun MicButton(view: TalkView, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val on = view.activity == Activity.LISTENING
    val level by animateFloatAsState(if (on) view.sound.level else 0f, label = "loudness")
    val corner by animateFloatAsState(if (on) 24f else 36f, label = "corner")
    Box(Modifier.size(92.dp), Alignment.Center) {
        Box(
            Modifier.size(72.dp)
                .graphicsLayer {
                    scaleX = 1f + level * RING
                    scaleY = scaleX
                }.background(colors.primaryContainer, CircleShape),
        )
        Surface(onClick, Modifier.size(72.dp).testTag("mic"), enabled = view.activity != Activity.FINISHING, shape = RoundedCornerShape(corner.dp), color = colors.primary, contentColor = colors.onPrimary) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(if (on) R.drawable.ic_stop else R.drawable.ic_mic), stringResource(if (on) R.string.stop else R.string.start), Modifier.size(32.dp))
            }
        }
    }
}

private const val RING = 0.28f

@Composable
private fun SetupCard(setup: Setup, actions: TalkActions, modifier: Modifier) {
    val type = MaterialTheme.typography
    Column(modifier.padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        if (setup.running) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) { setup.languages.forEach { PartProgress(it) } }
                IconButton(actions.onCancelDownload) { Icon(Icons.Default.Close, stringResource(R.string.cancel_download)) }
            }
            return@Column
        }
        val (first, second) = setup.languages.map { it.language.name }
        val problem = setup.problem
        Text(
            if (problem != null) stringResource(problem.explanation) else stringResource(R.string.setup_text, first, second),
            color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            style = type.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Button(actions.onDownload) {
            Text(if (problem != null) stringResource(R.string.setup_again) else stringResource(R.string.setup_download, setup.megabytes))
        }
    }
}

@Composable
private fun PartProgress(part: Setup.Part) {
    val name = part.language.name
    val share = (part.download as? Download.Running)?.share ?: if (part.installed) 1f else 0f
    val text =
        when {
            part.installed -> stringResource(R.string.setup_done, name)
            share > 0f -> stringResource(R.string.setup_running, name, (share * 100).toInt())
            else -> stringResource(R.string.setup_waiting, name)
        }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
        LinearProgressIndicator({ share }, Modifier.fillMaxWidth())
    }
}
