package pl.pandadev.calendar.core.model

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Entities to save and event ids to delete, applied together in one transaction. */
public data class SeriesChange(
    val save: List<Event>,
    val deleteIds: List<String> = emptyList(),
)

/**
 * Edits and deletions of repeating events (doc/data-model.md, Recurrence). Every function takes
 * the series, the original start of the chosen occurrence and, for edits, `edited`: the series
 * with the editor's fields applied, timed like that occurrence.
 *
 * When the time of the occurrence changes, exceptions of the affected part (cancelled dates and
 * changed single occurrences) are dropped, as their dates no longer match.
 */
public object Series {
    /** Change only this occurrence: an override event replaces it. */
    public fun editOne(series: Event, originalStart: LocalDateTime, edited: Event, overrideId: String): SeriesChange =
        SeriesChange(
            save = listOf(
                edited.copy(
                    id = overrideId,
                    recurrence = null,
                    seriesId = series.id,
                    originalStart = originalStart,
                    createdAt = Instant.EPOCH,
                    createdBy = "",
                ),
            ),
        )

    /** Change every occurrence. A changed time moves the whole series by the same amount. */
    public fun editAll(
        series: Event,
        originalStart: LocalDateTime,
        edited: Event,
        overrides: List<Event>,
    ): SeriesChange {
        val occurrence = series.time.movedTo(originalStart)
        val timeChanged = edited.time != occurrence
        val keepExceptions = !timeChanged && edited.recurrence != null
        val time = if (timeChanged) shifted(series.time, occurrence, edited.time) else series.time
        val recurrence = edited.recurrence?.copy(
            exDates = if (keepExceptions) series.recurrence?.exDates.orEmpty() else emptyList(),
        )
        return SeriesChange(
            save = listOf(edited.copy(id = series.id, time = time, recurrence = recurrence)),
            deleteIds = if (keepExceptions) emptyList() else overrides.map { it.id },
        )
    }

    /**
     * Change this and all later occurrences: the series ends just before this occurrence and a
     * new series starts with it. From the first occurrence this is the same as [editAll].
     */
    public fun editFollowing(
        series: Event,
        originalStart: LocalDateTime,
        edited: Event,
        overrides: List<Event>,
        newSeriesId: String,
    ): SeriesChange {
        val recurrence = series.recurrence
        val rule = recurrence?.let { RecurrenceRule.parse(it.rrule) }
        if (recurrence == null || rule == null || originalStart <= series.time.startDateTime()) {
            return editAll(series, originalStart, edited, overrides)
        }
        val timeChanged = edited.time != series.time.movedTo(originalStart)
        val later = overrides.filter { item -> item.originalStart?.let { it >= originalStart } == true }
        val newRecurrence = edited.recurrence?.let { edit ->
            val editedRule = RecurrenceRule.parse(edit.rrule)
            val remainingCount = rule.count?.let { it - countBefore(series, rule, originalStart) }
            val sameCount = editedRule?.count != null && editedRule.count == rule.count
            val rrule = if (editedRule != null && sameCount && remainingCount != null) {
                editedRule.copy(count = remainingCount.coerceAtLeast(1)).format()
            } else {
                edit.rrule
            }
            val exDates = if (timeChanged) emptyList() else recurrence.exDates.filter { it >= originalStart }
            edit.copy(rrule = rrule, exDates = exDates)
        }
        val keepLater = !timeChanged && newRecurrence != null
        return SeriesChange(
            save = listOf(
                endBefore(series, rule, originalStart),
                edited.copy(id = newSeriesId, recurrence = newRecurrence, createdAt = Instant.EPOCH, createdBy = ""),
            ) + if (keepLater) later.map { it.copy(seriesId = newSeriesId) } else emptyList(),
            deleteIds = if (keepLater) emptyList() else later.map { it.id },
        )
    }

    /** Cancel one occurrence; its override, if any, is deleted too. */
    public fun deleteOne(series: Event, originalStart: LocalDateTime, existingOverride: Event?): SeriesChange {
        val recurrence = series.recurrence ?: return SeriesChange(save = emptyList(), deleteIds = listOf(series.id))
        val exDates = (recurrence.exDates + originalStart).distinct().sorted()
        return SeriesChange(
            save = listOf(series.copy(recurrence = recurrence.copy(exDates = exDates))),
            deleteIds = listOfNotNull(existingOverride?.id),
        )
    }

    /** Cancel this and all later occurrences. From the first occurrence this deletes the series. */
    public fun deleteFollowing(series: Event, originalStart: LocalDateTime, overrides: List<Event>): SeriesChange {
        val rule = series.recurrence?.let { RecurrenceRule.parse(it.rrule) }
        if (rule == null || originalStart <= series.time.startDateTime()) return deleteAll(series)
        val later = overrides.filter { item -> item.originalStart?.let { it >= originalStart } == true }
        return SeriesChange(save = listOf(endBefore(series, rule, originalStart)), deleteIds = later.map { it.id })
    }

    /** Delete the series; the local store also deletes its overrides. */
    public fun deleteAll(series: Event): SeriesChange = SeriesChange(save = emptyList(), deleteIds = listOf(series.id))

    /** [series] ending with the occurrence before [originalStart]. */
    private fun endBefore(series: Event, rule: RecurrenceRule, originalStart: LocalDateTime): Event {
        val until = when (val time = series.time) {
            is EventTime.AllDay -> Until.Date(originalStart.toLocalDate().minusDays(1))
            is EventTime.Timed -> Until.Utc(originalStart.atZone(time.zone).toInstant().minusSeconds(1))
        }
        val recurrence = series.recurrence?.let {
            val exDates = it.exDates.filter { date -> date < originalStart }
            it.copy(rrule = rule.copy(count = null, until = until).format(), exDates = exDates)
        }
        return series.copy(recurrence = recurrence)
    }

    /** How many occurrences the rule generates before [originalStart] (cancelled ones count, as for COUNT). */
    private fun countBefore(series: Event, rule: RecurrenceRule, originalStart: LocalDateTime): Int {
        val zone: ZoneId = (series.time as? EventTime.Timed)?.zone ?: ZoneId.of("UTC")
        return rule.starts(series.time.startDateTime(), zone).takeWhile { it < originalStart }.count()
    }

    /** The series time moved by the day shift of the edited occurrence, with the edited time of day and length. */
    private fun shifted(seriesTime: EventTime, occurrence: EventTime, editedTime: EventTime): EventTime {
        val days = ChronoUnit.DAYS.between(occurrence.firstDate(), editedTime.firstDate())
        val startDate = seriesTime.firstDate().plusDays(days)
        return when (editedTime) {
            is EventTime.Timed -> {
                val start = startDate.atTime(editedTime.start.toLocalTime())
                EventTime.Timed(start, start.plus(Duration.between(editedTime.start, editedTime.end)), editedTime.zone)
            }
            is EventTime.AllDay -> {
                val length = ChronoUnit.DAYS.between(editedTime.startDate, editedTime.endDate)
                EventTime.AllDay(startDate, startDate.plusDays(length))
            }
        }
    }
}
