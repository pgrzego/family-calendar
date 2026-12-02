package pl.pandadev.calendar.ui.agenda

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import pl.pandadev.calendar.R
import pl.pandadev.calendar.ui.common.FamilyState
import pl.pandadev.calendar.ui.common.Formats
import pl.pandadev.calendar.ui.common.MemberAvatar
import pl.pandadev.calendar.ui.common.currentLocale
import pl.pandadev.calendar.ui.common.memberLabel
import pl.pandadev.calendar.ui.containerViewModel
import pl.pandadev.calendar.ui.theme.LocalMemberColors

/** Week strip, member filter and the week's events grouped by day (design: "Agenda"). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgendaScreen(
    onOpenEvent: (eventId: String, occurrence: LocalDateTime?) -> Unit,
    onNewEvent: (LocalDate) -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    val viewModel = containerViewModel { AgendaViewModel(it.localStore, it.clock, it::zone) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val locale = currentLocale()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state?.let { Formats.monthYear(it.selectedDay, locale) }.orEmpty()) },
                actions = {
                    IconButton(onClick = viewModel::showPreviousWeek) {
                        Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.agenda_previous_week))
                    }
                    IconButton(onClick = viewModel::showToday) {
                        Icon(painterResource(R.drawable.ic_today), stringResource(R.string.agenda_go_to_today))
                    }
                    IconButton(onClick = viewModel::showNextWeek) {
                        Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.agenda_next_week))
                    }
                },
            )
        },
        bottomBar = bottomBar,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { state?.let { onNewEvent(it.selectedDay) } },
                icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                text = { Text(stringResource(R.string.action_new_event)) },
            )
        },
    ) { padding ->
        val current = state
        if (current != null) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                WeekStrip(current, locale, viewModel::selectDay)
                MemberFilter(current.family, current.memberFilter, viewModel::setMemberFilter)
                AgendaList(current, locale, onOpenEvent)
            }
        }
    }
}

/**
 * The week's days (design: "Agenda"). Today is a filled circle; the chosen day has a tinted
 * background. Dots under a day show whose events it has, in the people's colours, teal for
 * events for everyone.
 */
@Composable
private fun WeekStrip(state: AgendaUiState, locale: Locale, onSelect: (LocalDate) -> Unit) {
    val daysWithEvents = state.days.associateBy { it.date }
    val memberOrder = state.family.members.map { it.id }
    val memberColors = LocalMemberColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        for (offset in 0L until 7L) {
            val day = state.monday.plusDays(offset)
            val isSelected = day == state.selectedDay
            val isToday = day == state.today
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(MaterialTheme.shapes.large)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
                    )
                    .clickable(role = Role.Button) { onSelect(day) }
                    .padding(top = 6.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = Formats.weekday(day, locale),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isToday) FontWeight.SemiBold else null,
                    color = when {
                        isToday -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = day.dayOfMonth.toString(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isToday) FontWeight.SemiBold else null,
                        color = when {
                            isToday -> MaterialTheme.colorScheme.onPrimary
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
                // Always 6 dp high, so days with and without events line up.
                Row(
                    modifier = Modifier.padding(top = 4.dp).height(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    daysWithEvents[day]?.let { Agenda.dots(it, memberOrder) }.orEmpty().forEach { owner ->
                        val member = owner?.let { state.family.member(it) }
                        val color = member?.let { memberColors.forSlot(it.colorSlot).accent }
                            ?: MaterialTheme.colorScheme.primary
                        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
                    }
                }
            }
        }
    }
}

@Composable
private fun MemberFilter(family: FamilyState, selected: String?, onSelect: (String?) -> Unit) {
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

@Composable
private fun AgendaList(
    state: AgendaUiState,
    locale: Locale,
    onOpenEvent: (eventId: String, occurrence: LocalDateTime?) -> Unit,
) {
    if (state.days.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.agenda_empty_week),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val listState = rememberLazyListState()
    // Index of each day's header in the flattened list, to scroll to the selected day.
    val headerIndex = state.days.runningFold(0) { index, day -> index + 1 + day.items.size }
    LaunchedEffect(state.selectedDay, state.days) {
        val target = state.days.indexOfFirst { !it.date.isBefore(state.selectedDay) }
        if (target >= 0) listState.animateScrollToItem(headerIndex[target])
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 96.dp),
    ) {
        state.days.forEach { day ->
            item(key = "day-${day.date}") { DayHeader(day.date, day.date == state.today, locale) }
            day.items.forEach { entry ->
                item(key = "event-${day.date}-${entry.eventId}-${entry.originalStart}") {
                    AgendaRow(entry, state.family) { onOpenEvent(entry.eventId, entry.originalStart) }
                }
            }
        }
    }
}

@Composable
private fun DayHeader(date: LocalDate, isToday: Boolean, locale: Locale) {
    val day = Formats.day(date, locale)
    Text(
        text = if (isToday) stringResource(R.string.agenda_today) + " · " + day else day,
        style = MaterialTheme.typography.titleSmall,
        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun AgendaRow(item: AgendaItem, family: FamilyState, onClick: () -> Unit) {
    val people = if (item.everyone) family.members else item.memberIds.mapNotNull { family.member(it) }
    val accent = if (!item.everyone && people.size == 1) {
        LocalMemberColors.current.forSlot(people.first().colorSlot).accent
    } else {
        MaterialTheme.colorScheme.primary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(56.dp)) {
            if (item.allDay) {
                Text(stringResource(R.string.all_day), style = MaterialTheme.typography.labelMedium)
            } else {
                Text(item.start?.let { Formats.time(it) } ?: "…", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = item.end?.let { Formats.time(it) } ?: "…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box(
            Modifier
                .padding(end = 12.dp)
                .width(4.dp)
                .height(40.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accent),
        )
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.repeats) {
                    Icon(
                        painter = painterResource(R.drawable.ic_repeat),
                        contentDescription = stringResource(R.string.agenda_repeats),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp).size(16.dp),
                    )
                }
            }
            val who = if (item.everyone) {
                stringResource(R.string.member_everyone)
            } else {
                people.map { memberLabel(it, family.myMemberId) }.joinToString(", ")
            }
            val subtitle = listOfNotNull(who.ifEmpty { null }, item.location).joinToString(" · ")
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
            people.take(MAX_AVATARS).forEach { MemberAvatar(it) }
        }
    }
}

private const val MAX_AVATARS = 3
