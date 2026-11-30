package pl.pandadev.calendar.ui.event

import androidx.annotation.PluralsRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import java.time.LocalTime
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.Reminder
import pl.pandadev.calendar.ui.common.Formats

private const val MINUTES_PER_HOUR = 60
private const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR
private const val DAYS_PER_WEEK = 7
private const val MINUTES_PER_WEEK = DAYS_PER_WEEK * MINUTES_PER_DAY
private val MORNING: LocalTime = LocalTime.of(9, 0)
private val EVENING: LocalTime = LocalTime.of(18, 0)

/** The choices for timed events. */
val TIMED_REMINDERS: List<Reminder> =
    listOf(0, 5, 10, 15, 30, 60, 120, MINUTES_PER_DAY, 2 * MINUTES_PER_DAY, MINUTES_PER_WEEK)
        .map { Reminder.MinutesBefore(it) }

/** The choices for all-day events. */
val ALL_DAY_REMINDERS: List<Reminder> = listOf(
    Reminder.DaysBefore(0, MORNING),
    Reminder.DaysBefore(1, MORNING),
    Reminder.DaysBefore(1, EVENING),
    Reminder.DaysBefore(2, MORNING),
    Reminder.DaysBefore(DAYS_PER_WEEK, MORNING),
)

/** Earliest first: "1 day before" comes before "30 min before". */
val REMINDER_ORDER: Comparator<Reminder> = compareByDescending { reminder ->
    when (reminder) {
        is Reminder.MinutesBefore -> reminder.minutes
        is Reminder.DaysBefore ->
            reminder.days * MINUTES_PER_DAY - (reminder.at.hour * MINUTES_PER_HOUR + reminder.at.minute)
    }
}

/** "30 min before", "2 hours before", "1 day before at 18:00", "On the day at 9:00". */
@Composable
fun reminderText(reminder: Reminder): String = when (reminder) {
    is Reminder.MinutesBefore -> {
        val minutes = reminder.minutes
        when {
            minutes == 0 -> stringResource(R.string.reminder_at_start)
            minutes % MINUTES_PER_WEEK == 0 -> plural(R.plurals.reminder_weeks_before, minutes / MINUTES_PER_WEEK)
            minutes % MINUTES_PER_DAY == 0 -> plural(R.plurals.reminder_days_before, minutes / MINUTES_PER_DAY)
            minutes % MINUTES_PER_HOUR == 0 -> plural(R.plurals.reminder_hours_before, minutes / MINUTES_PER_HOUR)
            else -> plural(R.plurals.reminder_minutes_before, minutes)
        }
    }
    is Reminder.DaysBefore -> {
        val at = Formats.time(reminder.at)
        val days = reminder.days
        when {
            days == 0 -> stringResource(R.string.reminder_on_the_day, at)
            days % DAYS_PER_WEEK == 0 ->
                pluralStringResource(R.plurals.reminder_weeks_before_at, days / DAYS_PER_WEEK, days / DAYS_PER_WEEK, at)
            else -> pluralStringResource(R.plurals.reminder_days_before_at, days, days, at)
        }
    }
}

@Composable
private fun plural(@PluralsRes id: Int, count: Int): String = pluralStringResource(id, count, count)

/**
 * Picks one reminder from [options]; a tap chooses. With [allowNone], "None" (null) is offered
 * too, for the defaults.
 */
@Composable
fun ReminderDialog(
    title: String,
    options: List<Reminder>,
    selected: Reminder?,
    allowNone: Boolean,
    onPick: (Reminder?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (allowNone) {
                    ChoiceRow(selected == null, stringResource(R.string.reminder_none)) { onPick(null) }
                }
                options.forEach { option ->
                    ChoiceRow(selected == option, reminderText(option)) { onPick(option) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}
