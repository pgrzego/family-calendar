package pl.pandadev.calendar.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import pl.pandadev.calendar.CalendarApplication

/**
 * Runs [ReminderScheduler.update] when the reminder alarm goes off, and after a restart, an app
 * update, or a clock, time-zone or language change. Not exported: only the system and this app's
 * own alarm reach it.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // SEC-PLT-1: only the expected actions.
        if (intent.action !in ACTIONS) return
        val container = (context.applicationContext as CalendarApplication).container
        if (intent.action == Intent.ACTION_LOCALE_CHANGED) container.reminderNotifier.createChannel()
        val pending = goAsync()
        container.runInBackground {
            try {
                container.reminderScheduler.update()
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val ACTIONS = setOf(
            ReminderScheduler.ACTION_ALARM,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
        )
    }
}
