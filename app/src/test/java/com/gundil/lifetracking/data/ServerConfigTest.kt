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

    @Test fun plainHttpOnlyOnLanOrTailscale() {
        assertEquals("http://192.168.1.10:8090", ServerConfig.normalizeUrl("http://192.168.1.10:8090"))
        assertEquals("http://10.0.0.5:8090", ServerConfig.normalizeUrl("http://10.0.0.5:8090"))
        assertEquals("http://172.20.1.2:8090", ServerConfig.normalizeUrl("http://172.20.1.2:8090"))
        assertEquals("http://server.lan:8090", ServerConfig.normalizeUrl("http://server.lan:8090"))
        assertTrue(fails("http://172.32.0.1"))       // not private
        assertTrue(fails("http://8.8.8.8:8090"))
        assertTrue(fails("http://example.com"))
        assertTrue(fails("http://100.200.1.1"))      // not in 100.64.0.0/10
        assertTrue(fails(""))
        assertTrue(fails("ftp://x.ts.net"))
        assertTrue(fails("https://x.ts.net/api"))
    }

    @Test fun privateHosts() {
        assertTrue(ServerConfig.isPrivateHost("100.64.0.1"))
        assertTrue(ServerConfig.isPrivateHost("100.127.255.255"))
        assertTrue(ServerConfig.isPrivateHost("192.168.0.1"))
        assertTrue(ServerConfig.isPrivateHost("Gundil.HOME.ARPA"))
        assertFalse(ServerConfig.isPrivateHost("100.63.0.1"))
        assertFalse(ServerConfig.isPrivateHost("100.128.0.1"))
        assertFalse(ServerConfig.isPrivateHost("192.169.0.1"))
        assertFalse(ServerConfig.isPrivateHost("ts.net.example.com"))
        assertFalse(ServerConfig.isPrivateHost("192.168.1.300"))
    }

    @Test fun supabaseKeys() {
        assertEquals("sb_publishable_abc", ServerConfig.normalizeKey(" sb_publishable_abc "))
        val anon = "eyJhbGciOiJIUzI1NiJ9." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"role":"anon"}""".toByteArray()) + ".sig"
        assertEquals(anon, ServerConfig.normalizeKey(anon))
        val service = "eyJhbGciOiJIUzI1NiJ9." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"role":"service_role"}""".toByteArray()) + ".sig"
        assertTrue(runCatching { ServerConfig.normalizeKey(service) }.exceptionOrNull()!!.message!!.contains("service_role"))
        assertTrue(runCatching { ServerConfig.normalizeKey("sb_secret_x") }.exceptionOrNull()!!.message!!.contains("secret key"))
        assertTrue(runCatching { ServerConfig.normalizeKey("hello") }.isFailure)
        assertTrue(runCatching { ServerConfig.normalizeKey("") }.isFailure)
    }
}
