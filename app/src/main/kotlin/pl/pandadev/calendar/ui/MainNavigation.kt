package pl.pandadev.calendar.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.reflect.KClass
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import pl.pandadev.calendar.R
import pl.pandadev.calendar.reminders.EventLink
import pl.pandadev.calendar.ui.agenda.AgendaScreen
import pl.pandadev.calendar.ui.event.EventEditorScreen
import pl.pandadev.calendar.ui.sync.AddPhoneScreen
import pl.pandadev.calendar.ui.sync.FamilyScreen
import pl.pandadev.calendar.ui.sync.StorageSetupScreen

@Serializable
data object AgendaRoute

@Serializable
data object MonthRoute

@Serializable
data object FamilyRoute

@Serializable
data object StorageSetupRoute

@Serializable
data object AddPhoneRoute

/**
 * Edits [eventId] (at [occurrence], the ISO original start, for a repeating event), or creates a
 * new event on [date] (ISO `yyyy-MM-dd`) when [eventId] is null.
 */
@Serializable
data class EditorRoute(val eventId: String? = null, val date: String? = null, val occurrence: String? = null)

private enum class Tab(
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    val route: KClass<*>,
) {
    AGENDA(R.string.nav_agenda, R.drawable.ic_agenda, AgendaRoute::class),
    MONTH(R.string.nav_month, R.drawable.ic_month, MonthRoute::class),
    FAMILY(R.string.nav_family, R.drawable.ic_family, FamilyRoute::class),
}

/**
 * The main screens after setup. The editor opens full screen, without the bottom bar; it also
 * opens for [eventToOpen], the event of a tapped reminder.
 */
@Composable
fun MainNavigation(eventToOpen: EventLink?, onEventOpened: () -> Unit) {
    val navController = rememberNavController()
    val bottomBar: @Composable () -> Unit = { TabBar(navController) }
    AskForNotifications()
    LaunchedEffect(eventToOpen) {
        val link = eventToOpen ?: return@LaunchedEffect
        navController.navigate(EditorRoute(eventId = link.eventId, occurrence = link.occurrence?.toString()))
        onEventOpened()
    }
    NavHost(navController = navController, startDestination = AgendaRoute) {
        composable<AgendaRoute> {
            AgendaScreen(
                onOpenEvent = { id, occurrence ->
                    navController.navigate(EditorRoute(eventId = id, occurrence = occurrence?.toString()))
                },
                onNewEvent = { date -> navController.navigate(EditorRoute(date = date.toString())) },
                bottomBar = bottomBar,
            )
        }
        composable<MonthRoute> { PlaceholderScreen(Tab.MONTH, bottomBar) }
        composable<FamilyRoute> {
            FamilyScreen(
                onSetUpSync = { navController.navigate(StorageSetupRoute) },
                onAddPhone = { navController.navigate(AddPhoneRoute) },
                bottomBar = bottomBar,
            )
        }
        composable<StorageSetupRoute> { StorageSetupScreen(onDone = { navController.popBackStack() }) }
        composable<AddPhoneRoute> { AddPhoneScreen(onDone = { navController.popBackStack() }) }
        composable<EditorRoute> { entry ->
            val route = entry.toRoute<EditorRoute>()
            EventEditorScreen(
                eventId = route.eventId,
                date = route.date?.let { LocalDate.parse(it) },
                occurrence = route.occurrence?.let { LocalDateTime.parse(it) },
                onDone = { navController.popBackStack() },
            )
        }
    }
}

/**
 * Reminders need notifications (Android 13+). The first time the main screens show, a short
 * explanation comes before Android's question (SEC-PLT-7); it isn't repeated. Family → Reminders
 * links to the settings while notifications are off.
 */
@Composable
private fun AskForNotifications() {
    val context = LocalContext.current
    val store = LocalAppContainer.current.localStore
    val scope = rememberCoroutineScope()
    var explaining by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted && !store.notificationsAsked()) explaining = true
    }
    if (explaining) {
        val answer: (Boolean) -> Unit = { allow ->
            explaining = false
            scope.launch { store.setNotificationsAsked() }
            if (allow) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        AlertDialog(
            onDismissRequest = { answer(false) },
            title = { Text(stringResource(R.string.notifications_ask_title)) },
            text = { Text(stringResource(R.string.notifications_ask_text)) },
            confirmButton = {
                TextButton(onClick = { answer(true) }) { Text(stringResource(R.string.notifications_ask_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { answer(false) }) { Text(stringResource(R.string.notifications_ask_later)) }
            },
        )
    }
}

@Composable
private fun TabBar(navController: NavHostController) {
    val entry by navController.currentBackStackEntryAsState()
    val destination = entry?.destination
    NavigationBar {
        Tab.entries.forEach { tab ->
            NavigationBarItem(
                selected = destination?.hierarchy?.any { it.hasRoute(tab.route) } == true,
                onClick = { navController.navigateToTab(tab) },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}

private fun NavHostController.navigateToTab(tab: Tab) {
    val options: NavOptionsBuilder.() -> Unit = {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    when (tab) {
        Tab.AGENDA -> navigate(AgendaRoute, options)
        Tab.MONTH -> navigate(MonthRoute, options)
        Tab.FAMILY -> navigate(FamilyRoute, options)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaceholderScreen(tab: Tab, bottomBar: @Composable () -> Unit) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(tab.label)) }) },
        bottomBar = bottomBar,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.placeholder_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
