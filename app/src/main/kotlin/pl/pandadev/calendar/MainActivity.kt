package pl.pandadev.calendar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import pl.pandadev.calendar.ui.App
import pl.pandadev.calendar.ui.LocalAppContainer
import pl.pandadev.calendar.ui.theme.FamilyCalendarTheme

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        (application as CalendarApplication).container.syncIfConfigured()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CalendarApplication).container
        setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                FamilyCalendarTheme {
                    App()
                }
            }
        }
    }
}
