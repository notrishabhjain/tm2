package com.taskmind.capture

import android.app.Notification
import android.content.ComponentName
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.taskmind.core.LogLevel
import com.taskmind.core.NotificationResolver
import com.taskmind.core.Stage
import com.taskmind.di.AppContainer
import com.taskmind.work.Scheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Spec 10 - notification capture, and spec 11.2 - the host process for call
 * detection.
 *
 * Why the call-log observer lives HERE (spec 11.2): a NotificationListenerService
 * is system-bound and is therefore the only context that can reliably start a
 * foreground service from the background on HyperOS. Hosting the observer and
 * the recovery sweep in this process is what makes call detection work at all.
 *
 * Every entry point is wrapped in a top-level try/catch. An uncaught exception
 * kills the notification listener, which kills call detection with it.
 */
class NotificationCaptureService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var container: AppContainer

    /**
     * Notifications waiting to be written, in the order they were posted.
     *
     * Android calls the listener on the main thread - the thread that also
     * draws the app. The write used to happen right there (spec 10.4 wanted
     * the row to exist before the callback returned), which held the screen
     * still for as long as the database took, up to two seconds a message;
     * a busy group chat posts several at once, so the app froze whenever
     * messages arrived while it was open. Now the callback only reads the
     * notification and queues it, and one writer stores them in order. A
     * process that dies with something still queued loses nothing for good:
     * the notification is still in the shade, and the replay on reconnect
     * reads it again.
     */
    private val queue = Channel<Posted>(Channel.UNLIMITED)

    /** One writer at a time, so the replay and the queue never interleave half-way. */
    private val writeLock = Mutex()

    private class Posted(val fields: NotificationResolver.Fields, val packageName: String)

    private var callLogObserver: ContentObserver? = null
    private var lastSweepAt = 0L

    override fun onCreate() {
        super.onCreate()
        container = AppContainer.get(this)
        scope.launch {
            for (posted in queue) {
                try {
                    writeLock.withLock { capture(posted) }
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    container.logger.write(Stage.CAPTURE, LogLevel.ERROR, "capture failed", t.toString())
                }
            }
        }
    }

    override fun onListenerConnected() {
        try {
            super.onListenerConnected()
            container.logger.post(Stage.SYSTEM, LogLevel.INFO, "notification listener connected")
            registerCallLogObserver()
            Scheduler.ensurePeriodicWork(this)
            Scheduler.ensureWatchdog(this)
            replayActiveNotifications()
            scope.launch { container.callPipeline.sweepCallLog("listener connected") }
        } catch (t: Throwable) {
            container.logger.post(Stage.SYSTEM, LogLevel.ERROR, "onListenerConnected failed", t.toString())
        }
    }

    override fun onListenerDisconnected() {
        try {
            super.onListenerDisconnected()
            container.logger.post(Stage.SYSTEM, LogLevel.WARN, "notification listener disconnected - requesting rebind")
            unregisterCallLogObserver()
            // Spec 10.4: ask the system to bind us again rather than waiting.
            // requestRebind is a static on NotificationListenerService.
            requestRebind(
                ComponentName(this, NotificationCaptureService::class.java),
            )
        } catch (t: Throwable) {
            container.logger.post(Stage.SYSTEM, LogLevel.ERROR, "onListenerDisconnected failed", t.toString())
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        try {
            if (sbn == null) return
            handle(sbn)
            maybeSweepCallLog()
        } catch (t: Throwable) {
            // An uncaught exception here kills the listener and takes call
            // detection down with it. Nothing escapes.
            container.logger.post(Stage.CAPTURE, LogLevel.ERROR, "onNotificationPosted failed", t.toString())
        }
    }

    override fun onDestroy() {
        unregisterCallLogObserver()
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------- capture

    /** On the main thread: reads the notification and queues it, nothing more (see [queue]). */
    private fun handle(sbn: StatusBarNotification) {
        val fields = readFields(sbn) ?: return
        queue.trySend(Posted(fields, sbn.packageName.orEmpty()))
    }

    private suspend fun capture(posted: Posted) {
        val outcomes = withTimeoutOrNull(WRITE_TIMEOUT_MILLIS) {
            container.captureCoordinator.handleAll(
                fields = posted.fields,
                appLabel = container.appLabel(posted.packageName),
                settings = container.cachedSettings,
                ownPackageName = packageName,
            )
        }
        if (outcomes == null) {
            // The database is stuck behind something. The notification is
            // still in the shade; the replay on the next reconnect reads it.
            container.logger.write(Stage.CAPTURE, LogLevel.WARN, "capture timed out", posted.packageName)
            return
        }

        val captured = outcomes.filterIsInstance<CaptureCoordinator.Outcome.Captured>()
        if (captured.isNotEmpty()) {
            // The phone's own first read: a plain ask or promise becomes a task
            // and a notification now, without waiting for the model. Off the
            // main thread, and long done before the model's read, which waits
            // for the chat to go quiet first.
            container.applicationScope.launch(Dispatchers.IO) {
                captured.forEach { outcome ->
                    runCatching { container.instantCapture.onCaptured(outcome.rawCaptureId) }
                        .onFailure { container.logger.write(Stage.CAPTURE, LogLevel.WARN, "first read failed", it.toString()) }
                }
            }
            Scheduler.enqueueExtraction(this)
        }
    }

    private fun readFields(sbn: StatusBarNotification): NotificationResolver.Fields? {
        val notification = sbn.notification ?: return null
        val extras = notification.extras ?: return null

        // Spec 10.1: the LAST entry of EXTRA_MESSAGES is the correct source when
        // present, and WhatsApp provides it. The AndroidX extractor is used
        // rather than the framework one: it reads the same extras bundle, it is
        // the API that is actually public, and it handles the shape changes
        // between platform versions.
        val messages: List<NotificationResolver.Message> = runCatching {
            NotificationCompat.MessagingStyle
                .extractMessagingStyleFromNotification(notification)
                ?.messages
                ?.map { message ->
                    NotificationResolver.Message(
                        sender = message.person?.name?.toString(),
                        text = message.text?.toString(),
                        timestamp = message.timestamp,
                    )
                }
                .orEmpty()
        }.getOrDefault(emptyList())

        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString() }
            .orEmpty()

        val isMedia = notification.category == Notification.CATEGORY_TRANSPORT ||
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION)

        return NotificationResolver.Fields(
            packageName = sbn.packageName.orEmpty(),
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            textLines = textLines,
            conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
            isGroupConversation = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false),
            messages = messages,
            postTime = sbn.postTime,
            isGroupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isOngoing = notification.flags and Notification.FLAG_ONGOING_EVENT != 0,
            isMediaStyle = isMedia,
        )
    }

    /**
     * Spec 10.4: on connect, replay anything currently posted whose fingerprint
     * we have not seen. This is what recovers messages that arrived while the
     * listener was unbound.
     */
    private fun replayActiveNotifications() {
        scope.launch {
            val active = runCatching { activeNotifications }.getOrNull() ?: return@launch
            var replayed = 0
            for (sbn in active) {
                runCatching {
                    val fields = readFields(sbn) ?: return@runCatching
                    val outcomes = writeLock.withLock {
                        container.captureCoordinator.handleAll(
                            fields = fields,
                            appLabel = container.appLabel(sbn.packageName),
                            settings = container.cachedSettings,
                            ownPackageName = packageName,
                        )
                    }
                    outcomes.filterIsInstance<CaptureCoordinator.Outcome.Captured>().forEach { outcome ->
                        replayed++
                        runCatching { container.instantCapture.onCaptured(outcome.rawCaptureId) }
                    }
                }
            }
            if (replayed > 0) {
                container.logger.write(Stage.CAPTURE, LogLevel.INFO, "replayed $replayed active notification(s)")
                Scheduler.enqueueExtraction(this@NotificationCaptureService)
            }
        }
    }

    // -------------------------------------------------- call-log observer

    private fun registerCallLogObserver() {
        if (callLogObserver != null) return
        if (!container.callPipeline.hasCallLogPermission()) {
            container.logger.post(Stage.CALL, LogLevel.WARN, "call-log observer not registered - READ_CALL_LOG missing")
            return
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                scope.launch {
                    runCatching {
                        val count = container.callPipeline.sweepCallLog("call-log observer")
                        if (count > 0) Scheduler.enqueueCallDiscovery(this@NotificationCaptureService)
                    }
                }
            }
        }
        runCatching {
            contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
            callLogObserver = observer
            container.logger.post(Stage.CALL, LogLevel.INFO, "call-log observer registered")
        }
    }

    private fun unregisterCallLogObserver() {
        callLogObserver?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        callLogObserver = null
    }

    /**
     * Spec 11.2 recovery path: a sweep triggered by incoming notification
     * traffic. Throttled, because notification traffic is not scarce.
     */
    private fun maybeSweepCallLog() {
        val now = System.currentTimeMillis()
        if (now - lastSweepAt < SWEEP_THROTTLE_MILLIS) return
        lastSweepAt = now
        scope.launch {
            runCatching {
                val count = container.callPipeline.sweepCallLog("notification traffic")
                if (count > 0) Scheduler.enqueueCallDiscovery(this@NotificationCaptureService)
            }
        }
    }

    companion object {
        /** Generous: off the main thread nothing waits on it, and a capture given up on is a lost message. */
        private const val WRITE_TIMEOUT_MILLIS = 20_000L
        private const val SWEEP_THROTTLE_MILLIS = 60_000L

        /** Used by the status screen to report the listener's real state. */
        fun isEnabled(context: android.content.Context): Boolean {
            val flat = android.provider.Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners",
            ) ?: return false
            return flat.split(':').any { it.contains(context.packageName) }
        }

        fun settingsIntent(): Intent =
            Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }
}
