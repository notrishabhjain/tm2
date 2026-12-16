package com.taskmind.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.taskmind.capture.ReminderReceiver
import com.taskmind.capture.WatchdogReceiver
import com.taskmind.di.AppContainer
import com.taskmind.email.EmailWorker
import com.taskmind.reminders.OngoingReminderWorker
import com.taskmind.sync.SyncWorker
import java.util.concurrent.TimeUnit

/**
 * All background scheduling in one place.
 *
 * Spec 17.3: never start a service on a timer just to poll. Work is enqueued in
 * response to something actually happening; the periodic jobs exist only as a
 * safety net for the events HyperOS silently swallows.
 */
object Scheduler {

    private const val WORK_EXTRACTION = "taskmind.extraction"
    private const val WORK_EXTRACTION_LATER = "taskmind.extraction_later"
    private const val WORK_TRANSCRIPTION = "taskmind.transcription"
    private const val WORK_CALL_DISCOVERY = "taskmind.call_discovery"
    private const val WORK_CALL_SWEEP_DELAYED = "taskmind.call_sweep_delayed"
    private const val WORK_MAINTENANCE = "taskmind.maintenance"
    private const val WORK_RETENTION = "taskmind.retention"
    private const val WORK_SEMANTIC = "taskmind.semantic_index"
    private const val WORK_WA_REFRESH = "taskmind.whatsapp_refresh"
    private const val WORK_UPDATE = "taskmind.update_check"
    private const val WORK_SYNC = "taskmind.web_sync"
    private const val WORK_ONGOING = "taskmind.ongoing_reminder"
    private const val WORK_EMAIL = "taskmind.email"

    private fun wm(context: Context): WorkManager = WorkManager.getInstance(context.applicationContext)

