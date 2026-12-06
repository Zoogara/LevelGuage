package com.example.levelgauge

import com.example.levelgauge.car.buildCarModel
import com.example.levelgauge.ble.Angles
import com.example.levelgauge.ble.GaugeConfig
import com.example.levelgauge.ble.GaugeState
import com.example.levelgauge.ble.Link
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarModelTest {
    private val cfg = GaugeConfig(rollZoneCdeg = 50, pitchZoneCdeg = 50, wheelbaseCm = 237, drawbarCm = 400)

    @Test fun withoutPermissionAsksForIt() {
        val m = buildCarModel(GaugeState(), false, false, hasPermission = false)
        assertTrue(m.needsPermission)
        assertTrue(m.cells.isEmpty())
    }

    @Test fun waitingShowsConnectionStatus() {
        val m = buildCarModel(GaugeState(link = Link.SCANNING), false, false, hasPermission = true)
        assertEquals("Looking for LevelGuage…", m.headline)
        assertTrue(m.cells.isEmpty())
    }

    @Test fun dataProducesRollAndPitchCellsWithStatus() {
        val state = GaugeState(
            link = Link.CONNECTED,
            angles = Angles(rollCdeg = 100, pitchCdeg = 10),
            config = cfg,
        )
        val m = buildCarModel(state, false, false, hasPermission = true)
        assertEquals(listOf("Roll", "Pitch (jockey)"), m.cells.map { it.title })
        assertEquals("1.0°", m.cells[0].angle)
        assertEquals("Raise left 4 cm", m.cells[0].advice)
        assertEquals(LevelStatus.CLOSE, m.cells[0].status)   // 1.0 deg: over the 0.5 zone, within 3x
        assertEquals(LevelStatus.LEVEL, m.cells[1].status)   // 0.1 deg

        // 1.7 deg is beyond 3x the zone (1.5), so red
        val far = buildCarModel(state.copy(angles = Angles(170, 10)), false, false, hasPermission = true)
        assertEquals(LevelStatus.OFF, far.cells[0].status)
    }

    @Test fun flipReversesAngleAndAdvice() {
        val state = GaugeState(link = Link.CONNECTED, angles = Angles(170, 0), config = cfg)
        val m = buildCarModel(state, flipRoll = true, flipPitch = false, hasPermission = true)
        assertEquals("-1.7°", m.cells[0].angle)
        assertEquals("Raise right 7 cm", m.cells[0].advice)
    }
}
