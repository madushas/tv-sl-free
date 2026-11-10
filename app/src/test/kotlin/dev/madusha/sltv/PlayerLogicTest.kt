package dev.madusha.sltv

import dev.madusha.sltv.core.player.NumberEntry
import dev.madusha.sltv.core.player.RetryPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLogicTest {
    @Test
    fun numberEntryBuildsAndScrolls() {
        var entry: String? = null
        entry = NumberEntry.append(entry, 1)
        entry = NumberEntry.append(entry, 0)
        entry = NumberEntry.append(entry, 5)
        entry = NumberEntry.append(entry, 9)
        assertEquals("1059", entry)
        assertEquals("0597", NumberEntry.append(entry, 7))
    }

    @Test
    fun numberEntryParsesChannelNumbers() {
        assertEquals(105, NumberEntry.toChannelNumber("105"))
        assertEquals(5, NumberEntry.toChannelNumber("0005"))
        assertNull(NumberEntry.toChannelNumber(""))
    }

    @Test
    fun retryPolicyUsesExpectedBackoffAndLimit() {
        assertEquals(listOf(800L, 1600L, 2400L), (0 until RetryPolicy.LINK_ATTEMPTS).map(RetryPolicy::linkBackoffMs))
        assertEquals(listOf(700L, 1400L, 2100L), (1..RetryPolicy.MAX_PLAYBACK_RETRIES).map(RetryPolicy::playbackBackoffMs))
        assertFalse(RetryPolicy.exhausted(RetryPolicy.MAX_PLAYBACK_RETRIES))
        assertTrue(RetryPolicy.exhausted(RetryPolicy.MAX_PLAYBACK_RETRIES + 1))
    }
}
