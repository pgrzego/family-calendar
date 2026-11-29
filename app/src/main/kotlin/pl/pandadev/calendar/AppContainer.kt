package pl.pandadev.calendar

import android.content.Context
import java.time.Clock
import java.time.ZoneId
import pl.pandadev.calendar.core.model.IdGenerator
import pl.pandadev.calendar.core.model.RandomUuidGenerator
import pl.pandadev.calendar.data.crypto.SecretStore
import pl.pandadev.calendar.data.local.LocalStore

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
}
