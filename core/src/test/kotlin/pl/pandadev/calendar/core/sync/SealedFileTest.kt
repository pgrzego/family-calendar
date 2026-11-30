package pl.pandadev.calendar.core.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import pl.pandadev.calendar.core.crypto.JcaAesGcm
import pl.pandadev.calendar.core.model.Samples

class SealedFileTest {
    private val familyId = Samples.family.id
    private val key = FamilyKeys.dataKey(ByteArray(FamilyKeys.SECRET_BYTES) { it.toByte() }, familyId)
    private val aead = JcaAesGcm(key)
    private val identity = MailboxKeys.bundleIdentity(familyId, Samples.DEVICE_A, 42)
    private val plaintext = "hello".toByteArray()

    private fun reason(block: () -> Unit): SyncFileException.Reason =
        assertThrows(SyncFileException::class.java) { block() }.reason

    private fun open(
        file: ByteArray,
        kind: FileKind = FileKind.BUNDLE,
        epoch: Int = 1,
        id: String = identity,
        key: pl.pandadev.calendar.core.crypto.Aead = aead,
    ) = SealedFile.open(file, kind, epoch, id, key)

    @Test
    fun roundTripWithHeader() {
        val file = SealedFile.seal(FileKind.BUNDLE, keyEpoch = 1, identity, plaintext, aead)
        assertEquals("FCAL", String(file.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals(listOf<Byte>(1, 'B'.code.toByte(), 0, 1), file.copyOfRange(4, 8).toList())
        assertArrayEquals(plaintext, SealedFile.open(file, FileKind.BUNDLE, 1, identity, aead))
    }

    @Test
    fun changedOrSwappedFilesFail() {
        val file = SealedFile.seal(FileKind.BUNDLE, 1, identity, plaintext, aead)
        val flipped = file.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        assertEquals(SyncFileException.Reason.AUTHENTICATION, reason { open(flipped) })
        val otherSeq = MailboxKeys.bundleIdentity(familyId, Samples.DEVICE_A, 43)
        assertEquals(SyncFileException.Reason.AUTHENTICATION, reason { open(file, id = otherSeq) })
        val otherKey = JcaAesGcm(FamilyKeys.dataKey(ByteArray(FamilyKeys.SECRET_BYTES), familyId))
        assertEquals(SyncFileException.Reason.AUTHENTICATION, reason { open(file, key = otherKey) })
        assertEquals(SyncFileException.Reason.MALFORMED, reason { open(file, kind = FileKind.STATE) })
        assertEquals(SyncFileException.Reason.KEY_EPOCH, reason { open(file, epoch = 2) })
        assertEquals(SyncFileException.Reason.MALFORMED, reason { open(ByteArray(4)) })
    }

    @Test
    fun familyMarkerCarriesItsIdInPlaintext() {
        val idBytes = FamilyKeys.familyIdBytes(familyId)
        val markerIdentity = MailboxKeys.familyIdentity(familyId)
        val size = FamilyKeys.FAMILY_ID_BYTES
        val file = SealedFile.seal(FileKind.FAMILY, 1, markerIdentity, plaintext, aead, clearPrefix = idBytes)
        assertArrayEquals(idBytes, SealedFile.clearPrefix(file, FileKind.FAMILY, size))
        assertArrayEquals(plaintext, SealedFile.open(file, FileKind.FAMILY, 1, markerIdentity, aead, size))
        val changedId = file.copyOf()
        changedId[SealedFile.HEADER_SIZE] = (changedId[SealedFile.HEADER_SIZE].toInt() xor 1).toByte()
        assertEquals(
            SyncFileException.Reason.AUTHENTICATION,
            reason { SealedFile.open(changedId, FileKind.FAMILY, 1, markerIdentity, aead, size) },
        )
    }

    @Test
    fun keysDependOnTheFamily() {
        val secret = ByteArray(FamilyKeys.SECRET_BYTES) { 7 }
        assertEquals(FamilyKeys.KEY_BYTES, FamilyKeys.dataKey(secret, familyId).size)
        assertArrayEquals(FamilyKeys.dataKey(secret, familyId), FamilyKeys.dataKey(secret, familyId))
        val otherFamily = FamilyKeys.dataKey(secret, Samples.uuid(2))
        assertEquals(false, FamilyKeys.dataKey(secret, familyId).contentEquals(otherFamily))
        assertEquals(
            listOf(0x6f, 0x1c, 0x2a, 0x0e).map { it.toByte() },
            FamilyKeys.familyIdBytes(familyId).take(4),
        )
    }
}
