package pl.pandadev.calendar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import pl.pandadev.calendar.ui.AppShell
import pl.pandadev.calendar.ui.theme.FamilyCalendarTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FamilyCalendarTheme {
                AppShell()
            }
        }
    }
}
