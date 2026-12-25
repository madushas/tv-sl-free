package dev.madusha.sltv

import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.data.guideAnchor
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideAnchorTest {
    private fun show(start: Long, end: Long) = EpgEntry(channelId = 1, startMs = start, endMs = end, title = "p$start", description = null)
    private val day = listOf(show(0, 10), show(10, 20), show(30, 40))

    @Test
    fun opensOnTheProgrammeOnAir() {
        assertEquals(1, guideAnchor(day, 15))
        assertEquals(1, guideAnchor(day, 10)) // a programme that just ended is not "now"
    }

    @Test
    fun inAGapItOpensOnTheNextOne() = assertEquals(2, guideAnchor(day, 25))

    @Test
    fun whenEverythingIsOverItOpensOnTheLast() = assertEquals(2, guideAnchor(day, 99))

    @Test
    fun noProgrammesNoAnchor() = assertEquals(-1, guideAnchor(emptyList(), 5))
}
