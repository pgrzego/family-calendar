package pl.pandadev.calendar.data.sync

import pl.pandadev.calendar.data.crypto.SecretName
import pl.pandadev.calendar.data.crypto.SecretStore

/** An in-memory bucket shared by the test phones, with known keys and injectable failures. */
internal class FakeStorage {
    val files = sortedMapOf<String, ByteArray>()
    val credentials = mutableMapOf("KEYA" to "secret-a", "KEYB" to "secret-b", "KEYC" to "secret-c")
    var failNextPut: MailboxException.Kind? = null

    val factory = MailboxFactory { bucket, keyId, secretKey -> FakeMailbox(this, bucket, keyId, secretKey) }

    companion object {
        const val BUCKET = "famcal-test"
    }
}

internal class FakeMailbox(
    private val storage: FakeStorage,
    private val bucket: String,
    private val keyId: String,
    private val secretKey: String,
) : Mailbox {
    override suspend fun get(key: String): ByteArray? {
        check()
        return storage.files[key]?.copyOf()
    }

    override suspend fun put(key: String, bytes: ByteArray) {
        check()
        storage.failNextPut?.let {
            storage.failNextPut = null
            throw MailboxException(it, "injected")
        }
        storage.files[key] = bytes.copyOf()
    }

    override suspend fun list(prefix: String, startAfter: String?): List<String> {
        check()
        return storage.files.keys.filter { it.startsWith(prefix) && (startAfter == null || it > startAfter) }
    }

    override suspend fun delete(key: String) {
        check()
        storage.files.remove(key)
    }

    private fun check() {
        if (bucket != FakeStorage.BUCKET) throw MailboxException(MailboxException.Kind.BUCKET_NOT_FOUND, "no bucket")
        if (storage.credentials[keyId] != secretKey) {
            throw MailboxException(MailboxException.Kind.ACCESS_DENIED, "denied")
        }
    }
}

internal class FakeSecretStore : SecretStore {
    private val secrets = mutableMapOf<SecretName, ByteArray>()

    override fun put(name: SecretName, secret: ByteArray) {
        secrets[name] = secret.copyOf()
    }

    override fun get(name: SecretName): ByteArray? = secrets[name]?.copyOf()

    override fun delete(name: SecretName) {
        secrets.remove(name)
    }
}
