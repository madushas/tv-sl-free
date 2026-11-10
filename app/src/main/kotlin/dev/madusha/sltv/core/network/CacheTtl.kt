package dev.madusha.sltv.core.network

/** Shared freshness windows for HTTP and app-level caches. */
object CacheTtl {
    const val HOUR_S = 3600
    const val DAY_S = 24 * HOUR_S

    const val LINEUP_S = DAY_S
    const val GRID_S = 6 * HOUR_S
    const val PEO_EPG_S = 20 * 60
    const val IMAGE_S = 30 * DAY_S

    const val LINEUP_MS = LINEUP_S * 1000L
    const val LINK_MS = 40_000L
}
