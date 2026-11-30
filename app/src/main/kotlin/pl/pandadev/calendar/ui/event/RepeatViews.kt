package pl.pandadev.calendar.ui.event

import androidx.annotation.PluralsRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.Frequency
import pl.pandadev.calendar.ui.common.Formats

private const val DEFAULT_COUNT = 10
private const val DEFAULT_END_MONTHS = 3L

/** "Every week on Thursday, until 25 Feb 2027". */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun repeatSummary(form: EventForm, locale: Locale): String {
    if (form.customRule != null) return stringResource(R.string.repeat_custom)
    val repeat = form.repeat ?: return stringResource(R.string.repeat_none)
    val start = form.startDate
    val n = repeat.interval
    val base = when (repeat.frequency) {
        Frequency.DAILY -> pluralStringResource(R.plurals.repeat_daily, n, n)
        Frequency.WEEKLY -> {
            val days = repeat.weekdaysFor(start).sorted()
            val names = if (days.size == 1) {
                Formats.weekdayFull(days.first(), locale)
            } else {
                days.joinToString(", ") { Formats.weekday(it, locale) }
            }
            pluralStringResource(R.plurals.repeat_weekly, n, n, names)
        }
        Frequency.MONTHLY -> if (repeat.monthlyByWeekday) {
            val weekday = Formats.weekdayFull(start.dayOfWeek, locale)
            pluralStringResource(R.plurals.repeat_monthly_weekday, n, n, ordinalText(start), weekday)
        } else {
            pluralStringResource(R.plurals.repeat_monthly_day, n, n, start.dayOfMonth)
        }
        Frequency.YEARLY -> pluralStringResource(R.plurals.repeat_yearly, n, n, Formats.dayAndMonth(start, locale))
    }
    return when (val end = repeat.end) {
        RepeatEnd.Never -> base
        is RepeatEnd.OnDate -> stringResource(R.string.repeat_until, base, Formats.date(end.date, locale))
        is RepeatEnd.After -> pluralStringResource(R.plurals.repeat_count, end.count, base, end.count)
    }
}

/** "second", "last"; in Polish "2.", "ost.". */
@Composable
private fun ordinalText(date: LocalDate): String {
    val ordinal = Repeat.weekdayOrdinal(date)
    return stringArrayResource(R.array.repeat_ordinals)[if (ordinal < 0) LAST_ORDINAL_INDEX else ordinal - 1]
}

private const val LAST_ORDINAL_INDEX = 4

/** Choose how an event repeats. [initial] null means it doesn't repeat (yet). */
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun RepeatDialog(
    initial: Repeat?,
    start: LocalDate,
    locale: Locale,
    onPick: (Repeat?) -> Unit,
    onDismiss: () -> Unit,
) {
    var frequency by remember { mutableStateOf(initial?.frequency) }
    var draft by remember { mutableStateOf(initial ?: Repeat(Frequency.WEEKLY)) }
    var pickingEndDate by remember { mutableStateOf(false) }
    val endDate = (draft.end as? RepeatEnd.OnDate)?.date
    val count = (draft.end as? RepeatEnd.After)?.count

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.repeat_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FREQUENCY_OPTIONS.forEach { (value, label) ->
                    ChoiceRow(selected = frequency == value, text = stringResource(label)) { frequency = value }
                }
                val chosen = frequency
                if (chosen != null) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Stepper(
                        prefix = stringResource(R.string.repeat_every),
                        value = draft.interval,
                        range = 1..Repeat.MAX_INTERVAL,
                        unit = pluralStringResource(unitOf(chosen), draft.interval),
                        onChange = { draft = draft.copy(interval = it) },
                    )
                    when (chosen) {
                        Frequency.WEEKLY -> FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            DayOfWeek.entries.forEach { day ->
                                FilterChip(
                                    selected = day in draft.weekdaysFor(start),
                                    onClick = { draft = draft.toggleWeekday(day, start) },
                                    label = { Text(Formats.weekday(day, locale)) },
                                )
                            }
                        }
                        Frequency.MONTHLY -> {
                            val onDay = stringResource(R.string.repeat_on_day, start.dayOfMonth)
                            ChoiceRow(!draft.monthlyByWeekday, onDay) { draft = draft.copy(monthlyByWeekday = false) }
                            val weekday = Formats.weekdayFull(start.dayOfWeek, locale)
                            val onWeekday = stringResource(R.string.repeat_on_weekday, ordinalText(start), weekday)
                            ChoiceRow(draft.monthlyByWeekday, onWeekday) { draft = draft.copy(monthlyByWeekday = true) }
                        }
                        Frequency.DAILY, Frequency.YEARLY -> Unit
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text(stringResource(R.string.repeat_ends), style = MaterialTheme.typography.labelLarge)
                    ChoiceRow(draft.end == RepeatEnd.Never, stringResource(R.string.repeat_never)) {
                        draft = draft.copy(end = RepeatEnd.Never)
                    }
                    val shownEnd = endDate ?: start.plusMonths(DEFAULT_END_MONTHS)
                    val onDate = stringResource(R.string.repeat_on_date, Formats.date(shownEnd, locale))
                    ChoiceRow(endDate != null, onDate) { pickingEndDate = true }
                    ChoiceRow(count != null, stringResource(R.string.repeat_after)) {
                        if (count == null) draft = draft.copy(end = RepeatEnd.After(DEFAULT_COUNT))
                    }
                    if (count != null) {
                        Stepper(
                            prefix = null,
                            value = count,
                            range = 1..Repeat.MAX_COUNT,
                            unit = pluralStringResource(R.plurals.repeat_unit_times, count),
                            onChange = { draft = draft.copy(end = RepeatEnd.After(it)) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(frequency?.let { draft.copy(frequency = it) }) }) {
                Text(stringResource(R.string.editor_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) }
        },
    )

    if (pickingEndDate) {
        DatePickerFor(
            initial = endDate ?: start.plusMonths(DEFAULT_END_MONTHS),
            onPick = { draft = draft.copy(end = RepeatEnd.OnDate(it)) },
            onDismiss = { pickingEndDate = false },
        )
    }
}

