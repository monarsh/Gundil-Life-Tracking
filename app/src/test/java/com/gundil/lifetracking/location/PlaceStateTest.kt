package com.gundil.lifetracking.location

import com.gundil.lifetracking.data.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceStateTest {
    private val mem = HashMap<String, Boolean>()
    private val state = PlaceState(object : PlaceState.Store {
        override fun get(placeId: String) = mem[placeId]
        override fun set(placeId: String, inside: Boolean) { mem[placeId] = inside }
    })
    private val home = Place("home", "Home", 3.0, 101.0, 150f)
    // 0.001 deg latitude is about 111 m.

    @Test fun repeatedEnterPostsOnce() {
        assertTrue(state.onEnter("home"))
        assertFalse(state.onEnter("home"))
        assertFalse(state.onEnter("home"))
    }

    @Test fun fuzzyExitIgnoredSoNoNewArrive() {
        assertTrue(state.onEnter("home"))
        assertFalse(state.onExit(home, 3.0025, 101.0, 400f))  // cell fix, 400 m accuracy
        assertFalse(state.onExit(home, 3.0015, 101.0, 20f))   // 167 m: inside radius + margin
        assertFalse(state.onExit(home, null, null, null))     // no fix
        assertFalse(state.onEnter("home"))                    // jitter back in: no second "arrived"
    }

    @Test fun clearExitThenArriveAgain() {
        state.onEnter("home")
        assertTrue(state.onExit(home, 3.003, 101.0, 20f))     // 333 m, good fix
        assertFalse(state.onExit(home, 3.004, 101.0, 20f))    // already outside
        assertTrue(state.onEnter("home"))
    }

    @Test fun serviceFixConfirmsMissedDeparture() {
        state.onEnter("home")
        assertEquals(emptyList<Place>(), state.onFix(listOf(home), 3.003, 101.0, 300f))  // rough fix: no proof
        assertEquals(listOf(home), state.onFix(listOf(home), 3.003, 101.0, 30f))
        assertEquals(emptyList<Place>(), state.onFix(listOf(home), 3.004, 101.0, 30f))   // once only
        assertTrue(state.onEnter("home"))
    }

    @Test fun unknownStateArrives() = assertTrue(state.onEnter("school"))
}
