package com.gundil.lifetracking.data.pocketbase

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gundil.lifetracking.data.Activity
import com.gundil.lifetracking.data.AlertType
import com.gundil.lifetracking.data.MyLocation
import com.gundil.lifetracking.data.Place
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * End-to-end test against a real PocketBase with the Gundil server files, including realtime.
 * Runs only when PB_URL is set, e.g. PB_URL=http://127.0.0.1:8090 (see server/pocketbase/README.md).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PocketBaseIntegrationTest {
    private val url = System.getenv("PB_URL")

    @Test fun circleLocationPlacesAlertsActivityRealtime() = runBlocking {
        assumeTrue("PB_URL not set", !url.isNullOrBlank())
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        assertEquals(null, PocketBaseRepository.check(ctx, url!!))
        val run = System.currentTimeMillis().toString(36)
        // Two phones: separate preference files through separate contexts is not possible here,
        // so the second repository signs in after the first one's work is checked.
        val a = PocketBaseRepository(ctx, url)
        a.signUp("Ayah", "ayah-$run@example.com", "secret123")
        assertEquals("Ayah", a.currentUser.value?.name)
        val circle = a.createCircle("Family $run")
        withTimeout(10_000) { a.circles().first { list -> list.any { it.id == circle.id } } }

        // Realtime: a location update shows in the live members list.
        val members = a.members(circle.id)
        withTimeout(10_000) { members.first { it.size == 1 } }
        a.publishLocation(MyLocation(3.139, 101.687, 8f, 20f, 77, false, "DRIVING", listOf(3.13, 101.68, 3.139, 101.687)))
        val me = withTimeout(10_000) { members.first { it.firstOrNull()?.hasLocation == true } }.first()
        assertEquals(77, me.battery); assertEquals("DRIVING", me.moving); assertEquals(4, me.trail.size)
        // Only a realtime event (no reload) can deliver this second change to the open list.
        val updates = kotlinx.coroutines.flow.MutableStateFlow(-1)
        val watch = launch { members.collect { l -> l.firstOrNull()?.let { updates.value = it.battery } } }
        withTimeout(10_000) { updates.first { it == 77 } }
        kotlinx.coroutines.delay(3_000) // stream connected and subscribed
        a.publishLocation(MyLocation(3.140, 101.688, 8f, 0f, 55, true, "", emptyList()))
        withTimeout(10_000) { updates.first { it == 55 } }
        watch.cancel()

        val placeId = a.addPlace(circle.id, Place("", "Home", 3.139, 101.687, 150f))
        a.updatePlace(circle.id, Place(placeId, "Rumah", 3.139, 101.687, 300f))
        val places = withTimeout(10_000) { a.places(circle.id).first { p -> p.any { it.name == "Rumah" } } }
        assertEquals(300f, places.single().radiusM)

        a.postAlert(AlertType.ARRIVE, "Ayah arrived at Rumah", placeId = placeId)
        val alerts = withTimeout(10_000) { a.alerts(circle.id).first { it.isNotEmpty() } }
        assertEquals(placeId, alerts.first().placeId)

        a.recordActivity(Activity(kind = "STAY", startAt = System.currentTimeMillis() - 600_000, endAt = System.currentTimeMillis(), placeName = "Rumah"))
        val acts = withTimeout(10_000) { a.activities(circle.id).first { it.isNotEmpty() } }
        assertEquals("Rumah", acts.single().placeName)
        a.sendMessage(circle.id, "Hello")
        assertEquals("Hello", withTimeout(10_000) { a.messages(circle.id).first { it.isNotEmpty() } }.single().text)

        // Second member joins with the code, then leaves.
        a.signOut()
        val b = PocketBaseRepository(ctx, url)
        b.signUp("Ibu", "ibu-$run@example.com", "secret123")
        val joined = b.joinCircle(circle.inviteCode.lowercase())
        assertEquals(2, joined.memberIds.size)
        val both = withTimeout(10_000) { b.members(circle.id).first { it.size == 2 } }
        assertEquals(setOf("Ayah", "Ibu"), both.map { it.name }.toSet())
        b.leaveCircle(circle.id)
        withTimeout(10_000) { b.circles().first { list -> list.none { it.id == circle.id } } }
        b.signOut()
    }

    @Test fun wrongPasswordMessage() = runBlocking {
        assumeTrue("PB_URL not set", !url.isNullOrBlank())
        val r = PocketBaseRepository(ApplicationProvider.getApplicationContext(), url!!)
        val e = runCatching { r.signIn("nobody@example.com", "wrongpass") }.exceptionOrNull()
        assertEquals("Wrong email or password.", e?.message)
    }
}
