package com.virgobit.mytranslator

import android.content.SharedPreferences
import com.virgobit.mytranslator.language.ChosenLanguages
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test

class ChosenLanguagesTest {
    private val stored = mutableMapOf<String?, Any?>()
    private val preferences = fake(SharedPreferences::class.java)

    private fun chosen() = ChosenLanguages(realCatalog, preferences)

    /** Settings in memory: get… and put… are all it takes. */
    private fun <T> fake(type: Class<T>): T =
        type.cast(
            Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { self, method, args ->
                when {
                    method.name == "edit" -> fake(SharedPreferences.Editor::class.java)
                    method.name.startsWith("get") -> stored.getOrDefault(args[0] as String?, args[1])
                    method.name.startsWith("put") -> self.also { stored[args[0] as String?] = args[1] }
                    else -> null
                }
            },
        )!!

    @Test
    fun `each box shows the original until its own switch is turned off`() {
        val chosen = chosen()
        assertEquals(listOf(true, true), chosen.originals.value)
        chosen.showOriginal(1, false)
        assertEquals(listOf(true, false), chosen.originals.value)
        assertEquals(listOf(true, false), chosen().originals.value)
        chosen.showOriginal(0, false)
        chosen.showOriginal(1, true)
        assertEquals(listOf(false, true), chosen().originals.value)
    }

    @Test
    fun `languages are remembered`() {
        assertEquals(listOf("de", "fa"), chosen().pair.value.languages.map { it.code })
        chosen().run { choose(pair.value.with(0, realCatalog.language("tr")!!)) }
        assertEquals(listOf("tr", "fa"), chosen().pair.value.languages.map { it.code })
    }
}
