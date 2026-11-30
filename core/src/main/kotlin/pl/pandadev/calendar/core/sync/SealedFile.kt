package pl.pandadev.calendar.core.sync

import java.security.GeneralSecurityException
import pl.pandadev.calendar.core.crypto.Aead

/** What a mailbox file holds; the code is byte 5 of its header. */
public enum class FileKind(internal val code: Byte) {
    FAMILY('M'.code.toByte()),
    BUNDLE('B'.code.toByte()),
    BLOB('F'.code.toByte()),
    STATE('S'.code.toByte()),
    SNAPSHOT('N'.code.toByte()),
}

/**
 * Mailbox file encryption (doc/security.md, File encryption): an 8-byte plaintext header
 * (`FCAL`, format version, kind, key epoch), an optional plaintext prefix, then ciphertext. The
 * header, the prefix and the file's identity (rebuilt from its name) are the associated data, so
 * a file that was changed, renamed or swapped fails to decrypt.
 */
public object SealedFile {
    public const val HEADER_SIZE: Int = 8
    private const val VERSION: Byte = 1
    private const val MAX_KEY_EPOCH = 0xFFFF
    private val MAGIC = byteArrayOf('F'.code.toByte(), 'C'.code.toByte(), 'A'.code.toByte(), 'L'.code.toByte())

    public fun seal(
        kind: FileKind,
        keyEpoch: Int,
        identity: String,
        plaintext: ByteArray,
        aead: Aead,
        clearPrefix: ByteArray = ByteArray(0),
    ): ByteArray {
        val header = header(kind, keyEpoch)
        val ciphertext = aead.encrypt(plaintext, associatedData(header, clearPrefix, identity))
        return header + clearPrefix + ciphertext
    }

    /** The plaintext prefix of a sealed file, for example the `familyId` of `family.bin`. */
    public fun clearPrefix(file: ByteArray, kind: FileKind, size: Int): ByteArray {
        checkHeader(file, kind, size)
        return file.copyOfRange(HEADER_SIZE, HEADER_SIZE + size)
    }

    /** Throws [SyncFileException] when the file is malformed, from another key epoch, or was changed. */
    public fun open(
        file: ByteArray,
        kind: FileKind,
        keyEpoch: Int,
        identity: String,
        aead: Aead,
        clearPrefixSize: Int = 0,
    ): ByteArray {
        checkHeader(file, kind, clearPrefixSize)
        val header = file.copyOfRange(0, HEADER_SIZE)
        val fileEpoch = ((header[6].toInt() and 0xFF) shl 8) or (header[7].toInt() and 0xFF)
        if (fileEpoch != keyEpoch) {
            throw SyncFileException(SyncFileException.Reason.KEY_EPOCH, "key epoch $fileEpoch, expected $keyEpoch")
        }
        val prefix = file.copyOfRange(HEADER_SIZE, HEADER_SIZE + clearPrefixSize)
        val body = file.copyOfRange(HEADER_SIZE + clearPrefixSize, file.size)
        return try {
            aead.decrypt(body, associatedData(header, prefix, identity))
        } catch (e: GeneralSecurityException) {
            throw SyncFileException(SyncFileException.Reason.AUTHENTICATION, "file failed authentication", e)
        }
    }

    private fun header(kind: FileKind, keyEpoch: Int): ByteArray {
        require(keyEpoch in 1..MAX_KEY_EPOCH) { "key epoch out of range" }
        return MAGIC + byteArrayOf(VERSION, kind.code, (keyEpoch shr 8).toByte(), keyEpoch.toByte())
    }

    private fun checkHeader(file: ByteArray, kind: FileKind, clearPrefixSize: Int) {
        val malformed = file.size < HEADER_SIZE + clearPrefixSize ||
            !file.copyOfRange(0, MAGIC.size).contentEquals(MAGIC) ||
            file[4] != VERSION ||
            file[5] != kind.code
        if (malformed) throw SyncFileException(SyncFileException.Reason.MALFORMED, "not a ${kind.name} file")
    }

    private fun associatedData(header: ByteArray, prefix: ByteArray, identity: String): ByteArray =
        header + prefix + identity.toByteArray(Charsets.UTF_8)
}
