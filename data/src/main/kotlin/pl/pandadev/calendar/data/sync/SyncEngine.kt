package pl.pandadev.calendar.data.sync

import java.security.SecureRandom
import java.time.Clock
import java.time.Instant
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pl.pandadev.calendar.core.crypto.Aead
import pl.pandadev.calendar.core.model.Device
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.Limits
import pl.pandadev.calendar.core.sync.Bundle
import pl.pandadev.calendar.core.sync.DeviceState
import pl.pandadev.calendar.core.sync.FamilyKeys
import pl.pandadev.calendar.core.sync.FamilyMarker
import pl.pandadev.calendar.core.sync.FileKind
import pl.pandadev.calendar.core.sync.MailboxKeys
import pl.pandadev.calendar.core.sync.Op
import pl.pandadev.calendar.core.sync.PairingPayload
import pl.pandadev.calendar.core.sync.RecoveryCode
import pl.pandadev.calendar.core.sync.SealedFile
import pl.pandadev.calendar.core.sync.SyncFileException
import pl.pandadev.calendar.core.sync.SyncFormat
import pl.pandadev.calendar.data.crypto.SecretName
import pl.pandadev.calendar.data.crypto.SecretStore
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.data.local.SaveResult

/**
 * Sync through the storage mailbox (doc/sync.md): setting up the first phone, pairing and
 * joining, uploading this phone's ops as bundles and applying other phones' bundles. One run at
 * a time; the workers call [sync].
 *
 * Main-safe: storage, Keystore and file work runs on [io]. That includes closing a mailbox, which
 * shuts down its connections and so writes to the network.
 */
