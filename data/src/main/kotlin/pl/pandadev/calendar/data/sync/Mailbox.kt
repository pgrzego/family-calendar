package pl.pandadev.calendar.data.sync

/**
 * The family's storage mailbox (doc/sync.md, Storage): a flat set of named, encrypted files.
 * Implementations throw [MailboxException] for expected failures.
 */
interface Mailbox : AutoCloseable {
    /**
     * The file's bytes, or null if there is no such file. A file larger than [maxBytes] isn't
     * downloaded and fails with [MailboxException.Kind.TOO_LARGE] (SEC-NET-6).
     */
    suspend fun get(key: String, maxBytes: Int): ByteArray?

    suspend fun put(key: String, bytes: ByteArray)

    /** Keys starting with [prefix], in order, after [startAfter] if given. */
    suspend fun list(prefix: String, startAfter: String? = null): List<String>

    suspend fun delete(key: String)

    /** Releases connections. This may write to the network, so never call it on the main thread. */
    override fun close() {}
}

/** Opens the mailbox in [bucket] with one phone's storage key. */
fun interface MailboxFactory {
    fun open(bucket: String, accessKeyId: String, secretAccessKey: String): Mailbox
}

class MailboxException(
    val kind: Kind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    enum class Kind {
        /** No network, or the storage couldn't be reached. Retried later. */
        OFFLINE,

        /** The key was deleted or is wrong (HTTP 403). */
        ACCESS_DENIED,

        BUCKET_NOT_FOUND,

        /** The phone's clock is too far off for request signing. */
        CLOCK_SKEW,

        /** The storage answered with an error. Retried later. */
        SERVER,

        /** The file is larger than the caller allows, or of unknown size. It wasn't downloaded. */
        TOO_LARGE,
    }
}
