package pl.pandadev.calendar.data.crypto

import android.content.Context
import java.io.File

/**
 * The only place secrets are kept on the phone (doc/secure-coding.md, SEC-STO-2): encrypted with
 * a non-exportable Android Keystore key and stored in `noBackupFilesDir`.
 */
interface SecretStore {
    fun put(name: SecretName, secret: ByteArray)

    /** Returns a fresh copy of the secret, or `null` if none is stored. Wipe it after use (SEC-CRY-7). */
    fun get(name: SecretName): ByteArray?

    fun delete(name: SecretName)

    companion object {
        fun create(context: Context): SecretStore =
            KeystoreSecretStore(File(context.noBackupFilesDir, "secrets"))
    }
}

enum class SecretName(internal val fileName: String) {
    /** 32 random bytes that all mailbox keys are derived from (doc/security.md, Keys). */
    FAMILY_SECRET("family_secret"),

    /** This phone's own OVH S3 access key (doc/security.md, Storage access). */
    STORAGE_KEY("storage_key"),
}
