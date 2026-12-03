package pl.pandadev.calendar.ui.common

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pl.pandadev.calendar.R

/**
 * "Show events for": All, or one person (design: "Agenda", "Month view"). Tapping the chosen
 * person again goes back to All.
 */
@Composable
fun MemberFilter(family: FamilyState, selected: String?, onSelect: (String?) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(stringResource(R.string.filter_all)) },
        )
        family.members.forEach { member ->
            FilterChip(
                selected = selected == member.id,
                onClick = { onSelect(if (selected == member.id) null else member.id) },
                label = { Text(memberLabel(member, family.myMemberId)) },
                leadingIcon = { MemberAvatar(member, size = 18.dp) },
            )
        }
    }
}

