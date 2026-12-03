package pl.pandadev.calendar.ui.agenda

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
import pl.pandadev.calendar.ui.common.MemberFilter
import pl.pandadev.calendar.ui.common.currentLocale
import pl.pandadev.calendar.ui.common.memberLabel
import pl.pandadev.calendar.ui.containerViewModel
import pl.pandadev.calendar.ui.theme.LocalMemberColors

/**
 * The calendar (a week that opens into the month), the person filter and the week's events
 * grouped by day (design: "Agenda").
 */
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
    var monthOpen by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = monthOpen) { monthOpen = false }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state?.let { Formats.monthYear(it.selectedDay, locale) }.orEmpty()) },
                actions = {
                    IconButton(onClick = viewModel::showToday) {
                        Icon(painterResource(R.drawable.ic_today), stringResource(R.string.agenda_go_to_today))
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
                CalendarStrip(
                    state = current,
                    expanded = monthOpen,
                    locale = locale,
                    onExpandedChange = { monthOpen = it },
                    // Picking a day in the month folds back to its week.
                    onSelect = { day ->
                        viewModel.selectDay(day)
                        monthOpen = false
                    },
                    onPrevious = { if (monthOpen) viewModel.showPreviousMonth() else viewModel.showPreviousWeek() },
                    onNext = { if (monthOpen) viewModel.showNextMonth() else viewModel.showNextWeek() },
                )
                MemberFilter(current.family, current.memberFilter, viewModel::setMemberFilter)
                AgendaList(current, locale, onOpenEvent)
            }
        }
    }
}

/**
 * The selected day's events (design: "Agenda"), or "Nothing planned". The calendar above gives
 * the overview of the week or month.
 */
@Composable
private fun AgendaList(
    state: AgendaUiState,
    locale: Locale,
    onOpenEvent: (eventId: String, occurrence: LocalDateTime?) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 96.dp),
    ) {
        item(key = "day") { DayHeader(state.selectedDay, state.selectedDay == state.today, locale) }
        if (state.selectedItems.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = stringResource(R.string.agenda_empty_day),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        state.selectedItems.forEach { entry ->
            item(key = "event-${entry.eventId}-${entry.originalStart}") {
                AgendaRow(entry, state.family) { onOpenEvent(entry.eventId, entry.originalStart) }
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
