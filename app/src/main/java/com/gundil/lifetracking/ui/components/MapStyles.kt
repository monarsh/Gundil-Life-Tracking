package com.gundil.lifetracking.ui.components

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.MapTileIndex

/**
 * Map styles. All map data is OpenStreetMap (updated by mappers every day), except the
 * satellite photos. Tiles on the phone are fetched again after [TILE_MAX_AGE_MS].
 */
enum class MapStyle(val label: String, val note: String) {
    STANDARD("Standard", "OpenStreetMap"),
    CLEAR("Clear", "Humanitarian OpenStreetMap style"),
    SATELLITE("Satellite", "Esri World Imagery, with place names"),
    ;

    /** Base tiles. In dark theme the map inverts map styles ([invertInDark]); [dark] is kept for future dark sources. */
    @Suppress("UNUSED_PARAMETER")
    fun source(dark: Boolean): OnlineTileSourceBase = when (this) {
        STANDARD -> TileSourceFactory.MAPNIK
        CLEAR -> OSM_HOT
        SATELLITE -> ESRI_IMAGERY
    }

    /** Tiles drawn on top of the base (names on satellite photos), or null. */
    val labels: OnlineTileSourceBase? get() = if (this == SATELLITE) ESRI_LABELS else null

    /** Colours inverted in dark theme (map styles; not photos). */
    val invertInDark: Boolean get() = this != SATELLITE

    companion object {
        const val TILE_MAX_AGE_MS = 7 * 86_400_000L
        private const val PREFS = "gundil_map"

        /** Humanitarian OpenStreetMap style (OSM France servers). No key. CARTO now needs a key. */
        val OSM_HOT = XYTileSource("OsmHot", 0, 19, 256, ".png",
            arrayOf("a", "b", "c").map { "https://$it.tile.openstreetmap.fr/hot/" }.toTypedArray(),
            "© OpenStreetMap contributors, HOT")

        /** Esri ArcGIS tile URLs put y before x: .../tile/{z}/{y}/{x} */
        private class EsriSource(name: String, service: String, copyright: String) : OnlineTileSourceBase(
            name, 0, 19, 256, "", arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/$service/MapServer/tile/"), copyright,
        ) {
            override fun getTileURLString(index: Long): String =
                "$baseUrl${MapTileIndex.getZoom(index)}/${MapTileIndex.getY(index)}/${MapTileIndex.getX(index)}"
        }

        val ESRI_IMAGERY: OnlineTileSourceBase = EsriSource("EsriWorldImagery", "World_Imagery",
            "Imagery © Esri, Maxar, Earthstar Geographics")
        val ESRI_LABELS: OnlineTileSourceBase = EsriSource("EsriPlaces", "Reference/World_Boundaries_and_Places",
            "Labels © Esri")

        private val _current = MutableStateFlow(STANDARD)
        val current: StateFlow<MapStyle> = _current

        fun load(context: Context) {
            val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("style", null)
            _current.value = entries.firstOrNull { it.name == name } ?: STANDARD
        }

        fun set(context: Context, style: MapStyle) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("style", style.name).apply()
            _current.value = style
        }
    }
}
