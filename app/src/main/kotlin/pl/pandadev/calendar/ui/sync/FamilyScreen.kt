package pl.pandadev.calendar.ui.sync

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import pl.pandadev.calendar.BuildConfig
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.MemberKind
import pl.pandadev.calendar.core.model.Reminder
import pl.pandadev.calendar.core.model.ReminderDefaults
import pl.pandadev.calendar.ui.common.FamilyState
import pl.pandadev.calendar.ui.common.Formats
import pl.pandadev.calendar.ui.common.MemberAvatar
import pl.pandadev.calendar.ui.common.currentLocale
import pl.pandadev.calendar.ui.common.memberLabel
import pl.pandadev.calendar.ui.containerViewModel
import pl.pandadev.calendar.ui.event.ALL_DAY_REMINDERS
import pl.pandadev.calendar.ui.event.ReminderDialog
import pl.pandadev.calendar.ui.event.TIMED_REMINDERS
import pl.pandadev.calendar.ui.event.reminderText

/**
 * People, sync status, the family's phones, this phone's default reminders and which build of the
 * app this is (design: "Family").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamilyScreen(onSetUpSync: () -> Unit, onAddPhone: () -> Unit, bottomBar: @Composable () -> Unit) {
    val viewModel = containerViewModel { FamilyViewModel(it.localStore, it.syncEngine, it.syncScheduler, it.clock) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val locale = currentLocale()

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_family)) }) },
        bottomBar = bottomBar,
    ) { padding ->
        val current = state
        if (current != null) {
            FamilyContent(
                current = current,
                locale = locale,
                onSyncNow = viewModel::syncNow,
                onSetUpSync = onSetUpSync,
                onAddPhone = onAddPhone,
                onReminderDefaults = viewModel::setReminderDefaults,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun FamilyContent(
    current: FamilyUiState,
    locale: Locale,
    onSyncNow: () -> Unit,
    onSetUpSync: () -> Unit,
    onAddPhone: () -> Unit,
    onReminderDefaults: (ReminderDefaults) -> Unit,
    modifier: Modifier,
) {
    val family = current.family
    val sync = current.sync
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { SectionTitle(R.string.family_people) }
        items(family.members, key = { it.id }) { member ->
            ListItem(
                headlineContent = { Text(memberLabel(member, family.myMemberId)) },
                supportingContent = { Text(stringResource(kindLabel(member.kind))) },
                leadingContent = { MemberAvatar(member, size = 36.dp) },
            )
        }

        item { SectionTitle(R.string.family_sync) }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                if (!sync.configured) {
                    Text(stringResource(R.string.sync_not_set_up), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = onSetUpSync, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.sync_set_up))
                    }
                } else {
                    val synced = syncedText(sync.lastSuccess, current.now, locale)
                    Text(synced, style = MaterialTheme.typography.bodyLarge)
                    sync.error?.let {
                        Text(
                            text = syncErrorText(it),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    val pending = sync.pendingChanges
                    if (pending > 0) {
                        Text(
                            text = pluralStringResource(R.plurals.sync_pending, pending, pending),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onSyncNow) { Text(stringResource(R.string.sync_now)) }
                }
            }
        }

        if (sync.configured) {
            item { SectionTitle(R.string.family_phones) }
            items(current.devices, key = { it.id }) { device ->
                val owner = family.member(device.memberId)
                val status = if (device.id == current.thisDeviceId) {
                    stringResource(R.string.device_this_phone)
                } else {
                    syncedText(sync.peers[device.id], current.now, locale)
                }
                val ownerName = owner?.let { memberLabel(it, family.myMemberId) }
                ListItem(
                    headlineContent = { Text(device.label) },
                    supportingContent = { Text(listOfNotNull(ownerName, status).joinToString(" · ")) },
                )
            }
            item {
                OutlinedButton(onClick = onAddPhone, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(stringResource(R.string.add_phone))
                }
            }
        }

        item { SectionTitle(R.string.reminders_title) }
        item { ReminderDefaultsSection(current.reminderDefaults, family, onReminderDefaults) }

        item { SectionTitle(R.string.family_app) }
        item { AppVersion(locale) }
    }
}

private enum class DefaultsDialog { TIMED, ALL_DAY, MEMBERS }

/**
 * This phone's default reminders (doc/data-model.md, Local-only data), and a way to turn
 * notifications back on when they're off.
 */
