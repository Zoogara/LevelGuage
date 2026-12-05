package com.example.levelgauge.ble

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** Wire format of the LevelGuage firmware. See ble/PROTOCOL.md. */
object Protocol {
    val SERVICE: UUID = UUID.fromString("8049a5e9-c276-46f4-aa35-135125375f5f")
    val ANGLES: UUID = UUID.fromString("4fd818f1-7bc1-48b6-8ed8-e88b4ec88467")
    val CONFIG: UUID = UUID.fromString("ddd32991-d620-4b2a-a727-7bacbb48c976")
    val COMMAND: UUID = UUID.fromString("8b135ebc-3fb6-4319-9765-e1f87c5be80a")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val CMD_ZERO_NOW: Byte = 0x01
    const val CMD_CLEAR_ZERO: Byte = 0x02

    private const val ANGLES_SIZE = 4
    private const val CONFIG_SIZE = 8

    fun parseAngles(bytes: ByteArray): Angles? {
        if (bytes.size != ANGLES_SIZE) return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return Angles(rollCdeg = b.short.toInt(), pitchCdeg = b.short.toInt())
    }

    fun parseConfig(bytes: ByteArray): GaugeConfig? {
        if (bytes.size != CONFIG_SIZE) return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return GaugeConfig(
            rollZoneCdeg = b.short.toInt() and 0xFFFF,
            pitchZoneCdeg = b.short.toInt() and 0xFFFF,
            wheelbaseCm = b.short.toInt() and 0xFFFF,
            drawbarCm = b.short.toInt() and 0xFFFF,
        )
    }

    fun encodeConfig(c: GaugeConfig): ByteArray =
        ByteBuffer.allocate(CONFIG_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(c.rollZoneCdeg.toShort())
            .putShort(c.pitchZoneCdeg.toShort())
            .putShort(c.wheelbaseCm.toShort())
            .putShort(c.drawbarCm.toShort())
            .array()
}

/** Angles as reported by the device, in centidegrees (0.01 degrees). */
data class Angles(val rollCdeg: Int, val pitchCdeg: Int) {
    val rollDeg: Double get() = rollCdeg / 100.0
    val pitchDeg: Double get() = pitchCdeg / 100.0
}

/** Calibration stored on the device. Zones in centidegrees, lengths in cm. */
data class GaugeConfig(
    val rollZoneCdeg: Int,
    val pitchZoneCdeg: Int,
    val wheelbaseCm: Int,
    val drawbarCm: Int,
)
