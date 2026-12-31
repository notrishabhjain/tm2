package com.taskmind.capture

import android.content.Context
import com.taskmind.ai.AiResult
import com.taskmind.ai.errorText
import com.taskmind.ai.retryable
import com.taskmind.ai.Transcriber
import com.taskmind.core.AsrProvider
import com.taskmind.core.Backoff
import com.taskmind.core.CaptureState
import com.taskmind.core.DateResolver
import com.taskmind.core.LogLevel
import com.taskmind.core.RateLimit
import com.taskmind.core.Stage
import com.taskmind.data.db.dao.RawCaptureDao
import com.taskmind.data.db.entity.RawCaptureEntity
import com.taskmind.data.repo.ActivityLogger
import com.taskmind.data.settings.RuntimeStateStore
import com.taskmind.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Spec 12 - transcription.
 *
 * Never discard the call. On failure after backoff the capture stays
 * PENDING_TRANSCRIPTION with the recording path intact, and the status screen
 * shows why.
 */
class TranscriptionPipeline(
    private val context: Context,
    private val rawCaptureDao: RawCaptureDao,
    private val settingsRepository: SettingsRepository,
    private val transcriberProvider: suspend () -> Pair<Transcriber, AsrProvider>,
    private val logger: ActivityLogger,
    private val hasAsrKey: () -> Boolean,
    private val runtimeStateStore: RuntimeStateStore,
    /** v1.54: transcribes on the phone, when the user turned that on. */
    private val offline: Transcriber,
    private val offlineReady: () -> Boolean,
) {

    sealed interface Outcome {
        data class Transcribed(val chars: Int, val seconds: Int) : Outcome

        /**
         * The recording has not been found yet - come back later.
         *
         * Distinct from [Parked] because it is the normal state of every call
         * for the first half-minute of its life: the capture is created the
         * moment the call ends, with no audioPath, and discovery fills that in
         * over the next 20 seconds. Treating it as a failure would mark every
         * single call permanently failed before its recording existed.
         *
         * The five-minute give-up lives in CallPipeline.discoverRecording,
         * which owns the search; this must simply leave the row alone.
         */
        object Waiting : Outcome

        data class Parked(val reason: String) : Outcome
        data class BudgetHeld(val reason: String) : Outcome
        data class Retry(val reason: String, val at: Long?) : Outcome
        data class Permanent(val reason: String) : Outcome
    }

    suspend fun transcribe(capture: RawCaptureEntity): Outcome = withContext(Dispatchers.IO) {
        val path = capture.audioPath
        if (path.isNullOrBlank()) {
            // Not a failure: discovery has not filled this in yet.
            return@withContext Outcome.Waiting
        }
        if (!AudioSource.exists(context, path)) {
            return@withContext park(
                capture,
                "the recording could not be opened",
                "TaskMind can see this file listed but cannot read it: $path. That is " +
                    "normally All Files Access having been revoked, or the dialer having " +
                    "moved or deleted the file.",
            )
        }
        val onPhone = settingsRepository.current().callsOnDevice
        if (onPhone && !offlineReady()) {
            return@withContext park(
                capture,
                "offline transcription is not downloaded",
                "Settings -> Advanced -> AI providers -> Transcribe calls on this phone.",
            )
        }
        if (!onPhone && !hasAsrKey()) {
            // Spec 8.4: nothing is discarded for lack of a key.
            return@withContext park(
                capture,
                "no transcription API key is set",
                "Settings -> Advanced -> AI providers -> add a key for the transcription provider.",
            )
        }

        val settings = settingsRepository.current()
        val now = System.currentTimeMillis()
        // Out of quota: every recording would get the same answer, so they
        // wait together until the provider's reset, at no cost to any (v1.48).
        val cooldown = runtimeStateStore.current().asrCooldown
        if (!onPhone && cooldown.activeAt(now)) {
            rawCaptureDao.setRetry(capture.id, CaptureState.PENDING_TRANSCRIPTION, capture.attemptCount, "transcription provider rate limited", cooldown.until)
            return@withContext Outcome.Retry("transcription provider rate limited", cooldown.until)
        }
        // No daily transcription cap (v1.29): a call is read as soon as its
        // recording is found. Minutes are still counted, for Health.
        val todayKey = DateResolver.dayKey(now)
        settingsRepository.rollBudgetIfNeeded(todayKey)

        val workDir = File(context.cacheDir, "asr/${capture.id}").apply { mkdirs() }
        val (transcriber, provider) = if (onPhone) offline to null else transcriberProvider()

        // A recording found in the user's nominated folder is a content:// URI,
        // which the decoder cannot open as a file. Resolving it here is what
        // makes the folder picker work at all.
        val source = AudioSource.materialise(context, path, workDir)
            ?: return@withContext park(
                capture,
                "the recording could not be read",
                "Opening $path produced no bytes. If this is a folder you picked in " +
                    "Settings, that permission may have lapsed - pick the folder again.",
            )

        try {
            val pcm = AudioDecoder.decodeToMonoPcm(source, File(workDir, "audio.pcm"))
            val durationSeconds = pcm.durationSeconds.toInt()
            logger.write(
                Stage.TRANSCRIBE,
                LogLevel.INFO,
                "decoded ${source.name}",
                "seconds=$durationSeconds provider=${transcriber.label}",
            )

            // Sarvam's sync endpoint caps around 30 s per request, so always
            // chunk for it (spec 8.2 / 12.2).
            val maxChunkSeconds = when {
                onPhone -> PHONE_CHUNK_SECONDS
                provider == AsrProvider.SARVAM -> SARVAM_CHUNK_SECONDS
                else -> OPENAI_CHUNK_SECONDS
            }
            val chunks = AudioChunker.chunk(pcm, maxChunkSeconds, workDir, "chunk")
            if (chunks.isEmpty()) {
                return@withContext fail(capture, "no audio after decoding", now)
            }

            // Spec 12.3: checkpoint per chunk so a killed process resumes
            // rather than restarting - and re-paying for what it already did.
            val startIndex = if (capture.chunkTotal == chunks.size) capture.chunkIndex else 0
            val builder = StringBuilder(if (startIndex > 0) capture.partialText.orEmpty() else "")

            // Up to PARALLEL_CHUNKS at once. A ten-minute call is two dozen
            // Sarvam requests, and one after another they took minutes before
            // the call could be read. The text is still joined in order, and
            // progress is checkpointed only up to the first chunk that did not
            // come back, so a killed run resumes exactly where the transcript
            // is complete - and never pays twice for a chunk it kept.
            var index = startIndex
            while (index < chunks.size) {
                // The phone reads one piece at a time.
                val window = (index until minOf(index + if (onPhone) 1 else PARALLEL_CHUNKS, chunks.size)).toList()
                val results = coroutineScope {
                    window.map { i -> async { transcriber.transcribe(chunks[i], settings.asrLanguage) } }.awaitAll()
                }
                for ((offset, result) in results.withIndex()) {
                    val chunkIndex = window[offset]
                    when (result) {
                        is AiResult.Ok -> {
                            if (result.value.isNotBlank()) {
                                if (builder.isNotEmpty()) builder.append(' ')
                                builder.append(result.value)
                            }
                            rawCaptureDao.setChunkProgress(capture.id, builder.toString(), chunkIndex + 1, chunks.size)
                        }
                        else -> {
                            rawCaptureDao.setChunkProgress(capture.id, builder.toString(), chunkIndex, chunks.size)
                            return@withContext waitOut(capture, result, now)
                                ?: fail(capture, result.errorText ?: "ASR failed", now, retryable = result.retryable)
                        }
                    }
                }
                index += window.size
            }

            settingsRepository.recordAsrSeconds(todayKey, durationSeconds)

            val transcript = builder.toString().trim()
            if (transcript.isBlank()) {
                // Silence is a real outcome, not a failure. Close the capture
                // so it is not retried against the same silent audio forever.
                rawCaptureDao.setTranscript(capture.id, "", CaptureState.REJECTED)
                logger.write(Stage.TRANSCRIBE, LogLevel.INFO, "transcript was empty", capture.sourceLabel)
                return@withContext Outcome.Transcribed(0, durationSeconds)
            }

            rawCaptureDao.setTranscript(capture.id, transcript, CaptureState.PENDING_EXTRACTION)
            logger.write(
                Stage.TRANSCRIBE,
                LogLevel.INFO,
                "transcribed ${chunks.size} chunk(s)",
                "chars=${transcript.length} seconds=$durationSeconds provider=${transcriber.label}",
            )

            if (settings.deleteRecordingsAfterTranscription) {
                // Delete the ORIGINAL, not `source` - for a content:// URI
                // `source` is a scratch copy in the cache, and deleting that
                // would leave the user's recording in place while reporting
                // that the setting had been honoured.
                runCatching { AudioSource.delete(context, path) }
            }
            Outcome.Transcribed(transcript.length, durationSeconds)
        } catch (e: AudioDecoder.DecodeException) {
            fail(capture, e.message ?: "could not decode the recording", now, retryable = false)
        } catch (e: Exception) {
            fail(capture, e.message ?: e.javaClass.simpleName, now)
        } finally {
            // Keep nothing but the original recording; the scratch PCM and the
            // chunks are reproducible.
            runCatching { workDir.listFiles()?.forEach { if (it.name != "audio.pcm") it.delete() } }
            runCatching { File(workDir, "audio.pcm").delete() }
        }
    }

    /**
     * Stops work on a capture in a way the user can actually see.
     *
     * Every one of these cases used to be a bare `return Outcome.Parked(...)`:
     * no log line, no change to the row. The capture stayed PENDING_TRANSCRIPTION
     * with a null nextAttemptAt, which the queue reads as "due now", so each
     * pass picked it up, hit the same silent return and put it back. On screen
     * that is a recording that says "queued" forever while the log stays empty -
     * the exact "it keeps loading and nothing happens" this app kept producing.
     *
     * Parking writes the reason to the row and to the log, and leaves the state
     * FAILED_PERMANENT so nothing spins. Retry from Recordings once the cause is
     * fixed; the audio is never deleted.
     */
    private suspend fun park(
        capture: RawCaptureEntity,
        reason: String,
        detail: String? = null,
    ): Outcome {
        rawCaptureDao.setRetry(
            capture.id,
            CaptureState.FAILED_PERMANENT,
            capture.attemptCount,
            listOfNotNull(reason, detail).joinToString(" - "),
            null,
        )
        logger.write(
            Stage.TRANSCRIBE,
            LogLevel.WARN,
            "cannot transcribe ${capture.sourceLabel}: $reason",
            detail,
        )
        return Outcome.Parked(reason)
    }

    /**
     * No connection, or out of quota: nothing is wrong with the recording, so
     * it waits without spending one of its five attempts (v1.48, as messages
     * already did). Before this a call made on a bad stretch of signal was
     * given up on after an hour and a quarter. Null for any other failure.
     */
    private suspend fun waitOut(capture: RawCaptureEntity, result: AiResult<*>, now: Long): Outcome? {
        val error = result.errorText ?: "ASR failed"
        val at = when {
            result is AiResult.NetworkError -> now + Backoff.NETWORK_RETRY_MILLIS
            result is AiResult.HttpError && result.rateLimited -> {
                val until = now + RateLimit.cooldownMillis(result.retryAfter, error)
                runtimeStateStore.startAsrCooldown(until, "rate limited")
                until
            }
            else -> return null
        }
        rawCaptureDao.setRetry(capture.id, CaptureState.PENDING_TRANSCRIPTION, capture.attemptCount, error, at)
        logger.write(Stage.TRANSCRIBE, LogLevel.WARN, "transcription is waiting for the connection or the provider", error)
        return Outcome.Retry(error, at)
    }

    private suspend fun fail(
        capture: RawCaptureEntity,
        error: String,
        now: Long,
        retryable: Boolean = true,
    ): Outcome {
        val attempts = capture.attemptCount + 1
        val nextAt = if (retryable) Backoff.nextAttemptAt(attempts, now) else null
        return if (nextAt == null && Backoff.isExhausted(attempts)) {
            // The recording path stays intact: a permanent failure is still
            // recoverable by hand, and the audio is never deleted here.
            rawCaptureDao.setRetry(capture.id, CaptureState.FAILED_PERMANENT, attempts, error, null)
            logger.write(Stage.TRANSCRIBE, LogLevel.ERROR, "transcription failed permanently", error)
            Outcome.Permanent(error)
        } else if (nextAt == null) {
            rawCaptureDao.setRetry(capture.id, CaptureState.PENDING_TRANSCRIPTION, attempts, error, null)
            logger.write(Stage.TRANSCRIBE, LogLevel.ERROR, "transcription failed, not retryable", error)
            Outcome.Parked(error)
        } else {
            rawCaptureDao.setRetry(capture.id, CaptureState.PENDING_TRANSCRIPTION, attempts, error, nextAt)
            logger.write(Stage.TRANSCRIBE, LogLevel.WARN, "transcription failed, retrying (attempt $attempts)", error)
            Outcome.Retry(error, nextAt)
        }
    }

    private companion object {
        /** Chunks sent at once; enough to cut the wait several-fold without tripping a rate limit. */
        const val PARALLEL_CHUNKS = 4
        /** Short enough that a stopped run loses little work. */
        private const val PHONE_CHUNK_SECONDS = 60.0

        const val SARVAM_CHUNK_SECONDS = 25.0
        const val OPENAI_CHUNK_SECONDS = 25.0 * 24 // ~10 minutes, well inside the 25 MB limit
    }
}
