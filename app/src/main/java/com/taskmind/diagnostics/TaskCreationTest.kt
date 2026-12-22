package com.taskmind.diagnostics

import android.content.Context
import com.taskmind.core.CaptureState
import com.taskmind.core.LogLevel
import com.taskmind.core.MessageSamples
import com.taskmind.core.NotificationResolver
import com.taskmind.core.SourceRef
import com.taskmind.core.Stage
import com.taskmind.capture.CaptureCoordinator
import com.taskmind.di.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Does task creation actually work, on this phone, with this model?
 *
 * The self-test proves the pipeline runs. It does not answer the question the
 * user actually has, which is whether their real messages turn into tasks - and
 * on the device that question stayed open for days because the only messages
 * that reached the model happened to be adverts and status updates, all
 * correctly rejected. "No tasks created" and "no tasks were warranted" look
 * identical from the outside.
 *
 * So this pushes a fixed set of messages through the REAL production path and
 * says, per message, what came out and whether that was right. Every case is
 * taken from the kind of traffic the app is meant to read, and the expected
 * answers are the ones a person would give.
 */
class TaskCreationTest(private val context: Context, private val container: AppContainer) {

    data class Result(
        val case: MessageSamples.Sample,
        /** What was made, tasks and maybes together. A maybe counts as finding it: the app noticed. */
        val titles: List<String>,
        val sentToReview: Boolean,
        val rejectedBy: String?,
        val millis: Long,
        val score: MessageSamples.Score,
    ) {
        val correct: Boolean get() = score.correct
    }

    data class Report(val results: List<Result>) {
        val passed: Int get() = results.count { it.correct }
        val total: Int get() = results.size
        /** Every ask found, out of every ask there was: the number to compare between prompts. */
        val found: Int get() = results.sumOf { it.score.found }
        val asks: Int get() = results.sumOf { it.score.expected }
        val summary: String get() = "$passed of $total handled correctly; $found of $asks asks found, ${results.sumOf { it.score.extra }} extra"

        /** Missing a real commitment is the expensive error; call it out. */
        val missed: List<Result> get() = results.filter { it.score.found < it.score.expected }
        val invented: List<Result> get() = results.filter { it.score.extra > 0 }
    }

    suspend fun run(cases: List<MessageSamples.Sample> = MessageSamples.ALL): Report = withContext(Dispatchers.IO) {
        container.logger.write(Stage.SELFTEST, LogLevel.INFO, "task creation test started", "${cases.size} cases")
        val results = cases.map { runCase(it) }
        val report = Report(results)
        container.logger.write(
            Stage.SELFTEST,
            if (report.missed.isEmpty()) LogLevel.INFO else LogLevel.WARN,
            "task creation test finished: ${report.summary}",
            results.joinToString("\n") {
                "${if (it.correct) "OK  " else "BAD "} ${it.case.label}: " +
                    (it.titles.ifEmpty { null }?.joinToString(" | ") ?: it.rejectedBy ?: "no task")
            },
        )
        report
    }

    /** One message, all the way through, then cleaned up. */
    private suspend fun runCase(case: MessageSamples.Sample): Result {
        val started = System.currentTimeMillis()
        val settings = container.settingsRepository.current()
        val taskDao = container.database.taskDao()
        val rawDao = container.database.rawCaptureDao()

        val outcome = runCatching {
            container.captureCoordinator.handleNotification(
                fields = NotificationResolver.Fields(
                    packageName = TEST_PACKAGE,
                    title = case.sender,
                    text = case.message,
                    postTime = System.currentTimeMillis(),
                ),
                appLabel = "TaskMind test",
                // Only the allow-list is overridden. Every other rule - the OTP
                // pattern, the advert markers, the length floor - still applies,
                // so this really is the production path.
                settings = settings.copy(allowedPackages = settings.allowedPackages + TEST_PACKAGE),
                ownPackageName = "com.taskmind.tests.not.us",
            )
        }.getOrNull()

        val captureId = when (outcome) {
            is CaptureCoordinator.Outcome.Captured -> outcome.rawCaptureId
            is CaptureCoordinator.Outcome.Duplicate -> outcome.rawCaptureId
            is CaptureCoordinator.Outcome.Rejected ->
                return nothing(case, "pre-filter: ${outcome.rule}", started)
            else -> return nothing(case, "no usable text", started)
        }

        val capture = rawDao.byId(captureId)
            ?: return nothing(case, "capture row missing", started)

        // The dedup fingerprint outlives its capture by seven days, so without
        // clearing it this suite would only ever be runnable once.
        runCatching {
            container.database.fingerprintDao().deleteByHash(
                SourceRef.readKey(capture.sourceApp, capture.contextLabel, capture.rawText, capture.sourceRef),
            )
        }

        runCatching {
            container.extractionPipeline.process(capture.copy(state = CaptureState.PENDING_EXTRACTION), burst = false)
        }

        val tasks = runCatching { taskDao.byRawCapture(captureId) }.getOrDefault(emptyList())
        val maybes = runCatching { container.database.reviewItemDao().byRawCapture(captureId) }.getOrDefault(emptyList())

        val result = Result(
            case = case,
            titles = tasks.map { it.title } + maybes.map { it.title },
            sentToReview = maybes.isNotEmpty(),
            rejectedBy = if (tasks.isEmpty() && maybes.isEmpty()) "the model found nothing to do" else null,
            millis = elapsed(started),
            score = MessageSamples.score(case, tasks.map { it.evidence ?: it.title } + maybes.map { it.evidence ?: it.title }),
        )

        cleanUp(captureId)
        return result
    }

    private fun nothing(case: MessageSamples.Sample, why: String, started: Long) =
        Result(case, emptyList(), false, why, elapsed(started), MessageSamples.score(case, emptyList()))

    /** Nothing this suite creates is left in the user's task list. */
    private suspend fun cleanUp(captureId: String) {
        runCatching {
            val taskDao = container.database.taskDao()
            val tasks = taskDao.byRawCapture(captureId)
            if (tasks.isNotEmpty()) taskDao.hardDelete(tasks.map { it.id })
            container.database.reviewItemDao().deleteByRawCapture(captureId)
            taskDao.detachRawCaptures(listOf(captureId))
            container.database.rawCaptureDao().delete(listOf(captureId))
        }
    }

    private fun elapsed(from: Long) = System.currentTimeMillis() - from

    companion object {
        const val TEST_PACKAGE = "com.taskmind.tests"
    }
}
