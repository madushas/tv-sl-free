package dev.madusha.sltv.core.data

import dev.madusha.sltv.core.db.ReminderDao
import dev.madusha.sltv.core.db.ReminderEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** One programme reminder, as the UI sees it (Guide bell marks, Settings list). */
data class Reminder(val channelId: Long, val startMs: Long, val endMs: Long, val title: String, val channelName: String)

/** Local, provider-neutral programme reminders (Guide long-press). No endpoint is ever called. */
class ReminderStore(private val dao: ReminderDao) {
    /** Every stored reminder, earliest first. */
    val all: Flow<List<Reminder>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    /**
     * Adds a reminder for [entry] on [channel], or removes it when one is already set.
     * Returns true when it was added. Title and channel name are copied into the row, so it
     * stays readable after the EPG window is pruned.
     */
    suspend fun toggle(channel: Channel, entry: EpgEntry): Boolean {
        val existing = dao.get(channel.id, entry.startMs)
        return if (existing == null) {
            dao.upsert(ReminderEntity(channel.id, entry.startMs, entry.endMs, entry.title, channel.name))
            true
        } else {
            dao.remove(channel.id, entry.startMs)
            false
        }
    }

    suspend fun cancel(channelId: Long, startMs: Long) = dao.remove(channelId, startMs)

    /** Atomically takes the reminders due now; whoever gets a row announces it, and only once. */
    suspend fun claimDue(nowMs: Long): List<Reminder> = dao.claimDue(nowMs).map { it.toDomain() }
}

private fun ReminderEntity.toDomain() = Reminder(channelId, startMs, endMs, title, channelName)

/** Reminder timing rules, pure so they are unit-tested without Room or Android. */
object ReminderLogic {
    /** Due now: the programme has started but not ended, so a late app start still gets an "on now". */
    fun dueNow(reminders: List<Reminder>, nowMs: Long): List<Reminder> =
        reminders.filter { nowMs >= it.startMs && nowMs < it.endMs }

    /** The programme is over: it can never fire and may be dropped. */
    fun expired(reminders: List<Reminder>, nowMs: Long): List<Reminder> =
        reminders.filter { nowMs >= it.endMs }

    /**
     * When the watcher must wake next: the earliest start still ahead, clamped to now for one
     * already due, or null when nothing can fire any more.
     */
    fun nextFireAt(reminders: List<Reminder>, nowMs: Long): Long? =
        reminders.filter { nowMs < it.endMs }.minOfOrNull { it.startMs.coerceAtLeast(nowMs) }
}
