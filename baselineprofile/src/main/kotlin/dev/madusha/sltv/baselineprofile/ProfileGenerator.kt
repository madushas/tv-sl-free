package dev.madusha.sltv.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import org.junit.Rule
import org.junit.Test

/**
 * Drives the paths that matter on a weak TV box: cold start → Live list → open a channel → zap → back.
 * Runs against a fresh install, so the app starts on the Free engine (no sign-in needed). Needs network for the channel list.
 * D-pad only, like a real remote.
 */
class ProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = "dev.madusha.sltv") {
        pressHome()
        startActivityAndWait()
        Thread.sleep(4_000) // splash + session + channel list

        // Browse the grid a little.
        repeat(3) { device.pressDPadDown(); Thread.sleep(250) }
        repeat(2) { device.pressDPadRight(); Thread.sleep(250) }

        // Open a channel, let the player reach first frame, zap with Up/Down, then leave.
        device.pressDPadCenter()
        Thread.sleep(6_000)
        repeat(3) { device.pressDPadUp(); Thread.sleep(3_000) }
        device.pressBack()
        Thread.sleep(1_500)

        // Sidebar tabs: Guide, Rewind TV, Settings, Sources.
        repeat(4) {
            device.pressDPadLeft(); Thread.sleep(300)
            device.pressDPadDown(); Thread.sleep(300)
            device.pressDPadCenter(); Thread.sleep(1_500)
        }
    }
}
