package com.taskmind.sync

import kotlinx.coroutines.sync.withLock

import com.taskmind.contacts.ContactLookup
import com.taskmind.core.DateResolver
import com.taskmind.core.LogLevel
import com.taskmind.core.Normalize
import com.taskmind.core.Stage
import com.taskmind.core.Standing
import com.taskmind.core.TaskStatus
import com.taskmind.data.db.entity.ReviewItemEntity
import com.taskmind.data.repo.TaskRanking
import com.taskmind.data.db.entity.TaskEntity
import com.taskmind.di.AppContainer
import com.taskmind.tagging.AutoTagger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.util.UUID

/**
 * Keeps the phone and the web mirror in step, in both directions.
 *
 * The phone is still where a task really lives. The browser records what you
 * did - edited this, approved that, added one - and the phone carries it out
 * through the same repository methods its own buttons call, so a recurring
 * task completed in a browser still spawns its next instance and an approved
 * candidate still goes through the intake funnel.
 *
 * WHAT TRAVELS
 *
 * Tasks and review items, with the evidence quote that justified each one.
 * Deliberately left behind: [ReviewItemEntity.sourceText] and every raw
 * capture - the full message bodies and call transcripts. Those are the
 * sensitive half of this app's data and they do not leave the device. The
 * server has no column for them, so a mistake here cannot quietly start
 * sending them.
 *
 * Since v1.50, also the people those tasks came from: the name already in the
 * task's label, and the number the phone's contacts have for it.
 *
 * Also left behind: `sourceRef`, `rawCaptureId` and `titleKey`. They are
 * internal plumbing, they identify a message or a call, and nothing on the web
 * needs them.
 *
 * HOW IT DECIDES WHAT TO SEND
 *
 * A high-water mark over `updatedAt`, held in [SyncStore] and advanced only
 * once a whole run has succeeded. So a push that dies halfway is re-sent in
 * full next time rather than leaving a hole, and a quiet day costs one
 * request that sends nothing. Incoming edits have their own mark over
 * `web_updated_at`, a column only the browser ever writes - see [SyncPull].
 *
 * WHEN BOTH SIDES EDITED THE SAME TASK
 *
 * The later edit wins, compared honestly: the browser's `web_updated_at`
 * against the task's own `updatedAt`. There is no merge and no prompt. For one
 * person with a phone and a laptop that is the right trade, but it does mean
 * editing the same task in both places within one sync window loses one of
 * them, with nothing to say so.
 *
 * Everything here goes through the repository and DAO surface that already
 * existed. The capture-to-task pipeline does not know it is here.
 */
