package pl.pandadev.calendar.ui.sync

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlinx.coroutines.delay
import pl.pandadev.calendar.BuildConfig
import pl.pandadev.calendar.R
import pl.pandadev.calendar.ui.common.SecureScreen
import pl.pandadev.calendar.ui.common.confirmScreenLock
import pl.pandadev.calendar.ui.containerViewModel

private const val CODE_SECONDS = 120
private const val QR_PIXELS = 720
private const val SECONDS_PER_MINUTE = 60

/**
 * The new phone's storage key, then, after confirming the screen lock, a QR code for it to scan;
 * hidden after two minutes. The screen can't be captured.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPhoneScreen(onDone: () -> Unit) {
    val viewModel = containerViewModel { AddPhoneViewModel(it.syncEngine) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    SecureScreen()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.add_phone)) },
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
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val code = state.code
            if (code != null) {
                PairingCodeView(code, onHide = viewModel::hideCode, onDone = onDone)
            } else {
                KeyFields(state, viewModel)
            }
        }
    }
}

@Composable
private fun KeyFields(state: AddPhoneUiState, viewModel: AddPhoneViewModel) {
    Text(
        text = stringResource(R.string.add_phone_intro),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        val text = when (message) {
            SetupMessage.InvalidInput -> stringResource(R.string.storage_invalid)
            SetupMessage.BucketInUse, SetupMessage.AlreadyConfigured -> stringResource(R.string.sync_not_set_up)
            is SetupMessage.Sync -> syncErrorText(message.error)
        }
        Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
    if (state.working) {
        CircularProgressIndicator()
    } else {
        val context = LocalContext.current
        val title = stringResource(R.string.add_phone)
        Button(
            onClick = { confirmScreenLock(context, title, viewModel::showCode) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.add_phone_show))
        }
    }
}

@Composable
private fun PairingCodeView(code: String, onHide: () -> Unit, onDone: () -> Unit) {
    val image = remember(code) { qrCode(code, QR_PIXELS) }
    var secondsLeft by remember(code) { mutableIntStateOf(CODE_SECONDS) }
    LaunchedEffect(code) {
        while (secondsLeft > 0) {
            delay(1_000)
            secondsLeft--
        }
        onHide()
    }
    Text(stringResource(R.string.add_phone_scan), style = MaterialTheme.typography.bodyLarge)
    Image(
        bitmap = image,
        contentDescription = stringResource(R.string.add_phone_qr_description),
        modifier = Modifier.size(280.dp),
    )
    val minutes = secondsLeft / SECONDS_PER_MINUTE
    val countdown = String.format(Locale.ROOT, "%d:%02d", minutes, secondsLeft % SECONDS_PER_MINUTE)
    Text(
        text = stringResource(R.string.add_phone_hides, countdown),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (BuildConfig.DEBUG) {
        // Two emulators can't scan each other's screens; release builds have no way to copy the secret.
        val context = LocalContext.current
        TextButton(
            onClick = {
                val clip = ClipData.newPlainText("pairing", code)
                clip.description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            },
        ) {
            Text(stringResource(R.string.add_phone_copy))
        }
    }
    Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.done))
    }
}
