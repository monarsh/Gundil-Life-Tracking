package com.gundil.lifetracking.smarthome

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** org.json needs Android classes, so this runs on Robolectric. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CustomNamesTest {
    private val multi = JSONArray("""[{"identifier":"switch_1","name":"Autogate"},{"identifier":"switch_2","name":""},{"identifier":"main","name":"3-gang"}]""")
    private val shadow = JSONObject("""{"properties":[{"code":"switch_1","custom_name":""},{"code":"switch_2","custom_name":"Porch"},{"code":"switch_3","custom_name":null}]}""")

    @Test fun multipleNamesListIsRead() =
        assertEquals(mapOf("switch_1" to "Autogate"), TuyaClient.customNames(null, multi))

    @Test fun shadowCustomNameWins() {
        val both = TuyaClient.customNames(JSONObject("""{"properties":[{"code":"switch_1","custom_name":"Gate"}]}"""), multi)
        assertEquals("Gate", both["switch_1"])
    }

    @Test fun blanksAndMainSkipped() =
        assertEquals(mapOf("switch_1" to "Autogate", "switch_2" to "Porch"), TuyaClient.customNames(shadow, multi))

    @Test fun wrongShapesAreIgnored() =
        assertEquals(emptyMap<String, String>(), TuyaClient.customNames(JSONArray(), JSONObject()))
}
