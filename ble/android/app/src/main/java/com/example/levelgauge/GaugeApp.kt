package com.example.levelgauge

import android.app.Application
import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.example.levelgauge.ble.GaugeClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App-wide singletons, so the phone UI and (later) Android Auto share one connection. */
class GaugeApp : Application() {
    companion object {
        /** Owner name the phone UI uses with [GaugeClient.start]. */
        const val OWNER = "app"
    }

    lateinit var client: GaugeClient
        private set
    lateinit var settings: Settings
        private set
    /** Gauge state with damped angles; what every screen should display. */
    lateinit var gauge: DampedGauge
        private set

    override fun onCreate() {
        super.onCreate()
        client = GaugeClient(this)
        settings = Settings(this)
        gauge = DampedGauge(client.state, settings.damping)

        // Hold the connection while the app is in the foreground. Using the process
        // lifecycle (not an Activity's onStart/onStop) means rotating the screen, which
        // recreates the Activity, does not drop the Bluetooth link.
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (client.hasPermissions()) client.start(OWNER)
                Lifecycle.Event.ON_STOP -> client.stop(OWNER)
                else -> {}
            }
        })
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

    private val _damping = MutableStateFlow(
        Damping.entries.firstOrNull { it.name == prefs.getString(KEY_DAMPING, null) } ?: Damping.MEDIUM,
    )
    val damping: StateFlow<Damping> = _damping.asStateFlow()

    fun setDamping(v: Damping) {
        prefs.edit().putString(KEY_DAMPING, v.name).apply()
        _damping.value = v
    }

    private companion object {
        const val KEY_DAMPING = "damping"
        const val KEY_FLIP_ROLL = "flipRoll"
        const val KEY_FLIP_PITCH = "flipPitch"
    }
}
