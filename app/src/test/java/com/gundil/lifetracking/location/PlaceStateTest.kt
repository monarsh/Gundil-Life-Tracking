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

    private fun fix(lat: Double, acc: Float = 30f, speed: Float = 0f) = state.onFix(listOf(home), lat, 101.0, acc, speed)

    @Test fun serviceFixConfirmsMissedDeparture() {
        state.onEnter("home")
        assertEquals(emptyList<Place>(), fix(3.003, acc = 300f).left)  // rough fix: no proof
        assertEquals(listOf(home), fix(3.003).left)
        assertEquals(emptyList<Place>(), fix(3.004).left)              // once only
        assertTrue(state.onEnter("home"))
    }

    @Test fun serviceFixPostsMissedArrival() {
        fix(3.003)                                                     // outside: recorded
        assertEquals(listOf(home), fix(3.0005).arrived)                // 55 m from centre
        assertEquals(emptyList<Place>(), fix(3.0002).arrived)          // once only
        assertFalse(state.onEnter("home"))                             // late geofence ENTER: no second alert
    }

    @Test fun unknownStateInsideIsOnlyRecorded() {
        val c = fix(3.0)                                               // app opened at home
        assertEquals(emptyList<Place>(), c.arrived)
        assertEquals(emptyList<Place>(), c.left)
        assertFalse(state.onEnter("home"))
    }

    @Test fun drivingPastIsNotArrival() {
        fix(3.003)
        assertEquals(emptyList<Place>(), fix(3.0, speed = 20f).arrived)  // 72 km/h through the place
        assertEquals(listOf(home), fix(3.0, speed = 2f).arrived)
    }

    @Test fun roughFixDoesNotArrive() {
        fix(3.003)
        assertEquals(emptyList<Place>(), fix(3.0, acc = 300f).arrived)
    }

    @Test fun failedAlertIsTriedAgain() {
        fix(3.003)
        assertEquals(listOf(home), fix(3.0).arrived)
        state.undo("home", inside = true)                              // post failed (no network)
        assertEquals(listOf(home), fix(3.0).arrived)
    }

    @Test fun unknownStateArrives() = assertTrue(state.onEnter("school"))
}
