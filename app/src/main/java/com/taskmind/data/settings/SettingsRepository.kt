package com.taskmind.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.taskmind.core.AsrProvider
import com.taskmind.core.PreFilter
import com.taskmind.core.Prompts
import com.taskmind.core.Thresholds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "taskmind_settings")

/**
 * Spec 2: DataStore (Preferences) for settings; EncryptedSharedPreferences for
 * API keys (see [SecretStore]). Keys never touch this file.
 */
class SettingsRepository(private val context: Context) {

    private object K {
        val cloudConsent = booleanPreferencesKey("cloud_consent")
        val onboardingComplete = booleanPreferencesKey("onboarding_complete")

        val llmBaseUrl = stringPreferencesKey("llm_base_url")
        val llmModel = stringPreferencesKey("llm_model")
        val backupLlmBaseUrl = stringPreferencesKey("backup_llm_base_url")
        val backupLlmModel = stringPreferencesKey("backup_llm_model")

        val asrProvider = stringPreferencesKey("asr_provider")
        val asrBaseUrl = stringPreferencesKey("asr_base_url")
        val asrModel = stringPreferencesKey("asr_model")
        val asrLanguage = stringPreferencesKey("asr_language")

        val allowedPackages = stringSetPreferencesKey("allowed_packages")
        val ownNames = stringSetPreferencesKey("own_names")
        val aboutMe = stringPreferencesKey("about_me")
        val areas = stringPreferencesKey("areas")
        val groupPolicy = stringPreferencesKey("group_policy")
        val groupsAlwaysWatch = stringSetPreferencesKey("groups_always_watch")
        val priorityChats = stringSetPreferencesKey("priority_chats")
        val groupsNeverWatch = stringSetPreferencesKey("groups_never_watch")
        val captureNotifications = booleanPreferencesKey("capture_notifications")
        val captureEmailApps = booleanPreferencesKey("capture_email_apps")
        val emailConnectedAddress = stringPreferencesKey("email_connected_address")
        val captureCalls = booleanPreferencesKey("capture_calls")
        val callBriefing = booleanPreferencesKey("call_briefing")
        val minCallDuration = longPreferencesKey("min_call_duration")
        val callRecordingDirUri = stringPreferencesKey("call_recording_dir_uri")
        val recordingCutoff = longPreferencesKey("recording_cutoff_millis")
        val freshStartAt = longPreferencesKey("fresh_start_at")

        val autoCreateThreshold = doublePreferencesKey("auto_create_threshold")
        val reviewThreshold = doublePreferencesKey("review_threshold")

        /** Set once the person has chosen thresholds on 1.43 or later: used exactly as stored. */
        val thresholdsExact = booleanPreferencesKey("thresholds_exact")
        val notificationTolerance = doublePreferencesKey("notification_tolerance")
        val clipboardTolerance = doublePreferencesKey("clipboard_tolerance")
        val callTolerance = doublePreferencesKey("call_tolerance")
        val verifyPass = booleanPreferencesKey("verify_pass")

        // The old daily caps (max_llm_calls_per_day, max_asr_minutes_per_day,
        // max_llm_calls_per_package, wifi_only_asr) are no longer read: v1.29
        // removed them. Stored values are simply ignored.
        val instantCapture = booleanPreferencesKey("instant_capture")

        val reviewExpiryDays = intPreferencesKey("review_expiry_days")
        val retentionDays = intPreferencesKey("retention_days")
        val deleteRecordings = booleanPreferencesKey("delete_recordings_after_transcription")

        val updateManifestUrl = stringPreferencesKey("update_manifest_url")
        val autoCheckUpdates = booleanPreferencesKey("auto_check_updates")

        val logLevelFilter = stringPreferencesKey("log_level_filter")

        // -- daily budget accounting (spec 9) ------------------------------
        val budgetDayKey = stringPreferencesKey("budget_day_key")
        val llmCallsToday = intPreferencesKey("llm_calls_today")
        val asrSecondsToday = intPreferencesKey("asr_seconds_today")
        val perPackageToday = stringSetPreferencesKey("per_package_today")

        // -- foreground service dataSync budget (spec 17.1) ----------------
        val fgsDayKey = stringPreferencesKey("fgs_day_key")
        val fgsDataSyncSeconds = intPreferencesKey("fgs_data_sync_seconds")
    }