class SyncEngine internal constructor(
    private val store: LocalStore,
    private val secrets: SecretStore,
    private val mailboxes: MailboxFactory,
    private val aeadFor: (ByteArray) -> Aead,
    private val clock: Clock,
    private val randomBytes: (Int) -> ByteArray,
    private val appVersion: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private data class Config(val bucket: String, val accessKeyId: String, val familyId: String, val keyEpoch: Int)

    private class Session(val config: Config, val deviceId: String, val aead: Aead, val mailbox: Mailbox)

    private val mutex = Mutex()

    /** Runs [block] on [io], one at a time. */
    private suspend fun <T> locked(block: suspend () -> T): T = withContext(io) { mutex.withLock { block() } }

    fun observeStatus(): Flow<SyncStatus> = combine(
        store.observeLocalValue(KEY_BUCKET),
        store.observeLocalValue(KEY_LAST_SUCCESS),
        store.observeLocalValue(KEY_ERROR),
        store.observeLocalValue(KEY_PEERS),
        store.observePendingCount(),
    ) { bucket, lastSuccess, error, peers, pending ->
        SyncStatus(
            configured = bucket != null,
            lastSuccess = lastSuccess?.let { parseInstant(it) },
            error = SyncError.entries.firstOrNull { it.name == error },
            pendingChanges = pending,
            peers = parsePeers(peers),
        )
    }

    suspend fun isConfigured(): Boolean = loadConfig() != null

    /** Uploads local changes, applies other phones' changes and uploads this phone's state. */
    suspend fun sync(): SyncResult = locked { syncLocked() }

    /**
     * First phone: checks the bucket, creates the family secret, uploads `family.bin` and records
     * this phone as a device (doc/sync.md, Pairing and first sync). The local family must exist.
     *
     * The secret is stored before the upload. If the upload reached the bucket but the phone never
     * heard back (connection lost, app closed), trying again finds a `family.bin` that opens with
     * that secret and carries on, rather than reporting the bucket as taken.
     */
    suspend fun setUpFirstPhone(
        bucket: String,
        accessKeyId: String,
        secretAccessKey: String,
        deviceLabel: String,
    ): SetupResult = locked {
        val bucketName = bucket.trim()
        val keyId = accessKeyId.trim()
        val secretKey = secretAccessKey.trim()
        val inputValid = PairingPayload.BUCKET_NAME.matches(bucketName) &&
            PairingPayload.ACCESS_KEY_ID.matches(keyId) &&
            secretKey.isNotEmpty()
        if (!inputValid) return@locked SetupResult.InvalidInput
        if (loadConfig() != null) return@locked SetupResult.AlreadyConfigured
        val family = store.observeAll(EntityKind.FAMILY).first().firstOrNull()
        val me = store.observeMyMemberId().first()
        if (family == null || me == null) return@locked SetupResult.NoFamily
        // Sync isn't configured, so a stored secret comes from an earlier attempt that was interrupted.
        val secret = secrets.get(SecretName.FAMILY_SECRET)
            ?: randomBytes(FamilyKeys.SECRET_BYTES).also { secrets.put(SecretName.FAMILY_SECRET, it) }
        try {
            mailboxes.open(bucketName, keyId, secretKey).use { mailbox ->
                val existing = mailbox.get(MailboxKeys.FAMILY, SyncFormat.MAX_SMALL_FILE_BYTES)
                if (existing == null) {
                    mailbox.put(MailboxKeys.FAMILY, sealMarker(secret, family.id, FIRST_KEY_EPOCH))
                } else if (!isOwnMarker(existing, secret, family.id)) {
                    return@locked SetupResult.BucketInUse
                }
            }
            secrets.put(SecretName.STORAGE_KEY, secretKey.toByteArray(Charsets.UTF_8))
            saveConfig(Config(bucketName, keyId, family.id, FIRST_KEY_EPOCH))
            val device = Device(store.deviceId(), me, deviceLabel.take(Limits.DEVICE_LABEL_MAX), storageKeyId = keyId)
            store.save(device)
            SetupResult.Done(RecoveryCode.encode(secret))
        } catch (e: MailboxException) {
            SetupResult.Failed(SyncError.of(e.kind))
        } finally {
            secret.fill(0)
        }
    }

    /**
     * The QR code text for a new phone with its own storage key (doc/security.md, Pairing). The
     * key is tried first, so a mistyped key is caught here rather than on the new phone.
     */
    suspend fun pairingCode(accessKeyId: String, secretAccessKey: String): PairingCodeResult = locked {
        val keyId = accessKeyId.trim()
        val secretKey = secretAccessKey.trim()
        if (!PairingPayload.ACCESS_KEY_ID.matches(keyId) || secretKey.isEmpty()) {
            return@locked PairingCodeResult.InvalidInput
        }
        val config = loadConfig() ?: return@locked PairingCodeResult.NotConfigured
        val secret = secrets.get(SecretName.FAMILY_SECRET)
            ?: return@locked PairingCodeResult.Failed(SyncError.SECRETS_MISSING)
        try {
            mailboxes.open(config.bucket, keyId, secretKey).use { mailbox ->
                if (mailbox.get(MailboxKeys.FAMILY, SyncFormat.MAX_SMALL_FILE_BYTES) == null) {
                    return@locked PairingCodeResult.Failed(SyncError.BUCKET_NOT_FOUND)
                }
            }
            val payload = PairingPayload(config.familyId, config.keyEpoch, secret, config.bucket, keyId, secretKey)
            val text = payload.encode()
            payload.wipe()
            PairingCodeResult.Code(text)
        } catch (e: MailboxException) {
            PairingCodeResult.Failed(SyncError.of(e.kind))
        } finally {
            secret.fill(0)
        }
    }

    /**
     * A new phone joins with the scanned code: checks it by decrypting `family.bin`, stores the
     * secrets and downloads the family's data. Then [completeJoin] records which member it is.
     */
    suspend fun join(code: String): JoinResult = locked {
        val payload = PairingPayload.parse(code) ?: return@locked JoinResult.InvalidCode
        val secret = payload.secretCopy()
        try {
            if (loadConfig() != null || store.observeAll(EntityKind.FAMILY).first().isNotEmpty()) {
                return@locked JoinResult.AlreadySetUp
            }
            mailboxes.open(payload.bucket, payload.accessKeyId, payload.secretAccessKey).use { mailbox ->
                val file = mailbox.get(MailboxKeys.FAMILY, SyncFormat.MAX_SMALL_FILE_BYTES)
                    ?: return@locked JoinResult.FamilyNotFound
                val marker = try {
                    openMarker(file, secret, payload.familyId, payload.keyEpoch)
                } catch (e: SyncFileException) {
                    return@locked JoinResult.WrongCode
                }
                if (marker.family != payload.familyId) return@locked JoinResult.WrongCode
            }
            secrets.put(SecretName.FAMILY_SECRET, secret)
            secrets.put(SecretName.STORAGE_KEY, payload.secretAccessKey.toByteArray(Charsets.UTF_8))
            saveConfig(Config(payload.bucket, payload.accessKeyId, payload.familyId, payload.keyEpoch))
        } catch (e: MailboxException) {
            return@locked JoinResult.Failed(SyncError.of(e.kind))
        } finally {
            secret.fill(0)
            payload.wipe()
        }
        // The family's data; if this fails, the workers try again.
        syncLocked()
        JoinResult.Joined
    }

    /** The joined phone belongs to [memberId]; records it as a device of the family. */
    suspend fun completeJoin(memberId: String, deviceLabel: String): SaveResult {
        val config = loadConfig() ?: return SaveResult.NotFound
        val device = Device(store.deviceId(), memberId, deviceLabel.take(Limits.DEVICE_LABEL_MAX), config.accessKeyId)
        return store.saveAll(listOf(device), myMemberId = memberId)
    }

    private suspend fun syncLocked(): SyncResult {
        val config = loadConfig() ?: return SyncResult.NotConfigured
        val result = try {
            withSession(config) { session ->
                val uploaded = push(session)
                val (applied, problem) = pull(session)
                uploadState(session)
                SyncResult.Done(uploaded, applied, problem)
            }
        } catch (e: MailboxException) {
            SyncResult.Failed(SyncError.of(e.kind))
        }
        recordStatus(result)
        return result
    }

    private suspend fun withSession(config: Config, block: suspend (Session) -> SyncResult): SyncResult {
        val secret = secrets.get(SecretName.FAMILY_SECRET)
        val storageKey = secrets.get(SecretName.STORAGE_KEY)
        if (secret == null || storageKey == null) {
            secret?.fill(0)
            storageKey?.fill(0)
            return SyncResult.Failed(SyncError.SECRETS_MISSING)
        }
        val key = FamilyKeys.dataKey(secret, config.familyId)
        val aead = aeadFor(key)
        key.fill(0)
        secret.fill(0)
        val secretKey = storageKey.toString(Charsets.UTF_8)
        storageKey.fill(0)
        return mailboxes.open(config.bucket, config.accessKeyId, secretKey).use { mailbox ->
            block(Session(config, store.deviceId(), aead, mailbox))
        }
    }

    /** Uploads prepared bundles until the outbox is empty (doc/sync.md, Push). */
    private suspend fun push(session: Session): Int {
        var uploaded = 0
        while (true) {
            val prepared = store.prepareBundle(SyncFormat.MAX_BUNDLE_OPS) { seq, ops ->
                sealBundle(session, seq, ops)
            } ?: break
            session.mailbox.put(MailboxKeys.bundle(session.deviceId, prepared.seq), prepared.bytes)
            store.markUploaded(prepared.seq)
            uploaded++
        }
        return uploaded
    }

    /** Null when the bundle would exceed the size limit, so fewer ops are tried. */
    private fun sealBundle(session: Session, seq: Long, ops: List<Op>): ByteArray? {
        val config = session.config
        val bundle = Bundle(
            family = config.familyId,
            device = session.deviceId,
            seq = seq,
            createdAt = now(),
            ops = ops,
        )
        val content = SyncFormat.encodeBundle(bundle)
        if (content.size > SyncFormat.MAX_BUNDLE_BYTES && ops.size > 1) return null
        val identity = MailboxKeys.bundleIdentity(config.familyId, session.deviceId, seq)
        return SealedFile.seal(FileKind.BUNDLE, config.keyEpoch, identity, content, session.aead)
    }

    /** Applies other devices' new bundles in order; returns how many entities changed and any problem. */
    private suspend fun pull(session: Session): Pair<Int, SyncError?> {
        val listed = session.mailbox.list(MailboxKeys.STATE_PREFIX).mapNotNull { MailboxKeys.parseState(it) }
        val known = store.observeAll(EntityKind.DEVICE).first().filterNot { it.retired }.map { it.id }
        var applied = 0
        var problem: SyncError? = null
        for (device in (listed + known).toSortedSet() - session.deviceId) {
            val (count, deviceProblem) = pullDevice(session, device)
            applied += count
            problem = problem ?: deviceProblem
        }
        recordPeers(session, listed.filter { it != session.deviceId })
        return applied to problem
    }

    private suspend fun pullDevice(session: Session, device: String): Pair<Int, SyncError?> {
        val config = session.config
        var next = (store.appliedSeqs()[device] ?: 0L) + 1
        val seqs = session.mailbox.list(MailboxKeys.bundlePrefix(device), MailboxKeys.bundle(device, next - 1))
            .mapNotNull { MailboxKeys.parseBundle(it) }
            .filter { it.deviceId == device }
            .map { it.seq }
            .sorted()
        var applied = 0
        for (seq in seqs) {
            if (seq < next) continue
            // A missing number: cleaned up, or not visible yet. Waits for a later pull (or a snapshot, v1.1).
            if (seq > next) return applied to SyncError.WAITING_FOR_DATA
            val bundle = try {
                val file = session.mailbox.getChecked(MailboxKeys.bundle(device, seq), SyncFormat.MAX_BUNDLE_FILE_BYTES)
                    ?: return applied to null
                val identity = MailboxKeys.bundleIdentity(config.familyId, device, seq)
                SyncFormat.decodeBundle(SealedFile.open(file, FileKind.BUNDLE, config.keyEpoch, identity, session.aead))
            } catch (e: SyncFileException) {
                val error = when (e.reason) {
                    SyncFileException.Reason.KEY_EPOCH -> SyncError.KEY_CHANGED
                    SyncFileException.Reason.NEWER_SCHEMA -> SyncError.NEWER_APP_NEEDED
                    else -> SyncError.CORRUPT_FILE
                }
                return applied to error
            }
            if (bundle.schema > SyncFormat.SCHEMA) return applied to SyncError.NEWER_APP_NEEDED
            if (bundle.family != config.familyId || bundle.device != device || bundle.seq != seq) {
                return applied to SyncError.CORRUPT_FILE
            }
            applied += store.applyBundle(device, seq, bundle.ops)
            next = seq + 1
        }
        return applied to null
    }

    /** [Mailbox.get], with a file over [maxBytes] reported like one that fails decryption: that device waits. */
    private suspend fun Mailbox.getChecked(key: String, maxBytes: Int): ByteArray? =
        try {
            get(key, maxBytes)
        } catch (e: MailboxException) {
            if (e.kind != MailboxException.Kind.TOO_LARGE) throw e
            throw SyncFileException(SyncFileException.Reason.TOO_LARGE, "file too large", e)
        }

    private suspend fun uploadState(session: Session) {
        val config = session.config
        val state = DeviceState(
            device = session.deviceId,
            appVersion = appVersion,
            updatedAt = now(),
            lastSeq = store.lastUploadedSeq(),
            applied = store.appliedSeqs(),
        )
        val identity = MailboxKeys.stateIdentity(config.familyId, session.deviceId)
        val content = SyncFormat.encodeState(state)
        val file = SealedFile.seal(FileKind.STATE, config.keyEpoch, identity, content, session.aead)
        session.mailbox.put(MailboxKeys.state(session.deviceId), file)
    }

    /** Remembers when each other device last synced, for "Partner's phone synced 10 min ago". */
    private suspend fun recordPeers(session: Session, devices: List<String>) {
        val config = session.config
        val peers = parsePeers(store.localValue(KEY_PEERS)).toMutableMap()
        for (device in devices) {
            try {
                val file = session.mailbox.getChecked(MailboxKeys.state(device), SyncFormat.MAX_SMALL_FILE_BYTES)
                    ?: continue
                val identity = MailboxKeys.stateIdentity(config.familyId, device)
                val content = SealedFile.open(file, FileKind.STATE, config.keyEpoch, identity, session.aead)
                val state = SyncFormat.decodeState(content)
                peers[device] = state.updatedAt
            } catch (e: SyncFileException) {
                continue // Shown as not synced; the bundles themselves are checked separately.
            }
        }
        store.setLocalValues(mapOf(KEY_PEERS to peers.entries.joinToString(",") { "${it.key}=${it.value}" }))
    }

    private suspend fun recordStatus(result: SyncResult) {
        val values = when (result) {
            SyncResult.NotConfigured -> emptyMap()
            is SyncResult.Done ->
                mapOf(KEY_LAST_SUCCESS to now().toString(), KEY_ERROR to (result.problem?.name ?: ""))
            is SyncResult.Failed -> mapOf(KEY_ERROR to result.error.name)
        }
        if (values.isNotEmpty()) store.setLocalValues(values)
    }

    private fun sealMarker(secret: ByteArray, familyId: String, keyEpoch: Int): ByteArray {
        val key = FamilyKeys.dataKey(secret, familyId)
        val aead = aeadFor(key)
        key.fill(0)
        val marker = FamilyMarker(family = familyId, keyEpoch = keyEpoch, createdAt = now())
        return SealedFile.seal(
            kind = FileKind.FAMILY,
            keyEpoch = keyEpoch,
            identity = MailboxKeys.familyIdentity(familyId),
            plaintext = SyncFormat.encodeMarker(marker),
            aead = aead,
            clearPrefix = FamilyKeys.familyIdBytes(familyId),
        )
    }

    /** True if [file] is a `family.bin` sealed with [secret] for [familyId]: this phone's own upload. */
    private fun isOwnMarker(file: ByteArray, secret: ByteArray, familyId: String): Boolean =
        try {
            openMarker(file, secret, familyId, FIRST_KEY_EPOCH).family == familyId
        } catch (e: SyncFileException) {
            false
        }

    private fun openMarker(file: ByteArray, secret: ByteArray, familyId: String, keyEpoch: Int): FamilyMarker {
        val key = FamilyKeys.dataKey(secret, familyId)
        val aead = aeadFor(key)
        key.fill(0)
        val identity = MailboxKeys.familyIdentity(familyId)
        val content = SealedFile.open(file, FileKind.FAMILY, keyEpoch, identity, aead, FamilyKeys.FAMILY_ID_BYTES)
        return SyncFormat.decodeMarker(content)
    }

    private suspend fun loadConfig(): Config? {
        val bucket = store.localValue(KEY_BUCKET) ?: return null
        val keyId = store.localValue(KEY_ACCESS_KEY_ID) ?: return null
        val familyId = store.localValue(KEY_FAMILY_ID) ?: return null
        val keyEpoch = store.localValue(KEY_KEY_EPOCH)?.toIntOrNull() ?: return null
        return Config(bucket, keyId, familyId, keyEpoch)
    }

    private suspend fun saveConfig(config: Config) {
        store.setLocalValues(
            mapOf(
                KEY_ACCESS_KEY_ID to config.accessKeyId,
                KEY_FAMILY_ID to config.familyId,
                KEY_KEY_EPOCH to config.keyEpoch.toString(),
                // Written last in the same transaction: its presence means "configured".
                KEY_BUCKET to config.bucket,
            ),
        )
    }

    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    private fun parseInstant(text: String): Instant? =
        try {
            Instant.parse(text)
        } catch (e: DateTimeParseException) {
            null
        }

    private fun parsePeers(text: String?): Map<String, Instant> =
        text.orEmpty().split(',').mapNotNull { entry ->
            val (device, time) = entry.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            parseInstant(time)?.let { device to it }
        }.toMap()

    companion object {
        private const val FIRST_KEY_EPOCH = 1
        private const val KEY_BUCKET = "sync.bucket"
        private const val KEY_ACCESS_KEY_ID = "sync.accessKeyId"
        private const val KEY_FAMILY_ID = "sync.familyId"
        private const val KEY_KEY_EPOCH = "sync.keyEpoch"
        private const val KEY_LAST_SUCCESS = "sync.lastSuccess"
        private const val KEY_ERROR = "sync.error"
        private const val KEY_PEERS = "sync.peers"

        /** Production wiring: OVH storage, Tink, `SecureRandom`. */
        fun create(store: LocalStore, secrets: SecretStore, clock: Clock, appVersion: String): SyncEngine {
            val random = SecureRandom()
            return SyncEngine(
                store = store,
                secrets = secrets,
                mailboxes = MailboxFactory { bucket, keyId, secretKey -> S3Mailbox(bucket, keyId, secretKey) },
                aeadFor = { key -> TinkAead(key) },
                clock = clock,
                randomBytes = { size -> ByteArray(size).also(random::nextBytes) },
                appVersion = appVersion,
            )
        }
    }
}
