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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import com.gundil.lifetracking.data.Activity
import com.gundil.lifetracking.data.ActivityKind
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
    /** Moves the map centre to the point and keeps the zoom (follow mode). */
    fun follow(lat: Double, lng: Double) { map?.controller?.animateTo(GeoPoint(lat, lng)) }
    /** Zooms to show all [points]; one point zooms to it. */
    fun fit(points: List<Pair<Double, Double>>) {
        val m = map ?: return
        if (points.isEmpty()) return
        if (points.size == 1 || points.all { it == points[0] }) { animateTo(points[0].first, points[0].second); return }
        val box = org.osmdroid.util.BoundingBox.fromGeoPoints(points.map { GeoPoint(it.first, it.second) }).increaseByScale(1.3f)
        if (m.width > 0 && m.height > 0) m.zoomToBoundingBox(box, true)
    }
}

@Composable
fun OsmMap(
    members: List<Member>,
    places: List<Place>,
    history: List<LocationPoint>,
    controller: MapController,
    onMemberClick: (Member) -> Unit,
    modifier: Modifier = Modifier,
    activities: List<Activity> = emptyList(),
    selectedActivity: String? = null,
    onActivityClick: (Activity) -> Unit = {},
    /** Clock for live state; pass a ticking value so trails vanish when a member stops being live. */
    now: Long = System.currentTimeMillis(),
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
    val styleOverlays = rememberMapStyle(mapView)
    val iconCache = remember { HashMap<String, BitmapDrawable>() }
    // Markers live across updates, so a new position slides from the old one.
    val markers = remember { HashMap<String, Marker>() }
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

    AndroidView(factory = { mapView }, modifier = modifier.clipToBounds()) { map ->
        map.overlays.clear()
        styleOverlays.labels?.let { map.overlays.add(it) }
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
        drawActivities(map, context, iconCache, activities, selectedActivity, onActivityClick)
        val shown = members.filter { it.hasLocation && it.sharing }
        // Live trails under the pins: the recent path of members who move now.
        shown.filter { it.isLive(now) && it.trail.size >= 2 }.forEach { m ->
            map.overlays.add(Polyline(map).apply {
                setPoints(m.trailPoints.map { GeoPoint(it.first, it.second) } + GeoPoint(m.lat, m.lng))
                outlinePaint.color = (colorFor(m.uid).toArgb() and 0x00FFFFFF) or 0xCC000000.toInt()
                outlinePaint.strokeWidth = 10f
                outlinePaint.strokeCap = Paint.Cap.ROUND
                outlinePaint.strokeJoin = Paint.Join.ROUND
                setOnClickListener { _, _, _ -> onMemberClick(m); true }
            })
        }
        markers.keys.retainAll(shown.map { it.uid }.toSet())
        shown.forEach { m ->
            val key = "${m.uid}|${m.name}|${m.battery / 10}|${m.isDriving}"
            val icon = iconCache.getOrPut(key) { avatarIcon(context, m) }
            val target = GeoPoint(m.lat, m.lng)
            val mk = markers.getOrPut(m.uid) {
                Marker(map).apply { position = target; setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) }
            }
            mk.icon = icon
            mk.title = m.name
            mk.setOnMarkerClickListener { _, _ -> onMemberClick(m); true }
            slide(map, mk, target)
            map.overlays.add(mk)
        }
        map.overlays.add(styleOverlays.copyright)
        map.invalidate()
    }
}

private class Slide(val to: GeoPoint, val animator: android.animation.ValueAnimator)

/** Slides [mk] to [to] over about a second. Jumps over 5 km (a first fix after a long gap). */
private fun slide(map: MapView, mk: Marker, to: GeoPoint) {
    val last = mk.relatedObject as? Slide
    if (last != null && last.to.latitude == to.latitude && last.to.longitude == to.longitude) return // same target
    if (last == null && mk.position.latitude == to.latitude && mk.position.longitude == to.longitude) return
    last?.animator?.cancel()
    val start = GeoPoint(mk.position.latitude, mk.position.longitude)
    if (com.gundil.lifetracking.car.distanceM(start.latitude, start.longitude, to.latitude, to.longitude) > 5_000) {
        mk.position = to; mk.relatedObject = null; return
    }
    val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1_200
        interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener { a ->
            val f = a.animatedValue as Float
            mk.position = GeoPoint(
                start.latitude + (to.latitude - start.latitude) * f,
                start.longitude + (to.longitude - start.longitude) * f,
            )
            map.invalidate()
        }
    }
    mk.relatedObject = Slide(to, anim)
    anim.start()
}

const val WALK_COLOR = 0xFF43A047.toInt()
const val DRIVE_COLOR = 0xFF1E88E5.toInt()
const val STAY_COLOR = 0xFF00897B.toInt()
const val SPEEDING_COLOR = 0xFFD32F2F.toInt()

