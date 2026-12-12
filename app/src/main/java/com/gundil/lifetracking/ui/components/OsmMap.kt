package com.gundil.lifetracking.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.gundil.lifetracking.data.LocationPoint
import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.data.Place
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline

/** Holder that lets screens read the map centre (e.g. to drop a new place). */
class MapController { var map: MapView? = null
    fun center(): GeoPoint? = map?.mapCenter?.let { GeoPoint(it.latitude, it.longitude) }
    fun animateTo(lat: Double, lng: Double, zoom: Double = 16.0) { map?.controller?.apply { setZoom(zoom); animateTo(GeoPoint(lat, lng)) } }
}

@Composable
fun OsmMap(
    members: List<Member>,
    places: List<Place>,
    history: List<LocationPoint>,
    controller: MapController,
    onMemberClick: (Member) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            this.controller.setZoom(14.0)
            this.controller.setCenter(GeoPoint(3.1390, 101.6869))
        }
    }
    // Dark theme: invert the tile colours so the map is dark too.
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    LaunchedEffect(dark) {
        mapView.overlayManager.tilesOverlay.setColorFilter(if (dark) org.osmdroid.views.overlay.TilesOverlay.INVERT_COLORS else null)
        mapView.invalidate()
    }
    val iconCache = remember { HashMap<String, BitmapDrawable>() }
    val centred = remember { booleanArrayOf(false) }

    DisposableEffect(mapView) {
        controller.map = mapView
        mapView.onResume()
        onDispose { mapView.onPause(); mapView.onDetach(); controller.map = null }
    }

    LaunchedEffect(members.firstOrNull { it.hasLocation }?.uid) {
        val first = members.firstOrNull { it.hasLocation } ?: return@LaunchedEffect
        if (!centred[0]) { centred[0] = true; mapView.controller.setCenter(GeoPoint(first.lat, first.lng)) }
    }

    AndroidView(factory = { mapView }, modifier = modifier) { map ->
        map.overlays.clear()
        places.forEach { p ->
            map.overlays.add(Polygon(map).apply {
                points = Polygon.pointsAsCircle(GeoPoint(p.lat, p.lng), p.radiusM.toDouble())
                fillPaint.color = 0x3300897B
                outlinePaint.color = 0xAA00897B.toInt()
                outlinePaint.strokeWidth = 3f
                title = p.name
                setOnClickListener { _, _, _ -> false }
            })
        }
        if (history.size > 1) {
            map.overlays.add(Polyline(map).apply {
                setPoints(history.map { GeoPoint(it.lat, it.lng) })
                outlinePaint.color = 0xCCFF7043.toInt()
                outlinePaint.strokeWidth = 8f
            })
        }
        members.filter { it.hasLocation && it.sharing }.forEach { m ->
            val key = "${m.uid}|${m.name}|${m.battery / 10}|${m.isDriving}"
            val icon = iconCache.getOrPut(key) { avatarIcon(context, m) }
            map.overlays.add(Marker(map).apply {
                position = GeoPoint(m.lat, m.lng)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                this.icon = icon
                title = m.name
                setOnMarkerClickListener { _, _ -> onMemberClick(m); true }
            })
        }
        map.invalidate()
    }
}

private fun avatarIcon(context: Context, m: Member): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val size = (48 * d).toInt()
    val tail = (10 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size + tail, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val r = size / 2f
    // Pin tail
    p.color = android.graphics.Color.WHITE
    val path = android.graphics.Path().apply {
        moveTo(r - 8 * d, size - 6 * d); lineTo(r + 8 * d, size - 6 * d); lineTo(r, (size + tail).toFloat()); close()
    }
    c.drawPath(path, p)
    c.drawCircle(r, r, r, p)
    p.color = colorFor(m.uid).toArgb()
    c.drawCircle(r, r, r - 3 * d, p)
    p.color = android.graphics.Color.WHITE
    p.textSize = 17 * d
    p.textAlign = Paint.Align.CENTER
    p.isFakeBoldText = true
    c.drawText(initials(m.name), r, r - (p.descent() + p.ascent()) / 2, p)
    // Battery / driving badge
    val badge = if (m.isDriving) "🚗" else if (m.battery in 0..20) "!" else null
    if (badge != null) {
        p.color = if (m.isDriving) 0xFF1E88E5.toInt() else 0xFFD32F2F.toInt()
        c.drawCircle(size - 9 * d, 9 * d, 9 * d, p)
        p.color = android.graphics.Color.WHITE
        p.textSize = 11 * d
        c.drawText(badge, size - 9 * d, 9 * d - (p.descent() + p.ascent()) / 2, p)
    }
    return BitmapDrawable(context.resources, bmp)
}

/**
 * Small map that shows one place: centre pin and radius circle. Zooms to fit the circle and
 * redraws when [lat], [lng] or [radiusM] change. Touch is off; it is a preview only.
 */
@Composable
fun PlacePreviewMap(lat: Double, lng: Double, radiusM: Float, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(false)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            setOnTouchListener { _, _ -> true }
            this.controller.setZoom(16.0)
        }
    }
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    LaunchedEffect(dark) {
        mapView.overlayManager.tilesOverlay.setColorFilter(if (dark) org.osmdroid.views.overlay.TilesOverlay.INVERT_COLORS else null)
    }
    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose { mapView.onPause(); mapView.onDetach() }
    }
    AndroidView(factory = { mapView }, modifier = modifier) { map ->
        val centre = GeoPoint(lat, lng)
        val ring = Polygon.pointsAsCircle(centre, radiusM.toDouble())
        map.overlays.clear()
        map.overlays.add(Polygon(map).apply {
            points = ring
            fillPaint.color = 0x3300897B
            outlinePaint.color = 0xCC00897B.toInt()
            outlinePaint.strokeWidth = 4f
            setOnClickListener { _, _, _ -> true }
        })
        map.overlays.add(Marker(map).apply {
            position = centre
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            setOnMarkerClickListener { _, _ -> true }
        })
        // Fit the circle with some margin; wait for layout the first time.
        val box = org.osmdroid.util.BoundingBox.fromGeoPoints(ring).increaseByScale(1.3f)
        if (map.width > 0 && map.height > 0) map.zoomToBoundingBox(box, false)
        else map.addOnFirstLayoutListener { _, _, _, _, _ -> map.zoomToBoundingBox(box, false) }
        map.invalidate()
    }
}
