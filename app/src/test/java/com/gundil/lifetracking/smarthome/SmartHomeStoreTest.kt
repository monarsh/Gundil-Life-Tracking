package com.gundil.lifetracking.smarthome

import androidx.test.core.app.ApplicationProvider
import com.gundil.lifetracking.data.AlertType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmartHomeStoreTest {
    private val store = SmartHomeStore(ApplicationProvider.getApplicationContext())

    @Test fun rulesRoundTrip() {
        val r = SmartRule("r1", "c1", "p1", "Home", setOf("u1", "u2"), listOf("A", "B"), AlertType.LEAVE,
            SmartAction(ActionKind.SWITCH, "d1", "Porch light", "switch_2", false), ask = true, enabled = false)
        store.rules = listOf(r)
        assertEquals(listOf(r), store.rules)
    }

    @Test fun configSaveAndClear() {
        assertNull(store.config)
        val c = TuyaConfig(TuyaRegion.CENTRAL_EUROPE, "id", "sec", "h1")
        store.config = c
        assertEquals(c, store.config)
        store.config = null
        assertNull(store.config)
    }

    @Test fun logKeepsNewest20() {
        store.log = (1..30).map { "line $it" }
        assertEquals(20, store.log.size)
        assertEquals("line 1", store.log.first())
    }
}
