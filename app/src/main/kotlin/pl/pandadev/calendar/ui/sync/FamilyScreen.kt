package pl.pandadev.calendar.ui.sync

import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import pl.pandadev.calendar.BuildConfig
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.MemberKind
import pl.pandadev.calendar.ui.common.Formats
import pl.pandadev.calendar.ui.common.MemberAvatar
import pl.pandadev.calendar.ui.common.currentLocale
import pl.pandadev.calendar.ui.common.memberLabel
import pl.pandadev.calendar.ui.containerViewModel

/** People, sync status, the family's phones and which build of the app this is (design: "Family"). */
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
            FamilyContent(current, locale, viewModel::syncNow, onSetUpSync, onAddPhone, Modifier.padding(padding))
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

        item { SectionTitle(R.string.family_app) }
        item { AppVersion(locale) }
    }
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
