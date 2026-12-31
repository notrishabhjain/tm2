package com.taskmind.data.repo

import android.content.Context
import android.net.Uri
import com.taskmind.core.ExportFilter
import com.taskmind.core.LogLevel
import com.taskmind.core.Priority
import com.taskmind.core.SourceType
import com.taskmind.core.Stage
import com.taskmind.core.TaskStatus
import com.taskmind.data.db.TaskMindDatabase
import com.taskmind.intake.IntakeResult
import com.taskmind.intake.TaskCandidate
import com.taskmind.intake.IntakeFunnel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Spec 16 - export and import as JSON, local backup and restore, and
 * "erase captured content" which keeps the tasks. (Erasing everything,
 * tasks included, is [FreshStart].)
 *
 * Before an import, and before captured content is erased, a safety copy of the
 * tasks is kept inside the app ([saveSafetyCopy]).
 */
class BackupRepository(
    private val context: Context,
    private val database: TaskMindDatabase,
    private val funnel: IntakeFunnel,
    private val logger: ActivityLogger,
    /** For drawing the fresh-start line when captured content is erased. */
    private val settings: com.taskmind.data.settings.SettingsRepository? = null,
    /** The long-term memory holds messages too, so erasing them empties it. */
    private val memory: com.taskmind.data.memory.MemoryStore? = null,
) {

    @Serializable
    data class ExportedTask(
        val id: String,
        val title: String,
        val notes: String? = null,
        val dueAt: Long? = null,
        val priority: String = "MEDIUM",
        val status: String = "ACTIVE",
        val tags: List<String> = emptyList(),
        val projectId: String? = null,
        val recurrenceRule: String? = null,
        val reminderAt: Long? = null,
        val parentTaskId: String? = null,
        val sourceType: String = "MANUAL",
        val sourceRef: String? = null,
        val sourceLabel: String? = null,
        val sourceApp: String? = null,
        val evidence: String? = null,
        val confidence: Double? = null,
        val inferenceOrigin: String? = null,
        val completedAt: Long? = null,
        val createdAt: Long = 0,
        val updatedAt: Long = 0,
    )

    @Serializable
    data class ExportBundle(
        val app: String = "TaskMind",
        val schemaVersion: Int = 1,
        val exportedAt: Long,
        val tasks: List<ExportedTask>,
    )

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    private suspend fun selected(filter: ExportFilter) =
        database.taskDao().allForExport().filter { filter.includes(it.createdAt, it.dueAt, it.completedAt) }

    suspend fun count(filter: ExportFilter): Int = withContext(Dispatchers.IO) { selected(filter).size }

    /** The export as a .json file in the cache, for sharing out. Null if it could not be written. */
    suspend fun exportFile(filter: ExportFilter, name: String): File? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            File(dir, name).apply { writeText(exportJson(filter)) }
        }.getOrNull()
    }

    suspend fun exportJson(filter: ExportFilter = ExportFilter()): String = withContext(Dispatchers.IO) {
        val tasks = selected(filter).map { it.toExported() }
        json.encodeToString(
            ExportBundle.serializer(),
            ExportBundle(exportedAt = System.currentTimeMillis(), tasks = tasks),
        )
    }

    /**
     * Import goes through the intake funnel like every other source, so an
     * import cannot introduce a task the funnel would have refused, and a
     * re-import of the same file deduplicates itself.
     */
    suspend fun importJson(text: String): ImportResult = withContext(Dispatchers.IO) {
        val bundle = runCatching { json.decodeFromString(ExportBundle.serializer(), text) }.getOrNull()
            ?: return@withContext ImportResult(0, 0, "That file is not a TaskMind export.")

        var created = 0
        var skipped = 0
        for (t in bundle.tasks) {
            val result = funnel.submit(
                TaskCandidate(
                    title = t.title,
                    evidence = t.evidence,
                    priority = runCatching { Priority.valueOf(t.priority) }.getOrDefault(Priority.MEDIUM),
                    dueAtRaw = null,
                    notes = t.notes,
                    confidence = null,
                    // Imported rows are the user's own data, not a fresh claim
                    // about a source text, so they enter as MANUAL and skip the
                    // evidence check while keeping their provenance labels.
                    sourceType = SourceType.MANUAL,
                    sourceRef = null,
                    sourceLabel = t.sourceLabel,
                    sourceApp = t.sourceApp,
                    rawCaptureId = null,
                    inferenceOrigin = t.inferenceOrigin ?: "import",
                    sourceText = "",
                    occurredAt = t.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
                    tags = t.tags,
                    projectId = t.projectId,
                    reminderAt = t.reminderAt,
                    recurrenceRule = t.recurrenceRule,
                ),
            )
            when (result) {
                is IntakeResult.Created -> {
                    created++
                    t.dueAt?.let { database.taskDao().setDueAt(result.taskId, it, System.currentTimeMillis()) }
                    if (t.status == TaskStatus.COMPLETED.name) {
                        database.taskDao().setStatus(
                            result.taskId,
                            TaskStatus.COMPLETED,
                            t.completedAt,
                            System.currentTimeMillis(),
                        )
                    }
                }
                else -> skipped++
            }
        }
        logger.write(Stage.SYSTEM, LogLevel.INFO, "imported $created task(s), skipped $skipped")
        ImportResult(created, skipped, null)
    }

    data class ImportResult(val created: Int, val skipped: Int, val error: String?)

    suspend fun writeToUri(uri: Uri, content: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            true
        }.getOrDefault(false)
    }

    suspend fun readFromUri(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull()
    }

    /** A copy of the tasks this app made by itself, and when. */
    data class SafetyCopy(val file: File, val at: Long)

    private val safetyDir = File(context.filesDir, "salvage")

    /**
     * Failure mode 6: a copy of every task inside the app's own storage, made
     * before anything that cannot be undone. The last few are kept. False
     * means the copy could not be made, and the caller should stop.
     */
    suspend fun saveSafetyCopy(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            safetyDir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val file = File(safetyDir, "tasks-$stamp.json")
            val part = File(safetyDir, "$stamp.part")
            part.writeText(exportJson())
            check(part.renameTo(file)) { "could not rename the copy" }
            copies().drop(KEEP_COPIES).forEach { it.delete() }
        }.onFailure { logger.write(Stage.SYSTEM, LogLevel.ERROR, "could not make a safety copy", it.toString()) }.isSuccess
    }

    /** Newest first; the names are timestamps. */
    private fun copies(): List<File> =
        safetyDir.listFiles { f -> f.name.startsWith("tasks-") && f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.name }

    suspend fun latestSafetyCopy(): SafetyCopy? = withContext(Dispatchers.IO) {
        copies().firstOrNull()?.let { SafetyCopy(it, it.lastModified()) }
    }

    /**
     * Spec 16: clears raw captures, transcripts and logs BUT KEEPS TASKS. The
     * evidence quote and source label already live on the task, so the user
     * keeps the words that created each one.
     *
     * A capture's recording is the dialer's own file, not a copy, so it is
     * deleted only when [deleteRecordings] says the user lets TaskMind delete
     * recordings. Erasing used to delete every one, and with "All files
     * access" granted that removes the user's own call recordings from the
     * phone.
     */
    suspend fun eraseCapturedContent(deleteRecordings: Boolean): Int = withContext(Dispatchers.IO) {
        val rawDao = database.rawCaptureDao()
        val count = rawDao.total()
        if (deleteRecordings) {
            rawDao.audioPaths().forEach { path -> runCatching { com.taskmind.capture.AudioSource.delete(context, path) } }
        }
        // Nothing from before is read again: not the notifications still in
        // the shade, not the calls already in the call log - their captures
        // are about to go, and with them what said "already read".
        settings?.markFreshStart(System.currentTimeMillis())
        runCatching { memory?.clear() }
        database.taskDao().detachAllRawCaptures()
        rawDao.deleteAll()
        database.callRecordDao().deleteAll()
        database.fingerprintDao().deleteAll()
        database.reviewItemDao().deleteAll()
        database.activityLogDao().deleteAll()
        database.inferenceCallDao().deleteAll()
        database.seenPackageDao().deleteAll()
        logger.write(Stage.SYSTEM, LogLevel.INFO, "erased captured content", "$count captures, plus the model-call trace; tasks kept")
        count
    }

    private fun com.taskmind.data.db.entity.TaskEntity.toExported() = ExportedTask(
        id = id,
        title = title,
        notes = notes,
        dueAt = dueAt,
        priority = priority.name,
        status = status.name,
        tags = tags,
        projectId = projectId,
        recurrenceRule = recurrenceRule,
        reminderAt = reminderAt,
        parentTaskId = parentTaskId,
        sourceType = sourceType.name,
        sourceRef = sourceRef,
        sourceLabel = sourceLabel,
        sourceApp = sourceApp,
        evidence = evidence,
        confidence = confidence,
        inferenceOrigin = inferenceOrigin,
        completedAt = completedAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private companion object {
        const val KEEP_COPIES = 3
    }
}
