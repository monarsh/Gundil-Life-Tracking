package com.gundil.lifetracking.ui

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.onNodeWithContentDescription
import com.gundil.lifetracking.ui.screens.PlacesScreen
import com.gundil.lifetracking.ui.components.MapController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gundil.lifetracking.ui.screens.AuthScreen
import com.gundil.lifetracking.ui.screens.CircleScreen
import com.gundil.lifetracking.ui.screens.SettingsScreen
import com.gundil.lifetracking.ui.theme.GundilTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Screen tests on the JVM (Robolectric). No google-services.json, so the app runs in Demo mode. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    private fun vm() = MainViewModel(ApplicationProvider.getApplicationContext<Application>())

    @Test fun authScreenSignsInInDemoMode() {
        val vm = vm()
        compose.setContent { GundilTheme { AuthScreen(vm) } }
        compose.onNodeWithText("Gundil Life Tracking").assertExists()
        compose.onNodeWithText("Demo mode", substring = true).assertExists()
        compose.onNodeWithText("Sign in").assertIsNotEnabled()

        compose.onNodeWithText("Email").performTextInput("siti@example.com")
        compose.onNodeWithText("Password").performTextInput("secret1")
        compose.onNodeWithText("Sign in").assertIsEnabled().performScrollTo().performClick()
        // Demo backend is shared between tests: wait for this sign-in, not an earlier one.
        compose.waitUntil(5_000) { vm.user.value?.name == "Siti" }
        assertEquals("Siti", vm.user.value?.name)
    }

    @Test fun circleScreenShowsInviteCode() {
        val vm = vm()
        compose.setContent { GundilTheme { CircleScreen(vm) } }
        vm.signIn("ali@example.com", "secret1")
        compose.waitUntil(5_000) { vm.circle.value != null }
        compose.onNodeWithText("Family").assertExists()
        compose.onNodeWithText("GUNDIL").assertExists()
        compose.onNodeWithText("Join").assertIsNotEnabled()
    }

    @Test fun placeRadiusFromNumberInput() {
        val vm = vm()
        compose.setContent { GundilTheme { PlacesScreen(vm, MapController()) } }
        vm.signIn("ali@example.com", "secret1")
        compose.waitUntil(5_000) { vm.places.value.isNotEmpty() }
        compose.onNodeWithContentDescription("Edit Home").performClick()
        compose.onNodeWithText("Edit place").assertExists()
        val field = compose.onNodeWithText("Radius")
        field.performTextClearance(); field.performTextInput("50")
        compose.onNodeWithText("Enter 100–5000 m.").assertExists()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        field.performTextClearance(); field.performTextInput("2500")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { vm.places.value.firstOrNull { it.name == "Home" }?.radiusM == 2500f }
    }

    @Test fun activityPanelShowsStaysTripsAndSpeeding() {
        // Late today, so all sample entries (from 10 h before) fall on today at any run time.
        val now = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 23); set(java.util.Calendar.MINUTE, 59)
        }.timeInMillis
        val all = com.gundil.lifetracking.data.demoActivities(now, 3.139, 101.6869)
        var picked: String? = null
        compose.setContent {
            GundilTheme {
                com.gundil.lifetracking.ui.screens.ActivityPanel(
                    "Ayah", all, com.gundil.lifetracking.ui.components.dayKey(now), null,
                    onDay = {}, onSelect = { picked = it.id }, onClose = {},
                )
            }
        }
        compose.onNodeWithText("Ayah · activity").assertExists()
        compose.onNodeWithText("Today").assertExists()
        compose.onNodeWithText("Drive 5.2 km · 25 min · max 118 km/h").assertExists().performClick()
        compose.onNodeWithText("Speeding 1× · top 118 km/h").assertExists()
        compose.onNodeWithText("At Home · 6 h").assertExists()
        assertEquals("act2", picked)
    }

    @Test fun mapStyleButtonSwitchesStyle() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val styles = com.gundil.lifetracking.ui.components.MapStyle.Companion
        val STANDARD = com.gundil.lifetracking.ui.components.MapStyle.STANDARD
        val SATELLITE = com.gundil.lifetracking.ui.components.MapStyle.SATELLITE
        styles.set(ctx, STANDARD)
        compose.setContent { GundilTheme { com.gundil.lifetracking.ui.screens.MapStyleButton() } }
        compose.onNodeWithContentDescription("Map style").performClick()
        compose.onNodeWithText("Satellite").performClick()
        assertEquals(SATELLITE, styles.current.value)
        styles.load(ctx)
        assertEquals(SATELLITE, styles.current.value) // saved
        styles.set(ctx, STANDARD)
    }

    @Test fun settingsScreenShowsDemoModeAndVersion() {
        val vm = vm()
        vm.signIn("ali@example.com", "secret1")
        compose.waitUntil(5_000) { vm.user.value != null }
        compose.setContent { GundilTheme { SettingsScreen(vm) } }
        compose.onNodeWithText("Mode: Demo", substring = true).assertExists()
        compose.onNodeWithText("Installed:", substring = true).assertExists()
        compose.onNodeWithText("Check for updates").assertExists()
    }
}
