package com.example.levelgauge

import com.example.levelgauge.ble.GaugeConfig
import com.example.levelgauge.ble.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogicTest {
    @Test fun anglesDecodeLittleEndianSigned() {
        // roll = -123 (0xFF85), pitch = 250 (0x00FA)
        val a = Protocol.parseAngles(byteArrayOf(0x85.toByte(), 0xFF.toByte(), 0xFA.toByte(), 0x00))!!
        assertEquals(-123, a.rollCdeg)
        assertEquals(250, a.pitchCdeg)
        assertEquals(-1.23, a.rollDeg, 1e-9)
    }

    @Test fun wrongLengthIsRejected() {
        assertNull(Protocol.parseAngles(ByteArray(3)))
        assertNull(Protocol.parseConfig(ByteArray(7)))
    }

    @Test fun configRoundTripsAndMatchesFirmwareLayout() {
        val c = GaugeConfig(rollZoneCdeg = 50, pitchZoneCdeg = 75, wheelbaseCm = 237, drawbarCm = 400)
        val bytes = Protocol.encodeConfig(c)
        assertEquals(8, bytes.size)
        // 50, 75, 237, 400 little-endian
        assertEquals(listOf(50, 0, 75, 0, 237, 0, 400 and 0xFF, 400 shr 8), bytes.map { it.toInt() and 0xFF })
        assertEquals(c, Protocol.parseConfig(bytes))
    }

    @Test fun statusBands() {
        assertEquals(LevelStatus.LEVEL, levelStatus(-0.5, 0.5))
        assertEquals(LevelStatus.CLOSE, levelStatus(1.2, 0.5))
        assertEquals(LevelStatus.OFF, levelStatus(2.0, 0.5))
    }

    @Test fun rollAdviceDirectionAndFlip() {
        // 237 cm * sin(1.7 deg) ~= 7 cm
        assertEquals("Raise left 7 cm", rollAdvice(1.7, 237, flip = false))
        assertEquals("Raise right 7 cm", rollAdvice(-1.7, 237, flip = false))
        assertEquals("Raise right 7 cm", rollAdvice(1.7, 237, flip = true))
        assertEquals("Level", rollAdvice(0.01, 237, flip = false))
    }

    @Test fun pitchAdvice() {
        assertEquals("Lower jockey wheel 7 cm", pitchAdvice(1.0, 400, flip = false))
        assertEquals("Raise jockey wheel 7 cm", pitchAdvice(-1.0, 400, flip = false))
    }

    @Test fun angleFormatNeverShowsNegativeZero() {
        assertEquals("0.0°", formatAngle(-0.04))
        assertEquals("-1.2°", formatAngle(-1.23))
    }
}
