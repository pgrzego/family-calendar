package pl.pandadev.calendar.data.local

import pl.pandadev.calendar.core.model.Problem

/** Outcome of a local edit. Expected failures are values, not exceptions (doc/coding-rules.md). */
sealed interface SaveResult {
    /** Stored, with an op queued for the other phones. */
    data object Saved : SaveResult

    /** Nothing differed from what was stored; no op was created. */
    data object Unchanged : SaveResult

    /** No entity with that id exists on this phone. */
    data object NotFound : SaveResult

    /** The entity was deleted, possibly on the other phone, while it was being edited. */
    data object Deleted : SaveResult

    /** Failed input checks; nothing was stored. */
    data class Invalid(val problems: List<Problem>) : SaveResult
}
