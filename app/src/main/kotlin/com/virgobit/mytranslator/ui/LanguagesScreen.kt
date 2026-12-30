package com.virgobit.mytranslator.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.virgobit.mytranslator.R
import com.virgobit.mytranslator.language.Download
import com.virgobit.mytranslator.language.Language
import com.virgobit.mytranslator.language.Packs
import com.virgobit.mytranslator.language.PacksState

/** Chooses what one person speaks. Languages on this phone come first, and can be removed here. */
@Composable
fun LanguagesScreen(packs: Packs, state: PacksState, chosen: Language, other: Language, onChoose: (Language) -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var removing by remember { mutableStateOf<Language?>(null) }
    val (here, others) = packs.catalog.languages.filter { it.matches(query) }.partition { packs.installed(it, state) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                Text(stringResource(R.string.languages_title), Modifier.padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            OutlinedTextField(
                query,
                { query = it },
                Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text(stringResource(R.string.search)) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
            )
            LazyColumn(
                Modifier.widthIn(max = 640.dp).weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val row = @Composable { language: Language ->
                    LanguageRow(
                        language = language,
                        installed = packs.installed(language, state),
                        download = state.downloads[language.code],
                        megabytes = megabytes(packs.missingBytes(listOf(language), state)),
                        chosen = language == chosen,
                        sameAs = other.takeIf { it.sound == language.sound && it != language },
                        onChoose = { onChoose(language) },
                        onCancel = { packs.cancel(language) },
                        onRemove = { removing = language },
                    )
                }
                group(R.string.on_this_phone, here, row)
                group(R.string.to_download, others, row)
                if (here.isEmpty() && others.isEmpty()) item { Text(stringResource(R.string.none_found, query), Modifier.padding(16.dp)) }
            }
        }
    }
    removing?.let { language ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.remove_question, language.name)) },
            text = { Text(stringResource(R.string.remove_text)) },
            confirmButton = {
                TextButton({
                    packs.remove(language)
                    removing = null
                }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun LazyListScope.group(title: Int, languages: List<Language>, row: @Composable (Language) -> Unit) {
    if (languages.isEmpty()) return
    item(key = title) {
        Text(
            stringResource(title),
            Modifier.padding(start = 12.dp, top = 12.dp, bottom = 6.dp).semantics { heading() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
    }
    items(languages, key = { it.code }) { row(it) }
}

@Composable
private fun LanguageRow(
    language: Language,
    installed: Boolean,
    download: Download?,
    megabytes: Int,
    chosen: Boolean,
    sameAs: Language?,
    onChoose: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(12.dp), color = if (chosen) colors.secondaryContainer else colors.surfaceContainerHigh) {
        Row(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .selectable(chosen, enabled = sameAs == null, role = Role.RadioButton, onClick = onChoose)
                .heightIn(min = 64.dp)
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(language.fullName, color = if (sameAs == null) colors.onSurface else colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                val soft = MaterialTheme.typography.bodyMedium
                when {
                    sameAs != null -> Text(stringResource(R.string.sounds_same, sameAs.fullName), color = colors.onSurfaceVariant, style = soft)
                    download is Download.Failed -> Text(stringResource(download.problem.explanation), color = colors.error, style = soft)
                    language.native != language.name -> Text(language.native, color = colors.onSurfaceVariant, style = soft)
                }
            }
            if (chosen) Icon(Icons.Default.Check, null, Modifier.padding(horizontal = 8.dp), colors.primary)
            when {
                download is Download.Running -> {
                    Text(stringResource(R.string.percent, (download.share * 100).toInt()), color = colors.onSurfaceVariant)
                    IconButton(onCancel) { Icon(Icons.Default.Close, stringResource(R.string.cancel_download), tint = colors.onSurfaceVariant) }
                }
                installed -> IconButton(onRemove) { Icon(Icons.Default.Delete, stringResource(R.string.remove_named, language.name), tint = colors.onSurfaceVariant) }
                else -> Text(stringResource(R.string.size_mb, megabytes), Modifier.padding(end = 12.dp), color = colors.onSurfaceVariant)
            }
        }
    }
}
