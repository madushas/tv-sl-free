package dev.madusha.sltv

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.ui.screens.searchResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The search rules: case-insensitive, empty query = nothing (a hint), exact channel number. */
class SearchTest {
    private val news = Channel(id = 1, uid = "news", name = "News One", logoUrl = null, number = 12, isEntitled = true)
    private val sport = Channel(id = 2, uid = "sport", name = "Sport", logoUrl = null, number = 34, isEntitled = true)
    private val channels = listOf(news, sport)

    private fun show(channelId: Long, title: String, startMs: Long = 0) =
        EpgEntry(channelId = channelId, title = title, description = null, startMs = startMs, endMs = startMs + 60_000)

    @Test
    fun emptyQueryMatchesNothing() {
        val r = searchResults("   ", channels, listOf(show(1, "News at noon")))
        assertTrue(r.channels.isEmpty())
        assertTrue(r.programmes.isEmpty())
    }

    @Test
    fun channelNamesMatchCaseInsensitively() {
        assertEquals(listOf(news), searchResults("news", channels, emptyList()).channels)
        assertEquals(listOf(news), searchResults("NEWS", channels, emptyList()).channels)
        assertEquals(listOf(news), searchResults(" One ", channels, emptyList()).channels)
    }

    @Test
    fun channelNumbersMatchExactly() {
        assertEquals(listOf(news), searchResults("12", channels, emptyList()).channels)
        // A partial number is not a number match (nor a name match): "1" must not list channel 12.
        assertTrue(searchResults("1", channels, emptyList()).channels.isEmpty())
    }

    @Test
    fun programmesMatchByTitleAndKeepTheirChannel() {
        val later = show(1, "Evening Bulletin", startMs = 300)
        val earlier = show(2, "Bulletin replay", startMs = 100)

        val r = searchResults("bUlLeTiN", channels, listOf(later, earlier))

        // Chronological, each hit paired with its own channel.
        assertEquals(listOf(100L, 300L), r.programmes.map { it.entry.startMs })
        assertEquals(listOf(sport, news), r.programmes.map { it.channel })
    }

    @Test
    fun programmesOfChannelsOutsideTheVisibleLineupAreDropped() {
        // A hidden channel's programmes are still in the guide cache, but must not surface.
        val r = searchResults("bulletin", channels, listOf(show(99, "Bulletin")))
        assertTrue(r.programmes.isEmpty())
    }
}
