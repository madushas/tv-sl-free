package dev.madusha.sltv.core.network

import dev.madusha.sltv.core.network.ApiConfig.OPERATOR


/**
 * Every endpoint the app calls, in one place (and one test asserts the list: e.g. no `favorites*`,
 * no server PIN endpoints — favourites and parental control are local by design).
 */
object ApiPaths {
    fun packages(uid: Long) = "api/client/v1/$OPERATOR/users/$uid/packages"
    fun profiles(uid: Long) = "api/client/v1/$OPERATOR/users/$uid/profiles/"
    const val CHANNELS = "api/client/v2/$OPERATOR/channels"
    fun userChannels(uid: Long) = "api/client/v2/$OPERATOR/users/$uid/channels"
    fun liveBatch(uid: Long) = "api/client/v1/$OPERATOR/users/$uid/live/channels"
    fun liveSingle(uid: Long, channelUid: String) = "api/client/v1/$OPERATOR/users/$uid/live/channels/$channelUid"
    fun catchup(uid: Long, channelUid: String, showId: Long) =
        "api/client/v1/$OPERATOR/users/$uid/vod/channels/$channelUid/shows/$showId"
    const val EPG_GRID = "api/client/v2/$OPERATOR/shows/grid"
    const val SHOWS_INFO = "api/client/v2/$OPERATOR/shows/info"
    const val AGE_RATINGS = "api/client/v1/$OPERATOR/age_ratings"

    /** Public image endpoint; the access key is the credential. */
    fun image(imageId: Long, width: Int, height: Int) =
        "https://${ApiConfig.HOSTS.first()}/api/client/v1/global/images/$imageId" +
            "?accessKey=${ApiConfig.ACCESS_KEY}&width=$width&height=$height"

    val all: List<String> = listOf(
        packages(0), profiles(0), CHANNELS, userChannels(0), liveBatch(0), liveSingle(0, "x"),
        catchup(0, "x", 0), EPG_GRID, SHOWS_INFO, AGE_RATINGS, ApiConfig.LOGIN_PATH, ApiConfig.REFRESH_PATH,
    )
}
