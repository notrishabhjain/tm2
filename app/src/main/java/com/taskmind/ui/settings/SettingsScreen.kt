package com.taskmind.ui.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskmind.data.settings.Settings
import com.taskmind.ui.design.Grouped
import com.taskmind.ui.design.NavRow
import com.taskmind.ui.design.RowDivider
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onShareText: (String, String) -> Unit,
    onShareFile: (java.io.File) -> Unit,
    onOpenPrompts: () -> Unit = {},
    onOpenModelCalls: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenRecordings: () -> Unit = {},
    onOpenHowItWorks: () -> Unit = {},
    onOpenStatus: () -> Unit = {},
    onOpenCalls: () -> Unit = {},
    onOpenImport: () -> Unit = {},
    initialPage: String? = null,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmErase by remember { mutableStateOf<EraseKind?>(null) }

    LaunchedEffect(ui.message) {
        val message = ui.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearMessage()
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::importFrom) }

    val dirLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> viewModel.setCallRecordingDir(uri) }

    // Which sub-page is open, or null for the hub. Held here rather than in
    // the navigation graph because these pages are leaves of one screen, not
    // destinations anyone links to.
    var page by remember {
        mutableStateOf(SettingsPage.entries.firstOrNull { it.name == initialPage })
    }
    // An advanced sub-page goes back to Advanced, everything else to the hub.
    fun up() {
        page = if (page?.advanced == true) SettingsPage.ADVANCED else null
    }
    BackHandler(enabled = page != null) { up() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        page?.title ?: "Settings",
                        style = if (page == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { if (page != null) up() else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 48.dp),
        ) {
            when (page) {
                null -> SettingsHub(SettingsPage.entries.filter { !it.advanced }, onOpen = { page = it })

                SettingsPage.YOU -> {
                    AboutMeSection(settings, ui, viewModel)
                    PrioritySection(settings, viewModel)
                    WhatsAppHistorySection()
                    SearchByMeaningSection()
                    RulesSection(viewModel)
                    GroupSection(settings, viewModel)
                    HowManySection(settings, viewModel)
                    MessageAppsSection(settings, ui, viewModel)
                    ProfileSection()
                }

                SettingsPage.EMAIL -> EmailSection(settings)

                SettingsPage.ROUTINES -> {
                    RoutinesSection(settings, viewModel)
                    AreasSection(settings, viewModel)
                }

                SettingsPage.CALLS ->
                    CallCaptureSection(settings, viewModel, onOpenCalls, onOpenImport) { dirLauncher.launch(null) }

                SettingsPage.LOOK -> AppearanceSection()

                SettingsPage.REMINDERS -> BehaviourSection()

                SettingsPage.PRIVACY -> {
                    SecuritySection()
                    PrivacySection(settings, viewModel)
                    RetentionSection(settings, viewModel, busy = ui.busy) { confirmErase = it }
                    WebSyncSection()
                    DataSection(viewModel, onShareFile) {
                        importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                }

                SettingsPage.ADVANCED -> {
                    AdvancedNote()
                    SettingsHub(
                        SettingsPage.entries.filter { it.advanced },
                        // Health is a screen of its own, not a page of links
                        // to screens: one tap, not two.
                        onOpen = { if (it == SettingsPage.HEALTH) onOpenStatus() else page = it },
                    )
                }

                // Never shown as a page (see ADVANCED above); here for the
                // `when` to be complete, and as a way back if it ever is.
                SettingsPage.HEALTH -> SettingsHub(SettingsPage.entries.filter { it.advanced }, onOpen = { page = it })

                SettingsPage.PROVIDERS -> {
                    LlmSection(settings, ui, viewModel)
                    BackupLlmSection(settings, ui, viewModel)
                    AsrSection(settings, ui, viewModel)
                    OfflineCallsSection(settings, viewModel)
                }

                SettingsPage.ACCURACY -> QualitySection(settings, viewModel)

                SettingsPage.ABOUT -> UpdateSection(settings, viewModel)
            }
        }
    }

    confirmErase?.let { kind ->
        val recordings = if (settings.deleteRecordingsAfterTranscription) {
            "The call recordings TaskMind still holds are deleted too, as your recording setting says."
        } else {
            "Call recordings stay in your phone's recorder folder; TaskMind will not read them again."
        }
        AlertDialog(
            onDismissRequest = { confirmErase = null },
            title = { Text(kind.question) },
            text = {
                Text(
                    when (kind) {
                        EraseKind.EVERYTHING ->
                            "A fresh start. Every task, inbox item and matter goes, with every stored message, " +
                                "transcript and log line, what TaskMind learned from, the twin's journal, and the " +
                                "copy on the web page. Your settings, keys and choices about apps and chats stay. " +
                                "$recordings This cannot be undone."
                        EraseKind.CAPTURED ->
                            "This removes every stored message, transcript and log line. Your tasks are kept, " +
                                "along with the quote and the source shown on each one. $recordings"
                        EraseKind.DROPPED ->
                            "The tasks you dropped or deleted are removed from this phone and cannot be put back. " +
                                "Open and finished tasks stay."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    when (kind) {
                        EraseKind.EVERYTHING -> viewModel.eraseEverything()
                        EraseKind.CAPTURED -> viewModel.eraseCapturedContent()
                        EraseKind.DROPPED -> viewModel.purgeDropped()
                    }
                    confirmErase = null
                }) {
                    Text(kind.action)
                }
            },
            dismissButton = { TextButton(onClick = { confirmErase = null }) { Text("Cancel") } },
        )
    }
}

