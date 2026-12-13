package com.gundil.lifetracking.smarthome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TuyaRetryTest {
    @Test fun networkErrorsAreRetriedThenReported() {
        val waits = mutableListOf<Long>()
        // Port 1 on this machine refuses connections at once: a network fault.
        val client = TuyaClient("http://127.0.0.1:1", "id", "secret", sleep = { waits += it })
        try { client.sendCommand("d1", "switch_1", true); fail("expected error") } catch (e: java.io.IOException) { /* ok */ }
        assertEquals(TuyaClient.RETRY_WAIT_MS.toList(), waits)
    }

    @Test fun errorTextNeverEmpty() {
        assertEquals("NetworkOnMainThreadException", SmartHome.errorText(android.os.NetworkOnMainThreadException()))
        assertTrue(SmartHome.errorText(java.net.UnknownHostException("openapi-sg.iotbing.com")).startsWith("No internet"))
        assertEquals("Device is offline", SmartHome.errorText(TuyaException(2001, "Device is offline")))
    }
}
