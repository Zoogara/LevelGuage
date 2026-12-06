package com.example.levelgauge.car

import com.example.levelgauge.LevelStatus
import com.example.levelgauge.ble.GaugeState
import com.example.levelgauge.formatAngle
import com.example.levelgauge.levelStatus
import com.example.levelgauge.linkText
import com.example.levelgauge.pitchAdvice
import com.example.levelgauge.rollAdvice

/** What one cell of the car screen shows. */
data class CarCell(val title: String, val angle: String, val advice: String, val status: LevelStatus)

/**
 * Everything the car screen needs, with no Android types so it is easy to test.
 * Equal models mean the screen would look identical, so the screen can skip a refresh.
 */
data class CarModel(
    val headline: String,
    val needsPermission: Boolean = false,
    val cells: List<CarCell> = emptyList(),
)

fun buildCarModel(
    state: GaugeState,
    flipRoll: Boolean,
    flipPitch: Boolean,
    hasPermission: Boolean,
): CarModel {
    if (!hasPermission) return CarModel("Bluetooth permission needed", needsPermission = true)
    val angles = state.angles
    val cfg = state.config
    if (angles == null || cfg == null) return CarModel(linkText(state.link, state.message))

    val roll = if (flipRoll) -angles.rollDeg else angles.rollDeg
    val pitch = if (flipPitch) -angles.pitchDeg else angles.pitchDeg
    return CarModel(
        headline = "Level Gauge",
        cells = listOf(
            CarCell(
                "Roll", formatAngle(roll),
                // Shorter wording than the phone: the car grid truncates long text.
                rollAdvice(angles.rollDeg, cfg.wheelbaseCm, flipRoll)
                    .replace("Raise right ", "Right up ").replace("Raise left ", "Left up "),
                levelStatus(roll, cfg.rollZoneCdeg / 100.0),
            ),
            CarCell(
                "Pitch (jockey)", formatAngle(pitch),
                // The car grid truncates long text; the cell title already says "jockey".
                pitchAdvice(angles.pitchDeg, cfg.drawbarCm, flipPitch).replace(" jockey wheel", ""),
                levelStatus(pitch, cfg.pitchZoneCdeg / 100.0),
            ),
        ),
    )
}
