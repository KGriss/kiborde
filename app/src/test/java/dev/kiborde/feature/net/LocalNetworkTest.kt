package dev.kiborde.feature.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkTest {
    @Test
    fun knowsTheUsersOwnNetwork() {
        for (h in listOf("192.168.1.20", "10.0.0.5", "172.16.3.4", "127.0.0.1", "localhost", "nas", "nas.local", "::1", "fd12::3"))
            assertTrue(h, LocalNetwork.contains(h))
        for (h in listOf("8.8.8.8", "172.32.0.1", "example.org", "10.example.org", "2001:db8::1", "notlocal.com"))
            assertFalse(h, LocalNetwork.contains(h))
    }
}
