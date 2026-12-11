package com.gundil.lifetracking.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SettingsTest {
    @Test fun emergencyNumberIsEmptyByDefault() {
        val s = Settings(ApplicationProvider.getApplicationContext())
        assertEquals("", s.emergencyNumber)
        s.emergencyNumber = "+60123456789"
        assertEquals("+60123456789", s.emergencyNumber)
    }
}
