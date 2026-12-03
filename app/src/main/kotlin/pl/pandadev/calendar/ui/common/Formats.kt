package pl.pandadev.calendar.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** The app's language, which follows the system or the per-app language setting. */
@Composable
@ReadOnlyComposable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/**
 * Date and time texts. Times always use the 24-hour clock; names of days and months come from
 * the locale (doc/coding-rules.md, UI rules).
 */
object Formats {
    private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun time(value: LocalTime): String = timeFormat.format(value)

    /** "Thu, 3 Dec 2026" */
    fun date(value: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy", locale).format(value)

    /** "Thu, 3 Dec 2026, 18:30" */
    fun dateTime(value: LocalDateTime, locale: Locale): String =
        "${date(value.toLocalDate(), locale)}, ${time(value.toLocalTime())}"

    /** "Saturday, 5 December"; in Polish "Sobota, 5 grudnia", capitalised for use as a title. */
    fun dayFull(value: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofPattern("EEEE, d MMMM", locale).format(value).replaceFirstChar { it.titlecase(locale) }

    /** "Thu, 3 Dec" */
    fun day(value: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofPattern("EEE, d MMM", locale).format(value)

    /** "December 2026"; Polish month names are capitalised for use as a title. */
    fun monthYear(value: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofPattern("LLLL yyyy", locale).format(value).replaceFirstChar { it.titlecase(locale) }

    /** "Mon" */
    fun weekday(value: LocalDate, locale: Locale): String = weekday(value.dayOfWeek, locale)

    /** "Mon" */
    fun weekday(day: DayOfWeek, locale: Locale): String =
        day.getDisplayName(TextStyle.SHORT_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }

    /** "Thursday"; in Polish the dictionary form, "czwartek". */
    fun weekdayFull(day: DayOfWeek, locale: Locale): String = day.getDisplayName(TextStyle.FULL_STANDALONE, locale)

    /** "3 December", for yearly events. */
    fun dayAndMonth(value: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofPattern("d MMMM", locale).format(value)
}
