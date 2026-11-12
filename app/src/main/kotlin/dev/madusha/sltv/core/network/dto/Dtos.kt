package dev.madusha.sltv.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable


/** Login request — field names confirmed from observed traffic. Needs Json.encodeDefaults = true.
 *  For device ("Mac") sign-in, username/password are sent as EMPTY strings (verified live). */
@Serializable
data class LoginRequest(
    @SerialName("login_type") val loginType: String,
    val username: String = "",
    val password: String = "",
    val device: String,
    @SerialName("mac_1") val mac1: String = "",
    @SerialName("mac_2") val mac2: String = "",
    @SerialName("device_class") val deviceClass: String = "TV",
    @SerialName("device_os") val deviceOs: String = "ANDROID",
    @SerialName("device_type") val deviceType: String = "Android TV",
    @SerialName("serial_no") val serialNo: String = "",
    @SerialName("device_metadata") val deviceMetadata: DeviceMetadata = DeviceMetadata(),
)

/** OTP sign-in step 2 (AUTH_FLOWS §1.7, verified live): links this device to the account that owns [username]. */
@Serializable
data class OtpLoginRequest(
    @SerialName("login_type") val loginType: String = "OTP_LOGIN",
    val username: String,
    @SerialName("otp_code") val otpCode: String,
    val device: String,
    @SerialName("device_class") val deviceClass: String = "STB",
    @SerialName("device_type") val deviceType: String = "SMART_TV",
    @SerialName("device_os") val deviceOs: String = "ANDROID",
)

@Serializable
data class DeviceMetadata(val os: String = "Android")

@Serializable
data class LoginEnvelope(val status: String? = null, val data: LoginData)

@Serializable
data class LoginData(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("user_id") val userId: Long,
    @SerialName("token_type") val tokenType: String? = null,
    @SerialName("expires_in") val expiresInMs: String? = null, // string ms, verified
    @SerialName("device_id") val deviceId: Long? = null,
    @SerialName("operator_uid") val operatorUid: String? = null,
    @SerialName("subscriber_tags") val subscriberTags: List<String> = emptyList(),
    @SerialName("is_blocked") val isBlocked: Boolean = false,
)

/** POST api/client/v2/global/refresh (VERIFIED) — same envelope, new token pair. */
@Serializable
data class RefreshRequest(@SerialName("refresh_token") val refreshToken: String)

// Plain (non-serializable) results of the tolerant mappers.
data class EpgShowDto(
    val channelId: Long,
    val title: String,
    val description: String?,
    val startMs: Long,
    val endMs: Long,
    val showId: Long? = null,
)

data class LiveLinkDto(
    val streamUrl: String,
    val licenseUrl: String?,
    val widevine: Boolean,
    val limitToken: String? = null,
    val startMs: Long? = null,
    val endMs: Long? = null,
)

/** One entry of the batch live/channels response. [link] is null when status != OK or url_cm.url is null. */
data class BatchLinkDto(val channelUid: String, val status: String, val link: LiveLinkDto?)

/** shows/info record (immutable per show id). */
data class ShowInfoDto(
    val id: Long,
    val uid: String?,
    val description: String?,
    val subtitle: String?,
    val imageId: Long?,
    val ageRatingId: Long?,
    /** True when blocked != "NONE" AND it applies to a TV (or no device classes listed). */
    val blockedForTv: Boolean,
)

data class AgeRatingDto(val id: Long, val system: String, val value: String, val minAge: Int)

/** One entry of GET users/{uid}/devices (field names unconfirmed → tolerant mapper). */
data class DeviceInfoDto(val id: String?, val uid: String?, val label: String?, val deviceClass: String?)

/** A channel grouping from categories/channels (news, sports, kids …). */
data class CategoryDto(val name: String, val channelIds: Set<Long>)