/** Trip lines (walk green, drive blue), stay pins and red speeding points of one member. */
private fun drawActivities(
    map: MapView, context: Context, cache: HashMap<String, BitmapDrawable>,
    activities: List<Activity>, selected: String?, onClick: (Activity) -> Unit,
) {
    activities.filter { it.activityKind != ActivityKind.STAY && it.points.size > 1 }.forEach { a ->
        val on = a.id == selected
        map.overlays.add(Polyline(map).apply {
            setPoints(a.points.map { GeoPoint(it.first, it.second) })
            val c = if (a.activityKind == ActivityKind.DRIVE) DRIVE_COLOR else WALK_COLOR
            outlinePaint.color = if (selected == null || on) c else (c and 0x00FFFFFF) or 0x66000000
            outlinePaint.strokeWidth = if (on) 14f else 9f
            outlinePaint.strokeCap = Paint.Cap.ROUND
            setOnClickListener { _, _, _ -> onClick(a); true }
        })
    }
    activities.filter { it.activityKind == ActivityKind.STAY }.forEach { a ->
        map.overlays.add(Marker(map).apply {
            position = GeoPoint(a.lat, a.lng)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = cache.getOrPut("stay|${a.id == selected}") { dotIcon(context, STAY_COLOR, "P", if (a.id == selected) 30 else 24) }
            title = a.title()
            snippet = "${clock(a.startAt)} – ${clock(a.endAt)}"
            setOnMarkerClickListener { mk, _ -> onClick(a); mk.showInfoWindow(); true }
        })
    }
    activities.forEach { a ->
        a.speedingPoints.forEach { s ->
            map.overlays.add(Marker(map).apply {
                position = GeoPoint(s.lat, s.lng)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = cache.getOrPut("speed") { dotIcon(context, SPEEDING_COLOR, "!", 22) }
                title = "Speeding ${s.kmh.toInt()} km/h"
                snippet = clock(s.time)
                setOnMarkerClickListener { mk, _ -> onClick(a); mk.showInfoWindow(); true }
            })
        }
    }
}

private fun dotIcon(context: Context, color: Int, label: String, sizeDp: Int): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val size = (sizeDp * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val r = size / 2f
    p.color = android.graphics.Color.WHITE
    c.drawCircle(r, r, r, p)
    p.color = color
    c.drawCircle(r, r, r - 2.5f * d, p)
    p.color = android.graphics.Color.WHITE
    p.textSize = size * 0.5f
    p.textAlign = Paint.Align.CENTER
    p.isFakeBoldText = true
    c.drawText(label, r, r - (p.descent() + p.ascent()) / 2, p)
    return BitmapDrawable(context.resources, bmp)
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
    val styleOverlays = rememberMapStyle(mapView)
    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose { mapView.onPause(); mapView.onDetach() }
    }
    AndroidView(factory = { mapView }, modifier = modifier.clipToBounds()) { map ->
        val centre = GeoPoint(lat, lng)
        val ring = Polygon.pointsAsCircle(centre, radiusM.toDouble())
        map.overlays.clear()
        styleOverlays.labels?.let { map.overlays.add(it) }
        map.overlays.add(styleOverlays.copyright)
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


/** Overlays that come with the map style: place names (satellite) and the source credit. */
class StyleOverlays(val labels: org.osmdroid.views.overlay.TilesOverlay?, val copyright: org.osmdroid.views.overlay.CopyrightOverlay)

/**
 * Applies the chosen [MapStyle] to [mapView] and follows changes (Settings > Map) and the dark
 * theme. Returns the overlays to add after each `overlays.clear()`.
 */
@Composable
fun rememberMapStyle(mapView: MapView): StyleOverlays {
    val context = LocalContext.current
    val style by MapStyle.current.collectAsState()
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    LaunchedEffect(style, dark) {
        mapView.setTileSource(style.source(dark))
        mapView.overlayManager.tilesOverlay.setColorFilter(
            if (dark && style.invertInDark) org.osmdroid.views.overlay.TilesOverlay.INVERT_COLORS else null)
        mapView.invalidate()
    }
    val labels = remember(style) {
        style.labels?.let { src ->
            org.osmdroid.views.overlay.TilesOverlay(org.osmdroid.tileprovider.MapTileProviderBasic(context, src), context).apply {
                loadingBackgroundColor = android.graphics.Color.TRANSPARENT
                loadingLineColor = android.graphics.Color.TRANSPARENT
            }
        }
    }
    DisposableEffect(labels) { onDispose { labels?.onDetach(mapView) } }
    val copyright = remember {
        org.osmdroid.views.overlay.CopyrightOverlay(context).apply { setAlignRight(true); setTextColor(android.graphics.Color.DKGRAY) }
    }
    LaunchedEffect(style, dark) {
        copyright.setTextColor(if (dark || style == MapStyle.SATELLITE) android.graphics.Color.WHITE else android.graphics.Color.DKGRAY)
    }
    return remember(labels) { StyleOverlays(labels, copyright) }
}