    val settings: Flow<Settings> = context.settingsDataStore.data
        .catch { e ->
            // A corrupt preferences file must not take the app down; defaults
            // are a safe fallback because none of them enable anything.
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { p -> p.toSettings() }

    suspend fun current(): Settings = settings.first()

    private fun Preferences.toSettings(): Settings {
        val d = Settings.DEFAULT
        return Settings(
            cloudConsent = this[K.cloudConsent] ?: d.cloudConsent,
            onboardingComplete = this[K.onboardingComplete] ?: d.onboardingComplete,
            llmBaseUrl = this[K.llmBaseUrl] ?: d.llmBaseUrl,
            llmModel = this[K.llmModel] ?: d.llmModel,
            backupLlmBaseUrl = this[K.backupLlmBaseUrl] ?: d.backupLlmBaseUrl,
            backupLlmModel = this[K.backupLlmModel] ?: d.backupLlmModel,
            asrProvider = this[K.asrProvider]?.let { name ->
                runCatching { AsrProvider.valueOf(name) }.getOrDefault(d.asrProvider)
            } ?: d.asrProvider,
            asrBaseUrl = this[K.asrBaseUrl] ?: d.asrBaseUrl,
            asrModel = this[K.asrModel] ?: d.asrModel,
            asrLanguage = this[K.asrLanguage] ?: d.asrLanguage,
            allowedPackages = this[K.allowedPackages] ?: d.allowedPackages,
            ownNames = this[K.ownNames] ?: d.ownNames,
            aboutMe = this[K.aboutMe] ?: d.aboutMe,
            areas = this[K.areas]?.let { com.taskmind.core.Areas.parse(it) }?.takeIf { it.isNotEmpty() } ?: d.areas,
            // A stored name that no longer matches an entry falls back rather
            // than crashing - a saved value can outlive the enum it came from.
            groupPolicy = PreFilter.GroupPolicy.byName(this[K.groupPolicy]) ?: d.groupPolicy,
            groupsAlwaysWatch = this[K.groupsAlwaysWatch] ?: d.groupsAlwaysWatch,
            priorityChats = this[K.priorityChats] ?: d.priorityChats,
            groupsNeverWatch = this[K.groupsNeverWatch] ?: d.groupsNeverWatch,
            captureNotifications = this[K.captureNotifications] ?: d.captureNotifications,
            captureEmailApps = this[K.captureEmailApps] ?: d.captureEmailApps,
            emailConnectedAddress = this[K.emailConnectedAddress] ?: d.emailConnectedAddress,
            captureCalls = this[K.captureCalls] ?: d.captureCalls,
            callBriefing = this[K.callBriefing] ?: d.callBriefing,
            minCallDurationSeconds = this[K.minCallDuration] ?: d.minCallDurationSeconds,
            callRecordingDirUri = this[K.callRecordingDirUri] ?: d.callRecordingDirUri,
            recordingCutoffMillis = this[K.recordingCutoff] ?: d.recordingCutoffMillis,
            freshStartAt = this[K.freshStartAt] ?: d.freshStartAt,
            autoCreateThreshold = if (this[K.thresholdsExact] == true) {
                this[K.autoCreateThreshold] ?: d.autoCreateThreshold
            } else {
                upgradeThreshold(this[K.autoCreateThreshold], d.autoCreateThreshold, AUTO_UPGRADES)
            },
            reviewThreshold = if (this[K.thresholdsExact] == true) {
                this[K.reviewThreshold] ?: d.reviewThreshold
            } else {
                upgradeThreshold(this[K.reviewThreshold], d.reviewThreshold, REVIEW_UPGRADES)
            },
            notificationTolerance = this[K.notificationTolerance] ?: d.notificationTolerance,
            clipboardTolerance = this[K.clipboardTolerance] ?: d.clipboardTolerance,
            callTolerance = this[K.callTolerance] ?: d.callTolerance,
            verifyPass = this[K.verifyPass] ?: d.verifyPass,
            instantCapture = this[K.instantCapture] ?: d.instantCapture,
            reviewExpiryDays = this[K.reviewExpiryDays] ?: d.reviewExpiryDays,
            retentionDays = this[K.retentionDays] ?: d.retentionDays,
            deleteRecordingsAfterTranscription = this[K.deleteRecordings] ?: d.deleteRecordingsAfterTranscription,
            // A blank stored value is the old "never filled in" state, not a
            // choice to have no updates.
            updateManifestUrl = this[K.updateManifestUrl]?.takeIf { it.isNotBlank() } ?: d.updateManifestUrl,
            autoCheckUpdates = this[K.autoCheckUpdates] ?: d.autoCheckUpdates,
            logLevelFilter = this[K.logLevelFilter] ?: d.logLevelFilter,
        )
    }

    // ------------------------------------------------------------- mutations

    suspend fun setCloudConsent(value: Boolean) = edit { it[K.cloudConsent] = value }
    suspend fun setOnboardingComplete(value: Boolean) = edit { it[K.onboardingComplete] = value }

    suspend fun setLlm(baseUrl: String, model: String) = edit {
        it[K.llmBaseUrl] = baseUrl.trim().trimEnd('/')
        it[K.llmModel] = model.trim()
    }

    suspend fun setBackupLlm(baseUrl: String, model: String) = edit {
        it[K.backupLlmBaseUrl] = baseUrl.trim().trimEnd('/')
        it[K.backupLlmModel] = model.trim()
    }

    suspend fun setAsr(provider: AsrProvider, baseUrl: String, model: String, language: String) = edit {
        it[K.asrProvider] = provider.name
        it[K.asrBaseUrl] = baseUrl.trim().trimEnd('/')
        it[K.asrModel] = model.trim()
        it[K.asrLanguage] = language.trim()
    }

    suspend fun setAllowedPackages(packages: Set<String>) = edit { it[K.allowedPackages] = packages }

    /** Trimmed and de-duplicated here so the matcher never has to. */
    /** The user's own words about their work, fed to every capture prompt. */
    suspend fun setAboutMe(text: String) = edit { it[K.aboutMe] = text.trim().take(Prompts.MAX_ABOUT_ME) }

    /** Saved as typed, read back through Areas.parse; an empty list falls back to the defaults. */
    suspend fun setAreas(areas: List<String>) = edit { it[K.areas] = com.taskmind.core.Areas.format(areas) }

    suspend fun setOwnNames(names: Set<String>) = edit { prefs ->
        prefs[K.ownNames] = names.map { it.trim() }.filter { it.length >= 2 }.toSet()
    }

    suspend fun setGroupPolicy(policy: PreFilter.GroupPolicy) = edit { it[K.groupPolicy] = policy.name }

    suspend fun setGroupOverride(groupName: String, policy: PreFilter.GroupPolicy?) = edit { prefs ->
        val name = groupName.trim()
        if (name.isEmpty()) return@edit
        val always = (prefs[K.groupsAlwaysWatch] ?: emptySet()).filterNot { it.equals(name, true) }.toSet()
        val never = (prefs[K.groupsNeverWatch] ?: emptySet()).filterNot { it.equals(name, true) }.toSet()
        // Removed from both first, so a group can never be in two lists at once
        // and the order the two are checked in stops mattering.
        prefs[K.groupsAlwaysWatch] = if (policy == PreFilter.GroupPolicy.EVERYTHING) always + name else always
        prefs[K.groupsNeverWatch] = if (policy == PreFilter.GroupPolicy.NEVER) never + name else never
    }

    suspend fun togglePackage(packageName: String, allowed: Boolean) = edit { prefs ->
        val current = prefs[K.allowedPackages] ?: Settings.DEFAULT.allowedPackages
        prefs[K.allowedPackages] = if (allowed) current + packageName else current - packageName
    }

    suspend fun setCaptureNotifications(value: Boolean) = edit { it[K.captureNotifications] = value }
    suspend fun setCaptureEmailApps(value: Boolean) = edit { it[K.captureEmailApps] = value }
    suspend fun setEmailConnectedAddress(value: String) = edit { it[K.emailConnectedAddress] = value.trim() }
    suspend fun setCaptureCalls(value: Boolean) = edit { it[K.captureCalls] = value }

    /** Marks or unmarks a person or group as a priority (v1.37). */
    suspend fun setPriorityChat(name: String, priority: Boolean) = edit { prefs ->
        val clean = name.trim()
        if (clean.isEmpty()) return@edit
        val rest = (prefs[K.priorityChats] ?: emptySet()).filterNot { it.equals(clean, ignoreCase = true) }.toSet()
        prefs[K.priorityChats] = if (priority) rest + clean else rest
    }
    suspend fun setCallBriefing(value: Boolean) = edit { it[K.callBriefing] = value }

    suspend fun setMinCallDuration(seconds: Long) = edit { it[K.minCallDuration] = seconds }
    suspend fun setCallRecordingDirUri(uri: String?) = edit {
        if (uri == null) it.remove(K.callRecordingDirUri) else it[K.callRecordingDirUri] = uri
    }

    /**
     * Draws the line between the backlog and the calls that matter, once.
     *
     * Returns the cutoff in force afterwards. Called on every start and
     * deliberately idempotent: stamping it again on each launch would keep
     * moving the line forward and silently swallow calls that arrived while
     * the app was not running.
     */
    suspend fun ensureRecordingCutoff(now: Long): Long {
        val existing = current().recordingCutoffMillis
        if (existing > 0L) return existing
        edit { it[K.recordingCutoff] = now }
        return now
    }

    /** Lets the user re-draw the line - "start fresh from now". */
    suspend fun setRecordingCutoff(millis: Long) = edit { it[K.recordingCutoff] = millis }

    /**
     * After "Erase everything": nothing from before [now] is read again - not
     * the notifications still in the shade, not the calls already in the call
     * log, not the recordings they left. One edit, so the two lines move
     * together.
     */
    suspend fun markFreshStart(now: Long) = edit {
        it[K.freshStartAt] = now
        it[K.recordingCutoff] = now
    }

    /**
     * Saves the thresholds exactly as chosen (v1.43). Up to 1.42 the old
     * preset values were remapped on every read, not once: a threshold that
     * happened to be 0.75 was used as 0.80, 0.30 as 0.50, and so on, so a
     * choice could silently not be the one the app followed. The remap now
     * applies only to values saved before 1.43, until the next choice.
     */
    suspend fun setThresholds(autoCreate: Double, review: Double) = edit {
        it[K.autoCreateThreshold] = Thresholds.round(autoCreate)
        it[K.reviewThreshold] = Thresholds.round(review)
        it[K.thresholdsExact] = true
    }

    suspend fun setTolerances(notification: Double, clipboard: Double, call: Double) = edit {
        it[K.notificationTolerance] = notification
        it[K.clipboardTolerance] = clipboard
        it[K.callTolerance] = call
    }

    suspend fun setVerifyPass(value: Boolean) = edit { it[K.verifyPass] = value }

    suspend fun setInstantCapture(value: Boolean) = edit { it[K.instantCapture] = value }
    suspend fun setReviewExpiryDays(days: Int) = edit { it[K.reviewExpiryDays] = days }

    suspend fun setRetentionDays(days: Int) = edit { it[K.retentionDays] = days }
    suspend fun setDeleteRecordings(value: Boolean) = edit { it[K.deleteRecordings] = value }
    suspend fun setUpdateManifestUrl(url: String) = edit { it[K.updateManifestUrl] = url.trim() }
    suspend fun setAutoCheckUpdates(value: Boolean) = edit { it[K.autoCheckUpdates] = value }
    suspend fun setLogLevelFilter(level: String) = edit { it[K.logLevelFilter] = level }

    /** Spec 14.2: a "reset to defaults" button that actually resets. */
    suspend fun resetQualityDefaults() = edit {
        val d = Settings.DEFAULT
        it[K.autoCreateThreshold] = d.autoCreateThreshold
        it[K.reviewThreshold] = d.reviewThreshold
        it[K.thresholdsExact] = true
        it[K.notificationTolerance] = d.notificationTolerance
        it[K.clipboardTolerance] = d.clipboardTolerance
        it[K.callTolerance] = d.callTolerance
        it[K.verifyPass] = d.verifyPass
    }

    // --------------------------------------------------------------- budgets

    data class Usage(
        val dayKey: String,
        val llmCalls: Int,
        val asrSeconds: Int,
        val perPackage: Map<String, Int>,
    )

    val usage: Flow<Usage> = context.settingsDataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            Usage(
                dayKey = p[K.budgetDayKey] ?: "",
                llmCalls = p[K.llmCallsToday] ?: 0,
                asrSeconds = p[K.asrSecondsToday] ?: 0,
                perPackage = decodePerPackage(p[K.perPackageToday] ?: emptySet()),
            )
        }

