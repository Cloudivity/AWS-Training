package fr.mycopilot.app.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusMachineTest {
    private val min = 60_000L
    private val cfg = FocusConfig(focusMin = 25, shortBreakMin = 5, longBreakMin = 20, cyclesBeforeLong = 4, totalCycles = 4)

    @Test fun pauseResumeKeepsRemainingTime() {
        var s = FocusMachine.start(1, "DAT", "CLASSIQUE", cfg, now = 0)
        s = FocusMachine.pause(s, 10 * min)
        assertEquals(15 * min, FocusMachine.remaining(s, 99 * min)) // le temps ne s'écoule pas en pause
        s = FocusMachine.resume(s, 100 * min)
        assertEquals(15 * min, FocusMachine.remaining(s, 100 * min))
        assertEquals(10 * min, s.focusAccumulatedMs)
    }

    @Test fun nextCycleNeverAutoStartsByDefault() {
        var s = FocusMachine.start(1, "DAT", "CLASSIQUE", cfg, now = 0)
        s = FocusMachine.onPhaseEnd(s, 25 * min)
        assertEquals(Phase.SHORT_BREAK, s.phase)
        assertFalse(s.running)
        assertTrue(s.awaitingNext)
        assertEquals(1, s.completedCycles)
        assertEquals(25 * min, s.focusAccumulatedMs)
    }

    @Test fun autoStartWhenEnabledButNotWhenStale() {
        val auto = cfg.copy(autoStartNext = true)
        val s = FocusMachine.onPhaseEnd(FocusMachine.start(1, "x", "x", auto, 0), 25 * min)
        assertTrue(s.running)
        val stale = FocusMachine.onPhaseEnd(FocusMachine.start(1, "x", "x", auto, 0), 300 * min, stale = true)
        assertFalse(stale.running)
    }

    @Test fun longBreakAfterFourCyclesThenFinish() {
        var s = FocusMachine.start(1, "x", "x", cfg.copy(totalCycles = 5), 0)
        var t = 0L
        repeat(3) {
            t += 25 * min; s = FocusMachine.onPhaseEnd(s, t); s = FocusMachine.startNext(s, t)
            t += 5 * min; s = FocusMachine.onPhaseEnd(s, t); s = FocusMachine.startNext(s, t)
        }
        t += 25 * min; s = FocusMachine.onPhaseEnd(s, t)
        assertEquals(Phase.LONG_BREAK, s.phase)
        s = FocusMachine.skipBreak(s, t)
        assertEquals(5, s.cycle)
        t += 25 * min; s = FocusMachine.onPhaseEnd(s, t)
        assertTrue(s.finished)
        assertEquals(5, s.completedCycles)
    }

    @Test fun stopKeepsFocusedTime() {
        val s = FocusMachine.stop(FocusMachine.start(1, "x", "x", cfg, 0), 7 * min)
        assertTrue(s.finished)
        assertEquals(7 * min, s.focusAccumulatedMs)
    }
}
