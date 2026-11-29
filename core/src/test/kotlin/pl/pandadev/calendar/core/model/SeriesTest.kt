package pl.pandadev.calendar.core.model

import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesTest {
    private val series = Samples.swimming
    private val second = LocalDateTime.parse("2026-12-10T17:30")
    private val newId = Samples.uuid(70)

    /** An existing override of 31 December, moved to 18:00. */
    private val override = series.copy(
        id = Samples.uuid(71),
        recurrence = null,
        seriesId = series.id,
        originalStart = LocalDateTime.parse("2026-12-31T17:30"),
        time = series.time.movedTo(LocalDateTime.parse("2026-12-31T18:00")),
    )

    private fun occurrence(start: LocalDateTime) = series.time.movedTo(start)

    private fun rule(event: Event) = requireNotNull(RecurrenceRule.parse(requireNotNull(event.recurrence).rrule))

    @Test
    fun editOneCreatesAnOverride() {
        val edited = series.copy(title = "Swimming (pool B)", time = occurrence(second))
        val change = Series.editOne(series, second, edited, newId)
        val saved = change.save.single()
        assertEquals(newId, saved.id)
        assertEquals(series.id, saved.seriesId)
        assertEquals(second, saved.originalStart)
        assertEquals(null, saved.recurrence)
        assertEquals("Swimming (pool B)", saved.title)
        assertEquals(Instant.EPOCH, saved.createdAt)
    }

    @Test
    fun editAllWithTheSameTimeKeepsExceptions() {
        val edited = series.copy(title = "Swimming", time = occurrence(second))
        val change = Series.editAll(series, second, edited, listOf(override))
        assertEquals(listOf(series.copy(title = "Swimming")), change.save)
        assertTrue(change.deleteIds.isEmpty())
    }

    @Test
    fun editAllWithANewTimeMovesTheSeriesAndDropsExceptions() {
        val edited = series.copy(time = occurrence(second.with(LocalTime.of(18, 0))))
        val change = Series.editAll(series, second, edited, listOf(override))
        val saved = change.save.single()
        assertEquals(series.time.movedTo(LocalDateTime.parse("2026-12-03T18:00")), saved.time)
        assertEquals(emptyList<LocalDateTime>(), saved.recurrence?.exDates)
        assertEquals(listOf(override.id), change.deleteIds)
    }

    @Test
    fun editFollowingSplitsTheSeries() {
        val edited = series.copy(location = "Pool B", time = occurrence(second))
        val change = Series.editFollowing(series, second, edited, listOf(override), newId)
        val (ended, started) = change.save
        assertEquals(series.id, ended.id)
        assertEquals(Until.Utc(Instant.parse("2026-12-10T16:29:59Z")), rule(ended).until)
        assertEquals(emptyList<LocalDateTime>(), ended.recurrence?.exDates)
        assertEquals(newId, started.id)
        assertEquals(occurrence(second), started.time)
        assertEquals("Pool B", started.location)
        // Same time: the cancelled 24 December and the override move to the new series.
        assertEquals(listOf(LocalDateTime.parse("2026-12-24T17:30")), started.recurrence?.exDates)
        assertEquals(override.copy(seriesId = newId), change.save[2])
        assertTrue(change.deleteIds.isEmpty())
    }

    @Test
    fun editFollowingContinuesTheCount() {
        val counted = series.copy(recurrence = Recurrence("FREQ=WEEKLY;BYDAY=TH;COUNT=10"))
        val edited = counted.copy(title = "Swim", time = occurrence(second))
        val (ended, started) = Series.editFollowing(counted, second, edited, emptyList(), newId).save
        assertEquals(null, rule(ended).count)
        assertEquals(9, rule(started).count)
    }

    @Test
    fun editFollowingFromTheFirstOccurrenceEditsAll() {
        val first = series.time.startDateTime()
        val edited = series.copy(title = "Swim", time = occurrence(first))
        assertEquals(
            Series.editAll(series, first, edited, emptyList()),
            Series.editFollowing(series, first, edited, emptyList(), newId),
        )
    }

    @Test
    fun deleteOneAddsACancelledDateAndRemovesTheOverride() {
        val change = Series.deleteOne(series, override.originalStart!!, override)
        assertEquals(
            listOf(LocalDateTime.parse("2026-12-24T17:30"), LocalDateTime.parse("2026-12-31T17:30")),
            change.save.single().recurrence?.exDates,
        )
        assertEquals(listOf(override.id), change.deleteIds)
    }

    @Test
    fun deleteFollowingEndsTheSeries() {
        val change = Series.deleteFollowing(series, second, listOf(override))
        assertEquals(Until.Utc(Instant.parse("2026-12-10T16:29:59Z")), rule(change.save.single()).until)
        assertEquals(listOf(override.id), change.deleteIds)
        assertEquals(Series.deleteAll(series), Series.deleteFollowing(series, series.time.startDateTime(), emptyList()))
    }
}
