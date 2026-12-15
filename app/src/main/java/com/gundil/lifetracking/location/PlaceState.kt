package com.gundil.lifetracking.location

import android.content.Context
import com.gundil.lifetracking.car.distanceM
import com.gundil.lifetracking.data.Place

/**
 * Remembers, on this phone, if it is inside or outside each place, so GPS jitter does not
 * post "arrived" again and again while the phone stays put.
 * - ENTER: posts "arrived" only if the last state was not inside.
 * - EXIT: posts "left" only when a good fix is clearly outside (radius + margin). A fuzzy
 *   EXIT is ignored; a later good fix from the sharing service confirms a real departure.
 * - Fixes from the sharing service also post "arrived": Android's geofence ENTER can come
 *   minutes late, and a car unit sleeps seconds after parking, so it never came.
 * Pure logic over a [Store], unit tested.
 */
class PlaceState(private val store: Store) {
    interface Store {
        fun get(placeId: String): Boolean?   // true inside, false outside, null unknown
        fun set(placeId: String, inside: Boolean)
    }

    /** True: post ARRIVE now. */
    fun onEnter(placeId: String): Boolean = synchronized(LOCK) {
        if (store.get(placeId) == true) return false
        store.set(placeId, true)
        return true
    }

    /** The alert for this change could not be sent: forget the change, so the next fix tries again. */
    fun undo(placeId: String, inside: Boolean) {
        synchronized(LOCK) { if (store.get(placeId) == inside) store.set(placeId, !inside) }
    }

    /** True: post LEAVE now. [lat]/[lng]/[accuracyM] is the best fix we have, or null. */
    fun onExit(place: Place, lat: Double?, lng: Double?, accuracyM: Float?): Boolean = synchronized(LOCK) {
        if (store.get(place.id) == false) return false
        if (lat == null || lng == null || accuracyM == null || !clearlyOutside(place, lat, lng, accuracyM)) return false
        store.set(place.id, false)
        return true
    }

    class Changes(val arrived: List<Place>, val left: List<Place>)

    /**
     * Called with each fresh fix from the sharing service. Returns places to post ARRIVE and LEAVE for.
     * Arrive: good fix inside the geofence circle, not passing through fast, and the last state
     * was outside. Unknown state (new place, new install) is only recorded, so opening the app at
     * home does not post "arrived" (and does not run Smart Life rules).
     */
    fun onFix(places: List<Place>, lat: Double, lng: Double, accuracyM: Float, speedMps: Float = 0f): Changes = synchronized(LOCK) {
        if (accuracyM > GOOD_FIX_M) return Changes(emptyList(), emptyList())
        val arrived = ArrayList<Place>()
        val left = ArrayList<Place>()
        for (p in places) {
            val was = store.get(p.id)
            when {
                clearlyInside(p, lat, lng) -> if (was != true) {
                    if (was == null) store.set(p.id, true)
                    else if (speedMps <= PASS_BY_MPS) { store.set(p.id, true); arrived += p }
                }
                clearlyOutside(p, lat, lng, accuracyM) -> if (was != false) {
                    store.set(p.id, false)
                    if (was == true) left += p
                }
            }
        }
        return Changes(arrived, left)
    }

    companion object {
        /** A fix worse than this cannot prove a departure. */
        const val GOOD_FIX_M = 100f
        const val MARGIN_M = 50.0
        /** Faster than this (about 30 km/h) inside a place is driving past, not arriving. */
        const val PASS_BY_MPS = 8.3f
        private val LOCK = Any()

        /** Inside the same circle Android's geofence uses (radius, at least 100 m). */
        fun clearlyInside(place: Place, lat: Double, lng: Double): Boolean =
            distanceM(place.lat, place.lng, lat, lng) <= place.radiusM.coerceAtLeast(100f)

        fun clearlyOutside(place: Place, lat: Double, lng: Double, accuracyM: Float): Boolean =
            accuracyM <= GOOD_FIX_M &&
                distanceM(place.lat, place.lng, lat, lng) > place.radiusM.coerceAtLeast(100f) + maxOf(MARGIN_M, accuracyM.toDouble())

        fun prefs(context: Context): Store {
            val p = context.getSharedPreferences("gundil_place_state", Context.MODE_PRIVATE)
            return object : Store {
                override fun get(placeId: String): Boolean? = if (p.contains(placeId)) p.getBoolean(placeId, false) else null
                override fun set(placeId: String, inside: Boolean) { p.edit().putBoolean(placeId, inside).apply() }
            }
        }
    }
}
