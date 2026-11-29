package pl.pandadev.calendar.data.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import javax.crypto.AEADBadTagException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a phone or emulator: Android Keystore isn't available in plain JVM tests. */
@RunWith(AndroidJUnit4::class)
class KeystoreSecretStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "secret-store-test")
    private val store = KeystoreSecretStore(dir)
    private val secret = ByteArray(32) { it.toByte() }

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun returnsWhatWasStored() {
        store.put(SecretName.FAMILY_SECRET, secret)
        assertArrayEquals(secret, store.get(SecretName.FAMILY_SECRET))
    }

    @Test
    fun returnsNullWhenNothingIsStoredOrAfterDelete() {
        assertNull(store.get(SecretName.STORAGE_KEY))
        store.put(SecretName.STORAGE_KEY, secret)
        store.delete(SecretName.STORAGE_KEY)
        assertNull(store.get(SecretName.STORAGE_KEY))
    }

    @Test
    fun rejectsATamperedFile() {
        store.put(SecretName.FAMILY_SECRET, secret)
        val file = File(dir, "family_secret.bin")
        val bytes = file.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertThrows(AEADBadTagException::class.java) { store.get(SecretName.FAMILY_SECRET) }
    }

    @Test
    fun rejectsAFileCopiedUnderAnotherName() {
        store.put(SecretName.FAMILY_SECRET, secret)
        File(dir, "family_secret.bin").copyTo(File(dir, "storage_key.bin"))
        assertThrows(AEADBadTagException::class.java) { store.get(SecretName.STORAGE_KEY) }
    }
}
