package dev.madusha.sltv.core.reminder

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.madusha.sltv.R
import dev.madusha.sltv.core.data.Reminder
import dev.madusha.sltv.core.data.ReminderLogic
import dev.madusha.sltv.core.data.ReminderStore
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
 * Fires programme reminders while the app process is alive:
 *  - the in-app banner is the primary path: [notices] is collected by the app-wide toast host,
 *  - a system notification is a best-effort extra, posted only when the UI is not showing
 *    (TV launchers often ignore notifications, and POST_NOTIFICATIONS may be denied),
 *  - each row is deleted once fired, so a reminder fires exactly once, also across restarts.
 *
 * Deliberately no AlarmManager: exact alarms need SCHEDULE_EXACT_ALARM (policy-restricted, and
 * unavailable on most TV devices anyway) and a broadcast receiver for a surface TV launchers
 * rarely show. The trade-off is that a reminder whose programme starts while the app is not
 * running is missed; the in-app banner covers the case the user is actually watching.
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
            store.all.collectLatest { reminders ->
                while (true) {
                    val now = System.currentTimeMillis()
                    val due = ReminderLogic.dueNow(reminders, now)
                    if (due.isNotEmpty()) {
                        due.forEach { fire(it) }
                        return@collectLatest // the deletes re-emit and restart this loop with fresh rows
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
    }

    private suspend fun fire(r: Reminder) {
        _notices.emit("${r.title} is starting on ${r.channelName}")
        if (!uiVisible) ReminderNotifications.post(context, r)
        store.cancel(r.channelId, r.startMs)
    }

    private companion object {
        const val MIN_WAIT_MS = 1_000L
        /** The wall clock can jump (time sync, time zone): never sleep on one guess for longer than this. */
        const val MAX_WAIT_MS = 15 * 60_000L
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
                NotificationChannel(CHANNEL_ID, "Programme reminders", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(r.startMs))
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${r.title} is starting")
            .setContentText("${r.channelName} · $time")
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify("${r.channelId}-${r.startMs}".hashCode(), notification) }
    }
}
