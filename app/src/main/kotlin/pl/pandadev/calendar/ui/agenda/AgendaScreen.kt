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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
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
 * The calendar (a week that opens into the month), the person filter and the events of every
 * day, in step with the calendar (design: "Agenda").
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
                AgendaList(
                    state = current,
                    locale = locale,
                    onOpenEvent = onOpenEvent,
                    onTopDay = viewModel::selectFromList,
                    // Scrolling the list means reading it: fold the month to give it room.
                    onUserScroll = { monthOpen = false },
                )
            }
        }
    }
}

/**
 * Every day with events, under its date (design: "Agenda"), in step with the calendar: a day
 * picked there scrolls the list to it, or to the next day with events. Once the user scrolls the
 * list, the day at its top becomes the selected day ([onTopDay]).
 */
@Composable
private fun AgendaList(
    state: AgendaUiState,
    locale: Locale,
    onOpenEvent: (eventId: String, occurrence: LocalDateTime?) -> Unit,
    onTopDay: (LocalDate) -> Unit,
    onUserScroll: () -> Unit,
) {
    if (state.days.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.agenda_empty_day),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    // Starts at the selected day, so the first frame doesn't show the start of the loaded years.
    val listState = rememberLazyListState(Agenda.indexFor(state.days, state.selectedDay) ?: 0)
    // The calendar's last move the list has followed. Saved, so coming back from an event keeps its place.
    var followedRequest by rememberSaveable { mutableIntStateOf(NOT_YET) }
    // While the calendar scrolls the list, the rows passing by don't change the selection.
    var calendarScrolling by remember { mutableStateOf(false) }
    // From the user's first scroll until the calendar moves the list again.
    var userScrolled by remember { mutableStateOf(false) }
    val currentRequest by rememberUpdatedState(state.scrollRequest)
    val currentOnTopDay by rememberUpdatedState(onTopDay)
    val currentOnUserScroll by rememberUpdatedState(onUserScroll)

    // Calendar → list. Restarted when the days change, so a scroll under way aims at the right row.
    LaunchedEffect(state.scrollRequest, state.days) {
        if (state.scrollRequest == followedRequest) return@LaunchedEffect
        val index = Agenda.indexFor(state.days, state.selectedDay) ?: return@LaunchedEffect
        userScrolled = false
        calendarScrolling = true
        try {
            // The first view jumps; later moves are animated.
            if (followedRequest == NOT_YET) listState.scrollToItem(index) else listState.animateScrollToItem(index)
            followedRequest = state.scrollRequest
        } finally {
            calendarScrolling = false
        }
    }
    // List → calendar. Any scroll the calendar didn't start is the user's: a drag, a fling or TalkBack.
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress && !calendarScrolling }
            .filter { it }
            .collect {
                userScrolled = true
                // The user took over, so the calendar's last move is done, even if cut short.
                followedRequest = currentRequest
                currentOnUserScroll()
            }
    }
    LaunchedEffect(listState) {
        snapshotFlow { if (userScrolled) listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key else null }
            .filterIsInstance<Long>()
            .collect { currentOnTopDay(LocalDate.ofEpochDay(it)) }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 96.dp),
    ) {
        // One item per day, so the first visible item is the day at the top until its last event scrolls off.
        items(state.days, key = { it.date.toEpochDay() }) { day ->
            // Days before today are faded, so scrolling into the past shows at a glance.
            Column(if (day.date.isBefore(state.today)) Modifier.alpha(PAST_ALPHA) else Modifier) {
                DayHeader(day.date, day.date == state.today, locale)
                day.items.forEach { entry ->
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

/** How visible the days before today are in the list. */
private const val PAST_ALPHA = 0.6f

/** [AgendaList] hasn't scrolled to any selection yet. */
private const val NOT_YET = -1
