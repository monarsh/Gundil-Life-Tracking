package com.gundil.lifetracking.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class DemoRepositoryTest {
    private lateinit var repo: DemoRepository

    @Before fun setUp() = runTest {
        repo = DemoRepository()
        repo.signUp("Siti", "siti@example.com", "secret1")
    }

    @Test fun signUpSeedsFamilyCircle() = runTest {
        assertEquals("Siti", repo.currentUser.value?.name)
        val circles = repo.circles().first()
        assertEquals(listOf("Family"), circles.map { it.name })
        assertEquals(3, repo.members("family").first().size)
        assertEquals(2, repo.places("family").first().size)
    }

    @Test fun joinWithDemoCode() = runTest {
        assertEquals("family", repo.joinCircle("gundil").id)
        try { repo.joinCircle("ZZZZZZ"); fail("expected error") } catch (e: IllegalStateException) { /* ok */ }
    }

    @Test fun createCircleAddsMe() = runTest {
        val c = repo.createCircle("Work")
        assertEquals(6, c.inviteCode.length)
        assertEquals(2, repo.circles().first().size)
        assertEquals(listOf("me"), repo.members(c.id).first().map { it.uid })
    }

    @Test fun publishLocationUpdatesMeAndHistory() = runTest {
        repo.publishLocation(MyLocation(3.0, 101.0, 5f, 0f, 80, false))
        val me = repo.members("family").first().first { it.uid == "me" }
        assertEquals(3.0, me.lat, 0.0)
        assertEquals(80, me.battery)
        assertEquals(1, repo.history("family", "me").first().size)
    }

    @Test fun pausedSharingDoesNotPublish() = runTest {
        repo.setSharing(false)
        repo.publishLocation(MyLocation(3.0, 101.0, 5f, 0f, 80, false))
        assertNull(repo.members("family").first().firstOrNull { it.uid == "me" && it.hasLocation })
    }

    @Test fun placesAddAndRemove() = runTest {
        repo.addPlace("family", Place(name = "Gym", lat = 1.0, lng = 2.0))
        val gym = repo.places("family").first().first { it.name == "Gym" }
        repo.removePlace("family", gym.id)
        assertTrue(repo.places("family").first().none { it.name == "Gym" })
    }

    @Test fun placeUpdateKeepsId() = runTest {
        val home = repo.places("family").first().first()
        repo.updatePlace("family", home.copy(name = "Rumah", radiusM = 300f))
        val after = repo.places("family").first()
        assertEquals(2, after.size)
        val edited = after.first { it.id == home.id }
        assertEquals("Rumah", edited.name)
        assertEquals(300f, edited.radiusM)
        assertEquals(home.lat, edited.lat, 0.0)
    }

    @Test fun alertsNewestFirst() = runTest {
        repo.postAlert(AlertType.SOS, "help")
        val alerts = repo.alerts("family").first()
        assertEquals("help", alerts.first().message)
        assertEquals(AlertType.SOS.name, alerts.first().type)
    }

    @Test fun signOutClearsUser() = runTest {
        repo.signOut()
        assertNull(repo.currentUser.value)
    }

    @Test fun chatSendAppearsLast() = runTest {
        repo.sendMessage("family", "  Hello  ")
        val last = repo.messages("family").first().last()
        assertEquals("Hello", last.text)
        assertEquals("me", last.fromUid)
    }

    @Test fun recordDriveIsListedForMe() = runTest {
        repo.recordDrive(Drive(startAt = 1, endAt = 2, distanceKm = 3.0, maxKmh = 50.0))
        assertTrue(repo.drives("family").first().any { it.uid == "me" && it.name == "Siti" })
    }
}
