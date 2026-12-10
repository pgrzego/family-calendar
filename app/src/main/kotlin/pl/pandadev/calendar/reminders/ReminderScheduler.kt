package pl.pandadev.calendar.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.Firing
import pl.pandadev.calendar.core.model.ReminderPlanner
import pl.pandadev.calendar.core.model.Reminders
import pl.pandadev.calendar.core.model.TimeRange
import pl.pandadev.calendar.core.model.toRange
import pl.pandadev.calendar.data.local.LocalStore

/**
 * Shows reminders when they're due (doc/architecture.md, Reminders). One alarm is set, for the
 * next reminder; when it goes off, [update] shows what's due and sets the alarm for the one after.
 * [update] also runs after every change to the events, this phone's reminders or its defaults,
 * and after a restart, an app update or a clock or time-zone change ([ReminderReceiver]).
 */
class ReminderScheduler(
    private val context: Context,
    private val store: LocalStore,
    private val clock: Clock,
    private val zone: () -> ZoneId,
    private val notifier: ReminderNotifier,
) {
    private val alarms: AlarmManager = context.getSystemService(AlarmManager::class.java)
    private val mutex = Mutex()

    suspend fun update(): Unit = withContext(Dispatchers.IO) { mutex.withLock { updateLocked() } }

    private suspend fun updateLocked() {
        val now = clock.instant()
        val phoneZone = zone()
        // Reminders due within EARLY count as due now, in case the alarm comes a moment early.
        val until = now.plus(EARLY)
        val shownUntil = store.remindersShownUntil()
        // On the first run nothing counts as missed; after the clock was set back, start again from now.
        val from = when {
            shownUntil == null || shownUntil.isAfter(until) -> until
            else -> maxOf(shownUntil, now.minus(CATCH_UP))
        }

        val range = TimeRange(from.minus(LOAD_MARGIN), until.plus(LOOK_AHEAD).plus(LOAD_MARGIN))
        val events = store.observeEvents(range).first()
        val sets = store.observeReminderSets().first()
        val defaults = store.observeReminderDefaults().first()
        val remindersOf = { event: Event -> Reminders.effective(event, sets, defaults) }

        // Not LocalDate.ofInstant: Android has it only from 14 (API 34), and the app runs on 13.
        val today = now.atZone(phoneZone).toLocalDate()
        ReminderPlanner.firings(events, remindersOf, from, until, phoneZone)
            .filter { stillUseful(it, now, phoneZone) }
            .forEach { notifier.show(it, today, phoneZone) }
        store.setRemindersShownUntil(until)

        val next = ReminderPlanner.firings(events, remindersOf, until, until.plus(LOOK_AHEAD), phoneZone).firstOrNull()
        // With nothing in sight, check again later: new reminders come with changes, which run update().
        if (next != null) setAlarm(next.at, exact = true) else setAlarm(until.plus(LOOK_AHEAD), exact = false)
    }

    /** On time, or missed (phone off, alarm late) while the event hasn't ended yet. */
    private fun stillUseful(firing: Firing, now: Instant, zone: ZoneId): Boolean =
        !firing.at.isBefore(now.minus(ON_TIME)) || firing.occurrence.time.toRange(zone).end.isAfter(now)

    private fun setAlarm(at: Instant, exact: Boolean) {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_ALARM)
        val pending = PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val time = at.toEpochMilli()
        // Calendar apps get exact alarms with USE_EXACT_ALARM; inexact ones are a fallback.
        if (exact && alarms.canScheduleExactAlarms()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending)
                return
            } catch (e: SecurityException) {
                // The permission was withdrawn between the check and the call.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending)
    }

    companion object {
        const val ACTION_ALARM = "pl.pandadev.calendar.action.REMINDER_ALARM"

        private val EARLY: Duration = Duration.ofSeconds(30)

        /** Reminders missed for longer than this aren't shown any more. */
        private val CATCH_UP: Duration = Duration.ofDays(7)

        /** How far ahead the next reminder is looked for. */
        private val LOOK_AHEAD: Duration = Duration.ofDays(35)

        /** Events this far around the window can have reminders in it (up to 28 days before). */
        private val LOAD_MARGIN: Duration = Duration.ofDays(31)

        /** A reminder this late is still shown, even if its event has ended. */
        private val ON_TIME: Duration = Duration.ofMinutes(15)
    }
}
