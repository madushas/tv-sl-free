package dev.madusha.sltv

import dev.madusha.sltv.core.player.DeviceTier
import dev.madusha.sltv.ui.util.reducedMotion
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    @Test
    fun lowTierAlwaysReducesMotion() {
        assertTrue(reducedMotion(DeviceTier.LOW, animationsEnabled = true))
        assertTrue(reducedMotion(DeviceTier.LOW, animationsEnabled = false))
    }

    @Test
    fun normalTierFollowsTheSystemAnimationSetting() {
        assertFalse(reducedMotion(DeviceTier.NORMAL, animationsEnabled = true))
        assertTrue(reducedMotion(DeviceTier.NORMAL, animationsEnabled = false))
    }
}
