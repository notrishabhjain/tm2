package com.taskmind.ui.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.taskmind.di.AppContainer
import com.taskmind.security.AppLock
import com.taskmind.sync.SyncSecrets
import com.taskmind.ui.components.LabeledSwitch
import com.taskmind.ui.components.SectionCard
import com.taskmind.ui.design.Space
import com.taskmind.widget.TasksWidget

/**
 * The lock, the screenshot block, and one honest warning.
 *
 * Its own page rather than a corner of Privacy: that page is about what leaves
 * the device, this one is about somebody holding the phone. They are different
 * worries and mixing them makes both harder to reason about.
 */
@Composable
fun SecuritySection() {
    val context = LocalContext.current

    var lock by remember(context) { mutableStateOf(AppLock.enabled(context)) }
    var hide by remember(context) { mutableStateOf(AppLock.hideContent(context)) }
    val unavailable = remember(context) { AppLock.unavailableReason(context) }

    // Read once: asking opens the keystore, and the answer cannot change
    // without the app restarting.
    val memoryOnly = remember(context) {
        runCatching { AppContainer.get(context).secretStore.memoryOnly || SyncSecrets(context).memoryOnly }.getOrDefault(false)
    }

    SectionCard(
        title = "Lock the app",
        subtitle = "Ask for your fingerprint, face or screen lock before showing anything.",
    ) {
        LabeledSwitch(
            label = "Require unlock",
            checked = lock,
            enabled = unavailable == null,
            onCheckedChange = { on ->
                lock = on
                AppLock.setEnabled(context, on)
                // The widget hides its tasks while the app is locked.
                TasksWidget.refresh(context)
                if (on) AppLock.lockNow()
            },
            description = unavailable
                ?: "Asked when you open TaskMind, and again after a minute away from it. " +
                    "The home-screen widget then shows no tasks.",
        )

        Spacer(Modifier.height(Space.step))
        LabeledSwitch(
            label = "Hide from screenshots and app switcher",
            checked = hide || lock,
            enabled = !lock,
            onCheckedChange = { on ->
                hide = on
                AppLock.setHideContent(context, on)
            },
            description = if (lock) {
                "Always on while the app is locked."
            } else {
                "Your task list stops appearing in the recents thumbnail, and screenshots of " +
                    "TaskMind come out blank. Some screen-recording tools will also refuse."
            },
        )

        Spacer(Modifier.height(Space.step))
        Text(
            "This protects against somebody picking up your unlocked phone. It is not disk " +
                "encryption — your tasks are already protected by the phone's own encryption and " +
                "by Android keeping apps out of each other's files.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (memoryOnly) {
        SectionCard(
            title = "Your keys cannot be saved on this phone",
            subtitle = "This needs a moment of your attention.",
        ) {
            Text(
                "TaskMind keeps your API keys and your web sign-in in storage locked to this phone's " +
                    "secure hardware. That storage could not be opened, so they are held only until " +
                    "Android closes the app, and you will be asked for them again.\n\n" +
                    "Restarting the phone often fixes this. If it does not, export a backup under " +
                    "Your data, reinstall TaskMind and enter your keys once more.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