class SyncEngine(
    private val container: AppContainer,
    private val store: SyncStore,
    private val secrets: SyncSecrets,
    private val api: SupabaseApi = SupabaseApi(container.httpClient),
) {

    sealed interface Result {
        data class Pushed(
            val tasks: Int,
            val reviews: Int,
            val pulled: SyncPull.Applied = SyncPull.Applied(0, 0, 0, 0),
        ) : Result
        object Skipped : Result
        data class Failed(val message: String, val retryable: Boolean) : Result
    }

    suspend fun run(force: Boolean = false): Result = withContext(Dispatchers.IO) {
        // Before anything else: if this build sends a column the last one did
        // not, re-send everything once so older tasks are not left behind with
        // it empty.
        val migrated = store.migratePushSchemaIfNeeded()
        if (migrated) {
            container.logger.write(
                Stage.SYSTEM,
                LogLevel.INFO,
                "Web sync: re-sending everything once, the push now carries tags",
            )
        }
        val state = store.current()

        if (!state.enabled && !force) return@withContext Result.Skipped
        if (!state.configured) return@withContext fail("Sync is not set up yet.", retryable = false)
        if (!secrets.signedIn()) {
            // Signed in once (the address is remembered) and now not: the server dropped the session.
            val why = if (state.email.isNotBlank()) SyncAuth.SIGNED_OUT else "Not signed in to the web account."
            return@withContext fail(why, retryable = false)
        }

        val now = System.currentTimeMillis()
        store.recordAttempt(now)

        val token = when (val t = accessToken(state.projectUrl)) {
            is Token.Ok -> t.value
            is Token.Failed -> return@withContext fail(t.message, retryable = t.retryable)
        }

        // ---- erase everything ---------------------------------------------
        //
        // Before the pull: pulling first would bring back what the browser
        // still held - tasks queued there, edits to tasks the phone no longer
        // has. Tasks go before matters, the order a task refers to them in.
        // The policies let only this account's rows go. A table an older
        // schema never made (a 404) has nothing in it to erase.
        if (store.wipePending()) {
            for (table in listOf("twin_questions", "web_new_tasks", "review_items", "tasks", "matters", "people")) {
                val out = api.deleteNotIn(state.projectUrl, secrets.anonKey, token, table, emptyList())
                if (out is SupabaseApi.Outcome.Failed && !out.message.startsWith("HTTP 404")) {
                    return@withContext fail("Could not erase the web copy: ${out.message}", out.retryable)
                }
            }
            store.wipeDone()
            container.logger.write(Stage.SYSTEM, LogLevel.INFO, "Web sync: erased the web copy")
        }

        // ---- pull, THEN push ----------------------------------------------
        //
        // The order is the whole trick, and getting it backwards silently
        // loses work: pushing first would overwrite the browser's edit with
        // the phone's older copy, and the pull that followed would then read
        // back the row the push had just flattened. Pulling first merges the
        // edit into the local task, so the push sends the merged result up.

        // Browser edits to area, Today and Inbox are applied only once an
        // earlier run has filled those columns - before that the server holds
        // their defaults, and applying them would wipe the phone's values.
        val todayKnown = store.todayKnown()
        val mattersKnown = store.mattersKnown()
        val pulled = when (val out = SyncPull(container, store, api, state.projectUrl, secrets.anonKey, token, todayKnown, mattersKnown).run()) {
            is SupabaseApi.Outcome.Ok -> out.value
            is SupabaseApi.Outcome.Failed -> return@withContext fail(out.message, out.retryable)
        }

        // ---- matters ------------------------------------------------------
        //
        // Only once schema_v4.sql has made a place for them. Before that the
        // probe fails, nothing about matters is sent, and the rest of the
        // sync carries on exactly as it did - so sync never breaks for want
        // of a script.

        val allTasks = container.database.taskDao().allForExport()
        // A missing table is a 404; anything else (no network, an expired
        // token) is a failed run like any other, not a sign the table went.
        val hasMatters = when (val probe = api.select(state.projectUrl, secrets.anonKey, token, "matters", "id=not.is.null", 1)) {
            is SupabaseApi.Outcome.Ok -> true
            is SupabaseApi.Outcome.Failed ->
                if (probe.message.startsWith("HTTP 404")) false else return@withContext fail(probe.message, probe.retryable)
        }
        val resend = store.noteMattersSchema(hasMatters)
        if (resend) {
            container.logger.write(Stage.SYSTEM, LogLevel.INFO, "Web sync: matters found on the server, re-sending tasks once")
        }
        // The Today columns (schema_v5.sql). A missing column is a 400 naming
        // it; anything else fails the run as before.
        val hasToday = when (val probe = api.select(state.projectUrl, secrets.anonKey, token, "tasks", "inbox=eq.false&area=is.null&planned_for=is.null", 1)) {
            is SupabaseApi.Outcome.Ok -> true
            is SupabaseApi.Outcome.Failed ->
                if (probe.message.startsWith("HTTP 400") && probe.message.contains("does not exist")) false
                else return@withContext fail(probe.message, probe.retryable)
        }
        val resendToday = store.noteTodaySchema(hasToday)
        if (resendToday) {
            container.logger.write(Stage.SYSTEM, LogLevel.INFO, "Web sync: Today and Inbox columns found, re-sending tasks once")
        }
        if (hasMatters) {
            val projects = container.database.projectDao().all()
            val now = System.currentTimeMillis()
            val rows = projects.map { p ->
                val open = allTasks.filter { it.projectId == p.id && it.status == TaskStatus.ACTIVE && it.parentTaskId == null }
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive(p.id),
                        "name" to JsonPrimitive(p.name),
                        "summary" to str(Standing.matter(open.map(TaskRanking::standing), now)),
                        "open_count" to JsonPrimitive(open.size),
                        "updated_at" to JsonPrimitive(isoString(now)),
                    ),
                )
            }
            val matterPush = api.upsert(state.projectUrl, secrets.anonKey, token, "matters", JsonArray(rows))
            if (matterPush is SupabaseApi.Outcome.Failed) return@withContext fail(matterPush.message, matterPush.retryable)
            val matterPrune = api.deleteNotIn(state.projectUrl, secrets.anonKey, token, "matters", projects.map { it.id })
            if (matterPrune is SupabaseApi.Outcome.Failed) return@withContext fail(matterPrune.message, matterPrune.retryable)
        }

        // ---- tasks --------------------------------------------------------

        val pushedThrough = if (resend || resendToday) 0L else state.pushedThrough
        val changed = allTasks.filter { it.updatedAt > pushedThrough }

        // How far the browser's edits have been read, sent with each task so
        // the server can keep one that arrived since (schema_v9.sql, v1.48).
        // Null when the server has no place for it: then whole rows are sent,
        // as before.
        val seen: String? = when (val probe = api.select(state.projectUrl, secrets.anonKey, token, "tasks", "web_seen_at=is.null", 1)) {
            is SupabaseApi.Outcome.Ok -> store.current().pulledThrough.ifBlank { "1970-01-01T00:00:00Z" }
            is SupabaseApi.Outcome.Failed ->
                if (probe.message.startsWith("HTTP 400") && probe.message.contains("does not exist")) null
                else return@withContext fail(probe.message, probe.retryable)
        }

        // Tasks made from the browser queue say which queue row they came
        // from (schema_v7.sql). Sent as their own batch, before the main one,
        // so every row in a batch has the same columns - PostgREST fills a
        // column missing from one row of a batch with null - and so later
        // pushes, which leave the column out, never touch it.
        val origins = store.pendingOrigins()
        if (origins.isNotEmpty()) {
            val hasOrigin = when (val probe = api.select(state.projectUrl, secrets.anonKey, token, "tasks", "web_origin_id=is.null", 1)) {
                is SupabaseApi.Outcome.Ok -> true
                is SupabaseApi.Outcome.Failed ->
                    if (probe.message.startsWith("HTTP 400") && probe.message.contains("does not exist")) false
                    else return@withContext fail(probe.message, probe.retryable)
            }
            if (hasOrigin) {
                val byId = allTasks.associateBy { it.id }
                val rows = origins.mapNotNull { (taskId, queueId) ->
                    byId[taskId]?.let { task ->
                        JsonObject(taskJson(task, hasMatters, hasToday, seen) + ("web_origin_id" to JsonPrimitive(queueId)))
                    }
                }
                val originPush = api.upsert(state.projectUrl, secrets.anonKey, token, "tasks", JsonArray(rows))
                if (originPush is SupabaseApi.Outcome.Failed) return@withContext fail(originPush.message, originPush.retryable)
            }
            // Sent, or nowhere to send it: without the column the other side
            // falls back to matching by title, and waiting would not help.
            store.clearOrigins(origins.keys)
        }

        val taskPush = api.upsert(
            state.projectUrl, secrets.anonKey, token, "tasks",
            JsonArray(changed.map { taskJson(it, hasMatters, hasToday, seen) }),
        )
        if (taskPush is SupabaseApi.Outcome.Failed) return@withContext fail(taskPush.message, taskPush.retryable)

        // Tombstones. The phone marks a task DELETED rather than removing the
        // row, so the id is still here to tell the server about. Only the ones
        // since the last push (v1.48): every id ever deleted went up on every
        // run, in one ever longer address.
        //
        // First the row says it was dropped, then it goes. A row that only
        // disappears looks the same as "Erase everything", so PM kept a task
        // dropped here open, as if nothing had happened to it.
        val dropped = container.database.taskDao().deletedSince(pushedThrough)
        for (batch in dropped.chunked(DELETE_BATCH)) {
            val ids = batch.joinToString(",") { java.net.URLEncoder.encode(it.id, "UTF-8") }
            val say = api.patchWhere(
                state.projectUrl, secrets.anonKey, token, "tasks", "id=in.($ids)&status=neq.${TaskStatus.DELETED.name}",
                JsonObject(
                    mapOf(
                        "status" to JsonPrimitive(TaskStatus.DELETED.name),
                        "updated_at" to JsonPrimitive(isoString(batch.maxOf { it.updatedAt })),
                    ) + (if (seen != null) mapOf("web_seen_at" to JsonPrimitive(seen)) else emptyMap()),
                ),
            )
            if (say is SupabaseApi.Outcome.Failed) return@withContext fail(say.message, say.retryable)
            val taskDelete = api.deleteIds(state.projectUrl, secrets.anonKey, token, "tasks", batch.map { it.id })
            if (taskDelete is SupabaseApi.Outcome.Failed) return@withContext fail(taskDelete.message, taskDelete.retryable)
        }

        // ---- people -------------------------------------------------------

        pushPeople(state, token, allTasks)?.let { return@withContext fail(it.message, it.retryable) }

        // ---- review items -------------------------------------------------
        //
        // Pending only, and the server is made to match exactly: anything it
        // holds that is no longer pending here has been approved or rejected
        // on the phone, and showing it as still waiting would be a lie.

        val pending = container.database.reviewItemDao().observePending().first()

        // Whose promise a maybe is (schema_v10.sql, v1.50). Asked only when
        // there is one to say, and left out when the server has no place for it.
        val withTags = pending.any { it.tags.isNotEmpty() } &&
            when (val probe = api.select(state.projectUrl, secrets.anonKey, token, "review_items", "tags=is.null", 1)) {
                is SupabaseApi.Outcome.Ok -> true
                is SupabaseApi.Outcome.Failed ->
                    if (probe.message.startsWith("HTTP 400") && probe.message.contains("does not exist")) false
                    else return@withContext fail(probe.message, probe.retryable)
            }

        val reviewPush = api.upsert(
            state.projectUrl, secrets.anonKey, token, "review_items",
            JsonArray(pending.map { reviewJson(it, withTags) }),
        )
        if (reviewPush is SupabaseApi.Outcome.Failed) return@withContext fail(reviewPush.message, reviewPush.retryable)

        val reviewPrune = api.deleteNotIn(
            state.projectUrl, secrets.anonKey, token, "review_items", pending.map { it.id },
        )
        if (reviewPrune is SupabaseApi.Outcome.Failed) return@withContext fail(reviewPrune.message, reviewPrune.retryable)

        // ---- done ---------------------------------------------------------
        //
        // The mark moves to the newest row actually sent, not to "now". If a
        // task is written while this run is in flight, its updatedAt is above
        // the mark and the next run picks it up.
        val mark = (changed.map { it.updatedAt } + dropped.map { it.updatedAt }).maxOrNull() ?: pushedThrough
        val summary = buildList {
            if (pulled.created > 0) add("added ${pulled.created} from the browser")
            if (pulled.decided > 0) add("applied ${pulled.decided} review decision(s)")
            if (pulled.edited > 0) add("applied ${pulled.edited} browser edit(s)")
            if (changed.isNotEmpty()) add("sent ${changed.size} task(s)")
            if (isEmpty()) add("up to date - nothing had changed")
        }.joinToString(", ").replaceFirstChar { it.uppercase() } + "."

        store.recordSuccess(System.currentTimeMillis(), mark, changed.size, summary)
        container.logger.write(Stage.SYSTEM, LogLevel.INFO, "Web sync: $summary")

        Result.Pushed(changed.size, pending.size, pulled)
    }

    /**
     * The people your tasks came from, with the number your contacts have for
     * them (schema_v10.sql, v1.50), so a follow-up can be opened in WhatsApp
     * from the browser. Only names already on a task that is sent anyway;
     * nobody else from the contacts.
     *
     * Looked at again when the names change, and once a day for a number that
     * did. Null when all is well, or when the server has no place for them.
     */
    private suspend fun pushPeople(state: SyncStore.State, token: String, tasks: List<TaskEntity>): SupabaseApi.Outcome.Failed? {
        val names = LinkedHashMap<String, String>()
        for (task in tasks.sortedByDescending { it.createdAt }) {
            if (names.size >= MAX_PEOPLE) break
            val name = AutoTagger.parseLabel(task.sourceType, task.sourceLabel).person ?: continue
            names.putIfAbsent(name.lowercase(), name)
        }
        val now = System.currentTimeMillis()
        val signature = Normalize.sha256Hex(
            listOf(state.projectUrl, state.email, DateResolver.dayKey(now)).plus(names.keys.sorted()).joinToString("\n"),
        )
        if (signature == store.peopleSignature()) return null

        when (val probe = api.select(state.projectUrl, secrets.anonKey, token, "people", "id=is.null", 1)) {
            is SupabaseApi.Outcome.Ok -> Unit
            is SupabaseApi.Outcome.Failed -> return probe.takeUnless { it.message.startsWith("HTTP 404") }
        }
        val rows = names.map { (key, name) ->
            // Made from the account too: ids are unique across accounts.
            val id = UUID.nameUUIDFromBytes("${state.email.lowercase()}|$key".toByteArray()).toString()
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive(id),
                    "name" to JsonPrimitive(name),
                    "phone" to str(ContactLookup.numberFor(container.context, name)),
                    "updated_at" to JsonPrimitive(isoString(now)),
                ),
            )
        }
        val push = api.upsert(state.projectUrl, secrets.anonKey, token, "people", JsonArray(rows))
        if (push is SupabaseApi.Outcome.Failed) return push
        val prune = api.deleteNotIn(
            state.projectUrl, secrets.anonKey, token, "people", rows.map { (it["id"] as JsonPrimitive).content },
        )
        if (prune is SupabaseApi.Outcome.Failed) return prune
        store.setPeopleSignature(signature)
        return null
    }

    /**
     * A usable access token, refreshing if the one in hand has aged out.
     *
     * Access tokens last an hour and sync runs for months, so the refresh path
     * is the normal path, not the exception.
     */
    private sealed interface Token {
        data class Ok(val value: String) : Token
        data class Failed(val message: String, val retryable: Boolean) : Token
    }

    private suspend fun accessToken(projectUrl: String): Token = SyncAuth.lock.withLock {
        val held = secrets.accessToken
        if (held.isNotBlank() && System.currentTimeMillis() < secrets.accessTokenExpiresAt) return@withLock Token.Ok(held)

        when (val out = api.refresh(projectUrl, secrets.anonKey, secrets.refreshToken)) {
            is SupabaseApi.Outcome.Ok -> {
                secrets.accessToken = out.value.accessToken
                secrets.accessTokenExpiresAt = out.value.expiresAt
                // Supabase rotates refresh tokens; keeping the old one would
                // work exactly once more and then lock the phone out.
                secrets.refreshToken = out.value.refreshToken
                Token.Ok(out.value.accessToken)
            }
            // A dead sign-in is forgotten, said once, and not retried every few
            // seconds: only signing in again can fix it.
            is SupabaseApi.Outcome.Failed -> if (SyncAuth.revoked(out)) {
                SyncAuth.forget(secrets)
                Token.Failed(SyncAuth.SIGNED_OUT, retryable = false)
            } else {
                Token.Failed("Could not sign in: ${out.message}", retryable = out.retryable)
            }
        }
    }

    private suspend fun fail(message: String, retryable: Boolean): Result {
        // The same failure again (a sign-in that is gone, sync not set up) is
        // already on screen; writing it to the log each time only buries the rest.
        val repeat = store.current().lastResult == message && !retryable
        store.recordFailure(message)
        if (!repeat) container.logger.write(Stage.SYSTEM, LogLevel.WARN, "Web sync failed: $message")
        return Result.Failed(message, retryable)
    }

    // -- mapping ------------------------------------------------------------

    /**
     * [withMatter] and [withToday] only once the server has those columns
     * (schema_v4.sql, schema_v5.sql); before that it would reject the row.
     */
    private fun taskJson(task: TaskEntity, withMatter: Boolean, withToday: Boolean, seen: String?): JsonObject = JsonObject(
        (if (seen != null) mapOf("web_seen_at" to JsonPrimitive(seen)) else emptyMap()) + (if (withMatter) mapOf("matter_id" to str(task.projectId)) else emptyMap()) +
            (
                if (withToday) {
                    mapOf(
                        "area" to str(task.area),
                        "planned_for" to str(task.plannedFor),
                        "inbox" to JsonPrimitive(task.inbox),
                    )
                } else {
                    emptyMap()
                }
                ) + mapOf(
            "id" to JsonPrimitive(task.id),
            "title" to JsonPrimitive(task.title),
            "notes" to str(task.notes),
            "due_at" to iso(task.dueAt),
            "reminder_at" to iso(task.reminderAt),
            "priority" to JsonPrimitive(task.priority.name),
            "status" to JsonPrimitive(task.status.name),
            "tags" to JsonArray(task.tags.map { JsonPrimitive(it) }),
            // Derived here rather than in the browser so the rules live in one
            // place. Recomputed on every push, so changing a rule re-tags
            // everything the next time a task moves.
            "auto_tags" to JsonArray(
                AutoTagger.keys(
                    sourceType = task.sourceType,
                    sourceApp = task.sourceApp,
                    sourceLabel = task.sourceLabel,
                    title = task.title,
                    evidence = task.evidence,
                ).map { JsonPrimitive(it) },
            ),
            "recurrence_rule" to str(task.recurrenceRule),
            "parent_task_id" to str(task.parentTaskId),
            "source_type" to JsonPrimitive(task.sourceType.name),
            "source_label" to str(task.sourceLabel),
            "source_app" to str(task.sourceApp),
            "evidence" to str(task.evidence),
            "confidence" to (task.confidence?.let { JsonPrimitive(it) } ?: JsonNull),
            "inference_origin" to str(task.inferenceOrigin),
            "completed_at" to iso(task.completedAt),
            "created_at" to JsonPrimitive(isoString(task.createdAt)),
            "updated_at" to JsonPrimitive(isoString(task.updatedAt)),
        ),
    )

    private fun reviewJson(item: ReviewItemEntity, withTags: Boolean): JsonObject = JsonObject(
        (if (withTags) mapOf("tags" to JsonArray(item.tags.map { JsonPrimitive(it) })) else emptyMap()) + mapOf(
            "id" to JsonPrimitive(item.id),
            "title" to JsonPrimitive(item.title),
            "notes" to str(item.notes),
            "due_at" to iso(item.dueAt),
            "priority" to JsonPrimitive(item.priority.name),
            "evidence" to str(item.evidence),
            "confidence" to (item.confidence?.let { JsonPrimitive(it) } ?: JsonNull),
            "reasoning" to str(item.reasoning),
            "source_type" to JsonPrimitive(item.sourceType.name),
            "source_label" to str(item.sourceLabel),
            "source_app" to str(item.sourceApp),
            "inference_origin" to str(item.inferenceOrigin),
            "occurred_at" to JsonPrimitive(isoString(item.occurredAt)),
            "state" to JsonPrimitive(item.state.name),
            "created_at" to JsonPrimitive(isoString(item.createdAt)),
        ),
    )

    private companion object {
        /** Ids per request, to keep its address a sane length. */
        const val DELETE_BATCH = 100

        /** People sent, the ones from the newest tasks first. */
        const val MAX_PEOPLE = 300
    }

    private fun str(value: String?): JsonElement =
        if (value.isNullOrBlank()) JsonNull else JsonPrimitive(value)

    private fun iso(millis: Long?): JsonElement =
        if (millis == null) JsonNull else JsonPrimitive(isoString(millis))

    /** UTC on the wire; the web app renders in IST, as the phone does. */
    private fun isoString(millis: Long): String = Instant.ofEpochMilli(millis).toString()
}
