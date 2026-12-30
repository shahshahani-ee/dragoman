package com.virgobit.mytranslator

import com.sun.net.httpserver.HttpServer
import com.virgobit.mytranslator.language.Catalog
import com.virgobit.mytranslator.language.Download
import com.virgobit.mytranslator.language.DownloadProblem
import com.virgobit.mytranslator.language.PackStore
import com.virgobit.mytranslator.language.Packs
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.Collections
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PacksTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    /** Every file is its own name. */
    private fun body(id: String) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(id.toByteArray()) } }.toByteArray()

    private fun file(id: String): String {
        val body = body(id)
        val hash = MessageDigest.getInstance("SHA-1").digest("blob ${body.size}\u0000".toByteArray() + body).joinToString("") { "%02x".format(it) }
        return """{"id":"$id","bytes":${body.size},"blob":"$hash"}"""
    }

    private fun language(code: String, model: String) =
        """{"code":"$code","pack":"$code","name":"$code","native":"$code","model":"$model","recognized":"$code","sound":"$code"}"""

    // German and French are recognized by the same file
    private val catalog =
        Catalog.parse(
            """{"speech":{"commit":"a","files":[${listOf("fr-de", "fa").joinToString(transform = ::file)}]},
            "translation":{"commit":"b","files":[${(listOf("core") + listOf("de", "fr", "fa").flatMap { listOf(it, "${it}_in", "${it}_out") }).joinToString(transform = ::file)}]},
            "languages":[${language("de", "fr-de")},${language("fr", "fr-de")},${language("fa", "fa")}]}""",
        )
    private val german = catalog.language("de")!!
    private val french = catalog.language("fr")!!
    private val persian = catalog.language("fa")!!
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    private var broken = false
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                val id = exchange.requestURI.path.removePrefix("/").substringBefore('.')
                asked += exchange.requestURI.path
                if (broken) {
                    exchange.sendResponseHeaders(503, -1)
                } else {
                    exchange.sendResponseHeaders(206, body(id).size.toLong())
                    exchange.responseBody.write(body(id))
                }
                exchange.close()
            }
            start()
        }
    private val store by lazy { PackStore(folder.root, retryPauseMs = 0) { "http://127.0.0.1:${server.address.port}" } }
    private val packs by lazy { Packs(catalog, store, scope) }

    @After
    fun end() {
        scope.cancel()
        server.stop(0)
    }

    private fun wait(until: () -> Boolean) = runBlocking { withTimeout(5_000) { packs.state.first { until() } } }

    @Test
    fun `downloads what two languages need, and nothing twice`() {
        assertTrue(packs.missingBytes(listOf(german, persian)) > 0)
        packs.download(german)
        packs.download(persian)
        packs.download(german)
        wait { packs.installed(german) && packs.installed(persian) }
        assertEquals(9, asked.size)
        assertEquals(asked.toSet().size, asked.size)
        assertEquals(0, packs.missingBytes(listOf(german, persian)))
        assertEquals("fr-de", java.io.File(packs.speechModel(german)).readText())
        // what is there is found again the next time
        assertTrue(Packs(catalog, store, scope).installed(german))
    }

    @Test
    fun `removing a language keeps what others need`() {
        listOf(german, french, persian).forEach(packs::download)
        wait { listOf(german, french, persian).all(packs::installed) }
        packs.remove(german)
        assertTrue(!packs.installed(german) && packs.installed(french) && packs.installed(persian))
        packs.remove(french)
        packs.remove(persian)
        assertTrue(packs.state.value.installed.isEmpty())
        assertTrue(folder.root.walk().none { it.isFile })
    }

    @Test
    fun `a failed download says why, and can be tried again`() {
        broken = true
        packs.download(persian)
        wait { packs.state.value.downloads["fa"] == Download.Failed(DownloadProblem.NETWORK) }
        assertFalse(packs.installed(persian))
        broken = false
        packs.download(persian)
        wait { packs.installed(persian) }
        wait { packs.state.value.downloads.isEmpty() }
    }
}
