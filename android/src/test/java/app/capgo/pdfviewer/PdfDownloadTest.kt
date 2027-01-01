package app.capgo.pdfviewer

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class PdfDownloadTest {
    private lateinit var dir: File
    private val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
    private val url = "http://127.0.0.1:${server.localPort}/a.pdf"

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("pdf-download-test").toFile()
    }

    @After
    fun tearDown() {
        server.close()
        dir.deleteRecursively()
    }

    /** Answers every request with [respond], after its headers have been read. */
    private fun serve(respond: (Socket) -> Unit) {
        thread(isDaemon = true) {
            try {
                while (true) {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        while (!reader.readLine().isNullOrEmpty()) Unit
                        respond(socket)
                    }
                }
            } catch (_: IOException) {
                // Server closed.
            }
        }
    }

    private fun respondWith(head: String, body: String) = serve { socket ->
        socket.getOutputStream().write("HTTP/1.1 $head\r\nConnection: close\r\n\r\n$body".toByteArray())
    }

    private fun <T> download(cancellation: PdfLoadCancellation = PdfLoadCancellation(), open: (File) -> T): T =
        PdfViewer.withDownload(url, null, dir, cancellation, open)

    private fun assertNoFilesLeft() = assertEquals(0, dir.listFiles()?.size)

    @Test
    fun downloadsUseUniqueFilesThatAreDeletedOnceOpened() {
        respondWith("200 OK\r\nContent-Length: 4", "%PDF")
        val names = (1..2).map {
            download { file ->
                assertArrayEquals("%PDF".toByteArray(), file.readBytes())
                file.name
            }
        }
        assertEquals(2, names.toSet().size)
        assertNoFilesLeft()
    }

    @Test
    fun fileIsDeletedWhenOpeningFails() {
        respondWith("200 OK\r\nContent-Length: 4", "%PDF")
        assertThrows(IllegalStateException::class.java) { download { error("wrong password") } }
        assertNoFilesLeft()
    }

    @Test
    fun partialDownloadLeavesNoFile() {
        respondWith("200 OK\r\nTransfer-Encoding: chunked", "190\r\n%PDF")
        assertThrows(IOException::class.java) { download { } }
        assertNoFilesLeft()
    }

    @Test
    fun httpErrorLeavesNoFile() {
        respondWith("404 Not Found\r\nContent-Length: 0", "")
        assertThrows(IllegalStateException::class.java) { download { } }
        assertNoFilesLeft()
    }

    @Test
    fun cancelAbortsADownloadThatIsWaitingForTheServer() {
        val requested = CountDownLatch(1)
        val finish = CountDownLatch(1)
        serve {
            requested.countDown()
            finish.await()
        }
        val cancellation = PdfLoadCancellation()
        var opened = false
        val worker = thread {
            try {
                download(cancellation) { opened = true }
            } catch (_: Exception) {
                // Expected: the connection was closed.
            }
        }
        try {
            assertTrue(requested.await(5, TimeUnit.SECONDS))
            cancellation.cancel()
            worker.join(5_000)
            assertFalse("download still running", worker.isAlive)
            assertFalse(opened)
            assertNoFilesLeft()
        } finally {
            finish.countDown()
        }
    }
}
