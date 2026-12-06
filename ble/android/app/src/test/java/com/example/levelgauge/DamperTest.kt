package com.example.levelgauge

import org.junit.Assert.assertEquals
import org.junit.Test

class DamperTest {
    @Test fun noiseInsideDeadbandDoesNotChangeTheShownNumber() {
        val d = AngleDamper()
        var t = 0L
        assertEquals(1.0, d.update(1.0, t, Damping.MEDIUM), 1e-9)
        // 30 seconds of +/-0.1 degree jitter at 5 Hz
        repeat(150) { i ->
            t += 200
            val shown = d.update(if (i % 2 == 0) 1.1 else 0.9, t, Damping.MEDIUM)
            assertEquals("sample $i", 1.0, shown, 1e-9)
        }
    }

    @Test fun realChangeIsFollowedWithinAFewTimeConstants() {
        val d = AngleDamper()
        var t = 0L
        d.update(0.0, t, Damping.MEDIUM)
        var shown = 0.0
        repeat(50) { t += 200; shown = d.update(1.0, t, Damping.MEDIUM) }  // 10 s, tau = 2 s
        assertEquals(1.0, shown, 0.21)  // within the deadband of the target
    }

    @Test fun smallChangeIsDelayedNotInstant() {
        val d = AngleDamper()
        d.update(0.0, 0, Damping.HIGH)
        // one 0.2 s sample after a 1 degree step must not jump to 1.0
        assertEquals(0.0, d.update(1.0, 200, Damping.HIGH), 1e-9)
    }

    @Test fun bigStepSnapsImmediately() {
        val d = AngleDamper()
        d.update(5.0, 0, Damping.HIGH)
        assertEquals(0.0, d.update(0.0, 200, Damping.HIGH), 1e-9)  // e.g. after "zero angles"
    }

    @Test fun offFollowsRawRoundedToTenth() {
        val d = AngleDamper()
        d.update(0.0, 0, Damping.OFF)
        assertEquals(0.3, d.update(0.34, 200, Damping.OFF), 1e-9)
        assertEquals(0.4, d.update(0.36, 400, Damping.OFF), 1e-9)
    }

    @Test fun resetStartsFresh() {
        val d = AngleDamper()
        d.update(2.0, 0, Damping.HIGH)
        d.reset()
        assertEquals(-1.0, d.update(-1.0, 200, Damping.HIGH), 1e-9)
    }
}
