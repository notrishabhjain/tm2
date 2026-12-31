package com.taskmind.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.taskmind.core.ModelCatalog
import com.taskmind.core.ProviderDiagnosis
import com.taskmind.data.settings.Settings
import com.taskmind.ui.components.SectionCard
import com.taskmind.ui.components.StatusPill
import com.taskmind.ui.design.ButtonRow
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.FilterChip
import com.taskmind.ui.design.OutlinedTextField
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton

/** Spec 20 - said plainly, once on onboarding and again here. */
@Composable
internal fun PrivacySection(settings: Settings, viewModel: SettingsViewModel) {
    SectionCard(title = "Privacy") {
        Text(
            "TaskMind sends the text of watched messages and your call recordings to the AI provider you " +
                "configure, so it can find tasks in them (calls transcribed on this phone send only the words). Nothing is sent anywhere else, and nothing is sent " +
                "until you add a key. Free API tiers commonly reserve the right to train on what you submit - " +
                "check your provider's terms.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(Space.step))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = settings.cloudConsent, onCheckedChange = viewModel::setCloudConsent)
            Text(
                "Send my message text and call audio to the cloud provider I configure.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!settings.cloudConsent) {
            Text(
                "Capture stays off until this is ticked. The task list works either way.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LlmSection(settings: Settings, ui: SettingsUiState, viewModel: SettingsViewModel) {
    var baseUrl by remember(settings.llmBaseUrl) { mutableStateOf(settings.llmBaseUrl) }
    var model by remember(settings.llmModel) { mutableStateOf(settings.llmModel) }
    var apiKey by remember { mutableStateOf("") }

    SectionCard(title = "Extraction provider", subtitle = "Any OpenAI-compatible /chat/completions endpoint.") {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Space.snug),
        ) {
            Settings.LLM_PRESETS.forEach { (name, url) ->
                FilterChip(
                    selected = baseUrl == url && url.isNotBlank(),
                    onClick = {
                        if (url.isNotBlank()) {
                            baseUrl = url
                            Settings.LLM_MODEL_SUGGESTIONS[url]?.let { model = it }
                        }
                    },
                    label = { Text(name) },
                )
            }
        }
        Spacer(Modifier.height(Space.step))
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("Base URL") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Spacer(Modifier.height(Space.snug))
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("Model") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        ProviderDiagnosis.settingsWarningFor(model)?.let { warning ->
            Spacer(Modifier.height(Space.snug))
            Text(
                warning,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Spacer(Modifier.height(Space.snug))
        TextButton(onClick = viewModel::loadModels, enabled = !ui.loadingModels) {
            Text(if (ui.loadingModels) "Asking the provider..." else "Show models this key can use")
        }
        ui.modelListError?.let { error ->
            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (ui.availableModels.isNotEmpty()) {
            Text(
                "Your provider says this key may use these. Tap one to select it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.snug))
            for (candidate in ui.availableModels) {
                ModelRow(
                    candidate = candidate,
                    selected = candidate.id == model,
                    onSelect = { model = candidate.id },
                )
            }
        }

        Spacer(Modifier.height(Space.snug))
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text("API key (stored encrypted; currently ${ui.llmKeyMasked})") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
        Spacer(Modifier.height(Space.step))
        ButtonRow {
            Button(onClick = {
                viewModel.setLlm(baseUrl, model, apiKey.ifBlank { null })
                apiKey = ""
            }) {
                Text("Save")
            }
            PlainButton(onClick = viewModel::testLlm, enabled = !ui.testingLlm) {
                Text(if (ui.testingLlm) "Testing..." else "Test connection")
            }
        }
        ui.llmTestResult?.let { result ->
            Spacer(Modifier.height(Space.snug))
            StatusPill(if (result.ok) "OK" else "Failed", result.ok)
            Text(result.message, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun BackupLlmSection(settings: Settings, ui: SettingsUiState, viewModel: SettingsViewModel) {
    var baseUrl by remember(settings.backupLlmBaseUrl) { mutableStateOf(settings.backupLlmBaseUrl) }
    var model by remember(settings.backupLlmModel) { mutableStateOf(settings.backupLlmModel) }
    var apiKey by remember { mutableStateOf("") }
    val on = ui.backupKeyMasked != "not set"

    SectionCard(
        title = "Backup provider",
        subtitle = "Used only when the main provider fails: a rate limit, a bad key, a server error or no answer. " +
            "The same request goes here at once, so nothing waits. OpenRouter by default.",
    ) {
        StatusPill(if (on) "Backup on" else "Backup off - no key saved", on)
        Spacer(Modifier.height(Space.snug))
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("Base URL") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Spacer(Modifier.height(Space.snug))
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("Model") },
            supportingText = { Text("On OpenRouter, a name ending in :free costs nothing but has a small daily allowance.") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Spacer(Modifier.height(Space.snug))
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text("Backup API key (stored encrypted; currently ${ui.backupKeyMasked})") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
        Spacer(Modifier.height(Space.step))
        ButtonRow {
            Button(onClick = {
                viewModel.setBackupLlm(baseUrl, model, apiKey.ifBlank { null })
                apiKey = ""
            }) {
                Text("Save")
            }
            PlainButton(onClick = viewModel::testBackupLlm, enabled = !ui.testingBackup) {
                Text(if (ui.testingBackup) "Testing..." else "Test backup")
            }
        }
        if (on) {
            TextButton(onClick = viewModel::removeBackupKey) { Text("Turn the backup off (remove its key)") }
        }
        ui.backupTestResult?.let { result ->
            Spacer(Modifier.height(Space.snug))
            StatusPill(if (result.ok) "OK" else "Failed", result.ok)
            Text(result.message, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AsrSection(settings: Settings, ui: SettingsUiState, viewModel: SettingsViewModel) {
    var provider by remember(settings.asrProvider) { mutableStateOf(settings.asrProvider) }
    var baseUrl by remember(settings.asrBaseUrl) { mutableStateOf(settings.asrBaseUrl) }
    var model by remember(settings.asrModel) { mutableStateOf(settings.asrModel) }
    var language by remember(settings.asrLanguage) { mutableStateOf(settings.asrLanguage) }
    var apiKey by remember { mutableStateOf("") }

    SectionCard(
        title = "Transcription provider",
        subtitle = "Sarvam is materially better than Whisper on Hindi phone audio.",
    ) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Space.snug),
        ) {
            Settings.ASR_PRESETS.forEach { (name, presetProvider, config) ->
                FilterChip(
                    selected = provider == presetProvider && baseUrl == config.first,
                    onClick = {
                        provider = presetProvider
                        baseUrl = config.first
                        model = config.second
                    },
                    label = { Text(name) },
                )
            }
        }
        Spacer(Modifier.height(Space.step))
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("Base URL") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Spacer(Modifier.height(Space.snug))
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("Model") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Spacer(Modifier.height(Space.snug))
        OutlinedTextField(
            value = language,
            onValueChange = { language = it },
            label = { Text("Language code (hi covers Hinglish)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Spacer(Modifier.height(Space.snug))
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text("API key (currently ${ui.asrKeyMasked})") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
        Spacer(Modifier.height(Space.step))
        ButtonRow {
            Button(onClick = {
                viewModel.setAsr(provider, baseUrl, model, language, apiKey.ifBlank { null })
                apiKey = ""
            }) {
                Text("Save")
            }
            PlainButton(onClick = viewModel::testAsr, enabled = !ui.testingAsr) {
                Text(if (ui.testingAsr) "Testing..." else "Test connection")
            }
        }
        ui.asrTestResult?.let { result ->
            Spacer(Modifier.height(Space.snug))
            StatusPill(if (result.ok) "OK" else "Failed", result.ok)
            Text(result.message, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(Space.snug))
        TextButton(onClick = viewModel::clearKeys) { Text("Clear both API keys") }
    }
}

/**
 * One model the provider offered, and whether this app can use it.
 *
 * A model that is listed but unusable is shown rather than hidden: the user is
 * looking at the same name in their provider's console, so silently omitting it
 * would read as the app failing to see it. Saying why it will not work here is
 * the whole point.
 */
@Composable
private fun ModelRow(
    candidate: ModelCatalog.Model,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val reason = ModelCatalog.whyUnusable(candidate.kind)
    val usable = reason == null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = usable, onClick = onSelect)
            .padding(vertical = Space.snug),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = onSelect, enabled = usable)
        Column(Modifier.padding(start = Space.tight)) {
            Text(
                candidate.id,
                style = MaterialTheme.typography.bodyMedium,
                color = if (usable) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (reason != null) {
                Text(
                    reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
