package pl.pandadev.calendar

import android.content.Context
import java.time.Clock
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import pl.pandadev.calendar.core.model.IdGenerator
import pl.pandadev.calendar.core.model.RandomUuidGenerator
import pl.pandadev.calendar.data.crypto.SecretStore
import pl.pandadev.calendar.data.local.LocalStore
import pl.pandadev.calendar.data.sync.SyncEngine
import pl.pandadev.calendar.data.sync.SyncScheduler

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

    /** Lives as long as the process; only for starting background work. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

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
}
