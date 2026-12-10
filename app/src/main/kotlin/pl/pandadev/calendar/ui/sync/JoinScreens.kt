package pl.pandadev.calendar.ui.sync

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import pl.pandadev.calendar.BuildConfig
import pl.pandadev.calendar.R
import pl.pandadev.calendar.core.model.MemberKind
import pl.pandadev.calendar.ui.common.MemberAvatar
import pl.pandadev.calendar.ui.common.ScreenLockWarning
import pl.pandadev.calendar.ui.containerViewModel

/**
 * A new phone joins by scanning the code shown under Family → Add phone on a paired phone. Google's
 * code scanner needs no camera permission (doc/coding-rules.md, Stack).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoinScreen(onBack: () -> Unit) {
    val viewModel = containerViewModel { JoinViewModel(it.syncEngine) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pasted by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.join_button)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.join_intro), style = MaterialTheme.typography.bodyMedium)
            ScreenLockWarning()
            state.message?.let { Text(joinMessageText(it), color = MaterialTheme.colorScheme.error) }
            state.syncError?.let { Text(syncErrorText(it), color = MaterialTheme.colorScheme.error) }
            if (state.working) {
                CircularProgressIndicator()
            } else {
                Button(
                    onClick = {
                        val options = GmsBarcodeScannerOptions.Builder()
                            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                            .build()
                        GmsBarcodeScanning.getClient(context, options).startScan()
                            .addOnSuccessListener { barcode -> barcode.rawValue?.let(viewModel::join) }
                            .addOnFailureListener { viewModel.scanFailed() }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.join_scan))
                }
                if (BuildConfig.DEBUG) {
                    // Two emulators can't scan each other's screens.
                    OutlinedTextField(
                        value = pasted,
                        onValueChange = { pasted = it },
                        label = { Text(stringResource(R.string.join_paste)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = { viewModel.join(pasted) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.join_submit))
                    }
                }
            }
        }
    }
}

@Composable
private fun joinMessageText(message: JoinMessage): String = stringResource(
    when (message) {
        JoinMessage.INVALID_CODE -> R.string.join_invalid
        JoinMessage.FAMILY_NOT_FOUND -> R.string.join_family_not_found
        JoinMessage.WRONG_CODE -> R.string.join_wrong_code
        JoinMessage.ALREADY_SET_UP -> R.string.join_already
        JoinMessage.SCAN_FAILED -> R.string.join_scan_failed
    },
)

/** Joined; the first download hasn't brought the family yet (offline, or still running). */
@Composable
fun DownloadingScreen() {
    val viewModel = containerViewModel { DownloadingViewModel(it.syncEngine, it.syncScheduler) }
    val status by viewModel.status.collectAsStateWithLifecycle()
    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator()
            Text(stringResource(R.string.downloading_title), style = MaterialTheme.typography.titleMedium)
            status?.error?.let { error ->
                Text(syncErrorText(error), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = viewModel::retry) { Text(stringResource(R.string.try_again)) }
            }
        }
    }
}

/** Joined phone: pick the member who uses it, so their events show as "Me". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChooseMemberScreen() {
    val viewModel = containerViewModel { ChooseMemberViewModel(it.localStore, it.syncEngine, it.syncScheduler) }
    val family by viewModel.family.collectAsStateWithLifecycle()
    val members = family.members.sortedBy { it.kind != MemberKind.ADULT }
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.choose_member_title)) }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Text(
                    text = stringResource(R.string.choose_member_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
            items(members, key = { it.id }) { member ->
                ListItem(
                    headlineContent = { Text(member.name) },
                    leadingContent = { MemberAvatar(member, size = 36.dp) },
                    modifier = Modifier.clickable { viewModel.choose(member.id) },
                )
            }
        }
    }
}
