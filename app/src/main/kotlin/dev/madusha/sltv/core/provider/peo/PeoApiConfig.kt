package dev.madusha.sltv.core.provider.peo

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.zip.CRC32

/** Constants for the PEO TV public engine, kept together so endpoint drift is localized. */
object PeoApiConfig {
    const val TENANT_ID = "100101118"
    const val APP_VERSION = "2.7.31"

    /** Account sign-in presents itself as the web client (what the account endpoints were observed with). */
    const val WEB_PLATFORM = "WEB"
    const val WEB_UA = "Mozilla/5.0 (X11; Linux x86_64; rv:159.0) Gecko/20100101 Firefox/159.0"
    /** Avatar used for the profile created at sign-up (an existing asset from the web client's picker). */
    const val DEFAULT_AVATAR = "https://d126jq6a1mo2v5.cloudfront.net/assets/images/1774510670391-Avatar_10-removebg-preview.webp"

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
