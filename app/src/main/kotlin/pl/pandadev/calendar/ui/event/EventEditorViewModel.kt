package pl.pandadev.calendar.ui.event

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Clock
import java.time.LocalDate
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
import pl.pandadev.calendar.core.model.Validation
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.data.local.SaveResult
import pl.pandadev.calendar.ui.common.FamilyState
import pl.pandadev.calendar.ui.common.observeFamily

enum class EditorMessage { NOT_FOUND, DELETED_ELSEWHERE, NO_CALENDAR }

data class EditorUiState(
    val isNew: Boolean,
    val form: EventForm? = null,
    val family: FamilyState = FamilyState(),
    val problems: Set<Problem> = emptySet(),
    /** Problems are shown only after the first attempt to save. */
    val showErrors: Boolean = false,
    val message: EditorMessage? = null,
    val saving: Boolean = false,
    /** Saved or deleted: the screen closes. */
    val finished: Boolean = false,
)

/** Creates an event on [date], or edits [eventId]. */
class EventEditorViewModel(
    private val store: LocalStore,
    ids: IdGenerator,
    private val clock: Clock,
    private val zone: () -> ZoneId,
    private val eventId: String?,
    private val date: LocalDate?,
) : ViewModel() {
    private val mutableState = MutableStateFlow(EditorUiState(isNew = eventId == null))
    val state: StateFlow<EditorUiState> = mutableState.asStateFlow()

    private val newId: String = ids.newId()
    private var original: Event? = null
    private var calendarId: String? = null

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
        mutableState.update { it.copy(saving = true) }
        viewModelScope.launch {
            val result = store.save(event)
            mutableState.update {
                when (result) {
                    SaveResult.Saved, SaveResult.Unchanged -> it.copy(saving = false, finished = true)
                    SaveResult.Deleted -> it.copy(saving = false, message = EditorMessage.DELETED_ELSEWHERE)
                    SaveResult.NotFound -> it.copy(saving = false, message = EditorMessage.NOT_FOUND)
                    is SaveResult.Invalid ->
                        it.copy(saving = false, showErrors = true, problems = result.problems.toSet())
                }
            }
        }
    }

    fun delete() {
        val id = eventId ?: return
        viewModelScope.launch {
            store.delete(EntityType.EVENT, id)
            mutableState.update { it.copy(finished = true) }
        }
    }

    private suspend fun load() {
        val calendars = store.observeAll(EntityKind.CALENDAR).first()
        val loadedOriginal = eventId?.let { store.get(EntityKind.EVENT, it) }
        original = loadedOriginal
        calendarId = loadedOriginal?.calendarId ?: calendars.firstOrNull { it.kind == CalendarKind.FAMILY }?.id
        val form = when {
            eventId == null -> {
                val now = ZonedDateTime.now(clock.withZone(zone()))
                EventForm.new(date ?: now.toLocalDate(), now, store.observeMyMemberId().first())
            }
            loadedOriginal == null || loadedOriginal.deleted -> null
            else -> EventForm.from(loadedOriginal, zone())
        }
        mutableState.update {
            if (form == null) {
                it.copy(message = EditorMessage.NOT_FOUND)
            } else {
                it.copy(form = form, problems = problemsOf(form))
            }
        }
    }

    private fun problemsOf(form: EventForm): Set<Problem> =
        Validation.problems(form.toEvent(original, newId, calendarId.orEmpty())).toSet()
}
