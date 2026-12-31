package com.taskmind

import android.net.Uri
import java.io.File
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.compose.rememberNavController
import com.taskmind.di.AppContainer
import com.taskmind.ui.twin.TwinScreen
import com.taskmind.ui.twin.TwinViewModel
import com.taskmind.ui.shell.MainShell
import com.taskmind.ui.shell.MainTab
import com.taskmind.ui.AppViewModels
import com.taskmind.ui.calls.CallsScreen
import com.taskmind.ui.calls.CallsViewModel
import com.taskmind.ui.importer.ImportTranscriptScreen
import com.taskmind.ui.importer.ImportViewModel
import com.taskmind.ui.diagnostics.DiagnosticsScreen
import com.taskmind.ui.diagnostics.DiagnosticsViewModel
import com.taskmind.ui.recordings.RecordingsScreen
import com.taskmind.ui.recordings.RecordingsViewModel
import com.taskmind.ui.inspector.ModelCallsScreen
import com.taskmind.ui.inspector.ModelCallsViewModel
import com.taskmind.ui.log.ActivityLogScreen
import com.taskmind.ui.log.ActivityLogViewModel
import com.taskmind.ui.onboarding.OnboardingScreen
import com.taskmind.ui.onboarding.OnboardingViewModel
import com.taskmind.ui.prompts.PromptScreen
import com.taskmind.ui.prompts.PromptViewModel
import com.taskmind.ui.review.ReviewScreen
import com.taskmind.ui.review.ReviewViewModel
import com.taskmind.ui.settings.SettingsScreen
import com.taskmind.ui.settings.SettingsViewModel
import com.taskmind.ui.status.StatusScreen
import com.taskmind.ui.status.StatusViewModel
import com.taskmind.ui.tasks.TaskDetailScreen
import com.taskmind.ui.tasks.TaskDetailViewModel
import com.taskmind.ui.tasks.TaskListScreen
import com.taskmind.core.SharedItem
import com.taskmind.ui.tasks.SaveSharedViewModel
import com.taskmind.ui.tasks.TaskListViewModel
import com.taskmind.ui.tasks.TaskView
import com.taskmind.ui.today.TodayScreen
import com.taskmind.ui.people.PeopleScreen
import com.taskmind.ui.transparency.HowItWorksScreen
import com.taskmind.ui.transparency.HowItWorksViewModel
import kotlinx.coroutines.launch

/**
 * A top-level destination: content plus the navigation bar.
 *
 * The badge is read straight from the review table rather than threaded down
 * from a screen's view model, so it is correct on every tab including the ones
 * that know nothing about reviews.
 */
