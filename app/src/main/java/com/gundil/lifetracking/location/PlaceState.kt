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
 * Pure logic over a [Store], unit tested.
 */
class PlaceState(private val store: Store) {
    interface Store {
        fun get(placeId: String): Boolean?   // true inside, false outside, null unknown
        fun set(placeId: String, inside: Boolean)
    }

    /** True: post ARRIVE now. */
    fun onEnter(placeId: String): Boolean {
        if (store.get(placeId) == true) return false
        store.set(placeId, true)
        return true
    }

    /** True: post LEAVE now. [lat]/[lng]/[accuracyM] is the best fix we have, or null. */
    fun onExit(place: Place, lat: Double?, lng: Double?, accuracyM: Float?): Boolean {
        if (store.get(place.id) == false) return false
        if (lat == null || lng == null || accuracyM == null || !clearlyOutside(place, lat, lng, accuracyM)) return false
        store.set(place.id, false)
        return true
    }

    /** Called with each good fix from the sharing service. Returns places to post LEAVE for. */
    fun onFix(places: List<Place>, lat: Double, lng: Double, accuracyM: Float): List<Place> {
        if (accuracyM > GOOD_FIX_M) return emptyList()
        return places.filter { store.get(it.id) == true && clearlyOutside(it, lat, lng, accuracyM) }
            .onEach { store.set(it.id, false) }
    }

    companion object {
        /** A fix worse than this cannot prove a departure. */
        const val GOOD_FIX_M = 100f
        const val MARGIN_M = 50.0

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
