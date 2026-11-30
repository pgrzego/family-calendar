package pl.pandadev.calendar.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import pl.pandadev.calendar.MainActivity
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.EventTime
import pl.pandadev.calendar.core.model.Firing
import pl.pandadev.calendar.core.model.Ids
import pl.pandadev.calendar.ui.common.Formats

/** The event, and for a repeating event the occurrence (its original start), that a notification opens. */
data class EventLink(val eventId: String, val occurrence: LocalDateTime?)

/**
 * Reminder notifications. On the lock screen they show only "Event reminder" unless the phone's
 * settings allow private content (SEC-PLT-9).
 */
class ReminderNotifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    /** Creates the channel, or renames it after a language change. */
    fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_reminders),
            NotificationManager.IMPORTANCE_HIGH,
        )
        channel.description = context.getString(R.string.notification_channel_reminders_description)
        channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        manager.createNotificationChannel(channel)
    }

    /** Shows [firing]'s reminder: title, when, and where. One notification per occurrence. */
    fun show(firing: Firing, today: LocalDate, zone: ZoneId) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val occurrence = firing.occurrence
        val event = occurrence.event
        val tag = tagOf(event.id, occurrence.originalStart)
        val text = listOfNotNull(whenText(occurrence.time, today, zone), event.location).joinToString(" · ")
        val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_reminder_public))
            .build()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(event.title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .setContentIntent(openIntent(EventLink(event.id, occurrence.originalStart), tag))
            .build()
        manager.notify(tag, NOTIFICATION_ID, notification)
    }

    /** "Today, 17:30 – 18:30", "Tomorrow, all day", "Thu, 3 Dec, 17:30", in the phone's zone. */
    private fun whenText(time: EventTime, today: LocalDate, zone: ZoneId): String {
        val locale = context.resources.configuration.locales[0]

        fun day(date: LocalDate): String = when (date) {
            today -> context.getString(R.string.agenda_today)
            today.plusDays(1) -> context.getString(R.string.notification_tomorrow)
            else -> Formats.day(date, locale)
        }

        return when (time) {
            is EventTime.AllDay -> context.getString(R.string.notification_all_day, day(time.startDate))
            is EventTime.Timed -> {
                val start = time.start.atZone(time.zone).withZoneSameInstant(zone).toLocalDateTime()
                val end = time.end.atZone(time.zone).withZoneSameInstant(zone).toLocalDateTime()
                val startDay = day(start.toLocalDate())
                if (end.toLocalDate() == start.toLocalDate() && end.isAfter(start)) {
                    val from = Formats.time(start.toLocalTime())
                    context.getString(R.string.notification_time_range, startDay, from, Formats.time(end.toLocalTime()))
                } else {
                    context.getString(R.string.notification_time, startDay, Formats.time(start.toLocalTime()))
                }
            }
        }
    }

    /** Opens the event; the request code keeps each notification's extras apart. */
    private fun openIntent(link: EventLink, tag: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(OPEN_FLAGS)
            .putExtra(EXTRA_EVENT, link.eventId)
            .putExtra(EXTRA_OCCURRENCE, link.occurrence?.toString())
        return PendingIntent.getActivity(
            context,
            tag.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        private const val CHANNEL_ID = "reminders"
        private const val NOTIFICATION_ID = 1
        private const val EXTRA_EVENT = "pl.pandadev.calendar.extra.EVENT"
        private const val EXTRA_OCCURRENCE = "pl.pandadev.calendar.extra.OCCURRENCE"

        /** Brings the running app forward (onNewIntent) instead of starting another copy. */
        private const val OPEN_FLAGS =
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP

        private fun tagOf(eventId: String, originalStart: LocalDateTime?): String = "$eventId/${originalStart ?: ""}"

        /**
         * The event a tapped notification opens, or null. The main activity is exported, so any
         * app could send these extras: they are checked, and they only choose which event to show.
         */
        fun linkFrom(intent: Intent): EventLink? {
            val eventId = intent.getStringExtra(EXTRA_EVENT)?.takeIf { Ids.isUuid(it) } ?: return null
            val occurrenceText = intent.getStringExtra(EXTRA_OCCURRENCE) ?: return EventLink(eventId, null)
            return try {
                EventLink(eventId, LocalDateTime.parse(occurrenceText))
            } catch (e: DateTimeParseException) {
                null
            }
        }
    }
}
