package pl.pandadev.calendar.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.pandadev.calendar.core.model.Calendar
import pl.pandadev.calendar.core.model.CalendarKind
import pl.pandadev.calendar.core.model.Family
import pl.pandadev.calendar.core.model.IdGenerator
import pl.pandadev.calendar.core.model.Limits
import pl.pandadev.calendar.core.model.Member
import pl.pandadev.calendar.core.model.MemberKind
import pl.pandadev.calendar.core.model.Problem
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.data.local.SaveResult

data class SetupUiState(
    val familyName: String = "",
    val myName: String = "",
    val partnerName: String = "",
    val kidName: String = "",
    /** Problems are shown only after the first attempt to continue. */
    val showErrors: Boolean = false,
    val saving: Boolean = false,
) {
    val familyNameProblem: Problem? get() = nameProblem(familyName, Limits.FAMILY_NAME_MAX, required = false)
    val myNameProblem: Problem? get() = nameProblem(myName, Limits.MEMBER_NAME_MAX, required = true)
    val partnerNameProblem: Problem? get() = nameProblem(partnerName, Limits.MEMBER_NAME_MAX, required = false)
    val kidNameProblem: Problem? get() = nameProblem(kidName, Limits.MEMBER_NAME_MAX, required = false)

    val isValid: Boolean
        get() = listOf(familyNameProblem, myNameProblem, partnerNameProblem, kidNameProblem).all { it == null }
}

private fun nameProblem(name: String, max: Int, required: Boolean): Problem? {
    val trimmed = name.trim()
    return when {
        trimmed.isEmpty() -> if (required) Problem.NAME_BLANK else null
        trimmed.codePointCount(0, trimmed.length) > max -> Problem.NAME_TOO_LONG
        else -> null
    }
}

/** First launch: creates the family, its calendar and the members (a 2+1 family to start with). */
class SetupViewModel(
    private val store: LocalStore,
    private val ids: IdGenerator,
) : ViewModel() {
    private val mutableState = MutableStateFlow(SetupUiState())
    val state: StateFlow<SetupUiState> = mutableState.asStateFlow()

    fun onFamilyNameChange(value: String) = mutableState.update { it.copy(familyName = value) }

    fun onMyNameChange(value: String) = mutableState.update { it.copy(myName = value) }

    fun onPartnerNameChange(value: String) = mutableState.update { it.copy(partnerName = value) }

    fun onKidNameChange(value: String) = mutableState.update { it.copy(kidName = value) }

    /** [defaultFamilyName] and [calendarName] come from string resources, in the phone's language. */
    fun create(defaultFamilyName: String, calendarName: String) {
        val current = mutableState.value
        if (current.saving) return
        if (!current.isValid) {
            mutableState.update { it.copy(showErrors = true) }
            return
        }
        mutableState.update { it.copy(saving = true) }
        viewModelScope.launch {
            val me = Member(ids.newId(), current.myName.trim(), MemberKind.ADULT, colorSlot = 0, sortOrder = 0)
            val others = listOfNotNull(
                current.partnerName.trim().ifEmpty { null }?.let {
                    Member(ids.newId(), it, MemberKind.ADULT, colorSlot = 1, sortOrder = 1)
                },
                current.kidName.trim().ifEmpty { null }?.let {
                    Member(ids.newId(), it, MemberKind.CHILD, colorSlot = 2, sortOrder = 2)
                },
            )
            val family = Family(ids.newId(), current.familyName.trim().ifEmpty { defaultFamilyName })
            val calendar = Calendar(ids.newId(), calendarName, CalendarKind.FAMILY)
            val result = store.saveAll(listOf(family, calendar, me) + others, myMemberId = me.id)
            // On success the app switches to the main screens by itself (AppViewModel).
            if (result != SaveResult.Saved) mutableState.update { it.copy(saving = false, showErrors = true) }
        }
    }
}