    suspend fun currentUsage(): Usage = usage.first()

    /** Rolls the counters over when the IST day has changed. */
    suspend fun rollBudgetIfNeeded(todayKey: String) = edit { p ->
        if (p[K.budgetDayKey] != todayKey) {
            p[K.budgetDayKey] = todayKey
            p[K.llmCallsToday] = 0
            p[K.asrSecondsToday] = 0
            p[K.perPackageToday] = emptySet()
        }
    }

    suspend fun recordLlmCall(todayKey: String, packageName: String?) = edit { p ->
        if (p[K.budgetDayKey] != todayKey) {
            p[K.budgetDayKey] = todayKey
            p[K.llmCallsToday] = 0
            p[K.asrSecondsToday] = 0
            p[K.perPackageToday] = emptySet()
        }
        p[K.llmCallsToday] = (p[K.llmCallsToday] ?: 0) + 1
        if (packageName != null) {
            val map = decodePerPackage(p[K.perPackageToday] ?: emptySet()).toMutableMap()
            map[packageName] = (map[packageName] ?: 0) + 1
            p[K.perPackageToday] = encodePerPackage(map)
        }
    }

    suspend fun recordAsrSeconds(todayKey: String, seconds: Int) = edit { p ->
        if (p[K.budgetDayKey] != todayKey) {
            p[K.budgetDayKey] = todayKey
            p[K.llmCallsToday] = 0
            p[K.asrSecondsToday] = 0
            p[K.perPackageToday] = emptySet()
        }
        p[K.asrSecondsToday] = (p[K.asrSecondsToday] ?: 0) + seconds
    }

