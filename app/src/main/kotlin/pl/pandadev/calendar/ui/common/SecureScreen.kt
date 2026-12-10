package pl.pandadev.calendar.ui.common

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import pl.pandadev.calendar.R

/**
 * While this is in the composition, the window can't be captured in screenshots, screen
 * recordings or the recent-apps preview (doc/security.md, Pairing). For screens that show or take
 * secrets (SEC-STO-5). Call it once per screen: the first one to leave clears the protection.
 */
@Composable
fun SecureScreen() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** A warning when the phone has no screen lock, which the protection of its data depends on (SEC-STO-8). */
@Composable
fun ScreenLockWarning() {
    val context = LocalContext.current
    val locked = remember(context) { context.hasScreenLock() }
    if (!locked) {
        Text(
            text = stringResource(R.string.screen_lock_missing),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/**
 * Runs [onConfirmed] once the user has confirmed the phone's screen lock (fingerprint, face, PIN,
 * pattern or password), asked every time (SEC-AUT-1). A phone with no screen lock has nothing to
 * confirm, so [onConfirmed] runs at once. Cancelling does nothing.
 */
fun confirmScreenLock(context: Context, title: String, onConfirmed: () -> Unit) {
    if (!context.hasScreenLock()) {
        onConfirmed()
        return
    }
    val callback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onConfirmed()
    }
    val allowed = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    BiometricPrompt.Builder(context)
        .setTitle(title)
        .setAllowedAuthenticators(allowed)
        .build()
        .authenticate(CancellationSignal(), context.mainExecutor, callback)
}

private fun Context.hasScreenLock(): Boolean = getSystemService(KeyguardManager::class.java).isDeviceSecure
