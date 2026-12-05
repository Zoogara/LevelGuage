package com.example.levelgauge

import android.app.Application
import android.content.Context
import com.example.levelgauge.ble.GaugeClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App-wide singletons, so the phone UI and (later) Android Auto share one connection. */
class GaugeApp : Application() {
    lateinit var client: GaugeClient
        private set
    lateinit var settings: Settings
        private set

    override fun onCreate() {
        super.onCreate()
        client = GaugeClient(this)
        settings = Settings(this)
    }
}

/**
 * Per-phone display options. The sign flips exist because which way the board
 * points when mounted in the van decides what "positive" means.
 */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _flipRoll = MutableStateFlow(prefs.getBoolean(KEY_FLIP_ROLL, false))
    val flipRoll: StateFlow<Boolean> = _flipRoll.asStateFlow()

    private val _flipPitch = MutableStateFlow(prefs.getBoolean(KEY_FLIP_PITCH, false))
    val flipPitch: StateFlow<Boolean> = _flipPitch.asStateFlow()

    fun setFlipRoll(v: Boolean) {
        prefs.edit().putBoolean(KEY_FLIP_ROLL, v).apply()
        _flipRoll.value = v
    }

    fun setFlipPitch(v: Boolean) {
        prefs.edit().putBoolean(KEY_FLIP_PITCH, v).apply()
        _flipPitch.value = v
    }

    private companion object {
        const val KEY_FLIP_ROLL = "flipRoll"
        const val KEY_FLIP_PITCH = "flipPitch"
    }
}
