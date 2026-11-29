package pl.pandadev.calendar.core.model

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

public enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }

/** A `BYDAY` entry: a weekday, optionally the nth (1 to 5) or nth from last (-1 to -5) in the month. */
public data class WeekdayNum(val day: DayOfWeek, val ordinal: Int? = null)

/** The `UNTIL` of a rule, inclusive. RFC 5545 allows a date, a UTC date-time or a floating date-time. */
public sealed interface Until {
    public data class Date(val date: LocalDate) : Until

    public data class Utc(val instant: Instant) : Until

    public data class Floating(val dateTime: LocalDateTime) : Until
}

/**
 * The v1 subset of RFC 5545 RRULE (doc/data-model.md, Recurrence): `FREQ` DAILY, WEEKLY,
 * MONTHLY or YEARLY; `INTERVAL`; `BYDAY` (with ordinals for MONTHLY, and for YEARLY with
 * `BYMONTH`); `BYMONTHDAY`; `BYMONTH`; `COUNT` or `UNTIL`; `WKST`. Anything else makes [parse]
 * return null.
 */
public data class RecurrenceRule(
    val frequency: Frequency,
    val interval: Int = 1,
    val byDay: List<WeekdayNum> = emptyList(),
    val byMonthDay: List<Int> = emptyList(),
    val byMonth: List<Int> = emptyList(),
    val count: Int? = null,
    val until: Until? = null,
    val weekStart: DayOfWeek = DayOfWeek.MONDAY,
) {
    init {
        require(interval in 1..MAX_INTERVAL) { "interval out of range" }
        require(count == null || count in 1..MAX_COUNT) { "count out of range" }
        require(count == null || until == null) { "COUNT and UNTIL together" }
        require(byMonth.all { it in 1..MONTHS }) { "month out of range" }
        require(byMonthDay.all { it in -MAX_MONTH_DAY..MAX_MONTH_DAY && it != 0 }) { "month day out of range" }
        require(byDay.all { it.ordinal == null || (it.ordinal in -MAX_ORDINAL..MAX_ORDINAL && it.ordinal != 0) }) {
            "weekday ordinal out of range"
        }
        val ordinalsAllowed = frequency == Frequency.MONTHLY || (frequency == Frequency.YEARLY && byMonth.isNotEmpty())
        require(ordinalsAllowed || byDay.all { it.ordinal == null }) { "unsupported weekday ordinal" }
        require(frequency != Frequency.YEARLY || byDay.isEmpty() || byMonth.isNotEmpty()) { "unsupported yearly BYDAY" }
        require(frequency != Frequency.WEEKLY || byMonthDay.isEmpty()) { "BYMONTHDAY with WEEKLY" }
    }

    public fun format(): String = buildList {
        add("FREQ=${frequency.name}")
        if (interval != 1) add("INTERVAL=$interval")
        if (byMonth.isNotEmpty()) add("BYMONTH=" + byMonth.joinToString(","))
        if (byMonthDay.isNotEmpty()) add("BYMONTHDAY=" + byMonthDay.joinToString(","))
        if (byDay.isNotEmpty()) {
            add("BYDAY=" + byDay.joinToString(",") { (it.ordinal?.toString() ?: "") + code(it.day) })
        }
        count?.let { add("COUNT=$it") }
        until?.let { add("UNTIL=" + formatUntil(it)) }
        if (weekStart != DayOfWeek.MONDAY) add("WKST=" + code(weekStart))
    }.joinToString(";")

    /**
     * Occurrence starts in order, beginning with [dtstart] itself (as RFC 5545 counts it). Times
     * are local to the event, so 17:30 stays 17:30 across daylight-saving changes; [zone] is
     * needed only to compare with a UTC `UNTIL`. Ends at `COUNT`, at `UNTIL`, or after the year
     * [Limits.EVENT_YEARS] allows.
     */
    public fun starts(dtstart: LocalDateTime, zone: ZoneId): Sequence<LocalDateTime> = sequence {
        if (!withinUntil(dtstart, zone)) return@sequence
        yield(dtstart)
        var emitted = 1
        if (count != null && emitted >= count) return@sequence
        val time = dtstart.toLocalTime()
        var period = 0L
        while (true) {
            val days = candidateDays(dtstart.toLocalDate(), period) ?: return@sequence
            for (day in days) {
                val start = day.atTime(time)
                if (!start.isAfter(dtstart)) continue
                if (!withinUntil(start, zone)) return@sequence
                yield(start)
                emitted++
                if (count != null && emitted >= count) return@sequence
            }
            period++
        }
    }

    private fun withinUntil(start: LocalDateTime, zone: ZoneId): Boolean = when (val end = until) {
        null -> true
        is Until.Date -> !start.toLocalDate().isAfter(end.date)
        is Until.Utc -> !start.atZone(zone).toInstant().isAfter(end.instant)
        is Until.Floating -> !start.isAfter(end.dateTime)
    }

    /** The days of one period (day, week, month or year), sorted; null past the horizon. */
    private fun candidateDays(first: LocalDate, period: Long): List<LocalDate>? {
        val step = period * interval
        return when (frequency) {
            Frequency.DAILY -> {
                val day = first.plusDays(step)
                if (day.year > HORIZON_YEAR) null else listOf(day).filter { matchesDailyFilters(it) }
            }
            Frequency.WEEKLY -> {
                val weekFirstDay = first.with(TemporalAdjusters.previousOrSame(weekStart)).plusWeeks(step)
                if (weekFirstDay.year > HORIZON_YEAR) {
                    null
                } else {
                    val wanted = byDay.map { it.day }.ifEmpty { listOf(first.dayOfWeek) }.toSet()
                    (0L until DAYS_PER_WEEK).map { weekFirstDay.plusDays(it) }
                        .filter { it.dayOfWeek in wanted && (byMonth.isEmpty() || it.monthValue in byMonth) }
                }
            }
            Frequency.MONTHLY -> {
                val month = YearMonth.from(first).plusMonths(step)
                when {
                    month.year > HORIZON_YEAR -> null
                    byMonth.isNotEmpty() && month.monthValue !in byMonth -> emptyList()
                    else -> daysInMonth(month, first)
                }
            }
            Frequency.YEARLY -> {
                val year = first.year + step
                if (year > HORIZON_YEAR) {
                    null
                } else {
                    byMonth.ifEmpty { listOf(first.monthValue) }.sorted()
                        .flatMap { daysInMonth(YearMonth.of(year.toInt(), it), first) }
                }
            }
        }
    }

    private fun matchesDailyFilters(day: LocalDate): Boolean =
        (byMonth.isEmpty() || day.monthValue in byMonth) &&
            (byMonthDay.isEmpty() || byMonthDay.any { monthDayOf(YearMonth.from(day), it) == day }) &&
            (byDay.isEmpty() || byDay.any { it.day == day.dayOfWeek })

    private fun daysInMonth(month: YearMonth, first: LocalDate): List<LocalDate> {
        val monthDays = byMonthDay.mapNotNull { monthDayOf(month, it) }
        val days = when {
            monthDays.isNotEmpty() && byDay.isNotEmpty() ->
                monthDays.filter { day -> byDay.any { it.day == day.dayOfWeek } }
            monthDays.isNotEmpty() -> monthDays
            byDay.isNotEmpty() -> byDay.flatMap { weekdaysInMonth(month, it) }
            first.dayOfMonth <= month.lengthOfMonth() -> listOf(month.atDay(first.dayOfMonth))
            else -> emptyList()
        }
        return days.distinct().sorted()
    }

    /** Day [n] of [month], counting from the end when negative; null if the month is too short. */
    private fun monthDayOf(month: YearMonth, n: Int): LocalDate? {
        val day = if (n > 0) n else month.lengthOfMonth() + n + 1
        return if (day in 1..month.lengthOfMonth()) month.atDay(day) else null
    }

    private fun weekdaysInMonth(month: YearMonth, entry: WeekdayNum): List<LocalDate> {
        val all = (1..month.lengthOfMonth()).map { month.atDay(it) }.filter { it.dayOfWeek == entry.day }
        val n = entry.ordinal ?: return all
        return listOfNotNull(all.getOrNull(if (n > 0) n - 1 else all.size + n))
    }

    public companion object {
        public const val MAX_INTERVAL: Int = 999
        public const val MAX_COUNT: Int = 9_999
        private const val MONTHS = 12
        private const val MAX_MONTH_DAY = 31
        private const val MAX_ORDINAL = 5
        private const val DAYS_PER_WEEK = 7L
        private val HORIZON_YEAR = Limits.EVENT_YEARS.last
        private val SUPPORTED = setOf("FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "BYMONTHDAY", "BYMONTH", "WKST")
        private val DAY_CODES = mapOf(
            "MO" to DayOfWeek.MONDAY,
            "TU" to DayOfWeek.TUESDAY,
            "WE" to DayOfWeek.WEDNESDAY,
            "TH" to DayOfWeek.THURSDAY,
            "FR" to DayOfWeek.FRIDAY,
            "SA" to DayOfWeek.SATURDAY,
            "SU" to DayOfWeek.SUNDAY,
        )
        private val BY_DAY = Regex("""([+-]?\d{1,2})?([A-Z]{2})""")
        private val DATE = DateTimeFormatter.ofPattern("yyyyMMdd")
        private val DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

        /** Null when [text] is malformed or uses anything outside the v1 subset. */
        public fun parse(text: String): RecurrenceRule? {
            val values = mutableMapOf<String, String>()
            for (part in text.trim().removePrefix("RRULE:").split(';').filter { it.isNotBlank() }) {
                val pieces = part.split('=', limit = 2)
                if (pieces.size != 2) return null
                val name = pieces[0].trim().uppercase()
                if (name !in SUPPORTED || name in values) return null
                values[name] = pieces[1].trim().uppercase()
            }
            return try {
                RecurrenceRule(
                    frequency = Frequency.valueOf(values["FREQ"] ?: return null),
                    interval = values["INTERVAL"]?.let { it.toIntOrNull() ?: return null } ?: 1,
                    byDay = values["BYDAY"]?.let { parseList(it, ::parseWeekdayNum) ?: return null }.orEmpty(),
                    byMonthDay = values["BYMONTHDAY"]?.let { parseList(it, String::toIntOrNull) ?: return null }
                        .orEmpty(),
                    byMonth = values["BYMONTH"]?.let { parseList(it, String::toIntOrNull) ?: return null }.orEmpty(),
                    count = values["COUNT"]?.let { it.toIntOrNull() ?: return null },
                    until = values["UNTIL"]?.let { parseUntil(it) ?: return null },
                    weekStart = values["WKST"]?.let { DAY_CODES[it] ?: return null } ?: DayOfWeek.MONDAY,
                )
            } catch (e: IllegalArgumentException) {
                null
            }
        }

        private fun <T> parseList(text: String, parseItem: (String) -> T?): List<T>? =
            text.split(',').map { parseItem(it.trim()) ?: return null }

        private fun parseWeekdayNum(text: String): WeekdayNum? {
            val match = BY_DAY.matchEntire(text) ?: return null
            val day = DAY_CODES[match.groupValues[2]] ?: return null
            val ordinal = match.groupValues[1].takeIf { it.isNotEmpty() }?.let { it.removePrefix("+").toInt() }
            return WeekdayNum(day, ordinal)
        }

        private fun parseUntil(text: String): Until? =
            try {
                when {
                    text.length == 8 -> Until.Date(LocalDate.parse(text, DATE))
                    text.length == 16 && text.endsWith("Z") ->
                        Until.Utc(LocalDateTime.parse(text.dropLast(1), DATE_TIME).toInstant(ZoneOffset.UTC))
                    text.length == 15 -> Until.Floating(LocalDateTime.parse(text, DATE_TIME))
                    else -> null
                }
            } catch (e: DateTimeException) {
                null
            }

        private fun formatUntil(until: Until): String = when (until) {
            is Until.Date -> DATE.format(until.date)
            is Until.Utc -> DATE_TIME.format(LocalDateTime.ofInstant(until.instant, ZoneOffset.UTC)) + "Z"
            is Until.Floating -> DATE_TIME.format(until.dateTime)
        }

        private fun code(day: DayOfWeek): String = DAY_CODES.entries.first { it.value == day }.key
    }
}
