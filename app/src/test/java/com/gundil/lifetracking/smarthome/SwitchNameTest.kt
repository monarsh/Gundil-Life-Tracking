package com.gundil.lifetracking.smarthome

import org.junit.Assert.assertEquals
import org.junit.Test

class SwitchNameTest {
    @Test fun customNameFirst() = assertEquals("Gate", TuyaClient.switchName("switch_1", "Gate", "Switch 1"))
    @Test fun thenFunctionName() = assertEquals("Switch 1", TuyaClient.switchName("switch_1", "", "Switch 1"))
    @Test fun thenReadableCode() = assertEquals("Switch Led", TuyaClient.switchName("switch_led", null, null))

    @Test fun ruleSwitchName() {
        val gang = listOf(TuyaSwitch("switch_1", "Autogate", true), TuyaSwitch("switch_2", "Switch 2"))
        assertEquals("Autogate", TuyaClient.ruleSwitchName(gang, "switch_1"))
        assertEquals("Switch 2", TuyaClient.ruleSwitchName(gang, "switch_2"))
        assertEquals("", TuyaClient.ruleSwitchName(listOf(TuyaSwitch("switch_1", "Switch 1")), "switch_1"))
        assertEquals("Gate", TuyaClient.ruleSwitchName(listOf(TuyaSwitch("switch_1", "Gate", true)), "switch_1"))
        assertEquals("Switch 3", TuyaClient.ruleSwitchName(emptyList(), "switch_3"))
    }

    @Test fun labelUsesNames() {
        assertEquals("Turn on Garage · Gate", SmartAction(ActionKind.SWITCH, "d", "Garage", "switch_2", true, "Gate").label)
        assertEquals("Turn off Porch light", SmartAction(ActionKind.SWITCH, "d", "Porch light", "switch_1", false).label)
    }
}
