package com.gundil.lifetracking.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteCodesTest {
    @Test fun generateMakesSixUnambiguousChars() {
        repeat(200) {
            val code = InviteCodes.generate()
            assertEquals(6, code.length)
            assertTrue(code.all { it in "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" })
            assertFalse(code.any { it in "01IO" })
        }
    }

    @Test fun normalizeUppercasesAndStripsSeparators() {
        assertEquals("ABC234", InviteCodes.normalize(" abc-234 "))
        assertEquals("GUNDIL", InviteCodes.normalize("gun dil"))
    }
}
