package pl.pandadev.calendar.ui.event

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.pandadev.calendar.core.model.CalendarKind
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.EntityType
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.IdGenerator
import pl.pandadev.calendar.core.model.Problem
import pl.pandadev.calendar.core.model.Reminder
import pl.pandadev.calendar.core.model.ReminderDefaults
import pl.pandadev.calendar.core.model.Reminders
import pl.pandadev.calendar.core.model.Series
import pl.pandadev.calendar.core.model.SeriesChange
import pl.pandadev.calendar.core.model.Validation
import pl.pandadev.calendar.core.model.movedTo
import pl.pandadev.calendar.core.model.startDateTime
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.data.local.SaveResult
import pl.pandadev.calendar.ui.common.FamilyState
import pl.pandadev.calendar.ui.common.observeFamily

enum class EditorMessage { NOT_FOUND, DELETED_ELSEWHERE, NO_CALENDAR }

/** Which occurrences of a repeating event a change applies to. */
enum class Scope { THIS, FOLLOWING, ALL }

enum class SeriesAction { SAVE, DELETE }

/** Asks which occurrences a change applies to. */
data class SeriesPrompt(
    val action: SeriesAction,
    /** False when the repeat itself changed: that can't apply to a single occurrence. */
    val allowThis: Boolean,
    /** The time changed: changed single occurrences in the affected part will be lost. */
    val warnExceptions: Boolean,
)

data class EditorUiState(
    val isNew: Boolean,
    val form: EventForm? = null,
    val family: FamilyState = FamilyState(),
    val problems: Set<Problem> = emptySet(),
    /** Problems are shown only after the first attempt to save. */
    val showErrors: Boolean = false,
    val message: EditorMessage? = null,
    /** An occurrence of a repeating event is being edited. */
    val isSeries: Boolean = false,
    val seriesPrompt: SeriesPrompt? = null,
    val saving: Boolean = false,
    /** Saved or deleted: the screen closes. */
    val finished: Boolean = false,
    /** This phone's default reminders. */
    val reminderDefaults: ReminderDefaults = ReminderDefaults(),
) {
    /** The reminders shown: the event's own on this phone, or the defaults that apply to it. */
    val reminders: List<Reminder>
        get() = form?.let { it.reminders ?: it.defaultReminders(reminderDefaults) }.orEmpty()
}

