package com.taskmind.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.capture.WhatsAppBackupImport
import com.taskmind.core.WaBackup
import com.taskmind.data.memory.MemoryStore
import com.taskmind.data.memory.SemanticIndex.Download as SemanticIndexDownload
import com.taskmind.di.AppContainer
import com.taskmind.ui.components.DateFormats
import com.taskmind.ui.components.SectionCard
import com.taskmind.ui.design.ButtonRow
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.OutlinedTextField
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Your WhatsApp history": every chat, both sides, read once from WhatsApp's
 * own backup into the long-term memory.
 *
 * Self-contained like [EmailSection]. The steps are on the card because the
 * key lives four screens deep in WhatsApp and nobody finds it unprompted.
 */
@Composable
fun WhatsAppHistorySection() {
    val context = LocalContext.current
    val container = remember { AppContainer.get(context) }
    val importer = container.whatsAppBackupImport
    val state by importer.state.collectAsStateWithLifecycle()

    var key by rememberSaveable { mutableStateOf("") }
    var hasSavedKey by remember { mutableStateOf(false) }
    var showSteps by rememberSaveable { mutableStateOf(false) }
    var stats by remember { mutableStateOf(MemoryStore.Stats(0, 0, null, null)) }
    var lastRefresh by remember { mutableStateOf(0L) }
    var found by remember { mutableStateOf<String?>(null) }

    // Counts and the backup's whereabouts, read off the main thread, and
    // again whenever an import finishes.
    LaunchedEffect(state is WhatsAppBackupImport.State.Working) {
        withContext(Dispatchers.IO) {
            stats = runCatching { container.memoryStore.stats() }.getOrDefault(stats)
            hasSavedKey = container.secretStore.waBackupKey.isNotBlank()
            found = runCatching { importer.findBackup() }.getOrNull()?.let { file ->
                "Backup found, last written ${DateFormats.full(file.lastModified())}"
            }
            lastRefresh = importer.lastRefresh()
        }
    }

    val typed = key.count { it.isLetterOrDigit() }
    val working = state is WhatsAppBackupImport.State.Working

    fun start(uri: android.net.Uri? = null) {
        val use = key.ifBlank { container.secretStore.waBackupKey }
        container.applicationScope.launch { importer.run(use, uri) }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) start(uri)
    }

    SectionCard(
        title = "Your WhatsApp history",
        subtitle = "Every chat at once, both sides, read from WhatsApp's own backup. It gives the Twin your " +
            "real history to answer from. It stays on this phone and creates no tasks.",
    ) {
        if (stats.messages > 0) {
            Text(
                "In memory: ${stats.messages} messages from ${stats.chats} chats" +
                    (stats.oldest?.let { ", going back to ${DateFormats.full(it)}" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Kept up to date on its own: when WhatsApp writes a new backup (every night, unless you changed " +
                    "it in WhatsApp), TaskMind reads the new messages from it." +
                    (if (lastRefresh > 0) " Last read: ${DateFormats.full(lastRefresh)}." else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasSavedKey && found == null) {
                Text(
                    "The automatic refresh cannot find WhatsApp's backup, so the history is not being kept up to date. " +
                        "Allow All files access on the Health screen, and check WhatsApp is backing up (WhatsApp, Settings, Chats, Chat backup).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(Space.snug))
        }

        TextButton(onClick = { showSteps = !showSteps }) {
            Text(if (showSteps) "Hide the steps" else "How to get the key from WhatsApp")
        }
        if (showSteps) {
            Text(
                "1. Open WhatsApp, then Settings, Chats, Chat backup.\n" +
                    "2. Tap End-to-end encrypted backup, then Turn on. (If it is already on with a password, " +
                    "turn it off first, then on again.)\n" +
                    "3. Choose \"Use 64-digit encryption key instead\", then Generate your 64-digit key.\n" +
                    "4. Write the key down or screenshot it. WhatsApp cannot show it again, and you need " +
                    "it to restore your own chats too.\n" +
                    "5. Finish, then tap Back up and wait for it to complete.\n" +
                    "6. Come back here, type the key, and tap Read my chats.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.snug))
        }

        Text(
            found ?: "No end-to-end encrypted backup found yet. After backing up in WhatsApp it appears here; " +
                "you can also choose the file yourself.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Space.snug))

        OutlinedTextField(
            value = key,
            onValueChange = { key = it.take(120) },
            label = { Text(if (hasSavedKey) "64-digit key (saved; type to replace)" else "64-digit key") },
            supportingText = { Text("$typed of ${WaBackup.KEY_HEX_LENGTH}. Spaces are fine.") },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            enabled = !working,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.snug))

        val ready = !working && (typed == WaBackup.KEY_HEX_LENGTH || (key.isBlank() && hasSavedKey))
        ButtonRow {
            Button(onClick = { start() }, enabled = ready) {
                Text(if (stats.messages > 0) "Read again" else "Read my chats")
            }
            PlainButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = ready) { Text("Choose the file") }
        }

        when (val s = state) {
            is WhatsAppBackupImport.State.Working -> {
                Spacer(Modifier.height(Space.step))
                Text(s.step, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(Space.tight))
                val fraction = s.fraction
                if (fraction != null) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(
                    "A large backup takes a few minutes. You can leave this screen; keep TaskMind open.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            is WhatsAppBackupImport.State.Done -> {
                Spacer(Modifier.height(Space.step))
                Text(
                    "Done: ${s.read} messages read from ${s.chats} chats, ${s.added} of them new.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Ask the Twin about any of them, with \"Search my messages when I ask\" switched on.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            is WhatsAppBackupImport.State.Failed -> {
                Spacer(Modifier.height(Space.step))
                Text(s.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            WhatsAppBackupImport.State.Idle -> Unit
        }
    }
}

/**
 * "Search by meaning": the model download, and how far the long-term memory
 * has been given vectors. The Twin uses it on its own once it is ready.
 */
@Composable
fun SearchByMeaningSection() {
    val context = LocalContext.current
    val container = remember { AppContainer.get(context) }
    val index = container.semanticIndex
    val download by index.download.collectAsStateWithLifecycle()
    val progress by index.progress.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { index.refresh() }

    SectionCard(
        title = "Search by meaning",
        subtitle = "Lets the Twin find a conversation by what it was about, not only by its words, in Hindi, " +
            "English or both. A model runs on this phone; your messages are not sent anywhere for this.",
    ) {
        when (val d = download) {
            SemanticIndexDownload.Missing, is SemanticIndexDownload.Failed -> {
                Text(
                    "The model is a one-time download of about 135 MB from Hugging Face. Wi-Fi is best.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (d is SemanticIndexDownload.Failed) {
                    Text(d.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(Space.snug))
                Button(onClick = {
                    container.applicationScope.launch {
                        index.downloadModel()
                        if (index.modelReady()) index.run()
                    }
                }) { Text("Download the model") }
            }
            is SemanticIndexDownload.Running -> {
                Text("Downloading the model", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(Space.tight))
                LinearProgressIndicator(progress = { d.fraction }, modifier = Modifier.fillMaxWidth())
            }
            SemanticIndexDownload.Ready -> {
                val p = progress
                val total = p.total
                Text(
                    when {
                        total == 0 && p.messagesLeft == 0 -> "Ready. Nothing to prepare yet: read your WhatsApp history above first."
                        p.done >= total && p.messagesLeft == 0 -> "Ready: $total stretches of conversation can be searched by meaning."
                        else -> "Prepared ${p.done} of $total stretches of conversation" +
                            (if (p.messagesLeft > 0) ", ${p.messagesLeft} messages still to sort" else "") + "."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (p.running) {
                    Spacer(Modifier.height(Space.tight))
                    if (total > 0) {
                        LinearProgressIndicator(progress = { (p.done.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(
                        "Keep TaskMind open to finish sooner. Otherwise it carries on in the background a few minutes at a time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (p.done < total || p.messagesLeft > 0) {
                    Spacer(Modifier.height(Space.snug))
                    Button(onClick = { container.applicationScope.launch { index.run() } }) { Text("Prepare now") }
                }
            }
        }
    }
}

