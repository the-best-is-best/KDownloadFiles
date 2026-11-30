package io.github.kdownloadfile

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DownloadEventsJvmTest {
    private lateinit var home: File
    private var originalHome: String? = null
    private lateinit var server: HttpServer
    private val baseUrl get() = "http://127.0.0.1:${server.address.port}"
    private val body = ByteArray(200 * 1024) { it.toByte() }

    @BeforeTest
    fun setUp() {
        home = Files.createTempDirectory("kdownloadfile-events").toFile()
        originalHome = System.getProperty("user.home")
        System.setProperty("user.home", home.absolutePath)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/file.bin") { exchange ->
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            createContext("/missing.bin") { exchange ->
                exchange.sendResponseHeaders(404, -1)
                exchange.close()
            }
            start()
        }
    }

    @AfterTest
    fun tearDown() {
        server.stop(0)
        System.setProperty("user.home", originalHome!!)
        home.deleteRecursively()
    }

    @Test
    fun listenerSeesADownloadStartedElsewhere() = runBlocking<Unit> {
        val events = mutableListOf<KDownloadEvent>()
        val registration = KDownloadEvents.addListener { events += it }

        downloadFile("$baseUrl/file.bin", "file.bin", id = "report-1").getOrThrow()
        registration.remove()

        assertTrue(events.all { it.id == "report-1" && it.kind == KDownloadEvent.Kind.Download })
        assertIs<KDownloadEvent.Started>(events.first())
        assertTrue(events.any { it is KDownloadEvent.Progress })
        val last = assertIs<KDownloadEvent.Succeeded>(events.last())
        assertEquals(body.size.toLong(), File(last.path).length())
    }

    @Test
    fun listenerSeesTheFailureWithItsStatusCode() = runBlocking<Unit> {
        val events = mutableListOf<KDownloadEvent>()
        val registration = KDownloadEvents.addListener { events += it }

        downloadFile("$baseUrl/missing.bin", "missing.bin", id = "missing")
        registration.remove()

        val failed = assertIs<KDownloadEvent.Failed>(events.last())
        assertEquals(404, assertIs<KDownloadFileHttpException>(failed.error).statusCode)
    }

    @Test
    fun onProgressStillWorksNextToTheListener() = runBlocking<Unit> {
        var lastPercent: Int? = null
        var listenerProgress = 0
        val registration = KDownloadEvents.addListener { if (it is KDownloadEvent.Progress) listenerProgress++ }

        downloadFile("$baseUrl/file.bin", "file.bin", onProgress = { lastPercent = it.percent }).getOrThrow()
        registration.remove()

        assertEquals(100, lastPercent)
        assertTrue(listenerProgress > 0)
    }

    @Test
    fun removedListenerGetsNothing() = runBlocking<Unit> {
        val events = mutableListOf<KDownloadEvent>()
        KDownloadEvents.addListener { events += it }.remove()

        downloadFile("$baseUrl/file.bin", "file.bin").getOrThrow()

        assertTrue(events.isEmpty())
    }

    @Test
    fun saveFileSendsSaveEvents() = runBlocking<Unit> {
        val events = mutableListOf<KDownloadEvent>()
        val registration = KDownloadEvents.addListener { events += it }

        saveFile(byteArrayOf(1, 2, 3), "saved.bin", id = "save-1").getOrThrow()
        registration.remove()

        assertTrue(events.all { it.kind == KDownloadEvent.Kind.Save && it.id == "save-1" })
        assertIs<KDownloadEvent.Succeeded>(events.last())
    }
}
