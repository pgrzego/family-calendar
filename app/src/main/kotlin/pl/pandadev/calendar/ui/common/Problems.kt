package pl.pandadev.calendar.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.Problem

/** Short message for an input problem, shown under the field it belongs to. */
@Composable
@ReadOnlyComposable
fun problemText(problem: Problem): String = stringResource(
    when (problem) {
        Problem.NAME_BLANK, Problem.ITEM_BLANK -> R.string.error_required
        Problem.TITLE_BLANK -> R.string.error_title_blank
        Problem.NAME_TOO_LONG,
        Problem.TITLE_TOO_LONG,
        Problem.LOCATION_TOO_LONG,
        Problem.NOTES_TOO_LONG,
        Problem.ITEM_TOO_LONG,
        -> R.string.error_too_long
        Problem.END_NOT_AFTER_START -> R.string.error_end_before_start
        Problem.NO_MEMBERS -> R.string.error_no_members
        Problem.DATE_OUT_OF_RANGE -> R.string.error_date_out_of_range
        Problem.RECURRENCE_INVALID -> R.string.error_recurrence
        Problem.ID_INVALID,
        Problem.COLOR_SLOT_INVALID,
        Problem.FILE_NAME_INVALID,
        Problem.FILE_TOO_LARGE,
        Problem.MIME_TYPE_NOT_ALLOWED,
        Problem.CONTENT_ID_INVALID,
        Problem.TOO_MANY_REMINDERS,
        Problem.REMINDER_INVALID,
        Problem.POSITION_INVALID,
        -> R.string.error_generic
    },
)
