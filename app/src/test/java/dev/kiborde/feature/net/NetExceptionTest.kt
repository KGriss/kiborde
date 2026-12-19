package dev.kiborde.feature.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException

class NetExceptionTest {
    @Test
    fun statusMapping() {
        assertEquals(NetError.QUOTA, NetException.fromHttpStatus(429).kind)
        assertEquals(NetError.BLOCKED, NetException.fromHttpStatus(403).kind)
        assertEquals(NetError.SERVER, NetException.fromHttpStatus(503).kind)
        assertEquals(NetError.BAD_RESPONSE, NetException.fromHttpStatus(404).kind)
    }

    @Test
    fun throwableMapping() {
        assertEquals(NetError.OFFLINE, NetException.from(UnknownHostException("x")).kind)
        assertEquals(NetError.TIMEOUT, NetException.from(SocketTimeoutException()).kind)
        assertEquals(NetError.UNKNOWN, NetException.from(IllegalStateException()).kind)
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsRethrown() {
        NetException.from(CancellationException("x"))
    }

    @Test
    fun messagesAreFrench() {
        assertTrue(NetException(NetError.OFFLINE).message!!.contains("connexion"))
    }
}
