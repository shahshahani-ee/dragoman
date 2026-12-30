package com.virgobit.mytranslator.language

import android.util.Log
import com.virgobit.mytranslator.TAG
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface Download {
    /** [share]: 0..1 of what was missing at its start. */
    data class Running(val share: Float) : Download

    data class Failed(val problem: DownloadProblem) : Download
}

/** [installed]: the files on this phone; [downloads]: by the code of the language. */
data class PacksState(val installed: Set<Pack> = emptySet(), val downloads: Map<String, Download> = emptyMap())

/** The languages on this phone, and their downloads. Use from the main thread. */
class Packs(
    val catalog: Catalog,
    private val store: PackStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val fetching = Mutex()
    private val running = mutableMapOf<String, Job>()
    private val _state = MutableStateFlow(PacksState(installed = catalog.all.filter(store::installed).toSet()))
    val state: StateFlow<PacksState> = _state.asStateFlow()

    fun installed(language: Language, state: PacksState = _state.value) = state.installed.containsAll(catalog.packs(language))

    fun ready(pair: LanguagePair, state: PacksState = _state.value) = pair.languages.all { installed(it, state) }

    /** How much is still to be downloaded for all of [languages]. */
    fun missingBytes(languages: List<Language>, state: PacksState = _state.value): Long =
        languages.flatMap(catalog::packs).distinct().filterNot(state.installed::contains).sumOf { it.bytes }

    fun path(pack: Pack): String = store.file(pack).path

    fun speechModel(language: Language): String = path(catalog.packs(language).first { it.kind == Kind.SPEECH })

    val translationFolder: String get() = store.folder(Kind.TRANSLATION).path

    /** Downloads what [language] still lacks, unless that is on its way. */
    fun download(language: Language) {
        val code = language.code
        if (running[code]?.isActive == true || installed(language)) return
        report(code, Download.Running(0f))
        running[code] =
            scope.launch {
                // one at a time: two languages may need the same file
                val problem = fetching.withLock { fetch(language) }
                running -= code
                _state.update { it.copy(downloads = if (problem == null) it.downloads - code else it.downloads + (code to Download.Failed(problem))) }
            }
    }

    private suspend fun fetch(language: Language): DownloadProblem? {
        val wanted = catalog.packs(language).filterNot(_state.value.installed::contains)
        val all = wanted.sumOf { it.bytes }.toFloat()
        var before = 0L
        for (pack in wanted) {
            try {
                val problem = fetch(pack) { report(language.code, Download.Running((before + it) / all)) }
                if (problem != null) return problem
                before += pack.bytes
            } finally {
                // it may still have been completed after it was cancelled
                if (store.installed(pack)) _state.update { it.copy(installed = it.installed + pack) }
            }
        }
        return null
    }

    private suspend fun fetch(pack: Pack, progress: (Long) -> Unit): DownloadProblem? =
        withContext(io) {
            var shown = 0L
            try {
                store.download(pack) { bytes ->
                    ensureActive()
                    if (bytes - shown >= STEP) {
                        shown = bytes
                        progress(bytes)
                    }
                }
                null
            } catch (e: DownloadException) {
                Log.w(TAG, "download of ${pack.id} failed", e)
                e.problem
            }
        }

    /** Stops a download, or forgets why it failed; what has arrived is kept for the next time. */
    fun cancel(language: Language) {
        running.remove(language.code)?.cancel()
        _state.update { it.copy(downloads = it.downloads - language.code) }
    }

    /** Removes the files that no other complete language needs. Two ways to write a language go together. */
    fun remove(language: Language) {
        cancel(language)
        val kept = catalog.languages.filter { it.pack != language.pack && installed(it) }.flatMap(catalog::packs).toSet()
        // files that are on their way for another language are left to it
        val wanted = running.keys.mapNotNull(catalog::language).flatMap(catalog::packs).toSet()
        val gone = catalog.packs(language).filterNot { it in kept || it in wanted }
        gone.forEach(store::remove)
        _state.update { it.copy(installed = it.installed - gone.toSet()) }
    }

    private fun report(code: String, download: Download) = _state.update { it.copy(downloads = it.downloads + (code to download)) }

    private companion object {
        /** Progress is told in steps of this many bytes. */
        const val STEP = 250_000L
    }
}
