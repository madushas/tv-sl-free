package dev.madusha.sltv.core.reminder

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.madusha.sltv.MainActivity
import dev.madusha.sltv.R
import dev.madusha.sltv.core.data.Reminder
import dev.madusha.sltv.core.data.ReminderLogic
import dev.madusha.sltv.core.data.ReminderStore
import dev.madusha.sltv.core.provider.WatchNextMapping
import dev.madusha.sltv.core.util.catching
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Fires programme reminders exactly once:
 *  - while the app process is alive, a coroutine sleeps until the next start and announces it: an
 *    in-app banner ([notices], collected by the app-wide toast host) plus, when the UI is not
 *    showing, a best-effort system notification (TV launchers often ignore notifications),
 *  - when the process is gone, an inexact alarm wakes [ReminderReceiver], which posts the
 *    notification; the watcher, started with the process, re-arms the next alarm from Room,
 *  - due rows are claimed (read + delete in one transaction) before anything is announced, so the
 *    watcher and the receiver can never both announce a reminder, and a row never fires twice.
 */
class ReminderWatcher(
    private val context: Context,
    private val store: ReminderStore,
    private val scope: CoroutineScope,
) {
    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Reminder banners for the app-wide toast host. Dropped when nothing is collecting them. */
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    /** Set from the activity's start/stop: while the UI shows the banner, no notification is posted. */
    @Volatile var uiVisible = false

    fun start() {
        scope.launch {
            // A failing Room read must not disable reminders for the rest of the process.
            while (true) {
                catching { watch() }
                delay(RESTART_MS)
            }
        }
    }

    private suspend fun watch() {
        store.all.collectLatest { reminders ->
            armAlarm(reminders)
            while (true) {
                val now = System.currentTimeMillis()
                if (ReminderLogic.dueNow(reminders, now).isNotEmpty()) {
                    fireDue()
                    return@collectLatest // the claimed rows re-emit and restart this loop
                }
                val expired = ReminderLogic.expired(reminders, now)
                if (expired.isNotEmpty()) {
                    expired.forEach { store.cancel(it.channelId, it.startMs) }
                    return@collectLatest
                }
                val next = ReminderLogic.nextFireAt(reminders, now) ?: break // idle: wait for a row change
                delay((next - now).coerceIn(MIN_WAIT_MS, MAX_WAIT_MS))
            }
        }
    }

    /**
     * Announces whatever is due now, exactly once: the rows are claimed before anything is shown.
     * Called by the in-process loop and by [ReminderReceiver].
     */
    suspend fun fireDue() {
        val due = catching { store.claimDue(System.currentTimeMillis()) }.getOrDefault(emptyList())
        if (due.isEmpty()) return
        // tryEmit: no suspension point between the claim and the banner, so a cancelled loop cannot eat it.
        _notices.tryEmit(due.joinToString(" · ") { context.getString(R.string.reminder_notice, it.title, it.channelName) })
        if (!uiVisible) due.forEach { ReminderNotifications.post(context, it) }
    }

    /** Keeps the inexact alarm on the next reminder (or cancels it). A device may refuse alarms; the banner still works. */
    private fun armAlarm(reminders: List<Reminder>) {
        runCatching { ReminderAlarms.schedule(context, ReminderLogic.nextFireAt(reminders, System.currentTimeMillis())) }
    }

    private companion object {
        const val MIN_WAIT_MS = 1_000L
        /** The wall clock can jump (time sync, time zone): never sleep on one guess for longer than this. */
        const val MAX_WAIT_MS = 15 * 60_000L
        /** Back-off before retrying after a Room failure. */
        const val RESTART_MS = 30_000L
    }
}

/** Best-effort system notification. The in-app banner is the primary path; this covers a backgrounded app. */
private object ReminderNotifications {
    private const val CHANNEL_ID = "reminders"

    @SuppressLint("MissingPermission") // guarded at runtime by areNotificationsEnabled (POST_NOTIFICATIONS on API 33+)
    fun post(context: Context, r: Reminder) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.reminder_channel_name), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(r.startMs))
        // Tapping opens the player on the reminder's channel: the same deep link Watch Next publishes,
        // parsed by MainActivity.openPlayIntent.
        val openPlayer = PendingIntent.getActivity(
            context,
            r.channelId.hashCode(),
            Intent(context, MainActivity::class.java).setData(Uri.parse(WatchNextMapping.deepLink(r.channelId))),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.reminder_notification_title, r.title))
            .setContentText(context.getString(R.string.reminder_notification_text, r.channelName, time))
            .setContentIntent(openPlayer)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify("${r.channelId}-${r.startMs}".hashCode(), notification) }
    }
}
