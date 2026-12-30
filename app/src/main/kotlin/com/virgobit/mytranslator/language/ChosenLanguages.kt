package com.virgobit.mytranslator.language

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the two people speak, and what they want to see of it; remembered for the next time. */
class ChosenLanguages(catalog: Catalog, private val preferences: SharedPreferences) {
    private val _pair =
        MutableStateFlow(
            LanguagePair(
                catalog.language(preferences.getString(FIRST, null)) ?: catalog.language("de")!!,
                catalog.language(preferences.getString(SECOND, null)) ?: catalog.language("fa")!!,
            ),
        )
    val pair: StateFlow<LanguagePair> = _pair.asStateFlow()

    fun choose(pair: LanguagePair) {
        preferences.edit {
            putString(FIRST, pair.first.code)
            putString(SECOND, pair.second.code)
        }
        _pair.value = pair
    }

    private val _originals = MutableStateFlow(ORIGINALS.map { preferences.getBoolean(it, true) })

    /** For each box, whether it shows what was said also in the language it was said in, not only the translation. */
    val originals: StateFlow<List<Boolean>> = _originals.asStateFlow()

    fun showOriginal(side: Int, show: Boolean) {
        preferences.edit { putBoolean(ORIGINALS[side], show) }
        _originals.update { all -> all.mapIndexed { i, before -> if (i == side) show else before } }
    }

    private companion object {
        const val FIRST = "first_language"
        const val SECOND = "second_language"
        val ORIGINALS = listOf("first_original", "second_original")
    }
}
