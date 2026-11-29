package pl.pandadev.calendar.ui.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.Member
import pl.pandadev.calendar.data.local.LocalStore

/** The family members in display order, and which of them uses this phone. */
data class FamilyState(
    val members: List<Member> = emptyList(),
    val myMemberId: String? = null,
) {
    private val byId: Map<String, Member> = members.associateBy { it.id }

    fun member(id: String): Member? = byId[id]
}

fun LocalStore.observeFamily(): Flow<FamilyState> =
    combine(observeAll(EntityKind.MEMBER), observeMyMemberId()) { members, me ->
        FamilyState(members.sortedWith(compareBy<Member>({ it.sortOrder }, { it.name })), me)
    }
