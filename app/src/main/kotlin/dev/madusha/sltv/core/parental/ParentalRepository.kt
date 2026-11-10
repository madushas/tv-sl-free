package dev.madusha.sltv.core.parental

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.db.AgeRatingEntity
import dev.madusha.sltv.core.db.AppDatabase
import dev.madusha.sltv.core.db.ParentalEntity
import dev.madusha.sltv.core.network.ApiClient
import dev.madusha.sltv.core.network.ApiPaths
import dev.madusha.sltv.core.network.parse.AgeRatingMapper
import dev.madusha.sltv.core.prefs.SettingsRepository
import dev.madusha.sltv.core.security.Pbkdf2
import dev.madusha.sltv.core.util.catching
import java.util.concurrent.ConcurrentHashMap

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ParentalState(
    val hasPin: Boolean = false,
    val enabled: Boolean = false,
    /** Programmes whose min_age is ABOVE this need the PIN. */
    val maxRating: Int = 18,
    val lockedChannelIds: Set<Long> = emptySet(),
    val lockoutUntil: Long = 0,
)

sealed interface VerifyResult {
    data object Ok : VerifyResult
    data class Wrong(val attemptsLeft: Int) : VerifyResult
    data class LockedOut(val untilMs: Long) : VerifyResult
}

sealed interface BlockReason {
    data object ChannelLocked : BlockReason
    data class Rating(val minAge: Int) : BlockReason
}

/**
 * Client-side parental control (FEATURE_SPECS §6). Works with zero network once age_ratings is cached.
 * Honest limits: this is a household speed bump, not security — and it deliberately does NOT unlock
 * channels the account's own server-side parental control hides (those are never listed at all).
 */
class ParentalRepository(
    db: AppDatabase,
    private val api: ApiClient,
    private val settings: SettingsRepository,
) {
    private val dao = db.parentalDao()
    private val ageDao = db.ageRatingDao()
    private val verifyLock = Mutex()
    private val unlocked = ConcurrentHashMap.newKeySet<Long>() // channels unlocked for this player session

    val state: Flow<ParentalState> = dao.observe().map { it.toState() }
    val ageRatings: Flow<List<AgeRatingEntity>> = ageDao.observeAll()

    /** Rating id -> min_age, for blocking checks. */
    suspend fun ratingMap(): Map<Long, Int> = ageDao.all().associate { it.id to it.minAge }

    fun blockReason(state: ParentalState, channel: Channel, entry: EpgEntry?, ratings: Map<Long, Int>): BlockReason? {
        if (!state.enabled || !state.hasPin) return null
        if (channel.id in unlocked) return null
        if (channel.id in state.lockedChannelIds) return BlockReason.ChannelLocked
        val minAge = entry?.ageRatingId?.let { ratings[it] } ?: return null // unrated → allowed
        return if (minAge > state.maxRating) BlockReason.Rating(minAge) else null
    }

    fun unlockForSession(channelId: Long) { unlocked.add(channelId) }

    /** Called when the player screen is left: everything re-locks. */
    fun relockAll() = unlocked.clear()

    suspend fun verify(pin: String): VerifyResult = verifyLock.withLock {
        val p = dao.get() ?: return VerifyResult.Wrong(0)
        val now = System.currentTimeMillis()
        if (p.lockoutUntil > now) return VerifyResult.LockedOut(p.lockoutUntil)
        val ok = p.pinHash != null && withContext(Dispatchers.Default) {
            Pbkdf2.equal(Pbkdf2.derive(pin.toByteArray(), Pbkdf2.unhex(p.pinSalt)), Pbkdf2.unhex(p.pinHash))
        }
        if (ok) {
            if (p.failedAttempts != 0 || p.lockoutUntil != 0L) dao.upsert(p.copy(failedAttempts = 0, lockoutUntil = 0))
            return VerifyResult.Ok
        }
        val failed = p.failedAttempts + 1
        if (failed >= MAX_ATTEMPTS) {
            val until = now + LOCKOUT_MS
            dao.upsert(p.copy(failedAttempts = 0, lockoutUntil = until))
            VerifyResult.LockedOut(until)
        } else {
            dao.upsert(p.copy(failedAttempts = failed))
            VerifyResult.Wrong(MAX_ATTEMPTS - failed)
        }
    }

    /** First PIN needs no current PIN; changing it does. */
    suspend fun setPin(newPin: String, currentPin: String?): Result<Unit> = catching {
        require(PIN_REGEX.matches(newPin)) { "The PIN must be exactly 4 digits." }
        val existing = dao.get()
        if (existing?.pinHash != null) {
            val ok = currentPin != null && verify(currentPin) == VerifyResult.Ok
            check(ok) { "Current PIN is wrong." }
        }
        val salt = Pbkdf2.newSalt()
        val hash = withContext(Dispatchers.Default) { Pbkdf2.derive(newPin.toByteArray(), salt) }
        val base = existing ?: ParentalEntity()
        dao.upsert(base.copy(pinHash = Pbkdf2.hex(hash), pinSalt = Pbkdf2.hex(salt), enabled = true, failedAttempts = 0, lockoutUntil = 0))
    }

    suspend fun setEnabled(on: Boolean) {
        val p = dao.get() ?: return
        if (on && p.pinHash == null) return
        dao.upsert(p.copy(enabled = on))
    }

    suspend fun setMaxRating(minAge: Int) {
        val p = dao.get() ?: return
        dao.upsert(p.copy(maxRating = minAge))
    }

    suspend fun setChannelLocked(channelId: Long, locked: Boolean) {
        val p = dao.get() ?: return
        val ids = p.lockedChannelIds.split(',').mapNotNull { it.toLongOrNull() }.toMutableSet()
        if (locked) ids.add(channelId) else ids.remove(channelId)
        dao.upsert(p.copy(lockedChannelIds = ids.joinToString(",")))
    }

    /** "Forgot PIN": the caller signs the device out first (§6), then wipes everything here. */
    suspend fun resetAll() {
        dao.clear()
        unlocked.clear()
    }

    /** age_ratings, cached 24 h (and behind the 24 h HTTP cache). */
    suspend fun refreshAgeRatings(force: Boolean = false): Result<Unit> = catching {
        val last = settings.current().ageRatingsAt
        val fresh = System.currentTimeMillis() - last < DAY_MS
        if (!force && fresh && ageDao.all().isNotEmpty()) return@catching
        val root = api.get("age-ratings", ApiPaths.AGE_RATINGS, forceRefresh = force)
        val list = withContext(Dispatchers.Default) { AgeRatingMapper.parse(root) }
        if (list.isNotEmpty()) {
            ageDao.clear()
            ageDao.insertAll(list.map { AgeRatingEntity(it.id, it.system, it.value, it.minAge) })
            settings.setAgeRatingsAt(System.currentTimeMillis())
        }
    }

    private fun ParentalEntity?.toState() = if (this == null) ParentalState() else ParentalState(
        hasPin = pinHash != null,
        enabled = enabled && pinHash != null,
        maxRating = maxRating,
        lockedChannelIds = lockedChannelIds.split(',').mapNotNull { it.toLongOrNull() }.toSet(),
        lockoutUntil = lockoutUntil,
    )

    companion object {
        const val MAX_ATTEMPTS = 5
        const val LOCKOUT_MS = 30 * 60_000L
        private const val DAY_MS = 24 * 3_600_000L
        val PIN_REGEX = Regex("^\\d{4}$")
    }
}
