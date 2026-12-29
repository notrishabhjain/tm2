package com.taskmind.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.taskmind.data.settings.Settings
import com.taskmind.ui.components.LabeledSwitch
import com.taskmind.ui.components.SectionCard
import com.taskmind.ui.components.SliderRow
import com.taskmind.ui.design.ButtonRow
import com.taskmind.ui.design.Button
import com.taskmind.ui.design.FilterChip
import com.taskmind.ui.design.PlainButton
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton

/**
 * The one accuracy question a person can actually answer.
 *
 * Five sliders ask about thresholds and grounding tolerances; this asks
 * whether you want more tasks or fewer, and sets the two thresholds that
 * decide it. The sliders are still under Advanced for anyone who wants them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HowManySection(settings: Settings, viewModel: SettingsViewModel) {
    SectionCard(
        title = "How many tasks",
        subtitle = "How sure TaskMind must be before something becomes a task.",
    ) {
        val current = AccuracyPreset.matching(settings.autoCreateThreshold, settings.reviewThreshold)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
            AccuracyPreset.entries.forEach { preset ->
                FilterChip(
                    selected = current == preset,
                    onClick = { viewModel.setThresholds(preset.autoCreate, preset.review) },
                    label = { Text(preset.label) },
                )
            }
        }
        Spacer(Modifier.height(Space.snug))
        Text(
            (current ?: AccuracyPreset.BALANCED).let {
                if (current == null) "Custom thresholds are set under Advanced → Accuracy." else it.explanation
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Space.snug))
        LabeledSwitch(
            label = "Instant first read on the phone",
            description = "A clear ask or promise becomes an Inbox task the moment the message arrives. " +
                "The AI reads it a few seconds later and rewrites it, or takes it back if it is not a task.",
            checked = settings.instantCapture,
            onCheckedChange = viewModel::setInstantCapture,
        )
    }
}

/** The three stances on the accuracy question, and the thresholds behind each. */
enum class AccuracyPreset(
    val label: String,
    val autoCreate: Double,
    val review: Double,
    val explanation: String,
) {
    FEWER(
        "Fewer",
        0.90,
        0.60,
        "Only unmistakable commitments become tasks; the digest holds just the strongest maybes.",
    ),
    BALANCED(
        "Balanced",
        0.80,
        0.50,
        "Real commitments become tasks; maybes wait in the evening digest for one look.",
    ),
    MORE(
        "More",
        0.70,
        0.40,
        "Catches more, at the cost of a longer digest. For weeks when missing something is worse.",
    ),
    ;

    companion object {
        fun matching(autoCreate: Double, review: Double): AccuracyPreset? =
            entries.firstOrNull { kotlin.math.abs(it.autoCreate - autoCreate) < 0.005 && kotlin.math.abs(it.review - review) < 0.005 }
    }
}

