package com.taskmind.capture

import com.taskmind.ai.AiResult
import com.taskmind.ai.errorText
import com.taskmind.core.Backoff
import com.taskmind.core.CaptureState
import com.taskmind.core.LogLevel
import com.taskmind.core.SourceRef
import com.taskmind.core.ProviderDiagnosis
import com.taskmind.core.Stage
import com.taskmind.data.db.dao.FingerprintDao
import com.taskmind.data.db.dao.RawCaptureDao
import com.taskmind.data.db.entity.RawCaptureEntity
import com.taskmind.data.repo.ActivityLogger
import com.taskmind.core.RateLimit
import com.taskmind.data.settings.RuntimeStateStore
import com.taskmind.data.settings.SettingsRepository

/**
 * What happens to captures the model did not answer: when each is tried again,
 * and how the waiting ones are let go once the cause is gone.
 */
class ExtractionBacklog(
    private val rawCaptureDao: RawCaptureDao,
    private val fingerprintDao: FingerprintDao,
    private val settingsRepository: SettingsRepository,
    private val runtimeStateStore: RuntimeStateStore,
    private val logger: ActivityLogger,
    /** "cloud:<model>", for naming the model in an error. */
    private val originLabel: () -> String,
    /** When the main provider may next be asked after a rate limit; 0 when it is not resting. */
    private val mainRestingUntil: () -> Long,
) {

    /** Records why [capture] was not read and decides when, or whether, to try it again. */
    suspend fun failure(capture: RawCaptureEntity, result: AiResult<*>, now: Long): ExtractionPipeline.Outcome {
        val error = result.errorText ?: "unknown error"
        val modelName = originLabel().substringAfter("cloud:", originLabel())

        // Spec 9: 400 and 401 are configuration errors. Retrying them against a
        // wrong base URL forever costs money and hides the real problem, so
        // they surface on the status screen instead.
        // A rate limit belongs to the provider, not to this capture. Every
        // other queued capture would get the same answer, so the whole provider
        // goes quiet until the reset and no attempt is charged to anyone.
        if (result is AiResult.HttpError && result.rateLimited) {
            val waitMillis = RateLimit.cooldownMillis(result.retryAfter, error)
            val until = now + waitMillis
            val daily = RateLimit.isDailyLimit(error)
            runtimeStateStore.startLlmCooldown(
                until = until,
                reason = if (daily) "daily request limit reached" else "rate limited",
            )
            rawCaptureDao.setRetry(
                id = capture.id,
                state = CaptureState.PENDING_EXTRACTION,
                attemptCount = capture.attemptCount,
                error = error,
                nextAttemptAt = until,
            )
            logger.write(
                Stage.BUDGET,
                LogLevel.WARN,
                "provider rate limited - pausing for ${formatDuration(waitMillis)}",
                if (daily) {
                    "$error\n\nThis is a per-day limit, so it resets on the provider's " +
                        "schedule rather than in a few minutes. Nothing is lost: every capture " +
                        "waits and is processed once the quota resets."
                } else {
                    error
                },
            )
            return ExtractionPipeline.Outcome.BudgetHeld("provider rate limited")
        }

        // v1.36.1: the main provider is resting after a rate limit, so this
        // answer came from the backup, and it was not usable. Retrying it on
        // the backup would only spend attempts until the capture is given up
        // on; wait for the main provider instead, without charging an attempt.
        val resting = mainRestingUntil()
        if (resting > now && (result is AiResult.BadResponse || result is AiResult.NetworkError || result is AiResult.HttpError)) {
            rawCaptureDao.setRetry(
                id = capture.id,
                state = CaptureState.PENDING_EXTRACTION,
                attemptCount = capture.attemptCount,
                error = "backup's answer was not usable: $error",
                nextAttemptAt = resting + 30_000,
            )
            logger.write(
                Stage.EXTRACT,
                LogLevel.WARN,
                "backup provider's answer was not usable - waiting ${formatDuration(resting - now)} for the main provider",
                error,
            )
            return ExtractionPipeline.Outcome.Parked("waiting for the main provider")
        }

        // A request that never reached the provider - no signal, a dropped
        // connection, a timeout - says nothing about this capture. Charging it
        // an attempt walked a message up the 30 s, 2 m, 10 m, 1 h, 6 h ladder
        // on one bad stretch of mobile data, and left it unread for hours after
        // the signal came back. It is tried again every couple of minutes, free.
        if (result is AiResult.NetworkError) {
            val at = now + Backoff.NETWORK_RETRY_MILLIS
            rawCaptureDao.setRetry(
                id = capture.id,
                state = CaptureState.PENDING_EXTRACTION,
                attemptCount = capture.attemptCount,
                error = error,
                nextAttemptAt = at,
            )
            logger.write(
                Stage.EXTRACT,
                LogLevel.WARN,
                "no connection to the provider - trying again in ${formatDuration(Backoff.NETWORK_RETRY_MILLIS)}",
                error,
            )
            return ExtractionPipeline.Outcome.Retry(error, at)
        }

        val configurationError = result is AiResult.HttpError && result.configuration
        if (configurationError) {
            // BLOCKED_CONFIG, not PENDING_EXTRACTION.
            //
            // This used to park in PENDING_EXTRACTION with nextAttemptAt = null,
            // with the reasoning that the next drain should pick it up the
            // moment the configuration was fixed. But the work queue treats a
            // null next-attempt as "due now", so every drain re-sent every
            // parked capture as a live request. On the device that spent all
            // 250 of a day's requests on a model that could never answer.
            //
            // These wait for the configuration to actually change - see
            // releaseBlockedIfConfigChanged - or for the user to ask.
            //
            // attemptCount is still not incremented: a wrong model name is not
            // a failed attempt against a working setup, and counting it as one
            // would burn the five-attempt budget before the setup ever worked.
            rawCaptureDao.setRetry(
                id = capture.id,
                state = CaptureState.BLOCKED_CONFIG,
                attemptCount = capture.attemptCount,
                error = error,
                nextAttemptAt = null,
            )
            runtimeStateStore.setBlockedConfigFingerprint(configFingerprint(settingsRepository.current()))
            val status = (result as? AiResult.HttpError)?.code ?: 0
            val diagnosis = ProviderDiagnosis.diagnose(modelName, status, error)
            logger.write(
                Stage.EXTRACT,
                LogLevel.ERROR,
                "provider configuration error",
                if (diagnosis != null) "$error\n\n$diagnosis" else error,
            )
            return ExtractionPipeline.Outcome.Parked(diagnosis ?: error)
        }

        val attempts = capture.attemptCount + 1
        val nextAt = Backoff.nextAttemptAt(attempts, now)
        return if (nextAt == null) {
            rawCaptureDao.setRetry(capture.id, CaptureState.FAILED_PERMANENT, attempts, error, null)
            logger.write(Stage.EXTRACT, LogLevel.ERROR, "extraction failed permanently after $attempts attempts", error)
            ExtractionPipeline.Outcome.Permanent(error)
        } else {
            rawCaptureDao.setRetry(capture.id, CaptureState.PENDING_EXTRACTION, attempts, error, nextAt)
            logger.write(Stage.EXTRACT, LogLevel.WARN, "extraction failed, retrying (attempt $attempts)", error)
            ExtractionPipeline.Outcome.Retry(error, nextAt)
        }
    }

    /**
     * Puts back messages that were closed as "already read" without ever being
     * read: before 1.46.2 a failed first read left its fingerprint behind and
     * the retry was closed against it. A closed duplicate with no read twin
     * is one of those; a real duplicate (the same message, delivered twice)
     * has the twin and stays closed. Returns how many were put back.
     */
    suspend fun reviveUnreadDuplicates(): Int {
        val since = System.currentTimeMillis() - 3L * 24 * 60 * 60 * 1000
        var revived = 0
        for (c in rawCaptureDao.recentDuplicates(since, 60)) {
            val text = c.rawText?.takeIf { it.isNotBlank() } ?: continue
            if (rawCaptureDao.countReadTwins(c.id, c.sourceApp, c.contextLabel, text) > 0) continue
            runCatching {
                fingerprintDao.deleteByHash(SourceRef.readKey(c.sourceApp, c.contextLabel, text, c.sourceRef))
            }
            rawCaptureDao.requeue(c.id)
            revived++
        }
        if (revived > 0) {
            logger.write(
                Stage.EXTRACT,
                LogLevel.INFO,
                "put back $revived message(s) that were closed as already read without being read",
            )
        }
        return revived
    }

    /**
     * Lets captures blocked by a bad provider configuration try again once that
     * configuration changes.
     *
     * Called before each drain. The fingerprint is the base URL and model the
     * captures were blocked against; when the live pair differs, the user has
     * changed something and the backlog is worth another request. Without this
     * the captures would sit in BLOCKED_CONFIG forever after a fix.
     */
    suspend fun releaseBlockedIfConfigChanged(): Int {
        val blocked = rawCaptureDao.countByState(CaptureState.BLOCKED_CONFIG)
        if (blocked == 0) return 0
        val fingerprint = configFingerprint(settingsRepository.current())
        if (fingerprint == runtimeStateStore.current().blockedConfigFingerprint) return 0
        rawCaptureDao.releaseState(CaptureState.BLOCKED_CONFIG, CaptureState.PENDING_EXTRACTION)
        logger.write(
            Stage.EXTRACT,
            LogLevel.INFO,
            "provider settings changed - retrying $blocked blocked capture(s)",
        )
        return blocked
    }

    /**
     * Unconditional release, for when the user says to try now.
     *
     * Distinct from [releaseBlockedIfConfigChanged] because the user may have
     * fixed something this app cannot see - enabling the model in the
     * provider's console changes nothing on the device, so the fingerprint is
     * unchanged and the automatic release would correctly decline.
     */
    suspend fun retryBlockedNow(): Int {
        val blocked = rawCaptureDao.countByState(CaptureState.BLOCKED_CONFIG)
        if (blocked == 0) return 0
        rawCaptureDao.releaseState(CaptureState.BLOCKED_CONFIG, CaptureState.PENDING_EXTRACTION)
        logger.write(Stage.EXTRACT, LogLevel.INFO, "retrying $blocked blocked capture(s) at your request")
        return blocked
    }

    /** What the user has to change for a blocked capture to be worth retrying. */
    private fun configFingerprint(settings: com.taskmind.data.settings.Settings): String =
        "${settings.llmBaseUrl.trim().trimEnd('/')}|${settings.llmModel.trim()}"

    private fun formatDuration(millis: Long): String {
        val totalMinutes = millis / 60_000
        return when {
            totalMinutes < 1 -> "${(millis / 1000).coerceAtLeast(1)}s"
            totalMinutes < 60 -> "${totalMinutes}m"
            else -> "${totalMinutes / 60}h ${totalMinutes % 60}m"
        }
    }
}
