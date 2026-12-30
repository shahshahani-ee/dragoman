package com.virgobit.mytranslator.language

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where a file of a language comes from, and what it is for. */
enum class Kind(val repository: String, val suffix: String) {
    SPEECH("tinyasr", ".tzf"),
    TRANSLATION("tinytranslate", ".ttpack"),
}

/** A file to download. [bytes]: size of the download (gzip); [blob]: its git blob hash. */
data class Pack(val kind: Kind, val id: String, val bytes: Long, val blob: String)

/**
 * A language that can be spoken and read. [code] says how it is written ("zh-Hant"). [model] recognizes it, under the
 * name [recognized]; [sound] is what tinylid calls it; [pack] names its files for translating.
 */
@Serializable
data class Language(
    val code: String,
    val pack: String,
    val name: String,
    val native: String,
    val variant: String? = null,
    val model: String,
    val recognized: String,
    val sound: String,
) {
    val fullName get() = if (variant == null) name else "$name ($variant)"

    fun matches(query: String): Boolean =
        query.isBlank() || listOfNotNull(name, native, variant).any { it.contains(query.trim(), ignoreCase = true) }
}

/** The two languages of a conversation: that of the lower box, and that of the upper one. */
data class LanguagePair(val first: Language, val second: Language) {
    operator fun get(side: Int) = if (side == 0) first else second

    fun with(side: Int, language: Language): LanguagePair =
        when {
            this[side] == language -> this
            this[1 - side] == language -> LanguagePair(second, first)
            side == 0 -> copy(first = language)
            else -> copy(second = language)
        }

    val languages get() = listOf(first, second)
}

/** What there is to download (assets/languages.json, made by tools/make_catalog.py). */
class Catalog private constructor(private val file: CatalogFile) {
    val languages: List<Language> get() = file.languages

    private val packs: Map<Pair<Kind, String>, Pack> =
        Kind.entries.flatMap { kind -> shelf(kind).files.map { Pack(kind, it.id, it.bytes, it.blob) } }.associateBy { it.kind to it.id }

    val all: Collection<Pack> get() = packs.values

    fun language(code: String?): Language? = languages.find { it.code == code }

    /** Everything it takes to speak and read [language]. */
    fun packs(language: Language): List<Pack> =
        listOf(Kind.TRANSLATION to SHARED, Kind.SPEECH to language.model).plus(
            listOf("", "_in", "_out").map { Kind.TRANSLATION to language.pack + it },
        ).map(packs::getValue)

    /** The folder on the internet the files of [kind] are in: that of one commit, so that they never change. */
    fun url(kind: Kind) = "https://raw.githubusercontent.com/dkaraush/${kind.repository}/${shelf(kind).commit}/models"

    private fun shelf(kind: Kind) = if (kind == Kind.SPEECH) file.speech else file.translation

    companion object {
        /** The part of the translator that all languages need. */
        const val SHARED = "core"

        fun parse(text: String) = Catalog(Json.decodeFromString<CatalogFile>(text))
    }
}

@Serializable
private data class CatalogFile(val speech: Shelf, val translation: Shelf, val languages: List<Language>)

@Serializable
private data class Shelf(val commit: String, val files: List<PackFile>)

@Serializable
private data class PackFile(val id: String, val bytes: Long, val blob: String)
