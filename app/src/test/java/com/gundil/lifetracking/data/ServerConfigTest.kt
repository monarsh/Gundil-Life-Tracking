package com.gundil.lifetracking.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerConfigTest {
    private fun fails(u: String) = runCatching { ServerConfig.normalizeUrl(u) }.isFailure

    @Test fun cleansAddress() {
        assertEquals("https://gundil.tail1234.ts.net", ServerConfig.normalizeUrl(" gundil.tail1234.ts.net/ "))
        assertEquals("https://pb.example.com:8443", ServerConfig.normalizeUrl("https://pb.example.com:8443"))
        assertEquals("http://100.101.102.103:8090", ServerConfig.normalizeUrl("http://100.101.102.103:8090"))
        assertEquals("http://gundil.tail1234.ts.net", ServerConfig.normalizeUrl("http://gundil.tail1234.ts.net"))
    }

    @Test fun plainHttpOnlyOnTailscale() {
        assertTrue(fails("http://192.168.1.10:8090"))
        assertTrue(fails("http://example.com"))
        assertTrue(fails("http://100.200.1.1"))      // not in 100.64.0.0/10
        assertTrue(fails(""))
        assertTrue(fails("ftp://x.ts.net"))
        assertTrue(fails("https://x.ts.net/api"))
    }

    @Test fun tailscaleHosts() {
        assertTrue(ServerConfig.isTailscaleHost("100.64.0.1"))
        assertTrue(ServerConfig.isTailscaleHost("100.127.255.255"))
        assertFalse(ServerConfig.isTailscaleHost("100.63.0.1"))
        assertFalse(ServerConfig.isTailscaleHost("100.128.0.1"))
        assertFalse(ServerConfig.isTailscaleHost("ts.net.example.com"))
    }
}
