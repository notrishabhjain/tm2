package com.taskmind

import android.content.Intent
import androidx.core.content.IntentCompat
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.lifecycleScope
import androidx.fragment.app.FragmentActivity
import com.taskmind.di.AppContainer
import com.taskmind.security.AppLock
import com.taskmind.security.LockGate
import com.taskmind.widget.TasksWidget
import com.taskmind.work.Scheduler
import com.taskmind.core.EntryRoute
import com.taskmind.ui.theme.LocalRj
import com.taskmind.ui.theme.TaskMindTheme
import kotlinx.coroutines.launch

/**
 * A FragmentActivity rather than a ComponentActivity, and only for one reason:
 * androidx.biometric raises its prompt through a headless fragment, so the app
 * lock does not work without a fragment host. FragmentActivity extends
 * ComponentActivity, so setContent, enableEdgeToEdge and lifecycleScope all
 * behave exactly as before.
 */
class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyScreenPrivacy()

        val container = AppContainer.get(this)
        val startRoute = EntryRoute.clean(intent?.getStringExtra(EXTRA_ROUTE))
        // "Share to TaskMind" from any app: the text goes through the same
        // task-finding as a pasted transcript. Capped, because a share can be
        // an entire chat export.
        val sharedText = sharedTextOf(intent)
        val sharedImages = sharedImagesOf(intent)

        setContent {
            TaskMindTheme {
                // The clock and the battery follow the app's own light or dark
                // choice, which can differ from the phone's.
                val dark = LocalRj.current.dark
                // The ground behind Compose, seen while a screen is opening.
                val ground = LocalRj.current.bg.toArgb()
                LaunchedEffect(ground) { window.setBackgroundDrawable(ColorDrawable(ground)) }
                LaunchedEffect(dark) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                        navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    )
                }
                // Outside the onboarding check on purpose: the lock must be the
                // first thing on screen, before anything reads the database.
                LockGate {
                    var onboardingChecked by remember { mutableStateOf(false) }
                    var needsOnboarding by remember { mutableStateOf(false) }

                    LaunchedEffect(Unit) {
                        val settings = container.settingsRepository.current()
                        needsOnboarding = !settings.onboardingComplete
                        onboardingChecked = true
                    }

                    if (onboardingChecked) {
                        TaskMindNavHost(
                            startOnboarding = needsOnboarding,
                            startRoute = startRoute,
                            sharedText = sharedText,
                            sharedImages = sharedImages,
                            incoming = incoming,
                            onIncomingHandled = { incoming = null },
                            onShareText = ::shareText,
                            onShareFile = ::shareFile,
                        )
                    }
                }
            }
        }

        // Spec 17.4: re-check permissions on every start, so a revocation shows
        // up on the status screen rather than silently disabling a feature.
        lifecycleScope.launch {
            container.logger.write(
                com.taskmind.core.Stage.SYSTEM,
                com.taskmind.core.LogLevel.DEBUG,
                "app opened",
            )
        }
    }

    /**
     * A notification, the widget or a share, arriving while TaskMind is
     * already running.
     *
     * The activity is singleTask, so these never reached onCreate: tapping a
     * reminder with the app open in the background brought the app forward on
     * whatever screen it was showing, not on the task. The destination is now
     * handed to the navigation host, which goes there. A plain launcher tap
     * carries neither, and is left alone.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val route = EntryRoute.clean(intent.getStringExtra(EXTRA_ROUTE))
        val shared = sharedTextOf(intent)
        val images = sharedImagesOf(intent)
        if (route != null || shared != null || images.isNotEmpty()) incoming = Incoming(route, shared, images)
    }

    /** A destination that arrived while the app was already open. */
    private var incoming by mutableStateOf<Incoming?>(null)

    /** Pictures shared in (one or several), for reading on the phone. */
    private fun sharedImagesOf(intent: Intent?): List<Uri> {
        if (intent?.type?.startsWith("image/") != true) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
    }

    private fun sharedTextOf(intent: Intent?): String? = intent
        ?.takeIf { it.action == Intent.ACTION_SEND && it.type?.startsWith("text/") == true }
        ?.getStringExtra(Intent.EXTRA_TEXT)
        ?.takeIf { it.isNotBlank() }
        ?.take(MAX_SHARED_CHARS)

    /**
     * Re-read on every resume, so turning the setting on in Settings takes
     * effect without restarting the app. FLAG_SECURE is what keeps the task
     * list out of the recents thumbnail and out of screenshots; it can only be
     * set on the window, which is why it lives here and not in Compose.
     */
    override fun onResume() {
        super.onResume()
        applyScreenPrivacy()
    }

    private fun applyScreenPrivacy() {
        if (AppLock.hideContent(this) || AppLock.enabled(this)) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    /**
     * Redraw the widget when leaving the app.
     *
     * Covers everything the user just did - completing, editing, approving a
     * review item. Tasks created in the background are picked up by the
     * widget's own 30-minute update instead: making those instant would mean
     * a call into the widget from the intake funnel, and the funnel is not
     * mine to touch.
     */
    override fun onStop() {
        super.onStop()
        TasksWidget.refresh(this)
        // Leaving the app is the moment a change has just been made and the
        // phone is most likely to still have a network. The worker is a no-op
        // when sync is off or nothing has changed.
        Scheduler.enqueueSync(this)
    }

    /** Log and data exports leave through the share sheet, not a file path. */
    private fun shareText(title: String, content: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TITLE, title)
            putExtra(Intent.EXTRA_TEXT, content)
        }
        runCatching { startActivity(Intent.createChooser(intent, title)) }
    }

    /**
     * A diagnostic report goes out as a file, not as EXTRA_TEXT.
     *
     * The report runs to tens of thousands of characters and most share targets
     * silently truncate a large text extra - which would produce a report that
     * looks complete and is missing the end, the worst possible outcome for a
     * diagnostic.
     */
    private fun shareFile(file: File) {
        val uri = runCatching {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        }.getOrNull() ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = if (file.extension == "json") "application/json" else "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            putExtra(Intent.EXTRA_TITLE, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(intent, file.name)) }
    }

    companion object {
        const val EXTRA_ROUTE = "com.taskmind.extra.ROUTE"

        /** Opens the task list with the new-task sheet up - the widget's "+". */
        const val ROUTE_NEW_TASK = "new"

        /** Opens the task list with the brain-dump sheet up - the launcher shortcut. */
        const val ROUTE_DUMP = "dump"

        /** Opens the twin; "twin|plan", "twin|week" and "twin|nudge:<id>" start it on something. */
        const val ROUTE_TWIN = "twin"

        /** "person/<encoded name>": a person's page, from a call briefing. */
        const val ROUTE_PERSON_PREFIX = "person/"

        private const val MAX_SHARED_CHARS = 20_000
    }
}
