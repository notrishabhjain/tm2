package com.taskmind.sync

import com.taskmind.core.LogLevel
import com.taskmind.core.Stage
import com.taskmind.di.AppContainer
import com.taskmind.diagnostics.NetworkState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps the phone and the web mirror (and so the PM Workspace app) in step,
 * from inside the running app.
 *
 * Syncing used to wait for WorkManager, which on a phone like this runs when
 * the system lets it: a task ticked off on the phone could take an hour to
 * show up in PM, and a task completed in PM waited for the phone's next run
 * just the same. The notification listener keeps this process alive anyway,
 * so the sync runs here, now. WorkManager stays as the safety net, for a
 * process that dies half-way and for a phone that is offline.
 *
 * Four things start a run, all of them through the one lock:
 *
 *  - a change on the phone ([kick] from [com.taskmind.work.TaskChangeWatcher]);
 *  - a change in the browser or in PM, heard through [SyncRealtime];
 *  - the timer, every [SyncStore.State.intervalMinutes];
 *  - a tap on "Sync now" ([runNow]).
 *
 * The same loop also wakes the capture queue every few minutes, so a message
 * that was waiting on nothing in particular is read without needing another
 * message to arrive first.
 */
class SyncLane(private val container: AppContainer) {

    private val context get() = container.context
    private val lock = Mutex()
    private val queued = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val realtime = SyncRealtime(container) { reason -> kick(reason) }

    /** What the person sees after tapping Sync now. */
    data class Outcome(val message: String, val ok: Boolean)

    /** Starts the timer and the live connection, once per process. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        realtime.start()
        container.applicationScope.launch(Dispatchers.IO) {
            // A moment after start-up, so opening the app is not slowed down.
            delay(START_DELAY_MILLIS)
            kick("app started")
            var lastSync = System.currentTimeMillis()
            var lastQueue = lastSync
            while (true) {
                delay(TICK_MILLIS)
                val now = System.currentTimeMillis()
                val minutes = runCatching { SyncStore(context).current().intervalMinutes }
                    .getOrDefault(SyncStore.DEFAULT_INTERVAL)
                if (now - lastSync >= minutes * 60_000L) {
                    lastSync = now
                    kick("every $minutes minutes")
                }
                if (now - lastQueue >= QUEUE_WAKE_MILLIS) {
                    lastQueue = now
                    runCatching { container.instantLane.kick("heartbeat") }
                    runCatching { container.instantLane.kickAudio("heartbeat") }
                }
            }
        }
    }

    /**
     * Syncs now, in the background. Cheap to call often: a kick while a run
     * is waiting for the lock joins it, and one while a run is in flight
     * queues exactly one more, so the change that caused it is never missed.
     */
    fun kick(reason: String) {
        if (!queued.compareAndSet(false, true)) return
        container.applicationScope.launch(Dispatchers.IO) {
            try {
                lock.withLock {
                    queued.set(false)
                    if (!NetworkState.isUsable(context)) {
                        // WorkManager's request, queued alongside, runs when a
                        // network is back; so does the network callback.
                        container.logger.write(Stage.SYSTEM, LogLevel.DEBUG, "sync waiting for a network", reason)
                        return@withLock
                    }
                    runLocked(force = false)
                }
            } catch (t: Throwable) {
                queued.set(false)
                container.logger.write(Stage.SYSTEM, LogLevel.WARN, "sync failed", t.toString())
            }
        }
    }

    /** One run after any run already going, for the worker and the buttons. */
    suspend fun runNow(force: Boolean = false): SyncEngine.Result = lock.withLock { runLocked(force) }

    /**
     * The "Sync now" button: reads the capture queue as well, and says in a
     * sentence what happened, including when sync was never set up.
     */
    suspend fun syncAndExplain(): Outcome {
        runCatching { container.instantLane.kick("refresh") }
        val state = SyncStore(context).current()
        if (!state.configured || !SyncSecrets(context).signedIn()) {
            return Outcome("Web access is not set up, so there is nothing to sync with yet. Open Settings -> Web access.", false)
        }
        if (!NetworkState.isUsable(context)) {
            return Outcome("No usable network right now. It will sync as soon as there is one.", false)
        }
        return when (val result = runNow(force = true)) {
            is SyncEngine.Result.Pushed -> Outcome(SyncStore(context).current().lastResult.ifBlank { "Synced." }, true)
            is SyncEngine.Result.Failed -> Outcome("Sync failed: ${result.message}", false)
            SyncEngine.Result.Skipped -> Outcome("Nothing to do.", true)
        }
    }

    private suspend fun runLocked(force: Boolean): SyncEngine.Result {
        val result = SyncEngine(
            container = container,
            store = SyncStore(context),
            secrets = SyncSecrets(context),
        ).run(force)
        // Questions asked on the web page, answered on the way (v1.36).
        runCatching { container.twinWebBridge.poll() }
        return result
    }

    private companion object {
        const val START_DELAY_MILLIS = 8_000L

        /** How often the loop looks at the clock; also how fast a changed interval takes effect. */
        const val TICK_MILLIS = 30_000L

        /** The capture queue is woken this often even when nothing new arrived. */
        const val QUEUE_WAKE_MILLIS = 5 * 60_000L
    }
}
