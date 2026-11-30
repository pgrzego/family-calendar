package pl.pandadev.calendar

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import pl.pandadev.calendar.reminders.EventLink
import pl.pandadev.calendar.reminders.ReminderNotifier
import pl.pandadev.calendar.ui.App
import pl.pandadev.calendar.ui.LocalAppContainer
import pl.pandadev.calendar.ui.theme.FamilyCalendarTheme

class MainActivity : ComponentActivity() {
    /** The event of a tapped reminder, until the main screens have opened it. */
    private val eventToOpen = mutableStateOf<EventLink?>(null)

    override fun onStart() {
        super.onStart()
        (application as CalendarApplication).container.syncIfConfigured()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CalendarApplication).container
        if (savedInstanceState == null) eventToOpen.value = ReminderNotifier.linkFrom(intent)
        setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                FamilyCalendarTheme {
                    App(eventToOpen = eventToOpen.value, onEventOpened = { eventToOpen.value = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        ReminderNotifier.linkFrom(intent)?.let { eventToOpen.value = it }
    }
}
