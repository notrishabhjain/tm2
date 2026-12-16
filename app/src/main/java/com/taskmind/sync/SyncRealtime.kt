package com.taskmind.sync

import com.taskmind.core.LogLevel
import com.taskmind.core.Stage
import com.taskmind.di.AppContainer
import com.taskmind.diagnostics.NetworkState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * Hears a change made in the browser or in PM the moment it is made.
 *
 * Supabase Realtime tells a connected client when a row changes, so a tick in
 * PM does not have to wait for the phone's next scheduled sync: the phone
 * hears about it within a second or two and runs one. The connection is held
 * while the app's process is alive, which the notification listener keeps
 * true, and it is only ever a nudge - the timer and WorkManager still sync
 * without it, so a project whose Realtime is switched off, or a phone with a
 * flaky connection, loses speed and nothing else.
 *
 * It listens for three things, each narrowed so the phone's own pushes do not
 * wake it again:
 *
 *  - a `tasks` row whose `web_updated_at` is newer than the last edit already
 *    applied (a browser or PM edit; the phone never writes that column);
 *  - an INSERT into `web_new_tasks` (a task made in the browser or in PM);
 *  - a `review_items` row that now carries a decision.
 *
 * Needs the three tables in the `supabase_realtime` publication, which the PM
 * migration (and schema_v8.sql) do.
 */
class SyncRealtime(
    private val container: AppContainer,
    private val onChange: (reason: String) -> Unit,
) {

    private val api = SupabaseApi(container.httpClient)
    private val json = Json { ignoreUnknownKeys = true }

    /** Open-ended reads (a socket is quiet for long stretches) with an OkHttp ping to catch a dead link. */
    private val client by lazy {
        container.httpClient.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(PING_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    fun start() {
        container.applicationScope.launch(Dispatchers.IO) {
            var failures = 0
            while (true) {
                val waited = runCatching { connectOnce() }
                    .onFailure { container.logger.write(Stage.SYSTEM, LogLevel.DEBUG, "live sync connection ended", it.toString()) }
                    .getOrDefault(false)
                // Reconnect at once after a healthy session; back off after failures.
                failures = if (waited) 0 else (failures + 1).coerceAtMost(MAX_FAILURES)
                delay(if (waited) RECONNECT_MILLIS else (failures * BACKOFF_STEP_MILLIS))
            }
        }
    }

    /**
     * One connection, from open to close. Returns true when it was up long
     * enough to count as healthy, false when it could not be opened.
     */
    private suspend fun connectOnce(): Boolean {
        val store = SyncStore(container.context)
        val state = store.current()
        val secrets = SyncSecrets(container.context)
        if (!state.enabled || !state.configured || !secrets.signedIn()) {
            delay(IDLE_MILLIS)
            return true
        }
        if (!NetworkState.isUsable(container.context)) {
            delay(IDLE_MILLIS)
            return true
        }
        val token = SyncAuth.token(api, secrets, state.projectUrl) ?: run {
            delay(IDLE_MILLIS)
            return true
        }

        val closed = CompletableDeferred<Unit>()
        var joined = false
        val socketUrl = RealtimeRules.url(state.projectUrl, secrets.anonKey)
        val socket = client.newWebSocket(
            Request.Builder().url(socketUrl).build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(joinMessage(token))
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val message = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                    when (message.str("event")) {
                        "phx_reply" -> {
                            val status = (message["payload"] as? JsonObject)?.str("status")
                            if (message.str("topic") == TOPIC && status == "ok") {
                                joined = true
                            } else if (message.str("topic") == TOPIC && status != null && status != "ok") {
                                container.logger.post(Stage.SYSTEM, LogLevel.DEBUG, "live sync join refused", text.take(300))
                                closed.complete(Unit)
                            }
                        }
                        "postgres_changes" -> handleChange(message)
                        "system" -> {
                            // "Unable to subscribe to changes" when a table is not in the publication.
                            val payload = message["payload"] as? JsonObject
                            if (payload?.str("status") == "error") {
                                container.logger.post(Stage.SYSTEM, LogLevel.DEBUG, "live sync not available", text.take(300))
                            }
                        }
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    closed.complete(Unit)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    closed.complete(Unit)
                }
            },
        )

        // The server drops a connection that sends no heartbeat, and a token
        // lasts an hour, so the loop beats every 25 s and starts afresh after
        // 45 minutes with a new token.
        val startedAt = System.currentTimeMillis()
        var beat = 0
        while (!closed.isCompleted && System.currentTimeMillis() - startedAt < SESSION_MILLIS) {
            withTimeoutOrNull(HEARTBEAT_MILLIS) { closed.await() }
            if (closed.isCompleted) break
            beat++
            if (!socket.send("""{"topic":"phoenix","event":"heartbeat","payload":{},"ref":"hb$beat"}""")) break
        }
        runCatching { socket.close(1000, "refresh") }
        return joined
    }

    /** A change arrived: decide whether it is one the phone has not already seen. */
    private fun handleChange(message: JsonObject) {
        val data = (message["payload"] as? JsonObject)?.get("data") as? JsonObject ?: return
        val table = data.str("table") ?: return
        val type = data.str("type")
        val record = data["record"] as? JsonObject
        when (table) {
            "web_new_tasks" -> if (type == "INSERT") onChange("a task was added in the browser or PM")
            "review_items" -> if (record?.str("web_decision") != null) onChange("a decision was made in the browser or PM")
            "tasks" -> {
                val editedAt = record?.str("web_updated_at") ?: return
                container.applicationScope.launch(Dispatchers.IO) {
                    val seen = runCatching { SyncStore(container.context).current().pulledThrough }.getOrDefault("")
                    if (RealtimeRules.isNewer(editedAt, seen)) onChange("a task was changed in the browser or PM")
                }
            }
        }
    }

    private fun joinMessage(token: String): String {
        fun change(event: String, table: String) = JsonObject(
            mapOf("event" to JsonPrimitive(event), "schema" to JsonPrimitive("public"), "table" to JsonPrimitive(table)),
        )
        val payload = JsonObject(
            mapOf(
                "config" to JsonObject(
                    mapOf(
                        "broadcast" to JsonObject(mapOf("ack" to JsonPrimitive(false), "self" to JsonPrimitive(false))),
                        "presence" to JsonObject(mapOf("key" to JsonPrimitive(""))),
                        "postgres_changes" to JsonArray(
                            listOf(change("*", "tasks"), change("INSERT", "web_new_tasks"), change("UPDATE", "review_items")),
                        ),
                    ),
                ),
                "access_token" to JsonPrimitive(token),
            ),
        )
        return JsonObject(
            mapOf(
                "topic" to JsonPrimitive(TOPIC),
                "event" to JsonPrimitive("phx_join"),
                "payload" to payload,
                "ref" to JsonPrimitive("1"),
                "join_ref" to JsonPrimitive("1"),
            ),
        ).toString()
    }

    private fun JsonObject.str(key: String): String? {
        val value = this[key] as? JsonPrimitive ?: return null
        if (value is JsonNull) return null
        return value.content.takeIf { it.isNotBlank() }
    }

    companion object {
        private const val TOPIC = "realtime:taskmind-sync"
        private const val PING_SECONDS = 30L
        private const val HEARTBEAT_MILLIS = 25_000L
        private const val SESSION_MILLIS = 45 * 60_000L
        private const val IDLE_MILLIS = 60_000L
        private const val RECONNECT_MILLIS = 2_000L
        private const val BACKOFF_STEP_MILLIS = 15_000L
        private const val MAX_FAILURES = 8
    }
}
