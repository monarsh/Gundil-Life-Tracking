package com.gundil.lifetracking.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.CarLocation
import androidx.car.app.model.ItemList
import androidx.car.app.model.Metadata
import androidx.car.app.model.Place
import androidx.car.app.model.PlaceListMapTemplate
import androidx.car.app.model.PlaceMarker
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.lifecycleScope
import com.gundil.lifetracking.R
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.gundil.lifetracking.data.Place as CirclePlace

/** Circle places (Home, School...). Tap one to navigate there. */
class PlacesCarScreen(carContext: CarContext) : Screen(carContext) {
    private var places: List<CirclePlace> = emptyList()
    private var loaded = false

    init {
        lifecycleScope.launch {
            perSelectedCircle(carContext) { r, id -> r.places(id) }.collectLatest { (_, list) ->
                if (!loaded || list != places) { places = list; loaded = true; invalidate() }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val limit = carContext.getCarService(ConstraintManager::class.java)
            .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST)
        val list = ItemList.Builder()
        if (places.isEmpty()) list.setNoItemsMessage(carContext.getString(R.string.car_no_places))
        places.take(limit).forEach { p ->
            list.addItem(
                Row.Builder()
                    .setTitle(p.name)
                    .addText("Radius ${p.radiusM.toInt()} m")
                    .setMetadata(Metadata.Builder().setPlace(
                        Place.Builder(CarLocation.create(p.lat, p.lng)).setMarker(PlaceMarker.Builder().build()).build(),
                    ).build())
                    .setOnClickListener { navigateTo(carContext, p.lat, p.lng, p.name) }
                    .build(),
            )
        }
        return PlaceListMapTemplate.Builder()
            .setTitle(carContext.getString(R.string.car_places))
            .setHeaderAction(Action.BACK)
            .setLoading(!loaded)
            .apply { if (loaded) setItemList(list.build()) }
            .build()
    }
}
