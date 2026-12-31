package com.taskmind.ui.status

import com.taskmind.diagnostics.CaptureHealth
import com.taskmind.ui.components.DateFormats
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskmind.core.CaptureState
import com.taskmind.core.DateResolver
import com.taskmind.data.db.entity.ActivityLogEntity
import com.taskmind.di.AppContainer
import com.taskmind.diagnostics.PermissionState
import com.taskmind.diagnostics.SelfTest
import com.taskmind.update.SelfUpdater
import com.taskmind.work.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Spec 18.8 - the status screen. Permanently reachable from the task list and
 * shows: every permission's state, both provider connection states, today's
 * budget usage, the count of parked captures by state, the last 5 activity-log
 * lines, and buttons for self-test and log export.
 *
 * Spec 4.6: the app works before it is configured. This screen is where "which
 * capability is unavailable and why" is answered.
 */
data class StatusUiState(
    val permissions: List<PermissionState.Item> = emptyList(),
    val llmConfigured: Boolean = false,
    val asrConfigured: Boolean = false,
    val llmSummary: String = "",
    val asrSummary: String = "",
    val cloudConsent: Boolean = false,
    /**
     * Whether TaskMind has been told what the user is called.
     *
     * Surfaced here because without it the group filter stands down to "read
     * everything", and a setting that quietly does nothing is worse than no
     * setting - it is the difference between "the filter is not working" and
     * "the filter has not been switched on".
     */
    val ownNamesSet: Boolean = true,
    val llmCallsToday: Int = 0,
    val asrSecondsToday: Int = 0,
    val captureCounts: Map<CaptureState, Int> = emptyMap(),
    val recentLog: List<ActivityLogEntity> = emptyList(),
    val running: Boolean = false,
    val selfTestReport: SelfTest.Report? = null,
    val availableUpdate: SelfUpdater.Manifest? = null,
    val updateProgress: Float? = null,
    val message: String? = null,
    val installedVersion: String = "",
    /** Is capture worth it - now, and as it was before v1.21. */
    val captureNow: String? = null,
    val captureBefore: String? = null,
    /** Morning picks done the same day, 0-100; null until there are enough. */
    val focusDone: Int? = null,
    /** Open tasks that look like duplicates, as text. */
    val duplicates: String? = null,
    /** The mailbox check, as one line; null when no mailbox is connected. */
    val email: String? = null,
    val emailFailing: Boolean = false,
)

class StatusViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(StatusUiState())
    val state: StateFlow<StatusUiState> = _state.asStateFlow()

    init {
        refresh()
        viewModelScope.launch {
            container.database.activityLogDao().observeRecent(5).collect { entries ->
                _state.value = _state.value.copy(recentLog = entries)
            }
        }
    }

    /**
     * Spec 17.4: re-check every permission on start and on every refresh.
     *
     * Off the main thread: the duplicate check compares every open task with
     * every other, and the rest reads the database and the system's
     * permission state - all of it held the Health screen still as it opened.
     */
    fun refresh() {
        viewModelScope.launch {
            // Worked out off the main thread, applied on it - to the state as
            // it is by then, so the log line or message that arrived in the
            // meantime is kept.
            val apply = withContext(Dispatchers.Default) {
                val settings = container.settingsRepository.current()
                val usage = container.settingsRepository.currentUsage()
                val today = DateResolver.dayKey(System.currentTimeMillis())
                val dao = container.database.rawCaptureDao()

                val counts = CaptureState.entries.associateWith { dao.countByState(it) }
                val permissions = PermissionState.all(container.context)
                val llmConfigured = container.secretStore.hasLlmKey()
                val asrConfigured = if (settings.callsOnDevice) container.offlineAsr.ready() else container.secretStore.hasAsrKey()
                val captureNow = runCatching { CaptureHealth.compute(container).describe() }.getOrNull()
                val captureBefore = CaptureHealth.baseline(container.context)?.let { (text, at) ->
                    "$text (as of ${DateFormats.full(at)})"
                }
                val focusDone = runCatching { CaptureHealth.focusCompletion(container) }.getOrNull()
                val duplicates = runCatching { CaptureHealth.duplicates(container) }.getOrNull()
                val mail = runCatching { container.emailStore.current() }.getOrNull()
                val email = mail?.takeIf { it.connected }?.let {
                    buildString {
                        append(it.address).append(" - checked ").append(com.taskmind.email.EmailSync.formatWhen(it.lastCheckAt))
                        append(". ").append(it.lastError.ifBlank { it.lastResult })
                    }
                }
                val result: (StatusUiState) -> StatusUiState = { current ->
                    current.copy(
                        permissions = permissions,
                        llmConfigured = llmConfigured,
                        asrConfigured = asrConfigured,
                        llmSummary = "${settings.llmModel} at ${settings.llmBaseUrl}",
                        asrSummary = if (settings.callsOnDevice) "TinyASR, on this phone" else "${settings.asrProvider.name.lowercase()} - ${settings.asrModel}",
                        cloudConsent = settings.cloudConsent,
                        ownNamesSet = settings.ownNames.any { it.isNotBlank() },
                        llmCallsToday = if (usage.dayKey == today) usage.llmCalls else 0,
                        asrSecondsToday = if (usage.dayKey == today) usage.asrSeconds else 0,
                        captureCounts = counts,
                        installedVersion = "${container.selfUpdater.installedVersionName} (${container.selfUpdater.installedVersionCode})",
                        captureNow = captureNow,
                        captureBefore = captureBefore,
                        focusDone = focusDone,
                        duplicates = duplicates,
                        email = email,
                        emailFailing = mail?.lastError?.isNotBlank() ?: false,
                    )
                }
                result
            }
            _state.value = apply(_state.value)
        }
    }

    fun runSelfTest() {
        if (_state.value.running) return
        _state.value = _state.value.copy(running = true, selfTestReport = null, message = null)
        viewModelScope.launch {
            val report = container.selfTest.run()
            _state.value = _state.value.copy(running = false, selfTestReport = report)
            refresh()
        }
    }

    /** Drains everything waiting, now, rather than waiting for the next cycle. */
    fun drainNow() {
        _state.value = _state.value.copy(message = "Processing queued captures now - this can take a minute.")
        viewModelScope.launch {
            // Reads the message queue here and now and says what happened.
            // WorkManager gets the same requests in case the app is closed
            // first, and carries the calls' side (recordings, transcripts).
            val report = runCatching { container.instantLane.readNow() }
                .getOrElse { com.taskmind.core.ReadReport(queued = 1, stillWaiting = 1, problem = it.message ?: it.toString()) }
            Scheduler.enqueueTranscription(container.context)
            Scheduler.enqueueCallDiscovery(container.context)
            _state.value = _state.value.copy(message = report.summary())
            refresh()
        }
    }

    fun checkForUpdate() {
        viewModelScope.launch {
            val settings = container.settingsRepository.current()
            if (settings.updateManifestUrl.isBlank()) {
                _state.value = _state.value.copy(message = "Set an update manifest URL in Settings first.")
                return@launch
            }
            val manifest = container.selfUpdater.fetchManifest(settings.updateManifestUrl)
            _state.value = when {
                manifest == null ->
                    _state.value.copy(message = "Could not read the update manifest.")
                container.selfUpdater.isNewer(manifest) ->
                    _state.value.copy(availableUpdate = manifest, message = null)
                else ->
                    _state.value.copy(availableUpdate = null, message = "You are on the latest version.")
            }
        }
    }

    fun installUpdate() {
        val manifest = _state.value.availableUpdate ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(updateProgress = 0f)
            val result = container.selfUpdater.download(manifest) { progress ->
                _state.value = _state.value.copy(updateProgress = progress)
            }
            when (result) {
                is SelfUpdater.DownloadResult.Ready -> {
                    _state.value = _state.value.copy(updateProgress = null, message = "Starting the installer...")
                    container.selfUpdater.install(result.apk)
                }
                is SelfUpdater.DownloadResult.Failed ->
                    _state.value = _state.value.copy(updateProgress = null, message = result.reason)
            }
        }
    }

    fun exportLog(onReady: (String) -> Unit) {
        viewModelScope.launch { onReady(container.logger.exportAsText()) }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }
}
