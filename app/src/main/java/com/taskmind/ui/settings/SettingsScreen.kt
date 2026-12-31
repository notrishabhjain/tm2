package com.taskmind.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import com.taskmind.core.SettingsCatalog
import com.taskmind.ui.design.OutlinedTextField
import com.taskmind.ui.design.SectionHeader
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
    var page by rememberSaveable {
        mutableStateOf(SettingsPage.entries.firstOrNull { it.name == initialPage })
    }
    var query by rememberSaveable { mutableStateOf("") }
    // The block a search result asked for, and where it sits on its page.
    var target by remember { mutableStateOf<String?>(null) }
    var targetTop by remember { mutableStateOf<Int?>(null) }
    fun up() {
        page = null
        target = null
    }
    BackHandler(enabled = page != null) { up() }
    BackHandler(enabled = page == null && query.isNotEmpty()) { query = "" }

    // Each page starts at its top.
    val scroll = remember(page) { ScrollState(0) }
    LaunchedEffect(scroll, target) {
        if (target == null) return@LaunchedEffect
        // Once the sections above have their real height.
        delay(350)
        targetTop?.let { scroll.animateScrollTo(it) }
        target = null
        targetTop = null
    }
    // Put on the block a search result can scroll to.
    fun anchor(id: String) = Modifier.onGloballyPositioned {
        if (id == target) targetTop = it.positionInParent().y.roundToInt()
    }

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
                .verticalScroll(scroll)
                .padding(bottom = 48.dp),
        ) {
            when (page) {
                null -> SettingsHub(
                    query = query,
                    onQuery = { query = it },
                    onOpen = { page = it },
                    onResult = { entry ->
                        target = entry.anchor
                        targetTop = null
                        page = SettingsPage.entries.firstOrNull { it.name == entry.page }
                    },
                )

                SettingsPage.PROFILE -> {
                    Column(anchor("about")) { AboutMeSection(settings, ui, viewModel) }
                    Column(anchor("names")) { YourNameSection(settings, viewModel) }
                }

                SettingsPage.PEOPLE -> {
                    Column(anchor("priority")) { PrioritySection(settings, viewModel) }
                    Column(anchor("groups")) { GroupChatsSection(settings, viewModel) }
                    Column(anchor("group_rules")) { GroupRulesSection(settings, viewModel) }
                    Column(anchor("sorting")) { ProfileSection() }
                }

                SettingsPage.MESSAGES -> {
                    Column(anchor("apps")) { MessageAppsSection(settings, ui, viewModel) }
                    Column(anchor("email")) { EmailSection(settings) }
                }

                SettingsPage.CALLS -> {
                    Column(anchor("calls")) {
                        CallCaptureSection(settings, viewModel, onOpenCalls, onOpenImport) { dirLauncher.launch(null) }
                    }
                    Column(anchor("asr")) { AsrSection(settings, ui, viewModel) }
                    Column(anchor("offline_calls")) { OfflineCallsSection(settings, viewModel) }
                }

                SettingsPage.HISTORY -> {
                    Column(anchor("history")) { WhatsAppHistorySection() }
                    Column(anchor("meaning")) { SearchByMeaningSection() }
                }

                SettingsPage.HOW_MANY -> {
                    Column(anchor("how_many")) { HowManySection(settings, viewModel) }
                    Column(anchor("rules")) { RulesSection(viewModel) }
                    Column(anchor("accuracy")) { QualitySection(settings, viewModel) }
                }

                SettingsPage.ROUTINES -> {
                    Column(anchor("routines")) { RoutinesSection(settings, viewModel) }
                    Column(anchor("areas")) { AreasSection(settings, viewModel) }
                }

                SettingsPage.LOOK -> Column(anchor("look")) { AppearanceSection() }

                SettingsPage.ALERTS -> {
                    Column(anchor("brief")) { BriefSection() }
                    Column(anchor("swipe")) { SwipeSection() }
                    Column(anchor("widget")) { WidgetSection() }
                }

                SettingsPage.PRIVACY -> {
                    Column(anchor("lock")) { SecuritySection() }
                    Column(anchor("consent")) { PrivacySection(settings, viewModel) }
                }

                SettingsPage.DATA -> {
                    Column(anchor("data")) {
                        DataSection(viewModel, onShareFile) {
                            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }
                    }
                    Column(anchor("web")) { WebSyncSection() }
                    Column(anchor("retention")) {
                        RetentionSection(settings, viewModel, busy = ui.busy) { confirmErase = it }
                    }
                }

                SettingsPage.AI -> {
                    Column(anchor("llm")) { LlmSection(settings, ui, viewModel) }
                    Column(anchor("backup_llm")) { BackupLlmSection(settings, ui, viewModel) }
                }

                SettingsPage.HEALTH -> {
                    Column(anchor("health").padding(vertical = Space.snug)) {
                        Grouped {
                            NavRow(
                                title = "Health and diagnostics",
                                supporting = "Is it working? Self-test, the log, model calls, prompts and recordings",
                                icon = Icons.Outlined.Science,
                                onClick = onOpenStatus,
                            )
                        }
                    }
                    Column(anchor("updates")) { UpdateSection(settings, viewModel) }
                }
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

/** The headings the settings list is split under. */
enum class SettingsGroup(val title: String) {
    YOU("You"),
    READS("What TaskMind reads"),
    TASKS("How tasks are made"),
    LOOK("Look and alerts"),
    SYSTEM("Privacy and system"),
}

/**
 * Every settings page, in the order shown (v1.55).
 *
 * One flat list under five plain headings. There is no "Advanced" door any
 * more: each setting sits with the thing it is about, and the search box on
 * top finds any of them by name ([SettingsCatalog]).
 */
enum class SettingsPage(
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val group: SettingsGroup,
) {
    PROFILE("About you", "Your work and what people call you", Icons.Outlined.Person, SettingsGroup.YOU),
    PEOPLE("People and groups", "Priority people, group chats, work and personal", Icons.Outlined.Groups, SettingsGroup.YOU),

    MESSAGES("Messages and email", "Which apps are read, and your mail", Icons.Outlined.Email, SettingsGroup.READS),
    CALLS("Calls", "Call capture and how calls are written down", Icons.Outlined.Call, SettingsGroup.READS),
    HISTORY("Chat history", "Your WhatsApp history and search by meaning", Icons.Outlined.History, SettingsGroup.READS),

    HOW_MANY("How many tasks", "Fewer or more, your rules, accuracy", Icons.Outlined.Tune, SettingsGroup.TASKS),
    ROUTINES("Routines and categories", "What repeats, and what tasks are filed under", Icons.Outlined.Repeat, SettingsGroup.TASKS),

    LOOK("Look", "Colour, text size, spacing, light or dark", Icons.Outlined.Palette, SettingsGroup.LOOK),
    ALERTS("Reminders, swipes and widget", "Daily brief, what a swipe does, home screen", Icons.Outlined.NotificationsActive, SettingsGroup.LOOK),

    PRIVACY("Lock and privacy", "App lock and permission to use AI", Icons.Outlined.Lock, SettingsGroup.SYSTEM),
    DATA("Your data and web", "Export, restore, web access, keeping and deleting", Icons.Outlined.Cloud, SettingsGroup.SYSTEM),
    AI("AI keys and models", "Your AI provider and a backup", Icons.Outlined.Key, SettingsGroup.SYSTEM),
    HEALTH("Health and updates", "Is it working, and the app version", Icons.Outlined.Info, SettingsGroup.SYSTEM),
}

@Composable
private fun SettingsHub(
    query: String,
    onQuery: (String) -> Unit,
    onOpen: (SettingsPage) -> Unit,
    onResult: (SettingsCatalog.Entry) -> Unit,
) {
    Column(Modifier.padding(vertical = Space.snug)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            placeholder = { Text("Search settings") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = if (query.isEmpty()) {
                null
            } else {
                { IconButton(onClick = { onQuery("") }) { Icon(Icons.Outlined.Close, contentDescription = "Clear search") } }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = Space.tight),
        )
        if (query.isNotBlank()) {
            val found = SettingsCatalog.search(query)
            if (found.isEmpty()) {
                Text(
                    "No setting matches that. Try another word.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Space.edge + Space.tight, vertical = Space.snug),
                )
            } else {
                Grouped {
                    found.forEachIndexed { index, entry ->
                        val page = SettingsPage.entries.firstOrNull { it.name == entry.page }
                        NavRow(
                            title = entry.title,
                            supporting = "In ${page?.title.orEmpty()}",
                            icon = page?.icon ?: Icons.Outlined.Tune,
                            onClick = { onResult(entry) },
                        )
                        if (index != found.lastIndex) RowDivider()
                    }
                }
            }
            return@Column
        }
        SettingsGroup.entries.forEach { group ->
            val pages = SettingsPage.entries.filter { it.group == group }
            SectionHeader(title = group.title)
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
}
