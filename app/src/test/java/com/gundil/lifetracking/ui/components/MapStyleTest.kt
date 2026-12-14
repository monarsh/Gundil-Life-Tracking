package com.gundil.lifetracking.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.osmdroid.util.MapTileIndex

class MapStyleTest {
    private val tile = MapTileIndex.getTileIndex(15, 25_637, 16_098) // Kuala Lumpur area

    @Test fun esriUrlsPutYBeforeX() {
        assertEquals("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/15/16098/25637",
            MapStyle.ESRI_IMAGERY.getTileURLString(tile))
        assertEquals("https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/15/16098/25637",
            MapStyle.ESRI_LABELS.getTileURLString(tile))
    }

    @Test fun clearStyleUrl() {
        val url = MapStyle.CLEAR.source(dark = false).getTileURLString(tile)
        assertTrue(url, Regex("https://[abc]\\.tile\\.openstreetmap\\.fr/hot/15/25637/16098\\.png").matches(url))
    }

    @Test fun stylesHaveCreditsAndOptions() {
        MapStyle.entries.forEach { s -> assertTrue(s.name, s.source(false).copyrightNotice?.isNotBlank() == true) }
        assertTrue(MapStyle.STANDARD.invertInDark)
        assertTrue(MapStyle.CLEAR.invertInDark)
        assertFalse(MapStyle.SATELLITE.invertInDark)
        assertNull(MapStyle.STANDARD.labels)
        assertEquals(MapStyle.ESRI_LABELS, MapStyle.SATELLITE.labels)
        assertEquals(7 * 86_400_000L, MapStyle.TILE_MAX_AGE_MS)
    }
}
