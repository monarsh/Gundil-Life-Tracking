package com.gundil.lifetracking.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.gundil.lifetracking.data.Settings
import com.gundil.lifetracking.location.SaverSetting
import com.gundil.lifetracking.smarthome.ActionKind
import com.gundil.lifetracking.smarthome.RuleTrigger
import com.gundil.lifetracking.smarthome.SmartAction
import com.gundil.lifetracking.smarthome.SmartHomeStore
import com.gundil.lifetracking.smarthome.SmartRule
import com.gundil.lifetracking.smarthome.TuyaConfig
import com.gundil.lifetracking.smarthome.TuyaRegion
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsBackupTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val rule = SmartRule("r1", "c1", "p1", "Home", setOf("u1"), listOf("Ayah"), RuleTrigger.ARRIVE,
        SmartAction(ActionKind.SWITCH, "d1", "Gate relay", "switch_1", true, "Autogate"))

    private fun fill() {
        Settings(ctx).apply { emergencyNumber = "+60123"; sharingEnabled = false; batterySaver = SaverSetting.ON; selectedCircleId = "c1" }
        SmartHomeStore(ctx).apply { config = TuyaConfig(TuyaRegion.SINGAPORE, "id1", "sec1", "h1"); rules = listOf(rule) }
    }

    private fun wipe() {
        ctx.getSharedPreferences("gundil_settings", 0).edit().clear().commit()
        ctx.getSharedPreferences("gundil_smarthome", 0).edit().clear().commit()
    }

    @Test fun roundTripWithKeys() {
        fill()
        val file = JSONObject(SettingsBackup.export(ctx, includeKeys = true).toString())
        wipe()
        val sum = SettingsBackup.import(ctx, file)
        assertEquals(1, sum.rules); assertTrue(sum.hasKeys)
        val s = Settings(ctx)
        assertEquals("+60123", s.emergencyNumber); assertFalse(s.sharingEnabled)
        assertEquals(SaverSetting.ON, s.batterySaver); assertEquals("c1", s.selectedCircleId)
        assertEquals(listOf(rule), SmartHomeStore(ctx).rules)
        assertEquals("sec1", SmartHomeStore(ctx).config?.secret)
    }

    @Test fun withoutKeysHasNoSecret() {
        fill()
        val file = SettingsBackup.export(ctx, includeKeys = false)
        assertFalse(file.toString().contains("sec1"))
        wipe()
        val sum = SettingsBackup.import(ctx, file)
        assertFalse(sum.hasKeys)
        assertNull(SmartHomeStore(ctx).config)
        assertEquals(listOf(rule), SmartHomeStore(ctx).rules)
    }

    @Test fun rejectsOtherFiles() {
        try { SettingsBackup.import(ctx, JSONObject("""{"hello":1}""")); fail() } catch (e: IllegalArgumentException) {
            assertEquals("Not a Gundil settings file", e.message)
        }
        try { SettingsBackup.import(ctx, JSONObject("""{"format":"gundil-settings","version":99}""")); fail() } catch (e: IllegalArgumentException) { }
    }
}
