package pl.pandadev.calendar.ui.agenda

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import pl.pandadev.calendar.R
import pl.pandadev.calendar.ui.common.FamilyState
import pl.pandadev.calendar.ui.common.Formats
import pl.pandadev.calendar.ui.theme.LocalMemberColors

/** How far a finger must move before a drag counts as a swipe. */
private val SWIPE_DISTANCE = 48.dp

/**
 * The Agenda's calendar (design: "Agenda"): one week, which pulls down into the whole month and
 * back up, by dragging or by tapping the handle under it. Swiping sideways shows the previous or
 * next week, or month while open. Dots under a day show whose events it has. TalkBack users get
 * the same moves as actions.
 */
@Composable
fun CalendarStrip(
    state: AgendaUiState,
    expanded: Boolean,
    locale: Locale,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (LocalDate) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val threshold = with(LocalDensity.current) { SWIPE_DISTANCE.toPx() }
    val currentOnPrevious by rememberUpdatedState(onPrevious)
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnExpandedChange by rememberUpdatedState(onExpandedChange)
    val previousLabel = stringResource(if (expanded) R.string.month_previous else R.string.agenda_previous_week)
    val nextLabel = stringResource(if (expanded) R.string.month_next else R.string.agenda_next_week)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .pointerInput(Unit) {
                // One gesture: mostly sideways changes the week or month, mostly down or up opens or closes.
                var total = Offset.Zero
                detectDragGestures(
                    onDragStart = { total = Offset.Zero },
                    onDragEnd = {
                        val (dx, dy) = total
                        val sideways = abs(dx) > abs(dy)
                        when {
                            sideways && abs(dx) > threshold -> if (dx < 0) currentOnNext() else currentOnPrevious()
                            !sideways && abs(dy) > threshold -> currentOnExpandedChange(dy > 0)
                        }
                    },
                ) { change, amount ->
                    change.consume()
                    total += amount
                }
            }
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(previousLabel) {
                        onPrevious()
                        true
                    },
                    CustomAccessibilityAction(nextLabel) {
                        onNext()
                        true
                    },
                )
            },
    ) {
        if (expanded) {
            MonthView(state, locale, onSelect)
        } else {
            WeekRow(state, locale, onSelect)
        }
        Handle(expanded) { onExpandedChange(!expanded) }
    }
}

@Composable
private fun WeekRow(state: AgendaUiState, locale: Locale, onSelect: (LocalDate) -> Unit) {
    val daysWithEvents = state.days.associateBy { it.date }
    val memberOrder = state.family.members.map { it.id }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        DayOfWeek.entries.forEachIndexed { offset, _ ->
            val day = state.monday.plusDays(offset.toLong())
            DayCell(
                date = day,
                weekdayLabel = Formats.weekday(day, locale),
                isToday = day == state.today,
                isSelected = day == state.selectedDay,
                dimmed = false,
                dots = daysWithEvents[day]?.let { Agenda.dots(it, memberOrder) }.orEmpty(),
                family = state.family,
                numberSize = 36.dp,
                locale = locale,
                onClick = { onSelect(day) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MonthView(state: AgendaUiState, locale: Locale, onSelect: (LocalDate) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
            DayOfWeek.entries.forEach { day ->
                Text(
                    text = Formats.weekday(day, locale),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clearAndSetSemantics { },
                )
            }
        }
        state.cells.chunked(DayOfWeek.entries.size).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { cell ->
                    DayCell(
                        date = cell.date,
                        weekdayLabel = null,
                        isToday = cell.date == state.today,
                        isSelected = cell.date == state.selectedDay,
                        dimmed = !cell.inMonth,
                        dots = cell.dots,
                        family = state.family,
                        numberSize = 32.dp,
                        locale = locale,
                        onClick = { onSelect(cell.date) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/**
 * Today is a filled circle and the chosen day has a tinted background; days of the neighbouring
 * months are greyed.
 */
@Composable
private fun DayCell(
    date: LocalDate,
    weekdayLabel: String?,
    isToday: Boolean,
    isSelected: Boolean,
    dimmed: Boolean,
    dots: List<String?>,
    family: FamilyState,
    numberSize: Dp,
    locale: Locale,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val memberColors = LocalMemberColors.current
    val description = Formats.dayFull(date, locale)
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(if (isSelected) colors.surfaceContainerHigh else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                selected = isSelected
            }
            .padding(top = 4.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (weekdayLabel != null) {
            Text(
                text = weekdayLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isToday) FontWeight.SemiBold else null,
                color = if (isToday) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp).clearAndSetSemantics { },
            )
        }
        Box(
            modifier = Modifier
                .size(numberSize)
                .clip(CircleShape)
                .background(if (isToday) colors.primary else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isToday) FontWeight.SemiBold else null,
                color = when {
                    isToday -> colors.onPrimary
                    dimmed -> colors.outline
                    else -> colors.onSurface
                },
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
        // Always 6 dp high, so days with and without events line up.
        Row(Modifier.padding(top = 3.dp).height(6.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            dots.forEach { owner ->
                val member = owner?.let { family.member(it) }
                val color = member?.let { memberColors.forSlot(it.colorSlot).accent } ?: colors.primary
                Box(Modifier.size(6.dp).clip(CircleShape).background(color))
            }
        }
    }
}

@Composable
private fun Handle(expanded: Boolean, onToggle: () -> Unit) {
    val label = stringResource(if (expanded) R.string.agenda_show_week else R.string.agenda_show_month)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onToggle)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 32.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outlineVariant),
        )
    }
}
