package com.virgobit.mytranslator

import com.virgobit.mytranslator.language.Catalog
import com.virgobit.mytranslator.language.Kind
import com.virgobit.mytranslator.language.LanguagePair
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The catalog that is part of the app. */
val realCatalog by lazy { Catalog.parse(File("src/main/assets/languages.json").readText()) }

class CatalogTest {
    private val german = realCatalog.language("de")!!
    private val persian = realCatalog.language("fa")!!
    private val turkish = realCatalog.language("tr")!!

    @Test
    fun `every language has all its files`() {
        assertTrue(realCatalog.languages.size > 70)
        for (language in realCatalog.languages) {
            val packs = realCatalog.packs(language)
            assertEquals(language.code, 5, packs.distinct().size)
            assertTrue(packs.all { it.bytes > 1_000_000 && it.blob.length == 40 })
        }
    }

    @Test
    fun `files come from one commit`() {
        for (kind in Kind.entries) assertTrue(Regex(".*/dkaraush/${kind.repository}/[0-9a-f]{40}/models").matches(realCatalog.url(kind)))
    }

    @Test
    fun `finds languages by any of their names`() {
        assertTrue(persian.matches("فارسی") && persian.matches("pers") && !persian.matches("german"))
    }

    @Test
    fun `choosing the language of the other person swaps the two`() {
        val pair = LanguagePair(german, persian)
        assertEquals(LanguagePair(persian, german), pair.with(0, persian))
        assertEquals(LanguagePair(german, turkish), pair.with(1, turkish))
        assertEquals(pair, pair.with(1, persian))
    }
}
