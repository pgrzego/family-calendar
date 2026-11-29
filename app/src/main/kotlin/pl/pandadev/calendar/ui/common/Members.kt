package pl.pandadev.calendar.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.Member
import pl.pandadev.calendar.ui.theme.LocalMemberColors

/** Round avatar with the member's initial, in the member's color. */
@Composable
fun MemberAvatar(member: Member, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    val colors = LocalMemberColors.current.forSlot(member.colorSlot)
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(colors.accent),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = initialOf(member.name), color = colors.onAccent, style = MaterialTheme.typography.labelSmall)
    }
}

/** "Me" for the member who uses this phone, otherwise the name. */
@Composable
@ReadOnlyComposable
fun memberLabel(member: Member, myMemberId: String?): String =
    if (member.id == myMemberId) stringResource(R.string.member_me) else member.name

fun initialOf(name: String): String = name.trim().firstOrNull()?.uppercase() ?: "?"
