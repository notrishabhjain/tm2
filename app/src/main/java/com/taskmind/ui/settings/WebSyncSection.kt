package com.taskmind.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.di.AppContainer
import com.taskmind.sync.SupabaseApi
import com.taskmind.sync.SyncEngine
import com.taskmind.sync.SyncSecrets
import com.taskmind.sync.SyncStore
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.components.LabeledSwitch
import com.taskmind.ui.components.SectionCard
import com.taskmind.ui.design.ButtonRow
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.OutlinedTextField
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton
import com.taskmind.work.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pairing this phone with the web mirror.
 *
 * Self-contained on purpose - it owns its stores and talks to Supabase
 * directly rather than going through [SettingsViewModel]. Sync is a separate
 * concern with a separate lifetime, and threading four more fields through the
 * settings view model would tangle it with the capture engine's configuration
 * for no benefit.
 *
 * Nothing here is on by default. Until someone fills this in and signs in, no
 * task has ever left the device.
 */
@Composable
fun WebSyncSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val store = remember { SyncStore(context) }
    val secrets = remember { SyncSecrets(context) }
    val state by store.state.collectAsStateWithLifecycle(initialValue = SyncStore.State())

    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    // The saved values win once they exist, so reopening this screen shows
    // what is actually configured rather than empty boxes.
    val shownUrl = if (url.isBlank() && state.projectUrl.isNotBlank()) state.projectUrl else url
    val signedIn = secrets.signedIn()

    SectionCard(
        title = "Web access",
        subtitle = "Mirror your tasks to a private web page you can open on a laptop. " +
            "Off until you set it up.",
    ) {
        if (signedIn) {
            Text(
                "Connected as ${state.email.ifBlank { "your account" }}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(Space.tight))
            Text(
                state.projectUrl,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.step))

            LabeledSwitch(
                label = "Keep the web page up to date",
                checked = state.enabled,
                onCheckedChange = { on ->
                    scope.launch {
                        store.setEnabled(on)
                        if (on) Scheduler.enqueueSync(context)
                    }
                },
                description = "Two-way with the PM app. A change here is sent within seconds, a change " +
                    "made in the browser or PM is picked up within seconds, and it checks on a " +
                    "timer as well.",
            )

            Spacer(Modifier.height(Space.step))
            Text("Also check every", style = MaterialTheme.typography.titleSmall)
            SyncStore.INTERVALS.forEach { minutes ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { scope.launch { store.setIntervalMinutes(minutes) } },
                ) {
                    RadioButton(
                        selected = state.intervalMinutes == minutes,
                        onClick = { scope.launch { store.setIntervalMinutes(minutes) } },
                    )
                    Text(
                        if (minutes == 60) "1 hour" else "$minutes minutes",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Text(
                "Works on mobile data as well as Wi-Fi.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(Space.snug))
            if (state.lastSuccessAt > 0) {
                Text(
                    "Last synced ${DateFormats.full(state.lastSuccessAt)} IST",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.lastResult.isNotBlank()) {
                Text(
                    state.lastResult,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(Space.step))
            ButtonRow {
                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            // Through the app's own lane, so it never runs
                            // alongside an automatic sync.
                            message = AppContainer.get(context).syncLane.syncAndExplain().message
                            busy = false
                        }
                    },
                    enabled = !busy,
                ) {
                    Text(if (busy) "Syncing..." else "Sync now")
                }
                PlainButton(
                    onClick = {
                        scope.launch {
                            store.forceFullResync()
                            store.forceFullRepull()
                            message = "Everything will be re-sent and re-read next time."
                        }
                    },
                    enabled = !busy,
                ) {
                    Text("Start over")
                }
            }

            Spacer(Modifier.height(Space.tight))
            TextButton(onClick = {
                scope.launch {
                    secrets.clear()
                    store.clear()
                    message = "Disconnected. Nothing further will be sent."
                }
            }) {
                Text("Disconnect")
            }

            Spacer(Modifier.height(Space.snug))
            Text(
                "Your task titles, dates and the evidence quote are sent. Full message text and " +
                    "call transcripts are not, and there is nowhere on the server to put them. " +
                    "Edits made in the browser or PM arrive here within seconds; if you change the " +
                    "same task in both places at once, the later change wins.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            if (state.projectUrl.isNotBlank() && state.email.isNotBlank()) {
                Text(
                    "Signed out by the server. Your tasks on this phone are safe - enter your password " +
                        "to reconnect. Next time, use \"Sign out\" on the web only on a shared computer; it " +
                        "ends this phone's session too.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(Space.snug))
            }
            Text(
                "Paste the two values from your Supabase project, then sign in with the account " +
                    "you created there. SETUP.md in the repository walks through both.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.step))

            OutlinedTextField(
                value = shownUrl,
                onValueChange = { url = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Project URL") },
                placeholder = { Text("https://xxxx.supabase.co") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Spacer(Modifier.height(Space.snug))
            val shownKey = if (key.isBlank() && secrets.anonKey.isNotBlank()) secrets.anonKey else key
            OutlinedTextField(
                value = shownKey,
                onValueChange = { key = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Anon / publishable key") },
                singleLine = true,
            )
            Spacer(Modifier.height(Space.snug))
            val shownEmail = if (email.isBlank() && state.email.isNotBlank()) state.email else email
            OutlinedTextField(
                value = shownEmail,
                onValueChange = { email = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Email") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            )
            Spacer(Modifier.height(Space.snug))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )

            Spacer(Modifier.height(Space.step))
            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        message = connect(
                            context = context,
                            store = store,
                            secrets = secrets,
                            url = shownUrl.trim().trimEnd('/'),
                            key = shownKey.trim(),
                            email = shownEmail.trim(),
                            password = password,
                        )
                        // Never keep the password: the refresh token replaces
                        // it, and it is the one credential worth stealing.
                        password = ""
                        busy = false
                    }
                },
                enabled = !busy && shownUrl.isNotBlank() && shownKey.isNotBlank() &&
                    shownEmail.isNotBlank() && password.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (busy) "Connecting..." else "Connect")
            }
        }

        message?.let {
            Spacer(Modifier.height(Space.step))
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = Space.tight),
            )
        }
    }
}

/**
 * Signs in and, if that works, does one push immediately.
 *
 * The first sync happens here rather than being left to the schedule so the
 * result is visible while the person is still looking at the screen. A setup
 * flow that ends in "it will probably work later" is how you end up with a
 * blank web page and nothing to debug.
 */
private suspend fun connect(
    context: android.content.Context,
    store: SyncStore,
    secrets: SyncSecrets,
    url: String,
    key: String,
    email: String,
    password: String,
): String {
    val container = AppContainer.get(context)
    val api = SupabaseApi(container.httpClient)

    val ok = when (val session = withContext(Dispatchers.IO) { api.signIn(url, key, email, password) }) {
        is SupabaseApi.Outcome.Ok -> session.value
        is SupabaseApi.Outcome.Failed -> return "Could not sign in: ${session.message}"
    }

    secrets.anonKey = key
    secrets.refreshToken = ok.refreshToken
    secrets.accessToken = ok.accessToken
    secrets.accessTokenExpiresAt = ok.expiresAt
    store.setProject(url, email)
    store.setEnabled(true)

    return when (val first = SyncEngine(container, store, secrets).run(force = true)) {
        is SyncEngine.Result.Pushed -> {
            Scheduler.enqueueSync(context)
            "Connected. Sent ${first.tasks} task(s) and ${first.reviews} awaiting review."
        }
        is SyncEngine.Result.Failed ->
            "Signed in, but the first send failed: ${first.message}"
        SyncEngine.Result.Skipped -> "Connected."
    }
}
