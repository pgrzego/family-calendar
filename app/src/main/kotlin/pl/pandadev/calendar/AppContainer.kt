package pl.pandadev.calendar

import android.content.Context
import java.time.Clock
import pl.pandadev.calendar.data.crypto.SecretStore

/**
 * Manual dependency injection: every long-lived object is created here and handed to the classes
 * that need it through their constructors. No hidden singletons.
 */
class AppContainer(context: Context) {
    /** The only wall clock in the app (doc/coding-rules.md, Architecture rule 6). */
    val clock: Clock = Clock.systemUTC()

    val secretStore: SecretStore = SecretStore.create(context.applicationContext)
}
