package dev.madusha.sltv

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.tv.input.TvInputMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvInputMappingTest {
    private fun channel(id: Long, name: String = "Channel $id", number: Int? = id.toInt()) =
        Channel(id = id, uid = "ch$id", name = name, logoUrl = null, number = number, isEntitled = true)

    private fun entry(channelId: Long, title: String, startMs: Long, endMs: Long, description: String? = null) =
        EpgEntry(channelId = channelId, title = title, description = description, startMs = startMs, endMs = endMs)

    @Test
    fun channelKeyIsTheProviderIdAndSurvivesRenames() {
        val key = TvInputMapping.channelKey(channel(42, "News"))

        assertEquals("42", key)
        // A resync after the provider renames or renumbers the channel must still update the same row.
        assertEquals(key, TvInputMapping.channelKey(channel(42, "News HD", number = 7)))
    }

    @Test
    fun channelNumberPrefersTheProviderNumberAndFallsBackToThePosition() {
        assertEquals("7", TvInputMapping.channelNumber(channel(1, number = 7), index = 0))
        assertEquals("3", TvInputMapping.channelNumber(channel(2, number = null), index = 2))
    }

    @Test
    fun programsKeepOnlyThisChannelInsideTheWindowInOrder() {
        val guide = listOf(
            entry(1, "Later", startMs = 8_000, endMs = 9_000),
            entry(2, "Other channel", startMs = 5_000, endMs = 6_000),
            entry(1, "Earlier", startMs = 2_000, endMs = 3_000),
            entry(1, "Ended before the window", startMs = 0, endMs = 1_000),
            entry(1, "Starts after the window", startMs = 11_000, endMs = 12_000),
            entry(1, "Zero length", startMs = 7_000, endMs = 7_000),
        )

        val programs = TvInputMapping.programs(channelId = 1, guide = guide, fromMs = 1_500, toMs = 10_000)

        assertEquals(listOf("Earlier", "Later"), programs.map { it.title })
    }

    @Test
    fun aProgrammeOverlappingTheWindowEdgeIsKept() {
        // A show that started before the window and is still on must not disappear.
        val programs = TvInputMapping.programs(
            channelId = 1,
            guide = listOf(entry(1, "Long show", startMs = 0, endMs = 9_000)),
            fromMs = 1_000,
            toMs = 5_000,
        )

        assertEquals(1, programs.size)
        assertEquals(0L to 9_000L, programs.single().startMs to programs.single().endMs)
    }

    @Test
    fun programsCarryTheGuideTextAndDedupeRepeatedStarts() {
        val guide = listOf(
            entry(1, "News", startMs = 1_000, endMs = 2_000, description = "The first"),
            entry(1, "News (updated)", startMs = 1_000, endMs = 2_500, description = "The second"),
        )

        val programs = TvInputMapping.programs(1, guide, fromMs = 0, toMs = 5_000)

        assertEquals(1, programs.size)
        assertEquals("News", programs.single().title)
        assertEquals("The first", programs.single().description)
    }

    @Test
    fun emptyGuideMapsToNothing() {
        assertTrue(TvInputMapping.programs(channelId = 1, guide = emptyList(), fromMs = 0, toMs = 1_000).isEmpty())
    }
}
