package pl.pandadev.calendar.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Wraps secrets with one AES-256-GCM key in Android Keystore (SEC-CRY-6). The key needs no user
 * authentication, because sync runs while the phone is locked (doc/security.md).
 *
 * File format: version byte, 12-byte IV, ciphertext with GCM tag. The secret's name is bound in as
 * associated data, so one secret's file can't be passed off as another's.
 */
internal class KeystoreSecretStore(private val dir: File) : SecretStore {

    @Synchronized
    override fun put(name: SecretName, secret: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        cipher.updateAAD(associatedData(name))
        val ciphertext = cipher.doFinal(secret)
        val iv = cipher.iv
        check(iv.size == IV_SIZE) { "unexpected IV size" }

        dir.mkdirs()
        val file = AtomicFile(fileFor(name))
        val out = file.startWrite()
        try {
            out.write(byteArrayOf(FORMAT_VERSION) + iv + ciphertext)
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
    }

    @Synchronized
    override fun get(name: SecretName): ByteArray? {
        val path = fileFor(name)
        if (!path.exists()) return null
        val blob = AtomicFile(path).readFully()
        require(blob.size > HEADER_SIZE && blob[0] == FORMAT_VERSION) { "corrupt secret file" }

        val cipher = Cipher.getInstance(TRANSFORMATION)
        val iv = blob.copyOfRange(1, HEADER_SIZE)
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(associatedData(name))
        return cipher.doFinal(blob, HEADER_SIZE, blob.size - HEADER_SIZE)
    }

    @Synchronized
    override fun delete(name: SecretName) {
        AtomicFile(fileFor(name)).delete()
    }

    private fun fileFor(name: SecretName) = File(dir, "${name.fileName}.bin")

    private fun associatedData(name: SecretName): ByteArray =
        "famcal/secret/v1/${name.fileName}".toByteArray(Charsets.UTF_8)

    private fun wrappingKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(KEY_BITS)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "famcal_secret_wrap_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BITS = 256
        const val TAG_BITS = 128
        const val IV_SIZE = 12
        const val HEADER_SIZE = 1 + IV_SIZE
        const val FORMAT_VERSION: Byte = 1
    }
}