@Composable
private fun ReminderDefaultsSection(
    defaults: ReminderDefaults,
    family: FamilyState,
    onChange: (ReminderDefaults) -> Unit,
) {
    val context = LocalContext.current
    var notificationsOn by remember { mutableStateOf(true) }
    // Checked again on return from the system settings.
    LifecycleResumeEffect(Unit) {
        notificationsOn = notificationsAllowed(context)
        onPauseOrDispose { }
    }
    var dialog by rememberSaveable { mutableStateOf<DefaultsDialog?>(null) }

    // One lazy-list item: its parts must be in a column, or they'd be drawn over each other.
    Column {
        if (!notificationsOn) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.notifications_off),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { openNotificationSettings(context) }) {
                    Text(stringResource(R.string.notifications_turn_on))
                }
            }
        }
        Text(
            text = stringResource(R.string.reminders_defaults_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        val none = stringResource(R.string.reminder_none)
        DefaultRow(R.string.reminders_default_timed, defaults.timed?.let { reminderText(it) } ?: none) {
            dialog = DefaultsDialog.TIMED
        }
        DefaultRow(R.string.reminders_default_all_day, defaults.allDay?.let { reminderText(it) } ?: none) {
            dialog = DefaultsDialog.ALL_DAY
        }
        val names = family.members.filter { it.id in defaults.memberIds }.map { memberLabel(it, family.myMemberId) }
        val whose = names.joinToString(", ").ifEmpty { stringResource(R.string.reminders_default_nobody) }
        DefaultRow(R.string.reminders_default_members, whose) { dialog = DefaultsDialog.MEMBERS }
    }

    when (dialog) {
        null -> Unit
        DefaultsDialog.TIMED -> ReminderDialog(
            title = stringResource(R.string.reminders_default_timed),
            options = TIMED_REMINDERS,
            selected = defaults.timed,
            allowNone = true,
            onPick = { reminder: Reminder? ->
                onChange(defaults.copy(timed = reminder))
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        DefaultsDialog.ALL_DAY -> ReminderDialog(
            title = stringResource(R.string.reminders_default_all_day),
            options = ALL_DAY_REMINDERS,
            selected = defaults.allDay,
            allowNone = true,
            onPick = { reminder: Reminder? ->
                onChange(defaults.copy(allDay = reminder))
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        DefaultsDialog.MEMBERS -> MembersDialog(
            family = family,
            selected = defaults.memberIds,
            onDone = { ids ->
                onChange(defaults.copy(memberIds = ids))
                dialog = null
            },
            onDismiss = { dialog = null },
        )
    }
}

@Composable
private fun DefaultRow(@StringRes label: Int, value: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        supportingContent = { Text(value) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}

/** Whose events get the defaults; several can be chosen. */
@Composable
private fun MembersDialog(
    family: FamilyState,
    selected: Set<String>,
    onDone: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var chosen by remember { mutableStateOf(selected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reminders_default_members)) },
        text = {
            Column {
                family.members.forEach { member ->
                    val checked = member.id in chosen
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = checked,
                                role = Role.Checkbox,
                                onValueChange = { on -> chosen = if (on) chosen + member.id else chosen - member.id },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Text(
                            text = memberLabel(member, family.myMemberId),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.reminders_members_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onDone(chosen) }) { Text(stringResource(R.string.done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

private fun notificationsAllowed(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED && NotificationManagerCompat.from(context).areNotificationsEnabled()

/** The app's page in the system's notification settings. */
private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    context.startActivity(intent)
}

/** Version, build number, commit and when this build was installed on this phone. */
@Composable
private fun AppVersion(locale: Locale) {
    val context = LocalContext.current
    val installed = remember(context) {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        Instant.ofEpochMilli(info.lastUpdateTime).atZone(ZoneId.systemDefault()).toLocalDateTime()
    }
    val version = stringResource(
        if (BuildConfig.DEBUG) R.string.app_version_debug else R.string.app_version,
        BuildConfig.VERSION_NAME,
        BuildConfig.VERSION_CODE,
    )
    val commit = BuildConfig.GIT_COMMIT.takeIf { it.isNotEmpty() }?.let {
        stringResource(if (BuildConfig.GIT_CHANGED) R.string.app_commit_changed else R.string.app_commit, it)
    }
    val installedText = stringResource(R.string.app_installed, Formats.dateTime(installed, locale))
    ListItem(
        headlineContent = { Text(version) },
        supportingContent = { Text(listOfNotNull(commit, installedText).joinToString("\n")) },
    )
}

@StringRes
private fun kindLabel(kind: MemberKind): Int =
    when (kind) {
        MemberKind.ADULT -> R.string.member_kind_adult
        MemberKind.CHILD -> R.string.member_kind_child
    }

@Composable
private fun SectionTitle(@StringRes text: Int) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}
