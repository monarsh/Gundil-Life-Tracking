package com.gundil.lifetracking.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemVerTest {
    private fun v(s: String) = SemVer.parse(s)!!

    @Test fun parsesTagsWithAndWithoutV() {
        assertEquals(SemVer(1, 0, 0, listOf("alpha", "16")), v("v1.0.0-alpha.16"))
        assertEquals(SemVer(2, 3, 4, emptyList()), v("2.3.4"))
        assertNull(SemVer.parse("latest"))
        assertNull(SemVer.parse("1.0"))
    }

    @Test fun orderFollowsSemverSpec() {
        val sorted = listOf("1.0.0", "1.0.0-alpha.10", "1.0.0-beta.1", "1.0.0-alpha.9", "1.0.0-alpha", "1.0.0-rc.1", "0.9.9", "1.0.1-alpha.1")
            .map(::v).sorted().map { it.toString() }
        assertEquals(listOf("0.9.9", "1.0.0-alpha", "1.0.0-alpha.9", "1.0.0-alpha.10", "1.0.0-beta.1", "1.0.0-rc.1", "1.0.0", "1.0.1-alpha.1"), sorted)
    }

    @Test fun productionIsNewerThanItsPreReleases() = assertTrue(v("1.0.0") > v("1.0.0-alpha.99"))
}
