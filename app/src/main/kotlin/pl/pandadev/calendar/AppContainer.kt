package pl.pandadev.calendar

import android.content.Context
import java.time.Clock
import java.time.ZoneId
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.pandadev.calendar.core.model.IdGenerator
import pl.pandadev.calendar.core.model.RandomUuidGenerator
import pl.pandadev.calendar.data.crypto.SecretStore
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.data.sync.SyncEngine
import pl.pandadev.calendar.data.sync.SyncScheduler
import pl.pandadev.calendar.reminders.ReminderNotifier
import pl.pandadev.calendar.reminders.ReminderScheduler

/**
 * Manual dependency injection: every long-lived object is created here and handed to the classes
 * that need it through their constructors. No hidden singletons.
 */
class AppContainer(context: Context) {
    /** The only wall clock in the app (doc/coding-rules.md, Architecture rule 6). */
    val clock: Clock = Clock.systemUTC()

    /** The phone's current time zone, read when needed: it changes when travelling. */
    fun zone(): ZoneId = ZoneId.systemDefault()

    /** The only source of new entity IDs (same rule). */
    val ids: IdGenerator = RandomUuidGenerator

    val secretStore: SecretStore = SecretStore.create(context.applicationContext)

    /** Opening the database is lazy; Room does no disk work until the first query. */
    val localStore: LocalStore = LocalStore.create(context.applicationContext, clock)

    val syncEngine: SyncEngine = SyncEngine.create(localStore, secretStore, clock, BuildConfig.VERSION_NAME)

    val syncScheduler: SyncScheduler = SyncScheduler(context.applicationContext)

    val reminderNotifier: ReminderNotifier = ReminderNotifier(context.applicationContext)

    val reminderScheduler: ReminderScheduler =
        ReminderScheduler(context.applicationContext, localStore, clock, ::zone, reminderNotifier)

    /**
     * Lives as long as the process; only for starting background work. A failure there is logged
     * instead of closing the app, and the next trigger tries again.
     */
    private val scope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.Default +
            CoroutineExceptionHandler { _, e -> Logger.warn("background work failed", e) },
    )

    /** Once sync is set up: sync every 15 minutes, and upload soon after each local edit. */
    fun startSyncTriggers() {
        scope.launch {
            val configured = syncEngine.observeStatus().map { it.configured }.distinctUntilChanged()
            combine(configured, localStore.observePendingCount()) { isConfigured, pending -> isConfigured to pending }
                .collect { (isConfigured, pending) ->
                    if (isConfigured) {
                        syncScheduler.startPeriodic()
                        if (pending > 0) syncScheduler.requestPush()
                    }
                }
        }
    }

    /** The app came to the foreground. */
    fun syncIfConfigured() {
        scope.launch {
            if (syncEngine.isConfigured()) syncScheduler.syncNow()
        }
    }

    /**
     * Keeps the reminder alarm in step with the events (edited here or arriving by sync), this
     * phone's reminders and its defaults. Runs once at start, which covers app updates.
     */
    fun startReminderTriggers() {
        reminderNotifier.createChannel()
        scope.launch {
            combine(
                localStore.observeDataChanges(),
                localStore.observeReminderSets(),
                localStore.observeReminderDefaults(),
            ) { _, _, _ -> }
                .collectLatest {
                    // A sync applies many changes in a row; update once they settle. An update
                    // that has started finishes, so no reminder is shown twice.
                    delay(1.seconds)
                    withContext(NonCancellable) { reminderScheduler.update() }
                }
        }
    }

    /** For broadcast receivers: runs [block] in the background, outliving the receiver call. */
    fun runInBackground(block: suspend () -> Unit) {
        scope.launch { block() }
    }
}
