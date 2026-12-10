package pl.pandadev.calendar.data.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.pandadev.calendar.core.model.Audience
import pl.pandadev.calendar.core.model.Calendar
import pl.pandadev.calendar.core.model.CalendarKind
import pl.pandadev.calendar.core.model.EntityKind
import pl.pandadev.calendar.core.model.Event
import pl.pandadev.calendar.core.model.EventTime
import pl.pandadev.calendar.core.model.Family
import pl.pandadev.calendar.core.model.Member
import pl.pandadev.calendar.core.model.MemberKind
import pl.pandadev.calendar.core.sync.FamilyKeys
import pl.pandadev.calendar.core.sync.MailboxKeys
import pl.pandadev.calendar.core.sync.PairingPayload
import pl.pandadev.calendar.core.sync.RecoveryCode
import pl.pandadev.calendar.core.sync.SyncFormat
import pl.pandadev.calendar.data.local.AppDatabase
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.data.local.SaveResult

/** Two phones syncing through an in-memory mailbox, with real Room databases and Tink. */
@RunWith(AndroidJUnit4::class)
class SyncEngineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val clock = Clock.fixed(Instant.parse("2026-12-01T18:00:00Z"), ZoneOffset.UTC)
    private val storage = FakeStorage()

    private val phones = mutableListOf<AppDatabase>()

    private fun phone(fill: Byte): Pair<LocalStore, SyncEngine> {
        val db = AppDatabase.inMemory(context).also { phones += it }
        val store = LocalStore(db, clock) { size -> ByteArray(size) { fill } }
        val engine = SyncEngine(
            store = store,
            secrets = FakeSecretStore(),
            mailboxes = storage.factory,
            aeadFor = { TinkAead(it) },
            clock = clock,
            randomBytes = { size -> ByteArray(size) { (it + fill).toByte() } },
            appVersion = "test",
        )
        return store to engine
    }

    private fun uuid(n: Int) = "6f1c2a0e-0000-4000-8000-" + n.toString().padStart(12, '0')

    private val family = Family(uuid(1), "Our family")
    private val calendar = Calendar(uuid(4), "Family", CalendarKind.FAMILY)
    private val me = Member(uuid(2), "Piotr", MemberKind.ADULT, colorSlot = 0, sortOrder = 0)
    private val partner = Member(uuid(3), "Partner", MemberKind.ADULT, colorSlot = 1, sortOrder = 1)
    private val swimming = Event(
        id = uuid(10),
        calendarId = calendar.id,
        title = "Swimming lesson",
        time = EventTime.Timed(
            LocalDateTime.parse("2026-12-03T17:30"),
            LocalDateTime.parse("2026-12-03T18:30"),
            ZoneId.of("Europe/Warsaw"),
        ),
        audience = Audience.EVERYONE,
    )

    @After
    fun close() {
        phones.forEach { it.close() }
    }

    /** Phone A with the family set up locally and in the mailbox. */
    private suspend fun firstPhone(): Pair<LocalStore, SyncEngine> {
        val (store, engine) = phone(1)
        assertEquals(SaveResult.Saved, store.saveAll(listOf(family, calendar, me, partner), myMemberId = me.id))
        store.save(swimming)
        val setup = engine.setUpFirstPhone(FakeStorage.BUCKET, "KEYA", "secret-a", "Phone A")
        assertTrue(setup.toString(), setup is SetupResult.Done)
        assertNotNull(RecoveryCode.decode((setup as SetupResult.Done).recoveryCode))
        return store to engine
    }

    private suspend fun secondPhone(engineA: SyncEngine): Pair<LocalStore, SyncEngine> {
        val code = engineA.pairingCode("KEYB", "secret-b")
        assertTrue(code.toString(), code is PairingCodeResult.Code)
        val (store, engine) = phone(2)
        assertEquals(JoinResult.Joined, engine.join((code as PairingCodeResult.Code).text))
        assertEquals(SaveResult.Saved, engine.completeJoin(partner.id, "Phone B"))
        return store to engine
    }

    private fun bundleKeys(store: LocalStore) = runBlocking {
        storage.files.keys.filter { it.startsWith(MailboxKeys.bundlePrefix(store.deviceId())) }
    }

    @Test
    fun twoPhonesExchangeChanges() = runBlocking<Unit> {
        val (storeA, engineA) = firstPhone()
        assertTrue(engineA.sync() is SyncResult.Done)
        assertTrue(MailboxKeys.FAMILY in storage.files)

        val (storeB, engineB) = secondPhone(engineA)
        assertEquals("Swimming lesson", storeB.get(EntityKind.EVENT, swimming.id)?.title)
        assertEquals(partner.id, storeB.observeMyMemberId().first())

        val edited = requireNotNull(storeB.get(EntityKind.EVENT, swimming.id)).copy(location = "City pool")
        storeB.save(edited)
        assertTrue(engineB.sync() is SyncResult.Done)
        val result = engineA.sync()
        assertEquals(SyncResult.Done(uploaded = 0, applied = 2, problem = null), result)
        assertEquals("City pool", storeA.get(EntityKind.EVENT, swimming.id)?.location)
        assertEquals(2, storeA.observeAll(EntityKind.DEVICE).first().size)
        assertTrue(storeB.deviceId() in engineA.observeStatus().first().peers)
    }

    @Test
    fun storageIsNeverUsedOnTheMainThread() = runBlocking<Unit> {
        // The screens call the engine from the main thread; a real connection would crash there.
        withContext(Dispatchers.Main) {
            val (_, engineA) = firstPhone()
            assertTrue(engineA.sync() is SyncResult.Done)
            val (_, engineB) = secondPhone(engineA)
            assertTrue(engineB.sync() is SyncResult.Done)
        }
    }

    @Test
    fun setupInterruptedAfterTheUploadCanBeRetried() = runBlocking<Unit> {
        val (store, engine) = phone(1)
        assertEquals(SaveResult.Saved, store.saveAll(listOf(family, calendar, me, partner), myMemberId = me.id))
        storage.loseNextPutAnswer = true
        assertEquals(
            SetupResult.Failed(SyncError.OFFLINE),
            engine.setUpFirstPhone(FakeStorage.BUCKET, "KEYA", "secret-a", "Phone A"),
        )
        val uploaded = storage.files.getValue(MailboxKeys.FAMILY)

        val retry = engine.setUpFirstPhone(FakeStorage.BUCKET, "KEYA", "secret-a", "Phone A")
        assertTrue(retry.toString(), retry is SetupResult.Done)
        assertArrayEquals(uploaded, storage.files.getValue(MailboxKeys.FAMILY))
        // The family file matches the secret the phone kept, so another phone can join.
        secondPhone(engine)
    }

    @Test
    fun failedUploadIsRetriedWithTheSameNumber() = runBlocking<Unit> {
        val (storeA, engineA) = firstPhone()
        engineA.sync()
        storeA.save(swimming.copy(notes = "Goggles"))
        storage.failNextPut = MailboxException.Kind.OFFLINE
        assertEquals(SyncResult.Failed(SyncError.OFFLINE), engineA.sync())
        assertEquals(SyncError.OFFLINE, engineA.observeStatus().first().error)
        storeA.save(swimming.copy(notes = "Goggles and towel"))
        engineA.sync()
        val device = storeA.deviceId()
        assertEquals((1L..3L).map { MailboxKeys.bundle(device, it) }, bundleKeys(storeA))
        assertEquals(null, engineA.observeStatus().first().error)
    }

    @Test
    fun changedBundleIsNotApplied() = runBlocking<Unit> {
        val (storeA, engineA) = firstPhone()
        engineA.sync()
        val (storeB, engineB) = secondPhone(engineA)
        storeB.save(requireNotNull(storeB.get(EntityKind.EVENT, swimming.id)).copy(title = "Swim"))
        engineB.sync()
        val key = bundleKeys(storeB).last()
        val bytes = requireNotNull(storage.files[key])
        bytes[bytes.size - 1] = (bytes[bytes.size - 1] + 1).toByte()
        val result = engineA.sync() as SyncResult.Done
        assertEquals(SyncError.CORRUPT_FILE, result.problem)
        assertEquals("Swimming lesson", storeA.get(EntityKind.EVENT, swimming.id)?.title)
    }

    @Test
    fun oversizedFilesAreNotDownloaded() = runBlocking<Unit> {
        val (storeA, engineA) = firstPhone()
        engineA.sync()
        val (storeB, engineB) = secondPhone(engineA)
        storeB.save(requireNotNull(storeB.get(EntityKind.EVENT, swimming.id)).copy(title = "Swim"))
        engineB.sync()
        // Anyone with a storage key can put a huge file in a bundle's place (SEC-NET-6).
        storage.files[bundleKeys(storeB).last()] = ByteArray(SyncFormat.MAX_BUNDLE_FILE_BYTES + 1)
        val result = engineA.sync() as SyncResult.Done
        assertEquals(SyncError.CORRUPT_FILE, result.problem)
        assertEquals("Swimming lesson", storeA.get(EntityKind.EVENT, swimming.id)?.title)

        storage.files[MailboxKeys.FAMILY] = ByteArray(SyncFormat.MAX_SMALL_FILE_BYTES + 1)
        assertEquals(PairingCodeResult.Failed(SyncError.CORRUPT_FILE), engineA.pairingCode("KEYC", "secret-c"))
    }

    @Test
    fun missingBundleMakesThatDeviceWait() = runBlocking<Unit> {
        val (storeA, engineA) = firstPhone()
        engineA.sync()
        val (storeB, engineB) = secondPhone(engineA)
        engineA.sync()
        storeB.save(requireNotNull(storeB.get(EntityKind.EVENT, swimming.id)).copy(title = "Swim"))
        engineB.sync()
        storeB.save(requireNotNull(storeB.get(EntityKind.EVENT, swimming.id)).copy(title = "Swimming"))
        engineB.sync()
        storage.files.remove(bundleKeys(storeB).dropLast(1).last())
        val result = engineA.sync() as SyncResult.Done
        assertEquals(SyncError.WAITING_FOR_DATA, result.problem)
        assertEquals("Swimming lesson", storeA.get(EntityKind.EVENT, swimming.id)?.title)
    }

    @Test
    fun setupAndJoiningRejectWrongInput() = runBlocking<Unit> {
        val (_, engineA) = firstPhone()
        val (storeC, engineC) = phone(3)
        storeC.saveAll(listOf(Family(uuid(90), "Other"), Member(uuid(91), "Other", MemberKind.ADULT, 0, 0)), uuid(91))
        assertEquals(SetupResult.BucketInUse, engineC.setUpFirstPhone(FakeStorage.BUCKET, "KEYC", "secret-c", "C"))
        assertEquals(
            SetupResult.Failed(SyncError.ACCESS_DENIED),
            engineC.setUpFirstPhone(FakeStorage.BUCKET, "KEYC", "wrong", "C"),
        )
        assertEquals(SetupResult.InvalidInput, engineC.setUpFirstPhone("Bad Bucket", "KEYC", "secret-c", "C"))
        assertEquals(PairingCodeResult.Failed(SyncError.ACCESS_DENIED), engineA.pairingCode("KEYB", "wrong"))

        val (_, engineD) = phone(4)
        assertEquals(JoinResult.InvalidCode, engineD.join("hello"))
        val otherSecret = ByteArray(FamilyKeys.SECRET_BYTES) { 9 }
        val wrong = PairingPayload(family.id, 1, otherSecret, FakeStorage.BUCKET, "KEYB", "secret-b").encode()
        assertEquals(JoinResult.WrongCode, engineD.join(wrong))
    }
}
