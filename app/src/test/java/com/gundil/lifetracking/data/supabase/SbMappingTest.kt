package com.gundil.lifetracking.data.supabase

import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.MyLocation
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) // org.json is Android's
@Config(sdk = [34])
class SbMappingTest {
    @Test fun memberRow() {
        val m = SbMapping.member(JSONObject("""{"circle_id":"c","user_id":"u","name":"Ayah","lat":3.1,"lng":101.6,"accuracy":8,
            "speed_mps":20.5,"battery":77,"charging":true,"sharing":true,"updated_at":1765700000000,"moving":"DRIVING","trail":[3.0,101.0,3.1,101.6]}"""))
        assertEquals("u", m.uid); assertEquals(77, m.battery); assertEquals(1765700000000L, m.updatedAt)
        assertEquals(20.5f, m.speedMps); assertEquals(2, m.trailPoints.size); assertTrue(m.charging)
        assertEquals("c:u", SbMapping.key("members", JSONObject("""{"circle_id":"c","user_id":"u"}""")))
        assertEquals(-1, SbMapping.member(JSONObject("""{"user_id":"u","battery":-1,"updated_at":0}""")).battery)
    }

    @Test fun locationLeavesOutNullTrail() {
        val keep = SbMapping.locationJson("Ayah", MyLocation(3.0, 101.0, 5f, 0f, 50, false, "", null), 1L)
        assertFalse(keep.has("trail"))
        val send = SbMapping.locationJson("Ayah", MyLocation(3.0, 101.0, 5f, 0f, 50, false, "MOVING", listOf(3.0, 101.0)), 1L)
        assertEquals(2, send.getJSONArray("trail").length()); assertEquals(1L, send.getLong("updated_at"))
    }

    @Test fun alertNullsRoundTrip() {
        val a = Alert("", "ARRIVE", "Ayah arrived at Home", "u", "Ayah", 5L, null, null, "p1")
        val j = SbMapping.alertJson("c", a)
        assertTrue(j.isNull("lat"))
        val back = SbMapping.alert(JSONObject(j.toString()).put("id", "a1"))
        assertNull(back.lat); assertEquals("p1", back.placeId); assertEquals("u", back.fromUid)
        assertNull(SbMapping.alert(JSONObject("""{"id":"a","place_id":null,"lat":null}""")).placeId)
    }

    @Test fun circleWithEmbeddedMembers() {
        val c = SbMapping.circle(JSONObject("""{"id":"c","name":"Family","invite_code":"ABC234","owner":"u1","members":[{"user_id":"u1"},{"user_id":"u2"}]}"""))
        assertEquals(listOf("u1", "u2"), c.memberIds); assertEquals("ABC234", c.inviteCode)
    }

    @Test fun errorTexts() {
        assertEquals("Wrong email or password.", SbClient.errorText(400, """{"code":400,"error_code":"invalid_credentials","msg":"Invalid login credentials"}"""))
        assertEquals("This email already has an account.", SbClient.errorText(422, """{"code":422,"error_code":"user_already_exists","msg":"User already registered"}"""))
        assertEquals("The API key is wrong.", SbClient.errorText(401, """{"message":"Invalid API key"}"""))
        assertEquals("No circle found for code ZZZZZZ", SbClient.errorText(404, """{"code":"P0002","message":"No circle found for code ZZZZZZ"}"""))
        assertTrue(SbClient.errorText(404, """{"code":"PGRST202","message":"Could not find the function"}""").contains("gundil.sql"))
        assertEquals("Server error 500", SbClient.errorText(500, "oops"))
    }
}
