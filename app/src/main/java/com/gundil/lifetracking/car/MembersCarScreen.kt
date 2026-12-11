package com.gundil.lifetracking.car

import android.content.Intent
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarLocation
import androidx.car.app.model.Distance
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.ItemList
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Metadata
import androidx.car.app.model.Place
import androidx.car.app.model.PlaceListMapTemplate
import androidx.car.app.model.PlaceMarker
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.lifecycleScope
import com.gundil.lifetracking.R
import com.gundil.lifetracking.data.Member
import com.gundil.lifetracking.data.ServiceLocator
import com.gundil.lifetracking.ui.components.statusLine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Map + list of circle members. Tap a member to navigate to them. */
class MembersCarScreen(carContext: CarContext) : Screen(carContext) {
    private val repo = ServiceLocator.repository(carContext)
    private var circleName: String? = null
    private var members: List<Member> = emptyList()
    private var loaded = false
    private var lastRefresh = 0L

    init {
        lifecycleScope.launch {
            perSelectedCircle(carContext) { r, id -> r.members(id) }.collectLatest { (circle, list) ->
                circleName = circle?.name
                members = list
                val now = System.currentTimeMillis()
                // Car hosts limit template refreshes; update at most every 10 s.
                if (!loaded || now - lastRefresh > 10_000) {
                    loaded = true
                    lastRefresh = now
                    invalidate()
                }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val user = repo.currentUser.value
        if (user == null) {
            return MessageTemplate.Builder(carContext.getString(R.string.car_sign_in))
                .setTitle(carContext.getString(R.string.app_name))
                .setHeaderAction(Action.APP_ICON)
                .build()
        }

        val limit = carContext.getCarService(ConstraintManager::class.java)
            .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST)
        val me = members.firstOrNull { it.uid == user.uid && it.hasLocation }
        val others = members.filter { it.uid != user.uid && it.hasLocation && it.sharing }
            .sortedBy { if (me == null) 0.0 else distanceM(me.lat, me.lng, it.lat, it.lng) }
            .take(limit)

        val list = ItemList.Builder()
        if (others.isEmpty()) list.setNoItemsMessage(carContext.getString(R.string.car_no_members))
        others.forEach { m -> list.addItem(memberRow(m, me)) }

        return PlaceListMapTemplate.Builder()
            .setTitle(circleName ?: carContext.getString(R.string.app_name))
            .setHeaderAction(Action.APP_ICON)
            .setLoading(!loaded)
            .apply { if (loaded) setItemList(list.build()) }
            .setCurrentLocationEnabled(com.gundil.lifetracking.location.LocationService.hasLocationPermission(carContext))
            .setActionStrip(
                ActionStrip.Builder()
                    .addAction(Action.Builder().setTitle(carContext.getString(R.string.car_places))
                        .setOnClickListener { screenManager.push(PlacesCarScreen(carContext)) }.build())
                    .addAction(Action.Builder().setTitle("SOS").setBackgroundColor(CarColor.RED)
                        .setOnClickListener { screenManager.push(SosCarScreen(carContext)) }.build())
                    .build(),
            )
            .build()
    }

    private fun memberRow(m: Member, me: Member?): Row {
        val title = SpannableString(if (me != null) "  ${m.name}" else m.name)
        if (me != null) {
            val km = distanceM(me.lat, me.lng, m.lat, m.lng) / 1000.0
            title.setSpan(DistanceSpan.create(Distance.create(km, Distance.UNIT_KILOMETERS)), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        }
        val battery = if (m.battery >= 0) "${m.battery}%" + (if (m.charging) " charging" else "") else ""
        return Row.Builder()
            .setTitle(title)
            .addText(listOf(m.statusLine(), battery).filter { it.isNotBlank() }.joinToString(" · "))
            .setMetadata(Metadata.Builder().setPlace(
                Place.Builder(CarLocation.create(m.lat, m.lng))
                    .setMarker(PlaceMarker.Builder().setLabel(m.name.take(3)).build())
                    .build(),
            ).build())
            .setOnClickListener { navigateTo(carContext, m.lat, m.lng, m.name) }
            .build()
    }
}

fun navigateTo(carContext: CarContext, lat: Double, lng: Double, label: String) {
    val uri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(label)})")
    runCatching { carContext.startCarApp(Intent(CarContext.ACTION_NAVIGATE, uri)) }
}

fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val r = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLng = Math.toRadians(lng2 - lng1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
    return 2 * r * atan2(sqrt(a), sqrt(1 - a))
}
