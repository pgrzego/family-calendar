package pl.pandadev.calendar.ui.sync

import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.ULocale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import pl.pandadev.calendar.R
import pl.pandadev.calendar.data.sync.SyncError
import pl.pandadev.calendar.ui.common.Formats

@Composable
@ReadOnlyComposable
fun syncErrorText(error: SyncError): String = stringResource(
    when (error) {
        SyncError.OFFLINE -> R.string.sync_error_offline
        SyncError.SERVER -> R.string.sync_error_server
        SyncError.CLOCK_SKEW -> R.string.sync_error_clock
        SyncError.ACCESS_DENIED -> R.string.sync_error_access
        SyncError.BUCKET_NOT_FOUND -> R.string.sync_error_bucket
        SyncError.SECRETS_MISSING -> R.string.sync_error_secrets
        SyncError.CORRUPT_FILE -> R.string.sync_error_corrupt
        SyncError.NEWER_APP_NEEDED -> R.string.sync_error_newer_app
        SyncError.KEY_CHANGED -> R.string.sync_error_key_changed
        SyncError.WAITING_FOR_DATA -> R.string.sync_error_waiting
    },
)

/** "Synced 5 min ago", or "Not synced yet". */
@Composable
@ReadOnlyComposable
fun syncedText(time: Instant?, now: Instant, locale: Locale): String =
    if (time == null) {
        stringResource(R.string.sync_never)
    } else {
        stringResource(R.string.sync_last, relativeTime(time, now, locale, stringResource(R.string.just_now)))
    }

/** "5 minutes ago", "2 hours ago", or the date for anything older than a day. */
fun relativeTime(time: Instant, now: Instant, locale: Locale, justNow: String): String {
    val elapsed = Duration.between(time, now)
    val formatter = RelativeDateTimeFormatter.getInstance(ULocale.forLocale(locale))
    return when {
        elapsed.toMinutes() < 1 -> justNow
        elapsed.toHours() < 1 -> formatter.format(
            elapsed.toMinutes().toDouble(),
            RelativeDateTimeFormatter.Direction.LAST,
            RelativeDateTimeFormatter.RelativeUnit.MINUTES,
        )
        elapsed.toDays() < 1 -> formatter.format(
            elapsed.toHours().toDouble(),
            RelativeDateTimeFormatter.Direction.LAST,
            RelativeDateTimeFormatter.RelativeUnit.HOURS,
        )
        else -> Formats.date(time.atZone(ZoneId.systemDefault()).toLocalDate(), locale)
    }
}