@Composable
internal fun MessageAppsSection(
    settings: Settings,
    ui: SettingsUiState,
    viewModel: SettingsViewModel,
) {
    SectionCard(
        title = "Which apps to read",
        subtitle = "Only the apps switched on here are read. Everything else is ignored before it costs anything.",
    ) {
        LabeledSwitch(
            label = "Capture from messages",
            checked = settings.captureNotifications,
            onCheckedChange = viewModel::setCaptureNotifications,
        )
        Spacer(Modifier.height(Space.step))
        Text("Apps that have sent notifications", style = MaterialTheme.typography.labelLarge)
        if (ui.seenPackages.isEmpty()) {
            Text(
                "Nothing yet. Once notification access is granted, every app that posts a notification " +
                    "appears here and you decide which ones are worth reading.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ui.seenPackages.forEach { seen ->
            LabeledSwitch(
                label = seen.label ?: seen.packageName,
                description = "${seen.packageName} - ${seen.notificationCount} notifications seen",
                checked = seen.packageName in settings.allowedPackages,
                onCheckedChange = { allowed -> viewModel.togglePackage(seen.packageName, allowed) },
            )
        }
    }
}

/**
 * Everything about calls, including the call list itself.
 *
 * The call list used to be a whole tab in the bottom bar. Once capture works
 * it is something you check occasionally, not a place you live, so it moved
 * here and the bar went back to the things you use every day.
 */
@Composable
internal fun CallCaptureSection(
    settings: Settings,
    viewModel: SettingsViewModel,
    onOpenCalls: () -> Unit,
    onOpenImport: () -> Unit,
    onPickDirectory: () -> Unit,
) {
    SectionCard(
        title = "Calls",
        subtitle = "TaskMind cannot record calls. It reads the recordings your phone app writes.",
    ) {
        LabeledSwitch(
            label = "Capture from calls",
            checked = settings.captureCalls,
            onCheckedChange = viewModel::setCaptureCalls,
        )
        LabeledSwitch(
            label = "Brief me when someone calls",
            checked = settings.callBriefing,
            onCheckedChange = viewModel::setCallBriefing,
            description = "When a saved contact rings, a notification shows what you owe each other and the last thing said in your chat. Made on the phone.",
        )
        Spacer(Modifier.height(Space.snug))
        ButtonRow {
            Button(onClick = onOpenCalls) { Text("Recent calls") }
            PlainButton(onClick = onOpenImport) { Text("Paste a transcript") }
        }

        Spacer(Modifier.height(Space.step))
        SliderRow(
            label = "Ignore calls shorter than",
            value = settings.minCallDurationSeconds.toFloat(),
            onValueChange = { viewModel.setMinCallDuration(it.toLong()) },
            valueRange = 0f..120f,
            steps = 23,
            format = { "${it.toInt()}s" },
            description = "Calls whose length the phone has not reported yet are always processed.",
        )
        Spacer(Modifier.height(Space.snug))
        PlainButton(onClick = onPickDirectory) { Text("Choose the call recordings folder") }
        settings.callRecordingDirUri?.let {
            Text(
                "Searching: $it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(Space.edge))
        Text(
            if (settings.recordingCutoffMillis > 0) {
                "Recordings made before " +
                    CUTOFF_STAMP.format(java.util.Date(settings.recordingCutoffMillis)) +
                    " are ignored. Every call after it is transcribed automatically."
            } else {
                "Every new call is transcribed automatically."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = viewModel::startFreshFromNow) { Text("Ignore everything recorded so far") }
    }
}

private val CUTOFF_STAMP =
    java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.US)

@Composable
internal fun QualitySection(settings: Settings, viewModel: SettingsViewModel) {
    SectionCard(
        title = "Accuracy",
        subtitle = "Higher thresholds mean fewer, surer tasks. A wrong task costs more than a missed one.",
    ) {
        SliderRow(
            label = "Create a task at or above",
            value = settings.autoCreateThreshold.toFloat(),
            onValueChange = { viewModel.setThresholds(it.toDouble(), settings.reviewThreshold) },
            valueRange = 0.3f..1f,
            description = "At or above this, it becomes a task: under To decide for your yes, or straight onto " +
                "your list from a priority chat. A maybe this sure becomes a task too.",
        )
        SliderRow(
            label = "Ask me (Maybes) at or above",
            value = settings.reviewThreshold.toFloat(),
            onValueChange = { viewModel.setThresholds(settings.autoCreateThreshold, it.toDouble()) },
            valueRange = 0f..0.9f,
            description = "Between the two, it waits in Inbox \u2192 Maybes. Below this, it is set aside under " +
                "Inbox \u2192 Dropped, where you can put it back.",
        )
        Spacer(Modifier.height(Space.snug))
        Text("Grounding tolerance", style = MaterialTheme.typography.labelLarge)
        Text(
            "TaskMind looks for the quote the model gave in the original text. If it is not found, even a " +
                "sure task never goes straight onto your list: it waits under To decide with a note. These " +
                "control how exact the match has to be.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SliderRow(
            label = "Messages",
            value = settings.notificationTolerance.toFloat(),
            onValueChange = { viewModel.setTolerances(it.toDouble(), settings.clipboardTolerance, settings.callTolerance) },
            valueRange = 0.5f..1f,
        )
        SliderRow(
            label = "Pasted transcripts",
            value = settings.clipboardTolerance.toFloat(),
            onValueChange = { viewModel.setTolerances(settings.notificationTolerance, it.toDouble(), settings.callTolerance) },
            valueRange = 0.5f..1f,
        )
        SliderRow(
            label = "Call transcripts",
            value = settings.callTolerance.toFloat(),
            onValueChange = { viewModel.setTolerances(settings.notificationTolerance, settings.clipboardTolerance, it.toDouble()) },
            valueRange = 0.5f..1f,
            description = "Lower, because speech recognition itself is noisy.",
        )
        LabeledSwitch(
            label = "Second-opinion pass",
            description = "A second model call reviews each candidate before it becomes a task. Costs one extra call.",
            checked = settings.verifyPass,
            onCheckedChange = viewModel::setVerifyPass,
        )
        Spacer(Modifier.height(Space.snug))
        PlainButton(onClick = viewModel::resetQualityDefaults) { Text("Reset to defaults") }
    }
}
