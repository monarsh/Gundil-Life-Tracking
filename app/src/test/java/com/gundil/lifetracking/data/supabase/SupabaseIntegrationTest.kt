package com.gundil.lifetracking.data.supabase

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gundil.lifetracking.data.Activity
import com.gundil.lifetracking.data.AlertType
import com.gundil.lifetracking.data.Drive
import com.gundil.lifetracking.data.MyLocation
import com.gundil.lifetracking.data.Place
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * End-to-end test against a real Supabase with server/supabase/gundil.sql, including realtime and rules.
 * Runs only when SB_URL and SB_KEY are set (local stack: `supabase start`, see docs/supabase.md).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SupabaseIntegrationTest {
    private val url = System.getenv("SB_URL")
    private val key = System.getenv("SB_KEY")
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private fun ready() = assumeTrue("SB_URL/SB_KEY not set", !url.isNullOrBlank() && !key.isNullOrBlank())

    @Test fun twoMembersLiveLocationPlacesAlertsRules() = runBlocking {
        ready()
        assertEquals(null, SupabaseRepository.check(ctx, url!!, key!!))
        val run = System.currentTimeMillis().toString(36)
        val a = SupabaseRepository(ctx, url, key, "sb_test_a")
        val b = SupabaseRepository(ctx, url, key, "sb_test_b")
        a.signUp("Ayah", "ayah-$run@example.com", "secret123")
        b.signUp("Ibu", "ibu-$run@example.com", "secret123")
        assertEquals("Ayah", a.currentUser.value?.name)

        val circle = a.createCircle("Family $run")
        assertEquals(6, circle.inviteCode.length)
        withTimeout(10_000) { a.circles().first { list -> list.any { it.id == circle.id } } }

        // Rules: Ibu is not a member yet, so she sees nothing of the circle.
        assertEquals(emptyList<Any>(), withTimeout(10_000) { b.members(circle.id).first() })
        val denied = runCatching { b.addPlace(circle.id, Place("", "X", 1.0, 1.0, 100f)) }.exceptionOrNull()
        assertTrue("non-member add place: $denied", denied != null)

        // Ibu's circle list updates live when she joins.
        val bCircles = MutableStateFlow<Int>(-1)
        val watchCircles = launch { b.circles().collect { bCircles.value = it.size } }
        withTimeout(10_000) { bCircles.first { it == 0 } }
        delay(2_000)
        val joined = b.joinCircle(circle.inviteCode.lowercase())
        assertEquals(2, joined.memberIds.size)
        withTimeout(10_000) { bCircles.first { it == 1 } }
        watchCircles.cancel()

        // Realtime: Ayah's location update reaches Ibu's open members list.
        val seen = MutableStateFlow(-1)
        val watch = launch { b.members(circle.id).collect { l -> l.firstOrNull { it.name == "Ayah" }?.let { seen.value = it.battery } } }
        withTimeout(10_000) { seen.first { it == -1 } }
        delay(3_000) // channel joined and subscribed
        a.publishLocation(MyLocation(3.139, 101.687, 8f, 20f, 77, false, "DRIVING", listOf(3.13, 101.68, 3.139, 101.687)))
        withTimeout(10_000) { seen.first { it == 77 } }
        // Null trail: the stored trail stays.
        a.publishLocation(MyLocation(3.140, 101.688, 8f, 20f, 55, true, "DRIVING", null))
        withTimeout(10_000) { seen.first { it == 55 } }
        watch.cancel()
        val ayah = withTimeout(10_000) { b.members(circle.id).first { it.size == 2 } }.first { it.name == "Ayah" }
        assertEquals(4, ayah.trail.size); assertEquals("DRIVING", ayah.moving); assertTrue(ayah.charging)

        // Places, alerts, activity, drives, chat, history.
        val placeId = a.addPlace(circle.id, Place("", "Home", 3.139, 101.687, 150f))
        a.updatePlace(circle.id, Place(placeId, "Rumah", 3.139, 101.687, 300f))
        assertEquals(300f, withTimeout(10_000) { b.places(circle.id).first { p -> p.any { it.name == "Rumah" } } }.single().radiusM)
        a.postAlert(AlertType.ARRIVE, "Ayah arrived at Rumah", placeId = placeId)
        a.postAlert(AlertType.SOS, "SOS", 3.1, 101.6)
        val alerts = withTimeout(10_000) { b.alerts(circle.id).first { it.size == 2 } }
        assertEquals(placeId, alerts.first { it.type == "ARRIVE" }.placeId)
        assertEquals(null, alerts.first { it.type == "ARRIVE" }.lat)
        assertEquals(3.1, alerts.first { it.type == "SOS" }.lat!!, 0.0)
        val now = System.currentTimeMillis()
        a.recordActivity(Activity(kind = "DRIVE", startAt = now - 600_000, endAt = now, path = listOf(3.0, 101.0, 3.1, 101.1), speeding = listOf(3.0, 101.0, 120.0, now.toDouble())))
        val act = withTimeout(10_000) { b.activities(circle.id).first { it.isNotEmpty() } }.single()
        assertEquals("Ayah", act.name); assertEquals(4, act.path.size); assertEquals(4, act.speeding.size)
        a.recordDrive(Drive(startAt = now - 600_000, endAt = now, distanceKm = 5.0, maxKmh = 90.0))
        assertEquals(5.0, withTimeout(10_000) { b.drives(circle.id).first { it.isNotEmpty() } }.single().distanceKm, 0.0)
        b.sendMessage(circle.id, "Hello")
        assertEquals("Hello", withTimeout(10_000) { a.messages(circle.id).first { it.isNotEmpty() } }.single().text)
        val uidA = a.currentUser.value!!.uid
        assertEquals(1, withTimeout(10_000) { b.history(circle.id, uidA).first { it.isNotEmpty() } }.size)

        // Place removed by Ayah disappears from Ibu's open list.
        val bPlaces = MutableStateFlow(-1)
        val watchPlaces = launch { b.places(circle.id).collect { bPlaces.value = it.size } }
        withTimeout(10_000) { bPlaces.first { it == 1 } }
        delay(2_000)
        a.removePlace(circle.id, placeId)
        withTimeout(10_000) { bPlaces.first { it == 0 } }
        watchPlaces.cancel()

        // Name change shows in the circle.
        b.updateName("Mak")
        assertEquals("Mak", b.currentUser.value?.name)
        withTimeout(10_000) { a.members(circle.id).first { l -> l.any { it.name == "Mak" } } }

        // Leave: owner leaves, Ibu becomes owner; Ibu leaves, circle is gone.
        a.leaveCircle(circle.id)
        withTimeout(10_000) { a.circles().first { list -> list.none { it.id == circle.id } } }
        val left = withTimeout(10_000) { b.circles().first { it.isNotEmpty() } }.single()
        assertEquals(b.currentUser.value!!.uid, left.ownerId)
        b.leaveCircle(circle.id)
        withTimeout(10_000) { b.circles().first { it.isEmpty() } }
        a.signOut(); b.signOut()
    }

    @Test fun errorsAreShort() = runBlocking {
        ready()
        val r = SupabaseRepository(ctx, url!!, key!!, "sb_test_e")
        assertEquals("Wrong email or password.", runCatching { r.signIn("nobody@example.com", "wrongpass") }.exceptionOrNull()?.message)
        val run = System.currentTimeMillis().toString(36)
        r.signUp("X", "x-$run@example.com", "secret123")
        val e = runCatching { r.joinCircle("ZZZZZZ") }.exceptionOrNull()
        assertEquals("No circle found for code ZZZZZZ", e?.message)
        r.signOut()
        val again = SupabaseRepository(ctx, url, key, "sb_test_e2")
        assertEquals("This email already has an account.",
            runCatching { again.signUp("X", "x-$run@example.com", "secret123") }.exceptionOrNull()?.message)
    }
}
