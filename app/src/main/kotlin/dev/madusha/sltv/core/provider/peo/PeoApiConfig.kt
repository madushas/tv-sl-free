package dev.madusha.sltv.core.provider.peo

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.zip.CRC32

/** Constants for the PEO TV public engine, kept together so endpoint drift is localized. */
object PeoApiConfig {
    const val TENANT_ID = "100101118"
    const val APP_VERSION = "2.7.31"

    val AUTH: HttpUrl = "https://auth.livestreaminfo.com/".toHttpUrl()
    val SCREEN: HttpUrl = "https://screen.livestreaminfo.com/".toHttpUrl()
    val DETAILS: HttpUrl = "https://content-detail.livestreaminfo.com/".toHttpUrl()
    val HOST_NAMES = listOf("auth.livestreaminfo.com", "screen.livestreaminfo.com", "content-detail.livestreaminfo.com")

    const val CHANNELS_SCREEN_ID = 46

    /** `monetization.freeClientPackage[].id == 16` marks the free set. */
    const val FREE_PACKAGE_ID = 16L

    /** Keeps PEO channel ids clear of Dialog's so favourites/hidden/EPG rows never collide in the shared tables. */
    const val ID_BASE = 10_000_000_000L

    /** Stable id from the catalogue slug (survives seed → live catalogue and any renumbering upstream). */
    fun channelId(slug: String): Long = ID_BASE + CRC32().also { it.update(slug.toByteArray()) }.value
}
