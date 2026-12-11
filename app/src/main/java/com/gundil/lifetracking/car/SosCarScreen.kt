package com.gundil.lifetracking.car

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.lifecycleScope
import com.gundil.lifetracking.R
import com.gundil.lifetracking.data.AlertType
import com.gundil.lifetracking.data.ServiceLocator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Confirm screen: sends an SOS alert with the driver's last location to the circle. */
class SosCarScreen(carContext: CarContext) : Screen(carContext) {
    private val repo = ServiceLocator.repository(carContext)

    override fun onGetTemplate(): Template =
        MessageTemplate.Builder(carContext.getString(R.string.car_sos_confirm))
            .setTitle("SOS")
            .setHeaderAction(Action.BACK)
            .addAction(
                Action.Builder().setTitle(carContext.getString(R.string.car_sos_send))
                    .setBackgroundColor(CarColor.RED)
                    .setOnClickListener { send() }.build(),
            )
            .addAction(Action.Builder().setTitle(carContext.getString(R.string.car_cancel))
                .setOnClickListener { screenManager.pop() }.build())
            .build()

    private fun send() {
        lifecycleScope.launch {
            val ok = runCatching {
                val user = repo.currentUser.value ?: error("Not signed in")
                val (_, members) = perSelectedCircle(carContext) { r, id -> r.members(id) }.first()
                val me = members.firstOrNull { it.uid == user.uid && it.hasLocation }
                repo.postAlert(AlertType.SOS, "${user.name} needs help! (from car)", me?.lat, me?.lng)
            }.isSuccess
            CarToast.makeText(carContext, if (ok) R.string.car_sos_sent else R.string.car_sos_failed, CarToast.LENGTH_LONG).show()
            screenManager.pop()
        }
    }
}
