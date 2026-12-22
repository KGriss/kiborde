package dev.kiborde.feature.net

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class HttpTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Answers one request with [answer], on this computer only. */
    private fun serve(answer: (Socket) -> Unit): Request {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) { server.use { s -> s.accept().use { it.getInputStream().read(ByteArray(4096)); runCatching { answer(it) } } } }
        return Request.Builder().url("http://127.0.0.1:${server.localPort}/").build()
    }

    @Test
    fun readsTheBody() = runBlocking {
        val request = serve { it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok".toByteArray()) }
        assertEquals("ok", OkHttpClient().fetchString(request))
    }

    @Test
    fun cancellingStopsTheDownload() = runBlocking {
        val started = CountDownLatch(1)
        val request = serve {
            it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 100000\r\n\r\nabc".toByteArray())
            it.getOutputStream().flush()
            started.countDown()
            Thread.sleep(5_000)
        }
        val client = OkHttpClient()
        val dest = File(tmp.root, "image")
        val job = launch(kotlinx.coroutines.Dispatchers.Default) { client.downloadTo(request, dest) }
        started.await(3, TimeUnit.SECONDS)
        delay(100)
        job.cancelAndJoin()
        withTimeout(2_000) { while (client.dispatcher.runningCallsCount() > 0) delay(20) }
        assertFalse(dest.exists())
        assertFalse(File(tmp.root, "image.part").exists())
    }
}
