package pl.pandadev.calendar

import android.app.Application
import pl.pandadev.calendar.data.sync.SyncEngine
import pl.pandadev.calendar.data.sync.SyncEngineProvider

class CalendarApplication : Application(), SyncEngineProvider {
    /** Builds the app's objects once, on first use (doc/coding-rules.md, Architecture rule 5). */
    val container: AppContainer by lazy { AppContainer(this) }

    override val syncEngine: SyncEngine get() = container.syncEngine

    override fun onCreate() {
        super.onCreate()
        container.startSyncTriggers()
        container.startReminderTriggers()
    }
}
