package com.gundil.lifetracking.backup

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gundil.lifetracking.data.Alert
import com.gundil.lifetracking.data.Place
import com.gundil.lifetracking.data.pocketbase.PocketBaseRepository
import com.gundil.lifetracking.data.supabase.SupabaseRepository
import com.gundil.lifetracking.smarthome.ActionKind
import com.gundil.lifetracking.smarthome.RuleTrigger
import com.gundil.lifetracking.smarthome.SmartAction
import com.gundil.lifetracking.smarthome.SmartHomeStore
import com.gundil.lifetracking.smarthome.SmartRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Real move from a PocketBase server to a Supabase project. Runs when PB_URL, SB_URL and SB_KEY are set. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ServerMoveIntegrationTest {
    @Test fun pocketBaseToSupabase() = runBlocking {
        val pb = System.getenv("PB_URL"); val sb = System.getenv("SB_URL"); val key = System.getenv("SB_KEY")
        assumeTrue("PB_URL, SB_URL, SB_KEY needed", !pb.isNullOrBlank() && !sb.isNullOrBlank() && !key.isNullOrBlank())
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val run = System.currentTimeMillis().toString(36)
        val now = System.currentTimeMillis()

        // Old server: circle with a place, chat and an alert; a Smart Life rule on the place.
        val old = PocketBaseRepository(ctx, pb!!)
        old.signUp("Ayah", "move-$run@example.com", "secret123")
        val oldCircle = old.createCircle("Keluarga $run")
        val placeId = old.addPlace(oldCircle.id, Place("", "Rumah", 3.139, 101.687, 200f))
        old.sendMessage(oldCircle.id, "Balik pukul 6")
        old.importAlert(oldCircle.id, Alert("", "ARRIVE", "Ayah arrived at Rumah", "", "Ayah", now - 7_200_000L, placeId = placeId))
        withTimeout(10_000) { old.messages(oldCircle.id).first { it.isNotEmpty() } }
        SmartHomeStore(ctx).rules = listOf(SmartRule("r1", oldCircle.id, placeId, "Rumah", setOf("u1"), listOf("Ayah"), RuleTrigger.ARRIVE,
            SmartAction(ActionKind.SWITCH, "d1", "Gate", "switch_1", true, "Autogate")))
        ServerMove.discard(ctx)
        ServerMove.save(ctx, old, old.backendLabel)
        val pending = ServerMove.pending(ctx)!!
        assertEquals(1, pending.places); assertEquals(1, pending.messages); assertEquals(1, pending.alerts)
        old.signOut()

        // New server: new account, same circle name.
        val new = SupabaseRepository(ctx, sb!!, key!!, "sb_move_test")
        new.signUp("Ayah", "move-$run@example.com", "secret123")
        val circle = new.createCircle("Keluarga $run")
        val sum = ServerMove.run(ctx, new, circle.id)
        assertEquals(1, sum.placesAdded); assertEquals(1, sum.messagesAdded); assertEquals(1, sum.alertsAdded)
        assertNull(ServerMove.pending(ctx))

        val place = withTimeout(10_000) { new.places(circle.id).first { it.isNotEmpty() } }.single()
        assertEquals("Rumah", place.name); assertEquals(200f, place.radiusM)
        val msg = withTimeout(10_000) { new.messages(circle.id).first { it.isNotEmpty() } }.single()
        assertEquals("Balik pukul 6", msg.text); assertEquals("Ayah", msg.fromName)
        val alert = withTimeout(10_000) { new.alerts(circle.id).first { it.isNotEmpty() } }.single()
        assertEquals(place.id, alert.placeId); assertEquals(now - 7_200_000L, alert.createdAt)
        val rule = SmartHomeStore(ctx).rules.single()
        assertEquals(circle.id, rule.circleId); assertEquals(place.id, rule.placeId)
        assertNotNull(new.currentUser.value)
        new.leaveCircle(circle.id); new.signOut()
    }
}
