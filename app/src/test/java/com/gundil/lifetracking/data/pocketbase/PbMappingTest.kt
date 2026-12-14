package com.gundil.lifetracking.data.pocketbase

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gundil.lifetracking.data.Activity
import com.gundil.lifetracking.data.Alert
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** org.json needs Robolectric on the JVM. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PbMappingTest {
    @Test fun memberIdMatchesServer() {
        // Same as server: $security.sha256("abc123:user456").substring(0, 15)
        assertEquals("d8d4818accc432e", PbMapping.memberId("abc123", "user456"))
    }

    @Test fun memberFromRecord() {
        val j = JSONObject("""{"id":"x","circle":"c1","user":"u1","name":"Ayah","lat":3.1,"lng":101.6,"accuracy":8,
            "speedMps":20,"battery":77,"charging":true,"sharing":true,"updatedAt":1700000000000,"moving":"DRIVING","trail":[3.0,101.5,3.1,101.6]}""")
        val m = PbMapping.member(j)
        assertEquals("u1", m.uid); assertEquals(77, m.battery); assertEquals("DRIVING", m.moving)
        assertEquals(listOf(3.0, 101.5, 3.1, 101.6), m.trail); assertEquals(1_700_000_000_000L, m.updatedAt)
        // A row made on join, before any location: no battery shown.
        val empty = PbMapping.member(JSONObject("""{"user":"u2","name":"Ibu","battery":0,"updatedAt":0,"trail":null}"""))
        assertEquals(-1, empty.battery); assertEquals(false, empty.hasLocation); assertEquals(emptyList<Double>(), empty.trail)
    }

    @Test fun alertRoundTrip() {
        val a = Alert("", "ARRIVE", "Adik arrived at School", "u3", "Adik", 1_700_000_000_000L, 3.1, 101.6, "p1")
        val back = PbMapping.alert(PbMapping.alertJson("c1", a).put("id", "a1"))
        assertEquals(a.copy(id = "a1"), back)
        val noLoc = PbMapping.alert(PbMapping.alertJson("c1", a.copy(lat = null, lng = null, placeId = null)))
        assertNull(noLoc.lat); assertNull(noLoc.placeId)
    }

    @Test fun activityRoundTrip() {
        val a = Activity("", "u1", "Ayah", "DRIVE", 1, 2, 3.1, 101.6, "", 5200.0, 118.0, listOf(3.0, 101.0, 3.1, 101.6), listOf(3.05, 101.3, 118.0, 1.5))
        assertEquals(a.copy(id = "z"), PbMapping.activity(PbMapping.activityJson("c1", a).put("id", "z")))
    }

    @Test fun errorTexts() {
        assertEquals("Wrong email or password.", PbClient.errorText(400, """{"message":"Failed to authenticate.","data":{}}"""))
        assertEquals("This email already has an account.",
            PbClient.errorText(400, """{"message":"Failed to create record.","data":{"email":{"code":"validation_not_unique","message":"Value must be unique."}}}"""))
        assertEquals("No circle found for code AAAAAA", PbClient.errorText(404, """{"message":"No circle found for code AAAAAA","data":{}}"""))
        assertEquals("Server error 502", PbClient.errorText(502, "<html>"))
    }
}
