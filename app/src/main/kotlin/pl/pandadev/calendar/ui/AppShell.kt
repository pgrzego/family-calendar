package pl.pandadev.calendar.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import pl.pandadev.calendar.R
import pl.pandadev.calendar.ui.theme.FamilyCalendarTheme

private enum class Destination(
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    val showsNewEvent: Boolean,
) {
    AGENDA(R.string.nav_agenda, R.drawable.ic_agenda, showsNewEvent = true),
    MONTH(R.string.nav_month, R.drawable.ic_month, showsNewEvent = true),
    FAMILY(R.string.nav_family, R.drawable.ic_family, showsNewEvent = false),
}

/** Top-level layout from the design canvas: bottom navigation, "New event" button, content area. */
@Composable
fun AppShell() {
    var current by rememberSaveable { mutableStateOf(Destination.AGENDA) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = destination == current,
                        onClick = { current = destination },
                        icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                        label = { Text(stringResource(destination.label)) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (current.showsNewEvent) {
                ExtendedFloatingActionButton(
                    onClick = { /* Opens the new-event screen once it exists. */ },
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text(stringResource(R.string.action_new_event)) },
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.placeholder_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview
@Composable
private fun AppShellPreview() {
    FamilyCalendarTheme {
        AppShell()
    }
}
