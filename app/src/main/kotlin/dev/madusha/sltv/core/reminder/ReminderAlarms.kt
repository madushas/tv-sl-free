package dev.madusha.sltv.core.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.madusha.sltv.App
import kotlinx.coroutines.launch

/**
 * Inexact alarms for reminders: no SCHEDULE_EXACT_ALARM (policy-restricted, denied by default on
 * API 33+) and no permission at all. [AlarmManager.setAndAllowWhileIdle] is allowed everywhere;
 * the OS may delay it, which a reminder tolerates.
 */
object ReminderAlarms {
    private const val REQUEST = 1

    /** Arms the alarm for [atMs] (the next reminder), or cancels it when there is none. */
    fun schedule(context: Context, atMs: Long?) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pending(context)
        if (atMs == null) {
            am.cancel(pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        }
    }

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST, Intent(context, ReminderReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/**
 * Alarm target: the app is usually not running when a reminder starts. [ReminderWatcher.fireDue]
 * claims and announces the due rows (notification only — no UI exists), and the watcher, started
 * with the process, re-arms the next alarm from Room.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext as App
        app.container.appScope.launch {
            try {
                app.container.reminderWatcher.fireDue()
            } finally {
                pending.finish()
            }
        }
    }
}