    private val connected = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    private val unmetered = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.UNMETERED)
        .build()

    /**
     * Reads the message queue now, in this process (see InstantLane), and
     * queues the same with WorkManager as the safety net: it runs if this
     * process dies first, and its network constraint waits for a phone that
     * is offline. The two never read the same capture - they share one lock.
     */
    fun enqueueExtraction(context: Context) {
        runCatching { AppContainer.get(context).instantLane.kick("queued") }
        val request = OneTimeWorkRequestBuilder<ExtractionWorker>()
            .setConstraints(connected)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        wm(context).enqueueUniqueWork(WORK_EXTRACTION, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /**
     * A drain after [delayMillis]: how a chat's burst is read once it has gone
     * quiet. Its own unique name, so it never cancels the immediate drain, and
     * REPLACE, so a newer burst moves it rather than stacking another.
     */
    fun enqueueExtractionAfter(context: Context, delayMillis: Long) {
        val request = OneTimeWorkRequestBuilder<ExtractionWorker>()
            .setConstraints(connected)
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .build()
        wm(context).enqueueUniqueWork(WORK_EXTRACTION_LATER, ExistingWorkPolicy.REPLACE, request)
    }

    /**
     * Any network, mobile data included. The Wi-Fi-only option for call audio
     * was removed in v1.29: a call agreed on the move should become a task on
     * the move, not when the phone next sees Wi-Fi.
     */
    fun enqueueTranscription(context: Context) {
        runCatching { AppContainer.get(context).instantLane.kickAudio("queued") }
        val request = OneTimeWorkRequestBuilder<TranscriptionWorker>()
            .setConstraints(connected)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)
            .build()
        wm(context).enqueueUniqueWork(WORK_TRANSCRIPTION, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun enqueueCallDiscovery(context: Context) {
        runCatching { AppContainer.get(context).instantLane.kickDiscovery("call ended") }
        val request = OneTimeWorkRequestBuilder<CallDiscoveryWorker>()
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .build()
        wm(context).enqueueUniqueWork(WORK_CALL_DISCOVERY, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /**
     * The dialer writes the call-log row a moment after the call ends. When the
     * immediate sweep found nothing, come back once rather than giving up.
     */
    fun enqueueDelayedCallSweep(context: Context) {
        val request = OneTimeWorkRequestBuilder<CallDiscoveryWorker>()
            .setInitialDelay(20, TimeUnit.SECONDS)
            .build()
        wm(context).enqueueUniqueWork(WORK_CALL_SWEEP_DELAYED, ExistingWorkPolicy.REPLACE, request)
    }

    fun ensurePeriodicWork(context: Context) {
        wm(context).enqueueUniquePeriodicWork(
            WORK_MAINTENANCE,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<MaintenanceWorker>(30, TimeUnit.MINUTES).build(),
        )
        // Vectors for the long-term memory, a slice at a time, when the
        // battery can spare it. A no-op until the model is downloaded.
        wm(context).enqueueUniquePeriodicWork(
            WORK_SEMANTIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<com.taskmind.work.SemanticIndexWorker>(30, TimeUnit.MINUTES)
                .setConstraints(androidx.work.Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build(),
        )
        // WhatsApp's nightly backup, read again once it is newer (v1.36.1).
        wm(context).enqueueUniquePeriodicWork(
            WORK_WA_REFRESH,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<com.taskmind.capture.WhatsAppRefreshWorker>(6, TimeUnit.HOURS)
                .setConstraints(
                    androidx.work.Constraints.Builder()
                        .setRequiresBatteryNotLow(true)
                        .setRequiresStorageNotLow(true)
                        .build(),
                )
                .build(),
        )
        wm(context).enqueueUniquePeriodicWork(
            WORK_RETENTION,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<RetentionWorker>(1, TimeUnit.DAYS).build(),
        )
        wm(context).enqueueUniquePeriodicWork(
            WORK_UPDATE,
            ExistingPeriodicWorkPolicy.KEEP,
            // Spec 19: unmetered and not urgent.
            PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
                .setConstraints(unmetered)
                .build(),
        )
        // The web mirror. Every 15 minutes (WorkManager's shortest) is the
        // safety net; the real cadence is SyncLane's timer, which follows the
        // interval chosen in Settings, and a sync also runs the moment a task
        // changes here or in the browser.
        wm(context).enqueueUniquePeriodicWork(
            WORK_SYNC,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(connected)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build(),
        )
        // The standing reminder was retired in favour of the daily brief;
        // stop the hourly job an older version registered.
        wm(context).cancelUniqueWork(WORK_ONGOING)
    }

    /**
     * Pushes to the web mirror now.
     *
     * REPLACE rather than KEEP: if a push is already queued and unstarted, the
     * newer one has strictly fresher data, so there is nothing to preserve.
     */
    fun enqueueSync(context: Context) {
        // Now, in this process (see SyncLane); the request below is the
        // safety net for a process that dies first and a phone that is offline.
        runCatching { AppContainer.get(context).syncLane.kick("queued") }
        wm(context).enqueueUniqueWork(
            WORK_SYNC + ".now",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(connected)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build(),
        )
    }

    /**
     * The mailbox check, every [intervalHours] while a mailbox is connected.
     * UPDATE rather than KEEP, so changing the interval takes effect at once.
     */
    fun ensureEmailWork(context: Context, enabled: Boolean, intervalHours: Int) {
        if (!enabled) {
            wm(context).cancelUniqueWork(WORK_EMAIL)
            return
        }
        wm(context).enqueueUniquePeriodicWork(
            WORK_EMAIL,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<EmailWorker>(intervalHours.coerceIn(1, 24).toLong(), TimeUnit.HOURS)
                .setConstraints(connected)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
                .build(),
        )
    }

    /** One check now, for the "Check now" button and right after connecting. */
    fun enqueueEmailNow(context: Context) {
        wm(context).enqueueUniqueWork(
            WORK_EMAIL + ".now",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<EmailWorker>()
                .setInputData(workDataOf(EmailWorker.KEY_MANUAL to true))
                .setConstraints(connected)
                .build(),
        )
    }

    fun ensureWatchdog(context: Context) {
        WatchdogReceiver.schedule(context)
    }

    /**
     * The periodic work that is actually registered right now.
     *
     * WorkManager silently drops periodic work when the OEM's battery manager
     * decides to, and on HyperOS that is the difference between an app that
     * drains its queue in the background and one that only works while open.
     * The diagnostics screen reports what it finds rather than what was asked
     * for.
     */
    fun scheduledWorkNames(context: Context): List<String> =
        listOf(WORK_MAINTENANCE, WORK_RETENTION, WORK_UPDATE, WORK_SYNC, WORK_EMAIL).filter { name ->
            runCatching {
                wm(context).getWorkInfosForUniqueWork(name).get()
                    .any { !it.state.isFinished }
            }.getOrDefault(false)
        }.map { it.removePrefix("taskmind.") }

    fun cancelAll(context: Context) {
        wm(context).cancelUniqueWork(WORK_MAINTENANCE)
        wm(context).cancelUniqueWork(WORK_RETENTION)
        wm(context).cancelUniqueWork(WORK_UPDATE)
        wm(context).cancelUniqueWork(WORK_SYNC)
        wm(context).cancelUniqueWork(WORK_ONGOING)
        WatchdogReceiver.cancel(context)
    }

    // ------------------------------------------------------------ reminders

    fun enqueueReminderCheck(context: Context) {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION)
        context.sendBroadcast(intent)
    }

    /**
     * Schedules an exact alarm for the next reminder only. One alarm at a time
     * keeps us inside the exact-alarm budget and inside spec 17.3's rule that
     * the app never wakes up just to look around.
     */
    suspend fun scheduleNextReminder(context: Context, container: AppContainer) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val next = container.database.taskDao().nextReminder(System.currentTimeMillis()) ?: return
        val at = next.reminderAt ?: return

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REMINDER_REQUEST,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        runCatching {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pendingIntent)
            } else {
                // Without the exact-alarm permission an inexact alarm is
                // honest: late is better than a permission prompt the user
                // cannot grant from here.
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pendingIntent)
            }
        }
    }

    private const val REMINDER_REQUEST = 7001
}
