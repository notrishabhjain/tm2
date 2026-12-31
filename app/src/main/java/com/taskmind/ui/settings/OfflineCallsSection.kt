package com.taskmind.ui.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.data.asr.OfflineAsr
import com.taskmind.data.settings.Settings
import com.taskmind.ui.components.LabeledSwitch
import com.taskmind.ui.components.SectionCard
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton

/** v1.54: the optional offline choice for call transcription. */
@Composable
internal fun OfflineCallsSection(settings: Settings, viewModel: SettingsViewModel) {
    val download by viewModel.offlineDownload.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshOffline() }

    SectionCard(
        title = "Transcribe calls on this phone",
        subtitle = "A trial. Call audio stays on the phone; the words still go to your AI provider to find tasks.",
    ) {
        Text(
            "Uses TinyASR, for Hindi and English only. It can get mixed Hindi-English wrong, so compare " +
                "a few calls with your provider before relying on it. Voice notes still use the provider.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Space.snug))
        if (!viewModel.offlineSupported) {
            Text("This build of the app does not include it.", style = MaterialTheme.typography.bodyMedium)
            return@SectionCard
        }
        when (val state = download) {
            OfflineAsr.Download.Ready -> {
                LabeledSwitch(
                    label = "Use it for calls",
                    checked = settings.callsOnDevice,
                    onCheckedChange = viewModel::setCallsOnDevice,
                )
                TextButton(onClick = viewModel::removeOffline) { Text("Remove the download") }
            }
            is OfflineAsr.Download.Running -> {
                LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth())
                Text("Downloading...", style = MaterialTheme.typography.bodySmall)
            }
            else -> {
                if (state is OfflineAsr.Download.Failed) {
                    Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                PlainButton(onClick = viewModel::downloadOffline) {
                    Text("Download (${OfflineAsr.DOWNLOAD_MB} MB, Wi-Fi is best)")
                }
            }
        }
    }
}
