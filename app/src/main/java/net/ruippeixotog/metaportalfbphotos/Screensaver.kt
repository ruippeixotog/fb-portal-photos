package net.ruippeixotog.metaportalfbphotos

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Selects this app as the system screensaver and keeps it selected.
 *
 * The Portal launcher writes its own screensaver into `screensaver_components` every time it starts
 * (at boot, after updates or crashes). Once the user has chosen this app, the selection is restored
 * whenever the setting changes while this process is alive, shortly after boot, and every 15 minutes.
 * Writing the setting needs WRITE_SECURE_SETTINGS, granted over adb.
 */
object Screensaver {
    private const val TAG = "Screensaver"
    private const val COMPONENTS = "screensaver_components"
    private const val DEFAULT = "screensaver_default_component"
    private const val ENABLED = "screensaver_enabled"
    private const val ON_SLEEP = "screensaver_activate_on_sleep"

    private fun component(context: Context) = ComponentName(context, PhotosDreamService::class.java)

    /** The setting may hold the short (`pkg/.Class`) or full form of each component, comma-separated. */
    fun isSelected(context: Context): Boolean {
        val resolver = context.contentResolver
        if (Settings.Secure.getInt(resolver, ENABLED, 0) != 1) return false
        val value = Settings.Secure.getString(resolver, COMPONENTS) ?: return false
        return value.split(',').any { ComponentName.unflattenFromString(it.trim()) == component(context) }
    }

    /** Whether the user chose this app as the screensaver. */
    fun isWanted(context: Context): Boolean {
        val prefs = Prefs(context)
        if (prefs.wantScreensaver) return true
        // Selections made before this preference existed left the default component pointing here.
        val default = Settings.Secure.getString(context.contentResolver, DEFAULT)
        return default != null && ComponentName.unflattenFromString(default) == component(context)
    }

    /** Selects this app. Throws SecurityException when WRITE_SECURE_SETTINGS hasn't been granted. */
    fun select(context: Context) {
        val resolver = context.contentResolver
        val name = component(context).flattenToShortString()
        Settings.Secure.putString(resolver, COMPONENTS, name)
        Settings.Secure.putString(resolver, DEFAULT, name)
        Settings.Secure.putInt(resolver, ENABLED, 1)
        Settings.Secure.putInt(resolver, ON_SLEEP, 1)
        Prefs(context).wantScreensaver = true
    }

    /** Re-selects this app if the user wanted it and something else took over. */
    fun restoreIfNeeded(context: Context) {
        if (!isWanted(context) || isSelected(context)) return
        try {
            select(context)
            Log.i(TAG, "Screensaver selection restored")
        } catch (e: SecurityException) {
            Log.w(TAG, "Can't restore screensaver: WRITE_SECURE_SETTINGS not granted")
        }
    }

    /** Starts watching the setting for this process's lifetime, and schedules the periodic check. */
    fun watch(context: Context) {
        val app = context.applicationContext
        app.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(COMPONENTS),
            false,
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = restoreIfNeeded(app)
            },
        )
        WorkManager.getInstance(app).enqueueUniquePeriodicWork(
            "screensaver-guard",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<GuardWorker>(15, TimeUnit.MINUTES).build(),
        )
        restoreIfNeeded(app)
    }

    /** Re-checks after the launcher has had time to start and overwrite the setting. */
    fun checkSoon(context: Context) {
        val work = WorkManager.getInstance(context)
        for (minutes in listOf(1L, 3L)) {
            work.enqueueUniqueWork(
                "screensaver-check-$minutes",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<GuardWorker>().setInitialDelay(minutes, TimeUnit.MINUTES).build(),
            )
        }
    }

    class GuardWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            restoreIfNeeded(applicationContext)
            return Result.success()
        }
    }

    /** Runs after boot and after this app is updated. Starting the process also starts [watch]. */
    class BootReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            checkSoon(context)
            SyncWorker.runNow(context)
        }
    }
}