@Composable
private fun TopLevel(
    tab: MainTab,
    navController: NavHostController,
    content: @Composable () -> Unit,
) {
    val container = AppContainer.get(LocalContext.current)
    // New captured tasks waiting for a yes, shown on Today, where they are
    // decided (v1.39). Maybes are counted on Today itself, not on the badge.
    val inbox by container.database.taskDao()
        .observeInboxCount()
        .collectAsStateWithLifecycle(initialValue = 0)

    MainShell(
        current = tab,
        todayBadge = inbox,
        onSelect = { target ->
            navController.navigate(target.route) {
                // Tabs are siblings, not a stack: switching between them
                // should not build a back stack four screens deep.
                popUpTo(Routes.TASKS) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        },
    ) {
        content()
    }
}

@Composable
fun TaskMindNavHost(
    startOnboarding: Boolean,
    startRoute: String?,
    sharedText: String? = null,
    sharedImages: List<Uri> = emptyList(),
    incoming: Incoming? = null,
    onIncomingHandled: () -> Unit = {},
    onShareText: (String, String) -> Unit,
    onShareFile: (File) -> Unit,
    navController: NavHostController = rememberNavController(),
) {
    // The task list is the bottom of every stack. A screen a notification or
    // the widget asks for opens on top of it (below), never in its place: as
    // the first screen it had nothing behind it, and back left an empty
    // window that looked exactly like the app had frozen.
    val start = when {
        startOnboarding -> Routes.ONBOARDING
        // v1.47: a shared conversation (a chat export, a call transcript) is
        // read by the transcript reader; anything else - a job post, a link,
        // a message, a screenshot - opens "Save to TaskMind" on Today.
        sharedText != null && SharedItem.isConversation(sharedText) -> Routes.IMPORT
        else -> Routes.TASKS
    }
    // Once per launch. After a rotation the navigation restores its own
    // place, and opening the screen again would stack a second copy.
    var startOpened by rememberSaveable { mutableStateOf(false) }

    // What the Import screen shows: the text shared at start-up, or later.
    var shared by remember { mutableStateOf(sharedText?.takeIf { SharedItem.isConversation(it) }) }
    var images by remember { mutableStateOf<List<Uri>>(emptyList()) }
    // What "Save to TaskMind" on Today opens with: shared text or pictures.
    var saveText by remember { mutableStateOf(sharedText?.takeIf { !SharedItem.isConversation(it) }) }
    var saveImages by remember { mutableStateOf(sharedImages) }
    // The widget's "+" asks for the new-task sheet; the list clears this once
    // it has opened it, so coming back to the list does not open it again.
    var wantNewTask by remember { mutableStateOf(startRoute == MainActivity.ROUTE_NEW_TASK) }
    // The launcher shortcut's "Brain dump": open the task list with the sheet up.
    var wantDump by remember { mutableStateOf(startRoute?.startsWith(MainActivity.ROUTE_DUMP) == true) }
    // Text the dump opens with: "From \"Vendor sync\": " after a meeting.
    var dumpText by remember { mutableStateOf(startRoute?.substringAfter('|', "").orEmpty()) }
    // What the twin starts with: "plan", "week" or "nudge:<id>", from a notification.
    var twinStart by remember {
        mutableStateOf(startRoute?.takeIf { it.startsWith(MainActivity.ROUTE_TWIN) }?.substringAfter('|', "")?.ifBlank { null })
    }

    // Links that arrive while the app is already open (it is singleTask, so
    // they never pass through the start destination above).
    LaunchedEffect(incoming) {
        val next = incoming ?: return@LaunchedEffect
        val route = next.route
        when {
            next.sharedText != null && SharedItem.isConversation(next.sharedText) -> {
                shared = next.sharedText
                navController.navigate(Routes.IMPORT) { launchSingleTop = true }
            }
            next.sharedText != null -> {
                saveText = next.sharedText
                navController.navigate(Routes.TASKS) { launchSingleTop = true }
            }
            next.images.isNotEmpty() -> {
                saveImages = next.images
                navController.navigate(Routes.TASKS) { launchSingleTop = true }
            }
            route == MainActivity.ROUTE_NEW_TASK -> {
                wantNewTask = true
                navController.navigate(Routes.TASKS) { launchSingleTop = true }
            }
            route != null && route.startsWith(MainActivity.ROUTE_DUMP) -> {
                dumpText = route.substringAfter('|', "")
                wantDump = true
                navController.navigate(Routes.TASKS) { launchSingleTop = true }
            }
            route != null && route.startsWith(MainActivity.ROUTE_TWIN) -> {
                twinStart = route.substringAfter('|', "").ifBlank { null }
                navController.navigate(Routes.twin()) { launchSingleTop = true }
            }
            route == "status" -> navController.navigate(Routes.STATUS) { launchSingleTop = true }
            route == "review" -> navController.navigate(Routes.REVIEW) { launchSingleTop = true }
            route == Routes.MISSED -> navController.navigate(Routes.MISSED) { launchSingleTop = true }
            route == "tasks" -> navController.navigate(Routes.TASKS) { launchSingleTop = true }
            // Not a second copy of the task already open: tapping its
            // notification again used to stack one, and back then showed the
            // same task - the back arrow looked like it did nothing.
            route != null && route.startsWith("task/") -> if (!showingTask(navController, route)) navController.navigate(route)
            route != null && route.startsWith(MainActivity.ROUTE_PERSON_PREFIX) -> navController.navigate(route) { launchSingleTop = true }
        }
        onIncomingHandled()
    }

    NavHost(navController = navController, startDestination = start) {
        composable(Routes.ONBOARDING) {
            val vm: OnboardingViewModel = viewModel(factory = AppViewModels.factory)
            OnboardingScreen(
                viewModel = vm,
                onFinished = {
                    navController.navigate(Routes.TASKS) {
                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                    }
                },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
            )
        }

        // Today (v1.39): what to decide, what to do, who to chase. The bottom
        // of every stack, under its old route so links and the widget land here.
        composable(Routes.TASKS) {
            val vm: TaskListViewModel = viewModel(factory = AppViewModels.factory)
            val review: ReviewViewModel = viewModel(factory = AppViewModels.factory)
            val saveShared: SaveSharedViewModel = viewModel(factory = AppViewModels.factory)
            TopLevel(MainTab.TODAY, navController) {
                TodayScreen(
                    viewModel = vm,
                    review = review,
                    onOpenTask = { id -> navController.navigate(Routes.taskDetail(id)) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenNameSettings = { navController.navigate(Routes.settingsPage("YOU")) },
                    onOpenInbox = { navController.navigate(Routes.REVIEW) },
                    onOpenStatus = { navController.navigate(Routes.STATUS) },
                    onOpenWaiting = {
                        navController.navigate(Routes.list(TaskView.WAITING.name)) {
                            popUpTo(Routes.TASKS) { saveState = true }
                            launchSingleTop = true
                        }
                    },
                    onPlanDay = {
                        twinStart = "plan"
                        navController.navigate(Routes.twin()) { launchSingleTop = true }
                    },
                    onNudge = { id ->
                        twinStart = "nudge:$id"
                        navController.navigate(Routes.twin()) { launchSingleTop = true }
                    },
                    onOpenNotYet = { navController.navigate(Routes.NOT_YET) { launchSingleTop = true } },
                    onOpenList = { view ->
                        navController.navigate(Routes.list(view)) {
                            popUpTo(Routes.TASKS) { saveState = true }
                            launchSingleTop = true
                        }
                    },
                    onOpenPerson = { name -> navController.navigate(Routes.person(name)) },
                    startWithEditor = wantNewTask,
                    onEditorRequestHandled = { wantNewTask = false },
                    startWithDump = wantDump,
                    dumpText = dumpText,
                    onDumpRequestHandled = { wantDump = false },
                    saveShared = saveShared,
                    shareText = saveText,
                    shareImages = saveImages,
                    onShareHandled = {
                        saveText = null
                        saveImages = emptyList()
                    },
                    onReadAsConversation = { text ->
                        shared = text
                        navController.navigate(Routes.IMPORT) { launchSingleTop = true }
                    },
                )
            }
        }

        // Tasks (v1.39): every task, with views, search and filters.
        composable(
            Routes.LIST,
            arguments = listOf(
                navArgument("view") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            val vm: TaskListViewModel = viewModel(factory = AppViewModels.factory)
            val startView = entry.arguments?.getString("view")?.let { v -> TaskView.entries.firstOrNull { it.name == v } }
            TopLevel(MainTab.TASKS, navController) {
                TaskListScreen(
                    viewModel = vm,
                    onOpenTask = { id -> navController.navigate(Routes.taskDetail(id)) },
                    onOpenStatus = { navController.navigate(Routes.STATUS) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenReview = { navController.navigate(Routes.REVIEW) },
                    onOpenCalls = { navController.navigate(Routes.CALLS) },
                    onOpenImport = { navController.navigate(Routes.IMPORT) },
                    onOpenNameSettings = { navController.navigate(Routes.settingsPage("YOU")) },
                    onAsk = { question -> navController.navigate(Routes.twin(question)) { launchSingleTop = true } },
                    onOpenPerson = { name -> navController.navigate(Routes.person(name)) },
                    onPlanDay = {
                        twinStart = "plan"
                        navController.navigate(Routes.twin()) { launchSingleTop = true }
                    },
                    views = listOf(TaskView.AGENDA, TaskView.ALL, TaskView.WAITING, TaskView.COMPLETED),
                    startView = startView,
                )
            }
        }

        // Not yet tasks (v1.41): every message that is not on the list, and why.
        composable(Routes.NOT_YET) { entry ->
            val vm: com.taskmind.ui.capture.CaptureCheckViewModel = viewModel(factory = AppViewModels.factory)
            com.taskmind.ui.capture.CaptureCheckScreen(
                viewModel = vm,
                onBack = { navController.goBack(entry) },
                onOpenInbox = { navController.navigate(Routes.REVIEW) },
                onOpenHealth = { navController.navigate(Routes.STATUS) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenPerson = { name -> navController.navigate(Routes.person(name)) },
            )
        }

        // Did I miss anything? (v1.50): opened by the evening notification and the Inbox.
        composable(Routes.MISSED) { entry ->
            val vm: com.taskmind.ui.capture.MissedViewModel = viewModel(factory = AppViewModels.factory)
            com.taskmind.ui.capture.MissedScreen(
                viewModel = vm,
                onBack = { navController.goBack(entry) },
                onOpenAll = { navController.navigate(Routes.NOT_YET) { launchSingleTop = true } },
            )
        }

        // People (v1.39): who you owe, who owes you, your priority people.
        composable(Routes.PEOPLE) {
            val tasksVm: TaskListViewModel = viewModel(factory = AppViewModels.factory)
            val chatsVm: com.taskmind.ui.chats.ChatsViewModel = viewModel(factory = AppViewModels.factory)
            TopLevel(MainTab.PEOPLE, navController) {
                PeopleScreen(
                    tasks = tasksVm,
                    chats = chatsVm,
                    onOpenPerson = { name -> navController.navigate(Routes.person(name)) },
                    onSearchChats = { navController.navigate(Routes.chats()) },
                )
            }
        }

        composable(Routes.TASK_DETAIL) { backStackEntry ->
            val taskId = backStackEntry.arguments?.getString("taskId").orEmpty()
            val vm: TaskDetailViewModel = viewModel(factory = AppViewModels.factory)
            TaskDetailScreen(
                taskId = taskId,
                viewModel = vm,
                onBack = { navController.goBack(backStackEntry) },
                onOpenTask = { id -> navController.navigate(Routes.taskDetail(id)) },
                onNudge = { id ->
                    twinStart = "nudge:$id"
                    navController.navigate(Routes.twin()) { launchSingleTop = true }
                },
                onOpenPerson = { name -> navController.navigate(Routes.person(name)) },
            )
        }

        composable(Routes.REVIEW) { entry ->
            val vm: ReviewViewModel = viewModel(factory = AppViewModels.factory)
            // v1.39: no longer a tab. The newest decision is on Today; this is
            // the full Inbox behind its "See all".
            ReviewScreen(
                viewModel = vm,
                onBack = { navController.goBack(entry) },
                onOpenTask = { id -> navController.navigate(Routes.taskDetail(id)) },
                onOpenPerson = { name -> navController.navigate(Routes.person(name)) },
                onOpenMissed = { navController.navigate(Routes.MISSED) { launchSingleTop = true } },
            )
        }

        composable(Routes.STATUS) { entry ->
            val vm: StatusViewModel = viewModel(factory = AppViewModels.factory)
            StatusScreen(
                viewModel = vm,
                onBack = { navController.goBack(entry) },
                onOpenLog = { navController.navigate(Routes.LOG) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenModelCalls = { navController.navigate(Routes.MODEL_CALLS) },
                onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                onShareText = onShareText,
                onOpenHowItWorks = { navController.navigate(Routes.HOW_IT_WORKS) },
                onOpenPrompts = { navController.navigate(Routes.PROMPTS) },
                onOpenRecordings = { navController.navigate(Routes.RECORDINGS) },
            )
        }

        composable(
            Routes.SETTINGS_PAGE,
            arguments = listOf(
                navArgument("page") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            val vm: SettingsViewModel = viewModel(factory = AppViewModels.factory)
            // v1.39: opened from your initials on Today, with a back arrow.
            SettingsScreen(
                viewModel = vm,
                onBack = { navController.goBack(backStackEntry) },
                onShareText = onShareText,
                onShareFile = onShareFile,
                onOpenPrompts = { navController.navigate(Routes.PROMPTS) },
                onOpenModelCalls = { navController.navigate(Routes.MODEL_CALLS) },
                onOpenHowItWorks = { navController.navigate(Routes.HOW_IT_WORKS) },
                onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                onOpenRecordings = { navController.navigate(Routes.RECORDINGS) },
                onOpenStatus = { navController.navigate(Routes.STATUS) },
                onOpenCalls = { navController.navigate(Routes.CALLS) },
                onOpenImport = { navController.navigate(Routes.IMPORT) },
                initialPage = backStackEntry.arguments?.getString("page"),
            )
        }

        composable(Routes.RECORDINGS) { entry ->
            val vm: RecordingsViewModel = viewModel(factory = AppViewModels.factory)
            RecordingsScreen(viewModel = vm, onBack = { navController.goBack(entry) })
        }

        composable(Routes.DIAGNOSTICS) { entry ->
            val vm: DiagnosticsViewModel = viewModel(factory = AppViewModels.factory)
            DiagnosticsScreen(
                viewModel = vm,
                onBack = { navController.goBack(entry) },
                onShareFile = onShareFile,
            )
        }

        composable(Routes.PROMPTS) { entry ->
            val vm: PromptViewModel = viewModel(factory = AppViewModels.factory)
            PromptScreen(
                viewModel = vm,
                onBack = { navController.goBack(entry) },
                onShareText = onShareText,
            )
        }

        composable(Routes.MODEL_CALLS) { entry ->
            val vm: ModelCallsViewModel = viewModel(factory = AppViewModels.factory)
            ModelCallsScreen(
                viewModel = vm,
                onBack = { navController.goBack(entry) },
                onShareText = onShareText,
            )
        }

        composable(Routes.HOW_IT_WORKS) { entry ->
            val vm: HowItWorksViewModel = viewModel(factory = AppViewModels.factory)
            HowItWorksScreen(
                viewModel = vm,
                onBack = { navController.goBack(entry) },
                onOpenPrompts = { navController.navigate(Routes.PROMPTS) },
                onOpenModelCalls = { navController.navigate(Routes.MODEL_CALLS) },
                onOpenLog = { navController.navigate(Routes.LOG) },
            )
        }

        composable(Routes.LOG) { entry ->
            val vm: ActivityLogViewModel = viewModel(factory = AppViewModels.factory)
            ActivityLogScreen(
                viewModel = vm,
                onBack = { navController.goBack(entry) },
                onShareText = onShareText,
            )
        }

        composable(Routes.CALLS) { entry ->
            val vm: CallsViewModel = viewModel(factory = AppViewModels.factory)
            CallsScreen(
                viewModel = vm,
                onBack = { navController.goBack(entry) },
                onOpenImport = { navController.navigate(Routes.IMPORT) },
                onOpenRecordings = { navController.navigate(Routes.RECORDINGS) },
            )
        }

        composable(
            Routes.TWIN,
            arguments = listOf(
                navArgument("q") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("start") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            val vm: TwinViewModel = viewModel(factory = AppViewModels.factory)
            TopLevel(MainTab.ASK, navController) {
                TwinScreen(
                    viewModel = vm,
                    initialQuestion = backStackEntry.arguments?.getString("q"),
                    startWith = twinStart ?: backStackEntry.arguments?.getString("start"),
                    onStartHandled = {
                        twinStart = null
                        backStackEntry.arguments?.remove("start")
                    },
                    onOpenTask = { id -> navController.navigate(Routes.taskDetail(id)) },
                    onSearchChats = { navController.navigate(Routes.chats()) },
                )
            }
        }

        composable(
            Routes.PERSON,
            arguments = listOf(navArgument("name") { type = NavType.StringType }),
        ) { entry ->
            val vm: com.taskmind.ui.chats.ChatsViewModel = viewModel(factory = AppViewModels.factory)
            // v1.42: swiping a task on someone's page, with undo.
            val tasksVm: TaskListViewModel = viewModel(factory = AppViewModels.factory)
            com.taskmind.ui.chats.PersonScreen(
                tasks = tasksVm,
                viewModel = vm,
                name = entry.arguments?.getString("name").orEmpty(),
                onBack = { navController.goBack(entry) },
                onOpenTask = { id -> navController.navigate(Routes.taskDetail(id)) },
                onSearchChat = { chat -> navController.navigate(Routes.chats(chat = chat)) },
                onAskTwin = { q -> navController.navigate(Routes.twin(q)) { launchSingleTop = true } },
                onOpenCalls = { navController.navigate(Routes.CALLS) },
            )
        }

        composable(
            Routes.CHATS,
            arguments = listOf(
                navArgument("chat") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("q") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            val vm: com.taskmind.ui.chats.ChatsViewModel = viewModel(factory = AppViewModels.factory)
            com.taskmind.ui.chats.ChatSearchScreen(
                viewModel = vm,
                chat = entry.arguments?.getString("chat"),
                initialQuery = entry.arguments?.getString("q"),
                onBack = { navController.goBack(entry) },
            )
        }

        composable(Routes.IMPORT) { entry ->
            val vm: ImportViewModel = viewModel(factory = AppViewModels.factory)
            ImportTranscriptScreen(
                viewModel = vm,
                // Arriving from a share there is nothing behind this screen;
                // goBack lands on the task list instead of a blank one.
                onBack = { navController.goBack(entry) },
                initialText = shared,
                initialImages = images,
            )
        }
    }

    LaunchedEffect(Unit) {
        if (startOpened) return@LaunchedEffect
        startOpened = true
        if (start != Routes.TASKS) return@LaunchedEffect
        when {
            startRoute == "status" -> navController.navigate(Routes.STATUS)
            startRoute == "review" -> navController.navigate(Routes.REVIEW) { launchSingleTop = true }
            startRoute == Routes.MISSED -> navController.navigate(Routes.MISSED) { launchSingleTop = true }
            startRoute != null && startRoute.startsWith(MainActivity.ROUTE_TWIN) ->
                navController.navigate(Routes.twin()) { launchSingleTop = true }
            // A task notification or the widget opens one task. Matched by
            // prefix rather than listed, because the id is part of the route.
            startRoute != null && startRoute.startsWith("task/") -> navController.navigate(startRoute)
            startRoute != null && startRoute.startsWith(MainActivity.ROUTE_PERSON_PREFIX) -> navController.navigate(startRoute)
        }
    }
}

/** Whether the screen on top is already the task [route] ("task/<id>") opens. */
private fun showingTask(navController: NavHostController, route: String): Boolean {
    val top = navController.currentBackStackEntry ?: return false
    return top.destination.route == Routes.TASK_DETAIL &&
        top.arguments?.getString("taskId") == route.removePrefix("task/")
}

/**
 * Back from a screen, with two guards.
 *
 * Only while [entry] is the screen on top: a second tap on the arrow, while
 * the first is still sliding the screen away, used to pop the list beneath it
 * as well. And with nothing behind it - a screen opened straight from a share
 * - it lands on the task list. Popping the only screen there was left an
 * empty window, which looked exactly like a freeze.
 */
private fun NavHostController.goBack(entry: NavBackStackEntry) {
    if (currentBackStackEntry?.id != entry.id) return
    if (previousBackStackEntry != null) {
        popBackStack()
    } else {
        navigate(Routes.TASKS) {
            popUpTo(graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }
}

/** A route or shared text delivered to an already-running activity. */
data class Incoming(
    val route: String?,
    val sharedText: String?,
    val images: List<Uri> = emptyList(),
    val at: Long = System.nanoTime(),
)
