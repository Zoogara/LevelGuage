package com.example.levelgauge

import com.example.levelgauge.ble.Angles
import com.example.levelgauge.ble.GaugeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * How much to steady the readings. [tauSeconds] is the smoothing time constant;
 * [deadbandDeg] is how far the smoothed value must move before the shown number changes.
 */
enum class Damping(val label: String, val tauSeconds: Double, val deadbandDeg: Double) {
    OFF("Off", 0.0, 0.0),
    LOW("Low", 0.7, 0.1),
    MEDIUM("Medium", 2.0, 0.2),
    HIGH("High", 4.0, 0.3),
}

/**
 * Smooths one angle. Exponential moving average removes noise; a deadband stops the shown
 * (0.1-degree) number flickering; a large step (e.g. after "zero angles", or a real
 * move) is passed straight through so the display never lags behind a genuine change.
 */
class AngleDamper {
    private var smoothed = 0.0
    private var shown = 0.0
    private var lastMs = 0L
    private var started = false

    fun reset() {
        started = false
    }

    /** Feed a raw reading taken at [nowMs]; returns the value to display (0.1-degree steps). */
    fun update(rawDeg: Double, nowMs: Long, damping: Damping): Double {
        if (!started || abs(rawDeg - smoothed) > SNAP_DEG) {
            started = true
            smoothed = rawDeg
            shown = round1(rawDeg)
            lastMs = nowMs
            return shown
        }
        val dt = (nowMs - lastMs).coerceAtLeast(0) / 1000.0
        lastMs = nowMs
        val alpha = if (damping.tauSeconds <= 0.0) 1.0 else 1.0 - exp(-dt / damping.tauSeconds)
        smoothed += alpha * (rawDeg - smoothed)
        if (abs(smoothed - shown) >= damping.deadbandDeg) shown = round1(smoothed)
        return shown
    }

    private fun round1(x: Double) = (x * 10).roundToInt() / 10.0

    companion object {
        /** Differences bigger than this are treated as a real step, not noise. */
        const val SNAP_DEG = 3.0
    }
}

/**
 * The gauge state as the screens should show it: same as the client's, but with damped
 * angles. Phone UI and Android Auto both read this so they agree.
 */
class DampedGauge(
    state: StateFlow<GaugeState>,
    damping: StateFlow<Damping>,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val roll = AngleDamper()
    private val pitch = AngleDamper()

    // Single collector, so the dampers are only touched from one coroutine at a time.
    val state: StateFlow<GaugeState> = combine(state, damping) { s, d ->
        val a = s.angles
        if (a == null) {
            roll.reset()
            pitch.reset()
            s
        } else {
            val now = clock()
            s.copy(
                angles = Angles(
                    rollCdeg = (roll.update(a.rollDeg, now, d) * 100).roundToInt(),
                    pitchCdeg = (pitch.update(a.pitchDeg, now, d) * 100).roundToInt(),
                ),
            )
        }
    }.stateIn(scope, SharingStarted.Eagerly, GaugeState())
}
