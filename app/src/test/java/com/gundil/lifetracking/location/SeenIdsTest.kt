package com.gundil.lifetracking.location

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeenIdsTest {
    @Test fun secondSightingIsSkipped() {
        val s = SeenIds()
        assertTrue(s.firstTime("a1"))
        assertFalse(s.firstTime("a1"))
        assertTrue(s.firstTime("a2"))
    }

    @Test fun blankIdIsNeverShown() = assertFalse(SeenIds().firstTime(""))

    @Test fun oldestIdIsForgottenAtCapacity() {
        val s = SeenIds(capacity = 2)
        s.firstTime("a"); s.firstTime("b"); s.firstTime("c")
        assertTrue(s.firstTime("a"))   // "a" was dropped
        assertFalse(s.firstTime("c"))
    }
}
