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
)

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
        viewModelScope.launch { load() }
    }

    fun edit(change: (EventForm) -> EventForm) = mutableState.update { current ->
        val form = current.form ?: return@update current
        val updated = change(form)
        current.copy(form = updated, problems = problemsOf(updated))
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
        when {
            series == null || start == null -> commit { store.save(event) }
            form == initialForm -> mutableState.update { it.copy(finished = true) }
            else -> {
                val initial = initialForm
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
            applyChange(change)
        }
    }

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
            else -> EventForm.from(loaded, zone(), occurrenceStart)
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

    private fun problemsOf(form: EventForm): Set<Problem> =
        Validation.problems(form.toEvent(original, newId, calendarId.orEmpty())).toSet()
}
