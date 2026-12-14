package com.gundil.lifetracking.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The map must not draw over what is next to it (car screens: it covered the navigation rail). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapClipTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun mapStaysInsideItsBounds() {
        compose.setContent {
            Row(Modifier.size(600.dp, 300.dp).testTag("root")) {
                Box(Modifier.width(80.dp).fillMaxHeight().background(Color.Red))
                OsmMap(emptyList(), emptyList(), emptyList(), MapController(), {}, Modifier.weight(1f).fillMaxHeight())
            }
        }
        compose.waitForIdle()
        val root = compose.activity.window.decorView
        val img = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { root.draw(Canvas(img)) }
        val left = compose.onNodeWithTag("root").fetchSemanticsNode().positionInWindow
        for (x in listOf(5, 40, 75)) assertEquals("pixel x=$x", Color.Red.toArgb(), img.getPixel(left.x.toInt() + x, left.y.toInt() + 150))
    }
}