/**
 * Where settings can take you: a short list of pages, and the machinery behind one door.
 *
 * There used to be twelve, three of them about people (which apps, which
 * groups, work or personal) on three different pages, and five of them tuning
 * knobs for the AI pipeline that nobody needs day to day. The person-facing
 * choices are now grouped by what they are about; the pipeline lives under
 * Advanced, where it is one tap further away and out of the way.
 */
enum class SettingsPage(
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val advanced: Boolean = false,
) {
    YOU(
        "You and your chats",
        "About you, your name, group chats, apps to read, work and personal",
        Icons.Outlined.Groups,
    ),
    EMAIL(
        "Email",
        "Asks and promises from your mail: mail app notifications, or your mailbox directly",
        Icons.Outlined.Email,
    ),
    ROUTINES(
        "Routines and categories",
        "Bills, renewals and refills that repeat; the categories tasks are filed under",
        Icons.Outlined.Repeat,
    ),
    CALLS(
        "Calls",
        "Call capture, the recordings folder, and your recent calls",
        Icons.Outlined.Call,
    ),
    LOOK(
        "Look",
        "Colour, text size, spacing, light or dark",
        Icons.Outlined.Palette,
    ),
    REMINDERS(
        "Reminders and swipes",
        "Daily brief, swipes and the widget",
        Icons.Outlined.NotificationsActive,
    ),
    PRIVACY(
        "Privacy and security",
        "App lock, what is kept and for how long, web access, export",
        Icons.Outlined.Lock,
    ),
    ADVANCED(
        "Advanced",
        "AI providers, accuracy, health checks and updates",
        Icons.Outlined.Tune,
    ),

    HEALTH(
        "Health and diagnostics",
        "Is it working? Self-test, the log, model calls, prompts and recordings",
        Icons.Outlined.Science,
        advanced = true,
    ),
    PROVIDERS(
        "AI providers",
        "Keys, models and connection tests for text and speech",
        Icons.Outlined.Cloud,
        advanced = true,
    ),
    ACCURACY(
        "Accuracy",
        "The thresholds behind Fewer / Balanced / More",
        Icons.Outlined.Tune,
        advanced = true,
    ),
    ABOUT(
        "Updates",
        "Version and automatic update checks",
        Icons.Outlined.Info,
        advanced = true,
    ),
}

@Composable
private fun SettingsHub(pages: List<SettingsPage>, onOpen: (SettingsPage) -> Unit) {
    Column(Modifier.padding(vertical = Space.snug)) {
        Grouped {
            pages.forEachIndexed { index, entry ->
                NavRow(
                    title = entry.title,
                    supporting = entry.summary,
                    icon = entry.icon,
                    onClick = { onOpen(entry) },
                )
                if (index != pages.lastIndex) RowDivider()
            }
        }
    }
}

@Composable
private fun AdvancedNote() {
    Text(
        "How the capture engine is set up and tuned. Nothing here needs changing for everyday " +
            "use; the defaults are the tested ones.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Space.edge, vertical = Space.snug),
    )
}