    private fun decodePerPackage(raw: Set<String>): Map<String, Int> =
        raw.mapNotNull { entry ->
            val idx = entry.lastIndexOf('=')
            if (idx <= 0) return@mapNotNull null
            val count = entry.substring(idx + 1).toIntOrNull() ?: return@mapNotNull null
            entry.substring(0, idx) to count
        }.toMap()

    private fun encodePerPackage(map: Map<String, Int>): Set<String> =
        map.entries.map { "${it.key}=${it.value}" }.toSet()

    // ---------------------------------------- foreground service budget (17.1)

    data class FgsUsage(val dayKey: String, val dataSyncSeconds: Int)

    suspend fun fgsUsage(): FgsUsage {
        val p = context.settingsDataStore.data.first()
        return FgsUsage(p[K.fgsDayKey] ?: "", p[K.fgsDataSyncSeconds] ?: 0)
    }

    suspend fun recordDataSyncSeconds(todayKey: String, seconds: Int) = edit { p ->
        if (p[K.fgsDayKey] != todayKey) {
            p[K.fgsDayKey] = todayKey
            p[K.fgsDataSyncSeconds] = 0
        }
        p[K.fgsDataSyncSeconds] = (p[K.fgsDataSyncSeconds] ?: 0) + seconds
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit(block)
    }

    /**
     * A threshold stored by an older version under one of its presets moves to
     * this version's equivalent; a hand-tuned value is left alone.
     *
     * v1.21 raised the bar (the prompt now aims for real commitments only, with
     * maybes in an evening digest), so 0.75 / 0.30 - the old "Balanced" - no
     * longer means balanced. Without this, everyone who had ever tapped a
     * preset would keep the old, cluttered behaviour and see "custom".
     * Applied on every read, never written back; the old and new preset values
     * do not overlap, so a value is never upgraded twice.
     */
    private fun upgradeThreshold(stored: Double?, default: Double, upgrades: Map<Double, Double>): Double {
        if (stored == null) return default
        return upgrades.entries.firstOrNull { kotlin.math.abs(it.key - stored) < 0.001 }?.value ?: stored
    }

    private companion object {
        /** Old Fewer / Balanced / More -> new. */
        val AUTO_UPGRADES = mapOf(0.85 to 0.90, 0.75 to 0.80, 0.65 to 0.70)
        val REVIEW_UPGRADES = mapOf(0.45 to 0.60, 0.30 to 0.50, 0.25 to 0.40)
    }
}
