package dev.madusha.sltv

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.ui.screens.GuideAction
import dev.madusha.sltv.ui.screens.guideAction
import dev.madusha.sltv.ui.screens.labelRes
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The detail panel must state exactly what OK does, so the decision lives in one tested function. */
class GuideActionTest {
    private val zone = ZoneId.systemDefault()
    private fun at(hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2026, 1, 15, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private val now = at(12)
    private val channel = Channel(id = 1, uid = "one", name = "One", logoUrl = null, number = 1, isEntitled = true, timeshiftable = true, tsHours = 24)

    private fun show(start: Long, end: Long, blocked: Boolean = false) =
        EpgEntry(channelId = 1, title = "Show", description = null, startMs = start, endMs = end, blocked = blocked)

    @Test
    fun liveAndFutureProgrammesPlayLive() {
        assertEquals(GuideAction.PlayLive, guideAction(channel, show(at(11), at(13)), now))
        assertEquals(GuideAction.PlayLive, guideAction(channel, show(at(13), at(14)), now))
        assertEquals(R.string.guide_action_play_live, guideAction(channel, show(at(11), at(13)), now).labelRes())
    }

    @Test
    fun replayableProgrammeStatesItsStartTime() {
        val action = guideAction(channel, show(at(8, 30), at(9, 30)), now)
        assertEquals(GuideAction.PlayFrom(at(8, 30)), action)
        assertEquals(R.string.guide_action_play_from, action.labelRes())
    }

    @Test
    fun nonReplayableProgrammesSayNoCatchUp() {
        val unsupported = guideAction(channel.copy(timeshiftable = false), show(at(8), at(9)), now)
        val blocked = guideAction(channel, show(at(8), at(9), blocked = true), now)
        val expired = guideAction(channel, show(now - 30 * 3_600_000L, now - 29 * 3_600_000L), now)

        assertTrue(unsupported is GuideAction.Refused)
        assertEquals(R.string.guide_action_no_catchup, unsupported.labelRes())
        assertEquals(R.string.guide_action_no_catchup, blocked.labelRes())
        assertEquals(R.string.guide_action_no_catchup, expired.labelRes())
    }
}