/** Creates an event on [date], or edits [eventId] (its occurrence at [occurrence] if it repeats). */
class EventEditorViewModel(
    private val store: LocalStore,
    ids: IdGenerator,
    private val clock: Clock,
    private val zone: () -> ZoneId,
    private val eventId: String?,
    private val date: LocalDate?,
    private val occurrence: LocalDateTime?,
) : ViewModel() {
    private val mutableState = MutableStateFlow(EditorUiState(isNew = eventId == null))
    val state: StateFlow<EditorUiState> = mutableState.asStateFlow()

    /** Id for a new event, a new override or the second half of a split series. */
    private val newId: String = ids.newId()
    private var original: Event? = null
    private var initialForm: EventForm? = null
    private var calendarId: String? = null

    /** Original start of the occurrence being edited, when [original] repeats. */
    private var occurrenceStart: LocalDateTime? = null

    init {
        viewModelScope.launch {
            store.observeFamily().collect { family -> mutableState.update { it.copy(family = family) } }
        }
        viewModelScope.launch {
            store.observeReminderDefaults().collect { defaults ->
                mutableState.update { it.copy(reminderDefaults = defaults) }
            }
        }
        viewModelScope.launch { load() }
    }

    fun edit(change: (EventForm) -> EventForm) = mutableState.update { current ->
        val form = current.form ?: return@update current
        val updated = change(form)
        current.copy(form = updated, problems = problemsOf(updated))
    }

    /** Adds [reminder] to the shown ones; from then on the event has its own reminders on this phone. */
    fun addReminder(reminder: Reminder) = editReminders { (it + reminder).distinct() }

    fun removeReminder(reminder: Reminder) = editReminders { it - reminder }

    private fun editReminders(change: (List<Reminder>) -> List<Reminder>) {
        val shown = mutableState.value.reminders
        edit { it.copy(reminders = change(shown).sortedWith(REMINDER_ORDER)) }
    }

    fun save() {
        val current = mutableState.value
        val form = current.form ?: return
        if (current.saving) return
        val calendar = calendarId
        if (calendar == null) {
            mutableState.update { it.copy(message = EditorMessage.NO_CALENDAR) }
            return
        }
        val event = form.toEvent(original, newId, calendar)
        val problems = Validation.problems(event).toSet()
        if (problems.isNotEmpty()) {
            mutableState.update { it.copy(showErrors = true, problems = problems) }
            return
        }
        val series = original
        val start = occurrenceStart
        val initial = initialForm
        val remindersChanged = form.reminders != initial?.reminders
        when {
            series == null || start == null -> commit {
                val result = store.save(event)
                if (result.isSaved()) saveReminders(event, form, remindersChanged) ?: result else result
            }
            // Reminders apply to every occurrence, so changing only them needs no choice.
            form.withoutReminders() == initial?.withoutReminders() ->
                if (remindersChanged) {
                    commit { saveReminders(series, form, changed = true) ?: SaveResult.Saved }
                } else {
                    mutableState.update { it.copy(finished = true) }
                }
            else -> {
                val repeatChanged =
                    initial == null || form.repeat != initial.repeat || form.customRule != initial.customRule
                val prompt = SeriesPrompt(
                    action = SeriesAction.SAVE,
                    allowThis = !repeatChanged,
                    warnExceptions = event.time != series.time.movedTo(start),
                )
                mutableState.update { it.copy(seriesPrompt = prompt) }
            }
        }
    }

    fun delete() {
        val event = original ?: return
        val seriesId = event.seriesId
        val overriddenStart = event.originalStart
        when {
            occurrenceStart != null -> mutableState.update {
                it.copy(seriesPrompt = SeriesPrompt(SeriesAction.DELETE, allowThis = true, warnExceptions = false))
            }
            // A changed single occurrence: cancel that occurrence in its series as well.
            seriesId != null && overriddenStart != null -> commit {
                val series = store.get(EntityKind.EVENT, seriesId)
                if (series == null || series.deleted) {
                    store.delete(EntityType.EVENT, event.id)
                } else {
                    applyChange(Series.deleteOne(series, overriddenStart, event))
                }
            }
            else -> commit { store.delete(EntityType.EVENT, event.id) }
        }
    }

    fun dismissSeriesPrompt() = mutableState.update { it.copy(seriesPrompt = null) }

    fun chooseScope(scope: Scope) {
        val current = mutableState.value
        val prompt = current.seriesPrompt ?: return
        val series = original ?: return
        val start = occurrenceStart ?: return
        val form = current.form ?: return
        val calendar = calendarId ?: series.calendarId
        val remindersChanged = form.reminders != initialForm?.reminders
        mutableState.update { it.copy(seriesPrompt = null) }
        commit {
            val overrides = store.overrides(series.id)
            val change = when (prompt.action) {
                SeriesAction.SAVE -> {
                    val edited = form.toEvent(series, newId, calendar)
                    when (scope) {
                        Scope.THIS -> Series.editOne(series, start, edited, newId)
                        Scope.FOLLOWING -> Series.editFollowing(series, start, edited, overrides, newId)
                        Scope.ALL -> Series.editAll(series, start, edited, overrides)
                    }
                }
                SeriesAction.DELETE -> when (scope) {
                    Scope.THIS -> Series.deleteOne(series, start, existingOverride = null)
                    Scope.FOLLOWING -> Series.deleteFollowing(series, start, overrides)
                    Scope.ALL -> Series.deleteAll(series)
                }
            }
            val result = applyChange(change)
            // The edited occurrence is now the new override or series, or still the series. A
            // changed occurrence follows its series' reminders; a split-off series needs its own.
            val target = change.save.firstOrNull { it.id == newId } ?: change.save.firstOrNull { it.id == series.id }
            if (prompt.action == SeriesAction.SAVE && target != null && result.isSaved()) {
                saveReminders(target, form, remindersChanged || scope == Scope.FOLLOWING) ?: result
            } else {
                result
            }
        }
    }

    /**
     * Stores the form's reminders for [target] if [changed]: its own set, or none so that the
     * defaults apply. Returns a problem, or null when done.
     */
    private suspend fun saveReminders(target: Event, form: EventForm, changed: Boolean): SaveResult? {
        if (!changed) return null
        val reminders = form.reminders
        if (reminders == null) {
            store.clearReminders(target.id)
            return null
        }
        return store.setReminders(target, reminders).takeIf { it is SaveResult.Invalid }
    }

    private fun SaveResult.isSaved(): Boolean = this == SaveResult.Saved || this == SaveResult.Unchanged

    private fun EventForm.withoutReminders(): EventForm = copy(reminders = null)

    private suspend fun applyChange(change: SeriesChange): SaveResult =
        store.saveAll(change.save, deleteEventIds = change.deleteIds)

    /** Runs a store operation and turns its result into screen state. */
    private fun commit(operation: suspend () -> SaveResult) {
        mutableState.update { it.copy(saving = true) }
        viewModelScope.launch {
            val result = operation()
            mutableState.update {
                when (result) {
                    SaveResult.Saved, SaveResult.Unchanged, SaveResult.NotFound ->
                        it.copy(saving = false, finished = true)
                    SaveResult.Deleted -> it.copy(saving = false, message = EditorMessage.DELETED_ELSEWHERE)
                    is SaveResult.Invalid ->
                        it.copy(saving = false, showErrors = true, problems = result.problems.toSet())
                }
            }
        }
    }

    private suspend fun load() {
        val calendars = store.observeAll(EntityKind.CALENDAR).first()
        val loaded = eventId?.let { store.get(EntityKind.EVENT, it) }
        original = loaded
        calendarId = loaded?.calendarId ?: calendars.firstOrNull { it.kind == CalendarKind.FAMILY }?.id
        if (loaded?.recurrence != null) occurrenceStart = occurrence ?: loaded.time.startDateTime()
        val form = when {
            eventId == null -> {
                val now = ZonedDateTime.now(clock.withZone(zone()))
                EventForm.new(date ?: now.toLocalDate(), now, store.observeMyMemberId().first())
            }
            loaded == null || loaded.deleted -> null
            else -> EventForm.from(loaded, zone(), occurrenceStart).copy(reminders = ownReminders(loaded))
        }
        initialForm = form
        mutableState.update {
            if (form == null) {
                it.copy(message = EditorMessage.NOT_FOUND)
            } else {
                it.copy(form = form, problems = problemsOf(form), isSeries = occurrenceStart != null)
            }
        }
    }

    /** This phone's reminders for [event] (or its series); null while it follows the defaults. */
    private suspend fun ownReminders(event: Event): List<Reminder>? =
        Reminders.ownSet(event, store.observeReminderSets().first())

    private fun problemsOf(form: EventForm): Set<Problem> =
        Validation.problems(form.toEvent(original, newId, calendarId.orEmpty())).toSet()
}
