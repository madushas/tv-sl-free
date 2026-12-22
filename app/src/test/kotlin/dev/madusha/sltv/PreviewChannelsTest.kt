package dev.madusha.sltv

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.provider.PreviewChannelMapping
import dev.madusha.sltv.core.provider.WatchNextMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewChannelsTest {
    private fun channel(id: Long, name: String, logo: String? = null) =
        Channel(id = id, uid = "ch$id", name = name, logoUrl = logo, number = id.toInt(), isEntitled = true)

    private fun entry(channelId: Long, title: String, startMs: Long, endMs: Long) =
        EpgEntry(channelId = channelId, title = title, description = null, startMs = startMs, endMs = endMs)

    @Test
    fun oneCardPerChannelInLineupOrderCappedAtTheRowLimit() {
        val channels = (1L..12L).map { channel(it, "Channel $it") }

        val cards = PreviewChannelMapping.programs(channels, emptyList(), nowMs = 1_000L)

        assertEquals(PreviewChannelMapping.MAX_PROGRAMS, cards.size)
        assertEquals(
            channels.take(PreviewChannelMapping.MAX_PROGRAMS).map { it.name },
            cards.map { it.title },
        )
    }

    @Test
    fun descriptionPrefersTheLiveProgrammeThenTheNextOne() {
        val channels = listOf(channel(1, "One"), channel(2, "Two"), channel(3, "Three"))
        val guide = listOf(
            entry(1, "Live show", startMs = 0, endMs = 2_000),
            entry(2, "Later show", startMs = 5_000, endMs = 6_000),
            entry(2, "Later still", startMs = 9_000, endMs = 10_000),
            entry(3, "Old show", startMs = 0, endMs = 500),
        )

        val cards = PreviewChannelMapping.programs(channels, guide, nowMs = 1_000L)

        assertEquals("Live show", cards[0].description)
        assertEquals("Next: Later show", cards[1].description) // earliest upcoming, not the last
        assertEquals(PreviewChannelMapping.LIVE_DESCRIPTION, cards[2].description) // nothing left today
    }

    @Test
    fun onlyHttpsLogosBecomeArt() {
        val cards = PreviewChannelMapping.programs(
            listOf(
                channel(1, "One", "https://cdn.example/one.png"),
                channel(2, "Two", "http://cdn.example/two.png"),
                channel(3, "Three", null),
            ),
            emptyList(),
            nowMs = 0L,
        )

        assertEquals("https://cdn.example/one.png", cards[0].artUri)
        assertNull(cards[1].artUri)
        assertNull(cards[2].artUri)
    }

    @Test
    fun eachCardPlaysItsChannelThroughTheExistingDeepLink() {
        val card = PreviewChannelMapping.programs(listOf(channel(42, "News")), emptyList(), nowMs = 0L).single()

        assertEquals("dev.madusha.sltv://play?channelId=42", card.playUri)
        assertEquals(42L, WatchNextMapping.parseDeepLink(card.playUri)?.channelId)
    }

    @Test
    fun emptyLineupPublishesNothing() {
        val cards = PreviewChannelMapping.programs(
            emptyList(),
            listOf(entry(1, "Show", startMs = 0, endMs = 10)),
            nowMs = 5L,
        )

        assertTrue(cards.isEmpty())
    }
}
