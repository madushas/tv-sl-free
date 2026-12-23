package dev.madusha.sltv

import dev.madusha.sltv.core.provider.WatchNextItem
import dev.madusha.sltv.core.provider.WatchNextMapping
import dev.madusha.sltv.core.provider.watchNextPublishAllowed
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchNextTest {
    @Test
    fun publishGateFailsClosedUntilTheOptOutSettingLoads() {
        assertFalse(watchNextPublishAllowed(null)) // not read yet: publish nothing rather than override an opt-out
        assertFalse(watchNextPublishAllowed(false))
        assertTrue(watchNextPublishAllowed(true))
    }

    @Test
    fun deepLinkFormatsLiveAndCatchUp() {
        assertEquals(
            "dev.madusha.sltv://play?channelId=42",
            WatchNextMapping.deepLink(42L),
        )
        assertEquals(
            "dev.madusha.sltv://play?channelId=42&catchupStartMs=1700000000000",
            WatchNextMapping.deepLink(42L, 1_700_000_000_000L),
        )
    }

    @Test
    fun deepLinkParsesOnlyOurPlayUri() {
        val live = WatchNextMapping.parseDeepLink("dev.madusha.sltv://play?channelId=42")
        assertEquals(42L, live?.channelId)
        assertNull(live?.catchupStartMs)

        val catchup = WatchNextMapping.parseDeepLink("dev.madusha.sltv://play?catchupStartMs=1234&channelId=7")
        assertEquals(7L, catchup?.channelId)
        assertEquals(1234L, catchup?.catchupStartMs)

        // Bad catchup value falls back to live rather than dropping the channel.
        val badCatchup = WatchNextMapping.parseDeepLink("dev.madusha.sltv://play?channelId=8&catchupStartMs=nope")
        assertEquals(8L, badCatchup?.channelId)
        assertNull(badCatchup?.catchupStartMs)

        assertNull(WatchNextMapping.parseDeepLink(null))
        assertNull(WatchNextMapping.parseDeepLink(""))
        assertNull(WatchNextMapping.parseDeepLink("https://play?channelId=42"))
        assertNull(WatchNextMapping.parseDeepLink("dev.madusha.sltv://other?channelId=42"))
        assertNull(WatchNextMapping.parseDeepLink("dev.madusha.sltv://play"))
        assertNull(WatchNextMapping.parseDeepLink("dev.madusha.sltv://play?channelId=abc"))
    }

    @Test
    fun catchupMapsProgrammeAndProgress() {
        val row = WatchNextMapping.toRow(
            WatchNextItem(
                channelId = 42L,
                channelName = "Hiru TV",
                live = false,
                epgTitle = " News ",
                epgDescription = "Headlines from today.",
                programmeStartMs = 1_000L,
                programmeEndMs = 3_601_000L,
                catchupStartMs = 1_000L,
                positionMs = 120_000L,
                durationMs = 3_600_000L,
                logoUrl = "https://cdn.example/logo.png",
                nowMs = 9_999L,
            ),
        )
        assertEquals("News", row.title)
        assertEquals("Hiru TV", row.episodeTitle)
        assertEquals("Headlines from today.", row.shortDescription)
        assertEquals(0, row.watchNextType) // WATCH_NEXT_TYPE_CONTINUE
        assertEquals(WatchNextMapping.TYPE_TV_EPISODE, row.type)
        assertEquals("dev.madusha.sltv://play?channelId=42&catchupStartMs=1000", row.intentUri)
        assertEquals(9_999L, row.lastEngagementTimeUtcMillis)
        assertEquals(120_000L, row.lastPlaybackPositionMillis)
        assertEquals(3_600_000L, row.durationMillis)
        assertEquals("https://cdn.example/logo.png", row.posterArtUri)
        assertEquals("https://cdn.example/logo.png", row.thumbnailArtUri)
        assertEquals(0, row.live)
        assertEquals(1_000L, row.startTimeUtcMillis)
        assertEquals(3_601_000L, row.endTimeUtcMillis)
    }

    @Test
    fun liveFallsBackToChannelNameAndHonestCopy() {
        val row = WatchNextMapping.toRow(
            WatchNextItem(
                channelId = 5L,
                channelName = "Sirasa TV",
                live = true,
                epgTitle = " ",
                epgDescription = null,
                positionMs = 55_000L,
                durationMs = 600_000L,
                logoUrl = "http://insecure.example/logo.png",
                nowMs = 7_000L,
            ),
        )
        assertEquals("Sirasa TV", row.title)
        assertEquals("Live on TV SL Free", row.shortDescription)
        assertEquals(2, row.watchNextType) // WATCH_NEXT_TYPE_NEW for a current live broadcast
        assertEquals("dev.madusha.sltv://play?channelId=5", row.intentUri)
        assertEquals(0L, row.lastPlaybackPositionMillis)
        assertEquals(0L, row.durationMillis)
        assertNull(row.posterArtUri)
        assertNull(row.thumbnailArtUri)
        assertEquals(1, row.live)
    }

    @Test
    fun catchupDescriptionFallbackAndPositionClamp() {
        val row = WatchNextMapping.toRow(
            WatchNextItem(
                channelId = 6L,
                channelName = "ITN",
                live = false,
                epgTitle = "Documentary",
                catchupStartMs = 500L,
                positionMs = 2_000L,
                durationMs = 1_000L,
                nowMs = 3L,
            ),
        )
        assertEquals("Catch-up on TV SL Free", row.shortDescription)
        assertEquals(1_000L, row.lastPlaybackPositionMillis)
        assertEquals("dev.madusha.sltv://play?channelId=6&catchupStartMs=500", row.intentUri)
    }

    @Test
    fun storedIntentUriIsAPlainViewDataUriAnyLauncherCanParse() {
        val raw = WatchNextMapping.toRow(
            WatchNextItem(channelId = 42L, channelName = "News", live = false, catchupStartMs = 123L, nowMs = 1L),
        ).intentUri
        // Not an "intent:" opaque string: Intent.parseUri(uri, URI_INTENT_SCHEME) turns a plain URI into
        // ACTION_VIEW + data=uri, which matches MainActivity's VIEW/DEFAULT/BROWSABLE dev.madusha.sltv://play filter.
        val uri = URI(raw)
        assertEquals("dev.madusha.sltv", uri.scheme)
        assertEquals("play", uri.host)
        assertEquals("dev.madusha.sltv://play", "${uri.scheme}://${uri.host}")
    }
}
