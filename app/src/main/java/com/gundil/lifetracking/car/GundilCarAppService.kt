package com.gundil.lifetracking.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/**
 * Android Auto entry point. Shows circle members and places on the car screen,
 * starts navigation to them, and can send SOS.
 *
 * Personal sideload use: all hosts are allowed. Turn on "Unknown sources" in
 * Android Auto developer settings so the car shows this app.
 */
class GundilCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = MembersCarScreen(carContext)
    }
}
