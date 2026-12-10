package pl.pandadev.calendar.data.sync

import java.time.Instant

/** Why syncing didn't fully work. Shown to the user in plain words. */
enum class SyncError(val transient: Boolean) {
    OFFLINE(transient = true),
    SERVER(transient = true),
    CLOCK_SKEW(transient = true),
    ACCESS_DENIED(transient = false),
    BUCKET_NOT_FOUND(transient = false),

    /** The family secret or storage key is missing on this phone; pair it again. */
    SECRETS_MISSING(transient = false),

    /** A file failed decryption or doesn't match its name. That device's changes wait. */
    CORRUPT_FILE(transient = false),

    /** Another phone runs a newer data format: update the app. */
    NEWER_APP_NEEDED(transient = false),

    /** The family key was rotated; pair this phone again. */
    KEY_CHANGED(transient = false),

    /** Another device's next bundle is missing; it arrives later or with a snapshot. */
    WAITING_FOR_DATA(transient = true),
    ;

    internal companion object {
        fun of(kind: MailboxException.Kind): SyncError = when (kind) {
            MailboxException.Kind.OFFLINE -> OFFLINE
            MailboxException.Kind.ACCESS_DENIED -> ACCESS_DENIED
            MailboxException.Kind.BUCKET_NOT_FOUND -> BUCKET_NOT_FOUND
            MailboxException.Kind.CLOCK_SKEW -> CLOCK_SKEW
            MailboxException.Kind.SERVER -> SERVER
            MailboxException.Kind.TOO_LARGE -> CORRUPT_FILE
        }
    }
}

sealed interface SyncResult {
    data object NotConfigured : SyncResult

    /** Uploaded and downloaded what could be; [problem] tells why some device's changes wait. */
    data class Done(val uploaded: Int, val applied: Int, val problem: SyncError?) : SyncResult

    data class Failed(val error: SyncError) : SyncResult
}

sealed interface SetupResult {
    /** Show [recoveryCode] once; it is the only way back if every phone is lost. */
    class Done(val recoveryCode: String) : SetupResult {
        override fun toString(): String = "Done"
    }

    data object InvalidInput : SetupResult

    /** The bucket already holds a family calendar; join it from a paired phone instead. */
    data object BucketInUse : SetupResult

    data object AlreadyConfigured : SetupResult

    data object NoFamily : SetupResult

    data class Failed(val error: SyncError) : SetupResult
}

sealed interface JoinResult {
    data object Joined : JoinResult

    /** Not a pairing code from this app. */
    data object InvalidCode : JoinResult

    /** The bucket has no family calendar (yet). */
    data object FamilyNotFound : JoinResult

    /** The code doesn't open this family's files. */
    data object WrongCode : JoinResult

    /** This phone already has a family. */
    data object AlreadySetUp : JoinResult

    data class Failed(val error: SyncError) : JoinResult
}

sealed interface PairingCodeResult {
    /** The text to show as a QR code. It contains the family secret: show it briefly, never store it. */
    class Code(val text: String) : PairingCodeResult {
        override fun toString(): String = "Code"
    }

    data object InvalidInput : PairingCodeResult

    data object NotConfigured : PairingCodeResult

    data class Failed(val error: SyncError) : PairingCodeResult
}

/** What the Family screen shows about sync. */
data class SyncStatus(
    val configured: Boolean,
    val lastSuccess: Instant?,
    val error: SyncError?,
    val pendingChanges: Int,
    /** When each other device last uploaded its state, by device id. */
    val peers: Map<String, Instant>,
)
