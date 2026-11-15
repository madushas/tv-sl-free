package dev.madusha.sltv

import dev.madusha.sltv.core.player.SleepSteps
import dev.madusha.sltv.core.player.SpeedSteps
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerHelpersTest {
    @Test
    fun sleepCyclesThroughStepsAndBackToOff() {
        assertEquals(30, SleepSteps.next(0))
        assertEquals(60, SleepSteps.next(30))
        assertEquals(90, SleepSteps.next(60))
        assertEquals(SleepSteps.UNTIL_PROGRAMME_END, SleepSteps.next(90))
        assertEquals(0, SleepSteps.next(SleepSteps.UNTIL_PROGRAMME_END))
        assertEquals(0, SleepSteps.next(45)) // unknown value resets
    }

    @Test
    fun speedCyclesAndResetsToNormal() {
        assertEquals(1.5f, SpeedSteps.next(1f), 0f)
        assertEquals(2f, SpeedSteps.next(1.5f), 0f)
        assertEquals(4f, SpeedSteps.next(2f), 0f)
        assertEquals(0.5f, SpeedSteps.next(4f), 0f)
        assertEquals(1f, SpeedSteps.next(0.5f), 0f)
        assertEquals(1f, SpeedSteps.next(3f), 0f) // unknown value resets
    }
}
