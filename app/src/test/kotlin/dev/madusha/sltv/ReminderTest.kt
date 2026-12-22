package dev.madusha.sltv

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.data.Reminder
import dev.madusha.sltv.core.data.ReminderLogic
import dev.madusha.sltv.core.data.ReminderStore
import dev.madusha.sltv.core.db.ReminderDao
import dev.madusha.sltv.core.db.ReminderEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reminder timing rules and the toggle round-trip (Store over a fake DAO, no Room). */
class ReminderTest {
    private val H = 3_600_000L

    private fun reminder(channelId: Long = 1, start: Long, end: Long = start + H) =
        Reminder(channelId, start, end, "Show", "One")

    // ---- timing rules -----------------------------------------------------------------------

    @Test
    fun dueFromStartUntilEnd() {
        val start = 100 * H
        val r = reminder(start = start)
        assertTrue(ReminderLogic.dueNow(listOf(r), start - 1).isEmpty())
        assertEquals(listOf(r), ReminderLogic.dueNow(listOf(r), start))
        assertEquals(listOf(r), ReminderLogic.dueNow(listOf(r), start + H - 1))
        assertTrue(ReminderLogic.dueNow(listOf(r), start + H).isEmpty())
    }

    @Test
    fun expiredOnlyOnceTheProgrammeIsOver() {
        val r = reminder(start = 5 * H)
        assertTrue(ReminderLogic.expired(listOf(r), 6 * H - 1).isEmpty())
        assertEquals(listOf(r), ReminderLogic.expired(listOf(r), 6 * H))
    }

    @Test
    fun nextFireIsTheEarliestStartStillAhead() {
        val now = 3 * H
        val later = reminder(channelId = 2, start = 9 * H)
        val sooner = reminder(channelId = 1, start = 5 * H)
        val over = reminder(channelId = 3, start = H, end = 2 * H)
        assertEquals(5 * H, ReminderLogic.nextFireAt(listOf(later, over, sooner), now))
    }

    @Test
    fun nextFireClampsAnAlreadyDueReminderToNow() {
        val now = 5 * H
        assertEquals(now, ReminderLogic.nextFireAt(listOf(reminder(start = now - H, end = now + H)), now))
    }

    @Test
    fun nextFireIsNullWhenIdle() {
        assertNull(ReminderLogic.nextFireAt(emptyList(), 0))
        assertNull(ReminderLogic.nextFireAt(listOf(reminder(start = H, end = 2 * H)), 3 * H))
    }

    // ---- toggle round-trip ------------------------------------------------------------------

    private class FakeReminderDao : ReminderDao {
        private val rows = MutableStateFlow<List<ReminderEntity>>(emptyList())
        override fun observeAll(): Flow<List<ReminderEntity>> = rows
        override suspend fun get(channelId: Long, startMs: Long): ReminderEntity? =
            rows.value.firstOrNull { it.channelId == channelId && it.startMs == startMs }
        override suspend fun due(nowMs: Long): List<ReminderEntity> =
            rows.value.filter { nowMs >= it.startMs && nowMs < it.endMs }
        override suspend fun deleteDue(nowMs: Long) {
            rows.value = rows.value.filterNot { nowMs >= it.startMs && nowMs < it.endMs }
        }
        override suspend fun upsert(item: ReminderEntity) {
            rows.value = rows.value.filterNot { it.channelId == item.channelId && it.startMs == item.startMs } + item
        }
        override suspend fun remove(channelId: Long, startMs: Long) {
            rows.value = rows.value.filterNot { it.channelId == channelId && it.startMs == startMs }
        }
    }

    @Test
    fun toggleAddsThenRemoves() = runTest {
        val store = ReminderStore(FakeReminderDao())
        val channel = Channel(id = 1, uid = "one", name = "One", logoUrl = null, number = 1, isEntitled = true)
        val show = EpgEntry(channelId = 1, title = "Show", description = null, startMs = 10 * H, endMs = 11 * H)

        assertTrue(store.toggle(channel, show))
        assertEquals(listOf(Reminder(1, 10 * H, 11 * H, "Show", "One")), store.all.first())
        assertFalse(store.toggle(channel, show))
        assertTrue(store.all.first().isEmpty())
    }

    @Test
    fun cancelRemovesOnlyThatProgramme() = runTest {
        val store = ReminderStore(FakeReminderDao())
        val channel = Channel(id = 1, uid = "one", name = "One", logoUrl = null, number = 1, isEntitled = true)
        store.toggle(channel, EpgEntry(channelId = 1, title = "A", description = null, startMs = 10 * H, endMs = 11 * H))
        store.toggle(channel, EpgEntry(channelId = 1, title = "B", description = null, startMs = 12 * H, endMs = 13 * H))

        store.cancel(channelId = 1, startMs = 10 * H)
        assertEquals(listOf("B"), store.all.first().map { it.title })
    }

    @Test
    fun claimTakesEachDueRowOnce() = runTest {
        val store = ReminderStore(FakeReminderDao())
        val channel = Channel(id = 1, uid = "one", name = "One", logoUrl = null, number = 1, isEntitled = true)
        store.toggle(channel, EpgEntry(channelId = 1, title = "Airing", description = null, startMs = 10 * H, endMs = 11 * H))
        store.toggle(channel, EpgEntry(channelId = 1, title = "Later", description = null, startMs = 12 * H, endMs = 13 * H))

        // Before the start nothing is due; once started, the first claim takes it and a second gets nothing.
        assertTrue(store.claimDue(10 * H - 1).isEmpty())
        assertEquals(listOf("Airing"), store.claimDue(10 * H).map { it.title })
        assertTrue(store.claimDue(10 * H).isEmpty())
        assertEquals(listOf("Later"), store.all.first().map { it.title })
    }
}
