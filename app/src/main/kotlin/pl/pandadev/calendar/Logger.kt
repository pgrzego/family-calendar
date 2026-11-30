package pl.pandadev.calendar

import android.util.Log

/**
 * The app's only way to log (SEC-STO-4). Messages are fixed texts, never data. Release builds log
 * just the type of an error, because error messages can quote stored data.
 */
object Logger {
    private const val TAG = "FamilyCalendar"

    fun warn(message: String, error: Throwable? = null) {
        when {
            error == null -> Log.w(TAG, message)
            BuildConfig.DEBUG -> Log.w(TAG, message, error)
            else -> Log.w(TAG, "$message (${error.javaClass.name})")
        }
    }
}
