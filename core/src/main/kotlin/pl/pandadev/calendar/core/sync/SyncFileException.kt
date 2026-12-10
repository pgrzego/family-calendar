package pl.pandadev.calendar.core.sync

/** A mailbox file that can't be used. Its content is never part of the message. */
public class SyncFileException(
    public val reason: Reason,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    public enum class Reason {
        /** Not a mailbox file, or not the expected kind or format. */
        MALFORMED,

        /** Encrypted with a different key epoch (the family key was rotated). */
        KEY_EPOCH,

        /** Changed, renamed, swapped or encrypted with another family's key. */
        AUTHENTICATION,

        /** Inflates beyond the size limit. */
        TOO_LARGE,

        /** Written by a newer app, with a schema this app doesn't know. */
        NEWER_SCHEMA,
    }
}
