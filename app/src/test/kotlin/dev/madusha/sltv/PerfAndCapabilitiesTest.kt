package dev.madusha.sltv

import dev.madusha.sltv.core.network.CacheTtl
import dev.madusha.sltv.core.network.PerfSnapshot
import dev.madusha.sltv.core.provider.TvProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerfAndCapabilitiesTest {
    @Test
    fun perfCountersAndPercentiles() {
        assertEquals(0, PerfSnapshot().cacheHitPercent)
        assertEquals(60, PerfSnapshot(requests = 10, fromCache = 4, notModified = 2).cacheHitPercent)
        assertNull(PerfSnapshot().medianZapMs)
        val snapshot = PerfSnapshot(zapMs = listOf(900L, 300L, 500L, 400L, 600L, 350L, 450L, 700L, 800L, 1000L))
        assertEquals(600L, snapshot.medianZapMs)
        assertEquals(1000L, snapshot.p90ZapMs)
    }

    @Test
    fun providerCapabilitiesMatchEngines() {
        assertTrue(TvProvider.DIALOG.hasAccount && TvProvider.DIALOG.hasCategories)
        assertTrue(TvProvider.DIALOG.hasAgeRatings && TvProvider.DIALOG.usesWidevine && TvProvider.DIALOG.networkFenced)
        assertFalse(TvProvider.PEO_PUBLIC.hasAccount || TvProvider.PEO_PUBLIC.hasCategories)
        assertFalse(TvProvider.PEO_PUBLIC.hasAgeRatings || TvProvider.PEO_PUBLIC.usesWidevine || TvProvider.PEO_PUBLIC.networkFenced)
    }

    @Test
    fun cacheTtlsAreCentralized() {
        assertEquals(24 * 3600, CacheTtl.LINEUP_S)
        assertEquals(6 * 3600, CacheTtl.GRID_S)
        assertEquals(20 * 60, CacheTtl.PEO_EPG_S)
        assertEquals(24 * 3_600_000L, CacheTtl.LINEUP_MS)
    }
}
