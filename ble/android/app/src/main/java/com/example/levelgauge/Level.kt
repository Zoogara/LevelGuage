package com.example.levelgauge

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

enum class LevelStatus { LEVEL, CLOSE, OFF }

/** Show amber when within this many multiples of the level zone. */
const val CLOSE_FACTOR = 3.0

fun levelStatus(angleDeg: Double, zoneDeg: Double): LevelStatus {
    val a = abs(angleDeg)
    return when {
        a <= zoneDeg -> LevelStatus.LEVEL
        a <= zoneDeg * CLOSE_FACTOR -> LevelStatus.CLOSE
        else -> LevelStatus.OFF
    }
}

/** Height to raise one side of the van, from roll angle and wheelbase (track). */
fun rollAdvice(rollDeg: Double, wheelbaseCm: Int, flip: Boolean): String {
    val angle = if (flip) -rollDeg else rollDeg
    val x = wheelbaseCm * sin(Math.toRadians(angle))
    val cm = abs(x).roundToInt()
    if (cm == 0) return "Level"
    // Same convention as the original web page: negative means raise right.
    return if (x < 0) "Raise right $cm cm" else "Raise left $cm cm"
}

/** Jockey wheel adjustment from pitch angle and drawbar length. */
fun pitchAdvice(pitchDeg: Double, drawbarCm: Int, flip: Boolean): String {
    val angle = if (flip) -pitchDeg else pitchDeg
    val x = drawbarCm * sin(Math.toRadians(angle))
    val cm = abs(x).roundToInt()
    if (cm == 0) return "Level"
    return if (x < 0) "Raise jockey wheel $cm cm" else "Lower jockey wheel $cm cm"
}

/** Angle text that never shows "-0.0". */
fun formatAngle(deg: Double): String {
    val r = (deg * 10).roundToInt() / 10.0
    return "%.1f°".format(if (r == 0.0) 0.0 else r)
}
