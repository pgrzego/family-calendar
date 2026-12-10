package pl.pandadev.calendar.ui.event

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.Limits
import pl.pandadev.calendar.core.model.Problem
import pl.pandadev.calendar.core.model.Reminder
import pl.pandadev.calendar.ui.common.Formats
import pl.pandadev.calendar.ui.common.MemberAvatar
import pl.pandadev.calendar.ui.common.currentLocale
import pl.pandadev.calendar.ui.common.memberLabel
import pl.pandadev.calendar.ui.common.openInMaps
import pl.pandadev.calendar.ui.common.problemText
import pl.pandadev.calendar.ui.containerViewModel

private enum class Picker { START_DATE, START_TIME, END_DATE, END_TIME }

private const val MILLIS_PER_DAY = 86_400_000L

/** Create or edit an event (design: "New event"). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventEditorScreen(eventId: String?, date: LocalDate?, occurrence: LocalDateTime?, onDone: () -> Unit) {
    val viewModel = containerViewModel {
        EventEditorViewModel(it.localStore, it.ids, it.clock, it::zone, eventId, date, occurrence)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val locale = currentLocale()
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var editingRepeat by rememberSaveable { mutableStateOf(false) }
    var addingReminder by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.finished) {
        if (state.finished) onDone()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.editor_close))
                    }
                },
                title = {
                    Text(stringResource(if (state.isNew) R.string.action_new_event else R.string.editor_edit_title))
                },
                actions = {
                    if (!state.isNew && state.form != null && state.message == null) {
                        // For a repeating event, the choice of occurrences is the confirmation.
                        IconButton(
                            onClick = {
                                if (state.isSeries) {
                                    viewModel.delete()
                                } else {
                                    confirmDelete = true
                                }
                            },
                        ) {
                            Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.editor_delete))
                        }
                    }
                    TextButton(
                        onClick = viewModel::save,
                        enabled = state.form != null && state.message == null && !state.saving,
                    ) {
                        Text(stringResource(R.string.editor_save))
                    }
                },
            )
        },
    ) { padding ->
        val form = state.form
        val message = state.message
        val contentModifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
        when {
            message != null -> MessageBox(message, contentModifier)
            form != null -> EditorFields(
                form = form,
                state = state,
                locale = locale,
                onEdit = viewModel::edit,
                onPick = { picker = it },
                onEditRepeat = { editingRepeat = true },
                onAddReminder = { addingReminder = true },
                onRemoveReminder = viewModel::removeReminder,
                modifier = contentModifier,
            )
        }
    }

    val form = state.form
    when (picker) {
        null -> Unit
        Picker.START_DATE, Picker.END_DATE -> if (form != null) {
            val isStart = picker == Picker.START_DATE
            DatePickerFor(
                initial = if (isStart) form.startDate else form.endDate,
                onPick = { day -> viewModel.edit { if (isStart) it.withStartDate(day) else it.withEndDate(day) } },
                onDismiss = { picker = null },
            )
        }
        Picker.START_TIME, Picker.END_TIME -> if (form != null) {
            val isStart = picker == Picker.START_TIME
            TimePickerFor(
                initial = if (isStart) form.startTime else form.endTime,
                onPick = { time -> viewModel.edit { if (isStart) it.withStartTime(time) else it.withEndTime(time) } },
                onDismiss = { picker = null },
            )
        }
    }

    if (editingRepeat && form != null) {
        RepeatDialog(
            initial = form.repeat,
            start = form.startDate,
            locale = locale,
            onPick = { repeat ->
                viewModel.edit { it.withRepeat(repeat) }
                editingRepeat = false
            },
            onDismiss = { editingRepeat = false },
        )
    }

    if (addingReminder && form != null) {
        val shown = state.reminders
        ReminderDialog(
            title = stringResource(R.string.reminder_add),
            options = (if (form.allDay) ALL_DAY_REMINDERS else TIMED_REMINDERS).filterNot { it in shown },
            selected = null,
            allowNone = false,
            onPick = { reminder ->
                if (reminder != null) viewModel.addReminder(reminder)
                addingReminder = false
            },
            onDismiss = { addingReminder = false },
        )
    }

    state.seriesPrompt?.let { prompt ->
        ScopeDialog(prompt = prompt, onPick = viewModel::chooseScope, onDismiss = viewModel::dismissSeriesPrompt)
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.editor_delete_question)) },
            text = { Text(stringResource(R.string.editor_delete_explanation)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete()
                }) {
                    Text(stringResource(R.string.editor_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.editor_cancel)) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorFields(
    form: EventForm,
    state: EditorUiState,
    locale: Locale,
    onEdit: ((EventForm) -> EventForm) -> Unit,
    onPick: (Picker) -> Unit,
    onEditRepeat: () -> Unit,
    onAddReminder: () -> Unit,
    onRemoveReminder: (Reminder) -> Unit,
    modifier: Modifier,
) {
    fun shown(vararg problems: Problem): Problem? =
        if (state.showErrors) problems.firstOrNull { it in state.problems } else null

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val titleProblem = shown(Problem.TITLE_BLANK, Problem.TITLE_TOO_LONG)
        OutlinedTextField(
            value = form.title,
            onValueChange = { value -> onEdit { it.copy(title = value) } },
            label = { Text(stringResource(R.string.editor_title)) },
            isError = titleProblem != null,
            supportingText = supporting(titleProblem),
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )

        Text(stringResource(R.string.editor_who), style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(
                selected = form.everyone,
                onClick = { onEdit { it.withEveryone() } },
                label = { Text(stringResource(R.string.member_everyone)) },
            )
            state.family.members.forEach { member ->
                FilterChip(
                    selected = !form.everyone && member.id in form.memberIds,
                    onClick = { onEdit { it.toggleMember(member.id) } },
                    label = { Text(memberLabel(member, state.family.myMemberId)) },
                    leadingIcon = { MemberAvatar(member, size = 18.dp) },
                )
            }
        }
        shown(Problem.NO_MEMBERS)?.let { ErrorText(problemText(it)) }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FieldIcon(R.drawable.ic_schedule)
            Text(
                text = stringResource(R.string.all_day),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = form.allDay, onCheckedChange = { on -> onEdit { it.withAllDay(on) } })
        }
        DateTimeRow(
            label = R.string.editor_starts,
            date = form.startDate,
            time = form.startTime.takeUnless { form.allDay },
            locale = locale,
            onDate = { onPick(Picker.START_DATE) },
            onTime = { onPick(Picker.START_TIME) },
        )
        DateTimeRow(
            label = R.string.editor_ends,
            date = form.endDate,
            time = form.endTime.takeUnless { form.allDay },
            locale = locale,
            onDate = { onPick(Picker.END_DATE) },
            onTime = { onPick(Picker.END_TIME) },
        )
        shown(Problem.END_NOT_AFTER_START, Problem.DATE_OUT_OF_RANGE)?.let { ErrorText(problemText(it)) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onEditRepeat)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FieldIcon(R.drawable.ic_repeat)
            Text(repeatSummary(form, locale), style = MaterialTheme.typography.bodyLarge)
        }
        shown(Problem.RECURRENCE_INVALID)?.let { ErrorText(problemText(it)) }

        val locationProblem = shown(Problem.LOCATION_TOO_LONG)
        val context = LocalContext.current
        val openInMapsLabel = stringResource(R.string.editor_open_in_maps)
        OutlinedTextField(
            value = form.location,
            onValueChange = { value -> onEdit { it.copy(location = value) } },
            label = { Text(stringResource(R.string.editor_location)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_location), contentDescription = null) },
            // Asks which map app to use, every time (SEC-PLT-10).
            trailingIcon = if (form.location.isBlank()) {
                null
            } else {
                {
                    IconButton(onClick = { openInMaps(context, form.location, openInMapsLabel) }) {
                        Icon(painterResource(R.drawable.ic_map), contentDescription = openInMapsLabel)
                    }
                }
            },
            isError = locationProblem != null,
            supportingText = supporting(locationProblem),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        RemindersField(
            reminders = state.reminders,
            fromDefaults = form.reminders == null,
            onAdd = onAddReminder,
            onRemove = onRemoveReminder,
        )
        shown(Problem.TOO_MANY_REMINDERS, Problem.REMINDER_INVALID)?.let { ErrorText(problemText(it)) }

        val notesProblem = shown(Problem.NOTES_TOO_LONG)
        OutlinedTextField(
            value = form.notes,
            onValueChange = { value -> onEdit { it.copy(notes = value) } },
            label = { Text(stringResource(R.string.editor_notes)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_notes), contentDescription = null) },
            isError = notesProblem != null,
            supportingText = supporting(notesProblem),
            minLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun supporting(problem: Problem?): (@Composable () -> Unit)? =
    if (problem != null) {
        { Text(problemText(problem)) }
    } else {
        null
    }

@Composable
private fun DateTimeRow(
    @StringRes label: Int,
    date: LocalDate,
    time: LocalTime?,
    locale: Locale,
    onDate: () -> Unit,
    onTime: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(96.dp))
        TextButton(onClick = onDate) { Text(Formats.date(date, locale)) }
        Spacer(Modifier.weight(1f))
        if (time != null) {
            TextButton(onClick = onTime) { Text(Formats.time(time)) }
        }
    }
}

/** This phone's reminders for the event (design: "New event"), up to five. */
@Composable
private fun RemindersField(
    reminders: List<Reminder>,
    fromDefaults: Boolean,
    onAdd: () -> Unit,
    onRemove: (Reminder) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FieldIcon(R.drawable.ic_notification)
            Text(stringResource(R.string.reminders_title), style = MaterialTheme.typography.bodyLarge)
        }
        reminders.forEach { reminder ->
            Row(Modifier.fillMaxWidth().padding(start = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(reminderText(reminder), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { onRemove(reminder) }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.reminder_remove))
                }
            }
        }
        if (reminders.size < Limits.REMINDERS_MAX) {
            TextButton(onClick = onAdd, modifier = Modifier.padding(start = 24.dp)) {
                Text(stringResource(R.string.reminder_add))
            }
        }
        val hint = when {
            fromDefaults && reminders.isNotEmpty() -> R.string.reminders_hint_defaults
            else -> R.string.reminders_hint
        }
        Text(
            text = stringResource(hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 36.dp),
        )
    }
}

@Composable
private fun FieldIcon(@DrawableRes icon: Int) {
    Icon(
        painter = painterResource(icon),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(end = 12.dp),
    )
}

@Composable
private fun ErrorText(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun MessageBox(message: EditorMessage, modifier: Modifier) {
    val text = when (message) {
        EditorMessage.NOT_FOUND -> R.string.editor_not_found
        EditorMessage.DELETED_ELSEWHERE -> R.string.editor_deleted_elsewhere
        EditorMessage.NO_CALENDAR -> R.string.error_generic
    }
    Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(text),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DatePickerFor(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = initial.toEpochDay() * MILLIS_PER_DAY)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                pickerState.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(Math.floorDiv(it, MILLIS_PER_DAY))) }
                onDismiss()
            }) {
                Text(stringResource(R.string.editor_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) }
        },
    ) {
        DatePicker(state = pickerState)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerFor(initial: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val pickerState =
        rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onPick(LocalTime.of(pickerState.hour, pickerState.minute))
                onDismiss()
            }) {
                Text(stringResource(R.string.editor_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) }
        },
        text = { TimePicker(state = pickerState) },
    )
}
