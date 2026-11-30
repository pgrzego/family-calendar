package pl.pandadev.calendar.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** The application provides the engine, so the worker needs no global state. */
interface SyncEngineProvider {
    val syncEngine: SyncEngine
}

/** Runs one sync. Transient failures (offline, server errors) are retried with backoff. */
class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val engine = (applicationContext as SyncEngineProvider).syncEngine
        return when (val result = engine.sync()) {
            SyncResult.NotConfigured, is SyncResult.Done -> Result.success()
            is SyncResult.Failed -> if (result.error.transient) Result.retry() else Result.failure()
        }
    }
}

/** When sync runs (doc/sync.md, Push and Pull): soon after edits, on demand, and every 15 minutes. */
class SyncScheduler(context: Context) {
    private val workManager = WorkManager.getInstance(context)
    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** After a local edit. Quick edits within the delay go into one bundle. */
    fun requestPush() = enqueue(PUSH_WORK, delaySeconds = PUSH_DELAY_SECONDS)

    /** The app came to the foreground, or the user asked. */
    fun syncNow() = enqueue(SYNC_NOW_WORK, delaySeconds = 0)

    fun startPeriodic() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(PERIOD_MINUTES, TimeUnit.MINUTES)
            .setConstraints(network)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun enqueue(name: String, delaySeconds: Long) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(network)
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, request)
    }

    private companion object {
        const val PUSH_WORK = "famcal-push"
        const val SYNC_NOW_WORK = "famcal-sync-now"
        const val PERIODIC_WORK = "famcal-periodic"
        const val PUSH_DELAY_SECONDS = 10L
        const val BACKOFF_SECONDS = 30L
        const val PERIOD_MINUTES = 15L
    }
}
