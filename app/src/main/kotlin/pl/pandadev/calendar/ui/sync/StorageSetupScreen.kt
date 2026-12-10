package pl.pandadev.calendar.ui.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.pandadev.calendar.R
import pl.pandadev.calendar.ui.common.ScreenLockWarning
import pl.pandadev.calendar.ui.common.SecureScreen
import pl.pandadev.calendar.ui.containerViewModel

/** Bucket name and this phone's storage key; then the recovery code, shown once. The screen can't be captured. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageSetupScreen(onDone: () -> Unit) {
    val viewModel = containerViewModel { StorageSetupViewModel(it.syncEngine, it.syncScheduler) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    SecureScreen()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sync_set_up)) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.editor_close))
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
            val code = state.recoveryCode
            if (code != null) {
                RecoveryCodeView(code, onDone)
            } else {
                StorageFields(state, viewModel)
            }
        }
    }
}

@Composable
private fun StorageFields(state: StorageSetupUiState, viewModel: StorageSetupViewModel) {
    Text(
        text = stringResource(R.string.storage_intro),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ScreenLockWarning()
    OutlinedTextField(
        value = state.bucket,
        onValueChange = viewModel::onBucketChange,
        label = { Text(stringResource(R.string.storage_bucket)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.accessKeyId,
        onValueChange = viewModel::onAccessKeyIdChange,
        label = { Text(stringResource(R.string.storage_key_id)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.secretKey,
        onValueChange = viewModel::onSecretKeyChange,
        label = { Text(stringResource(R.string.storage_secret)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    state.message?.let { message ->
        Text(
            text = setupMessageText(message),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (state.working) {
        CircularProgressIndicator()
    } else {
        Button(onClick = viewModel::connect, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.storage_connect))
        }
    }
}

@Composable
private fun setupMessageText(message: SetupMessage): String = when (message) {
    SetupMessage.InvalidInput -> stringResource(R.string.storage_invalid)
    SetupMessage.BucketInUse -> stringResource(R.string.storage_bucket_in_use)
    SetupMessage.AlreadyConfigured -> stringResource(R.string.storage_already)
    is SetupMessage.Sync -> syncErrorText(message.error)
}

/** The family secret for people. */
@Composable
private fun RecoveryCodeView(code: String, onDone: () -> Unit) {
    Text(stringResource(R.string.recovery_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.recovery_explanation), style = MaterialTheme.typography.bodyMedium)
    Text(
        text = code.split('-').chunked(GROUPS_PER_LINE).joinToString("\n") { it.joinToString("-") },
        style = MaterialTheme.typography.titleMedium,
        fontFamily = FontFamily.Monospace,
    )
    Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.recovery_done))
    }
}

private const val GROUPS_PER_LINE = 4