/** Which occurrences of a repeating event a save or delete applies to. */
@Composable
fun ScopeDialog(prompt: SeriesPrompt, onPick: (Scope) -> Unit, onDismiss: () -> Unit) {
    val options = buildList {
        if (prompt.allowThis) add(Scope.THIS to R.string.scope_this)
        add(Scope.FOLLOWING to R.string.scope_following)
        add(Scope.ALL to R.string.scope_all)
    }
    var selected by remember { mutableStateOf(options.first().first) }
    val saving = prompt.action == SeriesAction.SAVE
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (saving) R.string.scope_title_save else R.string.scope_title_delete)) },
        text = {
            Column {
                options.forEach { (scope, label) ->
                    ChoiceRow(selected == scope, stringResource(label)) { selected = scope }
                }
                if (prompt.warnExceptions && selected != Scope.THIS) {
                    Text(
                        text = stringResource(R.string.scope_exceptions_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(selected) }) {
                Text(stringResource(if (saving) R.string.editor_save else R.string.editor_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) }
        },
    )
}

private val FREQUENCY_OPTIONS: List<Pair<Frequency?, Int>> = listOf(
    null to R.string.repeat_none,
    Frequency.DAILY to R.string.repeat_option_daily,
    Frequency.WEEKLY to R.string.repeat_option_weekly,
    Frequency.MONTHLY to R.string.repeat_option_monthly,
    Frequency.YEARLY to R.string.repeat_option_yearly,
)

@PluralsRes
private fun unitOf(frequency: Frequency): Int = when (frequency) {
    Frequency.DAILY -> R.plurals.repeat_unit_days
    Frequency.WEEKLY -> R.plurals.repeat_unit_weeks
    Frequency.MONTHLY -> R.plurals.repeat_unit_months
    Frequency.YEARLY -> R.plurals.repeat_unit_years
}

@Composable
internal fun ChoiceRow(selected: Boolean, text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text = text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun Stepper(prefix: String?, value: Int, range: IntRange, unit: String, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (prefix != null) Text(prefix, style = MaterialTheme.typography.bodyLarge)
        IconButton(onClick = { onChange(value - 1) }, enabled = value > range.first) {
            Icon(painterResource(R.drawable.ic_minus), stringResource(R.string.repeat_fewer))
        }
        Text(value.toString(), style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = { onChange(value + 1) }, enabled = value < range.last) {
            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.repeat_more))
        }
        Text(unit, style = MaterialTheme.typography.bodyLarge)
    }
}
