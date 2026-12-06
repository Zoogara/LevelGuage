package com.example.levelgauge.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.levelgauge.GaugeApp

class GaugeCarAppService : CarAppService() {
    // Personal sideloaded/test-track build: accept any host. Before wider distribution
    // restrict this to Google's Android Auto hosts (see the Car App Library docs).
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = GaugeSession()
}

class GaugeSession : Session() {
    init {
        // Hold the Bluetooth link for as long as the car screen is showing, even when
        // the phone app is in the background.
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            val client = (carContext.applicationContext as GaugeApp).client
            when (event) {
                Lifecycle.Event.ON_START -> if (client.hasPermissions()) client.start(OWNER)
                Lifecycle.Event.ON_STOP -> client.stop(OWNER)
                else -> {}
            }
        })
    }

    override fun onCreateScreen(intent: Intent): Screen = GaugeScreen(carContext)

    private companion object {
        const val OWNER = "car"
    }
}
