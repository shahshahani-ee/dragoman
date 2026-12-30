package com.virgobit.mytranslator.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.virgobit.mytranslator.R
import com.virgobit.mytranslator.language.ChosenLanguages
import com.virgobit.mytranslator.language.Packs
import com.virgobit.mytranslator.talk.Activity
import com.virgobit.mytranslator.talk.Talk

/** The conversation, and the list to choose a language for one of its sides. */
@Composable
fun AppScreens(packs: Packs, chosen: ChosenLanguages, talk: Talk) {
    val pair by chosen.pair.collectAsStateWithLifecycle()
    val state by packs.state.collectAsStateWithLifecycle()
    var choosing by rememberSaveable { mutableStateOf<Int?>(null) }

    val side = choosing
    if (side != null) {
        BackHandler { choosing = null }
        LanguagesScreen(
            packs = packs,
            state = state,
            chosen = pair[side],
            other = pair[1 - side],
            onChoose = {
                chosen.choose(pair.with(side, it))
                choosing = null
            },
            onBack = { choosing = null },
        )
        return
    }

    val turns by talk.turns.collectAsStateWithLifecycle()
    val activity by talk.activity.collectAsStateWithLifecycle()
    val sound by talk.sound.collectAsStateWithLifecycle()
    val problem by talk.problem.collectAsStateWithLifecycle()
    val originals by chosen.originals.collectAsStateWithLifecycle()
    var turnedAround by rememberSaveable { mutableStateOf(false) }
    val start = microphoneAsked(talk::start)
    TalkScreen(
        view = TalkView(pair, turns, activity, sound, problem, setupOf(packs, pair, state), turnedAround, originals),
        actions =
            TalkActions(
                onMic = { if (activity == Activity.OFF) start() else talk.stop() },
                onLanguage = {
                    talk.stop()
                    choosing = it
                },
                onDownload = { pair.languages.forEach(packs::download) },
                onCancelDownload = { pair.languages.forEach(packs::cancel) },
                onSwitch = talk::switch,
                onShowOriginal = chosen::showOriginal,
                onTurnAround = { turnedAround = !turnedAround },
                onClear = talk::clear,
            ),
    )
}

/** [then], once the app may use the microphone; asks for it if necessary. */
@Composable
private fun microphoneAsked(then: () -> Unit): () -> Unit {
    val context = LocalContext.current
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) then() else refused = true }
    if (refused) {
        AlertDialog(
            onDismissRequest = { refused = false },
            title = { Text(stringResource(R.string.permission_title)) },
            text = { Text(stringResource(R.string.permission_text)) },
            confirmButton = {
                TextButton({
                    refused = false
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }) { Text(stringResource(R.string.open_settings)) }
            },
            dismissButton = { TextButton({ refused = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    return {
        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (allowed) then() else ask.launch(Manifest.permission.RECORD_AUDIO)
    }
}
