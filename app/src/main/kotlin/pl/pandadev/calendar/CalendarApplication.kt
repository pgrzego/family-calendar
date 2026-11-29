package pl.pandadev.calendar

import android.app.Application

class CalendarApplication : Application() {
    /** Builds the app's objects once, on first use (doc/coding-rules.md, Architecture rule 5). */
    val container: AppContainer by lazy { AppContainer(this) }
}
