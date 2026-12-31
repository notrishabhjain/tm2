package com.taskmind.di

import android.content.Context
import android.content.pm.PackageManager
import com.taskmind.ai.AsrConfig
import com.taskmind.ai.CloudTaskExtractor
import com.taskmind.ai.ConnectionTester
import com.taskmind.ai.LlmClient
import com.taskmind.ai.ModelLister
import com.taskmind.ai.TaskExtractor
import com.taskmind.ai.Transcriber
import com.taskmind.ai.TranscriberFactory
import com.taskmind.capture.CallPipeline
import com.taskmind.capture.CaptureCoordinator
import com.taskmind.capture.ExtractionPipeline
import com.taskmind.capture.RecordingFinder
import com.taskmind.capture.TranscriptionPipeline
import com.taskmind.core.AsrProvider
import com.taskmind.data.db.TaskMindDatabase
import com.taskmind.data.repo.ActivityLogger
import com.taskmind.data.repo.BackupRepository
import com.taskmind.core.Rules
import com.taskmind.data.repo.ChatMemory
import com.taskmind.data.repo.LearningStore
import com.taskmind.data.repo.RoomInferenceRecorder
import com.taskmind.data.repo.RoomIntakePorts
import com.taskmind.data.repo.TaskRepository
import com.taskmind.data.settings.PromptStore
import com.taskmind.data.settings.RuntimeStateStore
import com.taskmind.data.settings.SecretStore
import com.taskmind.data.settings.Settings
import com.taskmind.data.settings.SettingsRepository
import com.taskmind.intake.Clock
import com.taskmind.intake.IdGenerator
import com.taskmind.intake.IntakeFunnel
import com.taskmind.notify.Notifier
import com.taskmind.diagnostics.SelfTest
import com.taskmind.update.SelfUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import okhttp3.OkHttpClient
import java.util.UUID

/**
 * Spec 2: no DI framework. A hand-written container singleton.
 *
 * Hilt codegen failures in CI are a first-build tax with no local machine to
 * debug on, and the wiring here is small enough to read in one sitting.
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

    // -- storage -----------------------------------------------------------

    val database: TaskMindDatabase by lazy { TaskMindDatabase.build(appContext) }

    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }
    val secretStore: SecretStore by lazy { SecretStore(appContext) }

    /** The mailbox read over IMAP, and how far it has been read. */
    val emailStore: com.taskmind.email.EmailStore by lazy { com.taskmind.email.EmailStore(appContext) }

    /** User overrides for the system prompts (Settings -> Prompts). */
    val promptStore: PromptStore by lazy { PromptStore(appContext) }
    val runtimeStateStore: RuntimeStateStore by lazy { RuntimeStateStore(appContext) }

    /**
     * A snapshot of settings readable without suspending.
     *
     * The listener decides and writes each capture straight away - the
     * process can die at any moment (spec 10.4) - and DataStore reads suspend.
     */
    @Volatile
    var cachedSettings: Settings = Settings.DEFAULT
        private set

    val logger: ActivityLogger by lazy { ActivityLogger(database.activityLogDao(), applicationScope) }

    val notifier: Notifier by lazy { Notifier(appContext) }

    // -- intake ------------------------------------------------------------

    private val intakePorts: RoomIntakePorts by lazy {
        RoomIntakePorts(
            taskDao = database.taskDao(),
            reviewItemDao = database.reviewItemDao(),
            rawCaptureDao = database.rawCaptureDao(),
        )
    }

    /**
     * The one and only path to the task table (spec 5). Everything that creates
     * a task goes through this instance.
     */
    val intakeFunnel: IntakeFunnel by lazy {
        IntakeFunnel(
            taskSink = intakePorts,
            reviewSink = intakePorts,
            captureMarker = intakePorts,
            log = logger,
            notifier = notifier,
            ids = object : IdGenerator {
                override fun newId(): String = UUID.randomUUID().toString()
            },
            clock = object : Clock {
                override fun now(): Long = System.currentTimeMillis()
            },
            configProvider = { settingsRepository.current().funnelConfig() },
        )
    }

    val taskRepository: TaskRepository by lazy {
        TaskRepository(
            taskDao = database.taskDao(),
            reviewItemDao = database.reviewItemDao(),
            projectDao = database.projectDao(),
            tagDao = database.tagDao(),
            rawCaptureDao = database.rawCaptureDao(),
            callRecordDao = database.callRecordDao(),
            funnel = intakeFunnel,
            logger = logger,
            learning = learningStore,
            onSettled = { id -> notifier.withdrawTask(id) },
        )
    }

    /** Feedback and the rules the user approved. */
    val learningStore: LearningStore by lazy { LearningStore(appContext) }

    // -- providers ---------------------------------------------------------

    val httpClient: OkHttpClient by lazy { LlmClient.defaultHttpClient() }

    /**
     * Records every model call with the exact prompt and the raw reply, so the
     * user can audit what the app sends rather than take the privacy statement
     * on trust.
     */
    val inferenceRecorder: RoomInferenceRecorder by lazy {
        RoomInferenceRecorder(database.inferenceCallDao())
    }

    val llmClient: LlmClient by lazy { LlmClient(httpClient, inferenceRecorder) }

    suspend fun llmConfig(): LlmClient.Config {
        val s = settingsRepository.current()
        return LlmClient.Config(
            baseUrl = s.llmBaseUrl,
            apiKey = secretStore.llmApiKey,
            model = s.llmModel,
            backup = backupLlmConfig(s),
        )
    }

    /** The backup provider alone; its key is blank when none is set. */
    suspend fun backupLlmConfig(s: Settings? = null): LlmClient.Config {
        val settings = s ?: settingsRepository.current()
        return LlmClient.Config(
            baseUrl = settings.backupLlmBaseUrl,
            apiKey = secretStore.backupLlmApiKey,
            model = settings.backupLlmModel,
        )
    }

    suspend fun asrConfig(): AsrConfig {
        val s = settingsRepository.current()
        return AsrConfig(
            provider = s.asrProvider,
            baseUrl = s.asrBaseUrl,
            apiKey = secretStore.asrApiKey,
            model = s.asrModel,
            language = s.asrLanguage,
        )
    }

    val taskExtractor: TaskExtractor by lazy {
        CloudTaskExtractor(
            llm = llmClient,
            configProvider = { llmConfig() },
            promptProvider = { promptStore.current() },
        )
    }

    val offlineAsr: com.taskmind.data.asr.OfflineAsr by lazy {
        com.taskmind.data.asr.OfflineAsr(appContext, httpClient, logger, inferenceRecorder, applicationScope)
    }

    suspend fun transcriber(): Pair<Transcriber, AsrProvider> {
        val provider = settingsRepository.current().asrProvider
        return TranscriberFactory.create(
            http = httpClient,
            configProvider = { asrConfig() },
            provider = provider,
            recorder = inferenceRecorder,
        ) to provider
    }

    val modelLister: ModelLister by lazy { ModelLister(httpClient) }

    val connectionTester: ConnectionTester by lazy {
        ConnectionTester(llmClient) { stage, level, message, detail ->
            logger.write(stage, level, message, detail)
        }
    }

    // -- capture -----------------------------------------------------------

    val captureCoordinator: CaptureCoordinator by lazy {
        CaptureCoordinator(
            rawCaptureDao = database.rawCaptureDao(),
            seenPackageDao = database.seenPackageDao(),
            logger = logger,
            remember = { message ->
                memoryStore.insertAll(listOf(message))
            },
        )
    }

    val recordingFinder: RecordingFinder by lazy { RecordingFinder(appContext) }

    val chatMemory: ChatMemory by lazy {
        ChatMemory(
            rawCaptureDao = database.rawCaptureDao(),
            taskDao = database.taskDao(),
            projectDao = database.projectDao(),
            journal = twinJournal,
            personChat = { person, from, to ->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val chat = memoryStore.chatsNamed(person, groups = false, limit = 4)
                        .firstOrNull { com.taskmind.core.PersonMatch.same(it.chat, person) }
                    chat?.let { c ->
                        memoryStore.between(c.chat, from, to, limit = 15).map {
                            com.taskmind.core.ChatContext.Line(it.at, if (it.fromMe) "The user (me)" else it.sender, it.body)
                        }
                    }.orEmpty()
                }
            },
            callNotes = { person, from, to ->
                database.callRecordDao().summarizedBetween(from, to, 20)
                    .filter { com.taskmind.core.PersonMatch.same(it.contactName ?: it.phoneNumber, person) }
                    .take(com.taskmind.core.ChatContext.MAX_CALLS)
                    .map { call ->
                        // Who rang whom and for how long, then what was said and
                        // agreed: enough to read "as we discussed" against.
                        val how = when (call.direction) {
                            com.taskmind.core.CallDirection.OUTGOING -> "the user called them"
                            com.taskmind.core.CallDirection.INCOMING -> "they called the user"
                            else -> "a call"
                        }
                        val minutes = call.durationSeconds?.let { (it + 30) / 60 }?.takeIf { it > 0 }
                        val length = if (minutes != null) ", about $minutes min" else ""
                        com.taskmind.core.ChatContext.Line(
                            call.startTime,
                            "Call with ${call.contactName ?: person} ($how$length)",
                            call.summary.orEmpty(),
                            com.taskmind.core.ChatContext.Channel.CALL,
                        )
                    }
            },
            myReplies = { chat, from, to ->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    memoryStore.repliesBetween(chat, from, to).map {
                        com.taskmind.core.ChatContext.Line(it.at, "The user (me)", it.body)
                    }
                }
            },
        )
    }

    // -- the twin ------------------------------------------------------------

    /** Every change TaskMind made on its own, with what it replaced. */
    val twinJournal: com.taskmind.data.repo.TwinJournal by lazy { com.taskmind.data.repo.TwinJournal(appContext) }
    val twinStore: com.taskmind.data.settings.TwinStore by lazy { com.taskmind.data.settings.TwinStore(appContext) }
    val twinActions: com.taskmind.data.repo.TwinActions by lazy { com.taskmind.data.repo.TwinActions(this) }
    val twinBrain: com.taskmind.data.repo.TwinBrain by lazy { com.taskmind.data.repo.TwinBrain(this) }

    /** Answers questions asked on the web page (v1.36). */
    val twinWebBridge: com.taskmind.sync.TwinWebBridge by lazy { com.taskmind.sync.TwinWebBridge(this) }

    /** Syncs with the web mirror and PM from inside the app: on a change, on a timer, on demand. */
    val syncLane: com.taskmind.sync.SyncLane by lazy { com.taskmind.sync.SyncLane(this) }

    val extractionPipeline: ExtractionPipeline by lazy {
        ExtractionPipeline(
            rawCaptureDao = database.rawCaptureDao(),
            fingerprintDao = database.fingerprintDao(),
            settingsRepository = settingsRepository,
            runtimeStateStore = runtimeStateStore,
            extractor = taskExtractor,
            funnel = intakeFunnel,
            logger = logger,
            hasLlmKey = { secretStore.hasLlmKey() },
            appLabelFor = ::appLabel,
            memory = chatMemory,
            rules = { Rules.promptBlock(learningStore.rules.value) },
            emailAddresses = { emailStore.current().mine },
            firstReads = instantCapture,
            mainRestingUntil = { llmClient.restingUntilAny() },
            saveCallSummary = { id, summary ->
                val dao = database.callRecordDao()
                dao.byRawCaptureId(id)?.let { dao.upsert(it.copy(summary = summary, updatedAt = System.currentTimeMillis())) }
            },
            callDirection = { id ->
                when (database.callRecordDao().byRawCaptureId(id)?.direction) {
                    com.taskmind.core.CallDirection.INCOMING -> "incoming"
                    com.taskmind.core.CallDirection.OUTGOING -> "outgoing"
                    else -> null
                }
            },
        )
    }

    /** The phone's own first read of each message, settled by the model's read. */
    val instantCapture: com.taskmind.capture.InstantCapture by lazy { com.taskmind.capture.InstantCapture(this) }

    val transcriptionPipeline: TranscriptionPipeline by lazy {
        TranscriptionPipeline(
            context = appContext,
            rawCaptureDao = database.rawCaptureDao(),
            settingsRepository = settingsRepository,
            transcriberProvider = { transcriber() },
            logger = logger,
            hasAsrKey = { secretStore.hasAsrKey() },
            runtimeStateStore = runtimeStateStore,
            offline = offlineAsr,
            offlineReady = { offlineAsr.ready() },
        )
    }

    val callPipeline: CallPipeline by lazy {
        CallPipeline(
            context = appContext,
            callRecordDao = database.callRecordDao(),
            rawCaptureDao = database.rawCaptureDao(),
            captureCoordinator = captureCoordinator,
            recordingFinder = recordingFinder,
            settingsRepository = settingsRepository,
            logger = logger,
        )
    }

    /** Reads captures the moment they arrive; WorkManager is its safety net. */
    val instantLane: com.taskmind.capture.InstantLane by lazy { com.taskmind.capture.InstantLane(this) }

    val selfUpdater: SelfUpdater by lazy { SelfUpdater(appContext, httpClient, logger) }

    val backupRepository: BackupRepository by lazy {
        BackupRepository(appContext, database, intakeFunnel, logger, settingsRepository, memoryStore)
    }

    /** Every message kept for good: imported chats, and captures past their retention. */
    val memoryStore: com.taskmind.data.memory.MemoryStore by lazy { com.taskmind.data.memory.MemoryStore(appContext) }

    /** Search by meaning over [memoryStore], with a model that runs on the phone. */
    val semanticIndex: com.taskmind.data.memory.SemanticIndex by lazy { com.taskmind.data.memory.SemanticIndex(this) }

    /** Drafts About you from the user's own chats, after they see what is sent (v1.32). */
    val profileDrafter: com.taskmind.data.repo.ProfileDrafter by lazy { com.taskmind.data.repo.ProfileDrafter(this) }

    /** What the user promised people on WhatsApp, and what they may have missed (v1.50). */
    val ownPromises: com.taskmind.capture.OwnPromises by lazy { com.taskmind.capture.OwnPromises(this) }
    val missedMessages: com.taskmind.capture.MissedMessages by lazy { com.taskmind.capture.MissedMessages(this) }

    /** Reads priority chats' messages from the backup that no notification showed (v1.37). */
    val priorityCatchUp: com.taskmind.capture.PriorityCatchUp by lazy { com.taskmind.capture.PriorityCatchUp(this) }

    /** Reads WhatsApp's own backup into [memoryStore]. */
    val whatsAppBackupImport: com.taskmind.capture.WhatsAppBackupImport by lazy { com.taskmind.capture.WhatsAppBackupImport(this) }

    /** "Erase everything", in one tap. */
    val freshStart: com.taskmind.data.repo.FreshStart by lazy { com.taskmind.data.repo.FreshStart(this) }

    /** Spec 15: exercises the production path, never a parallel one. */
    val selfTest: SelfTest by lazy { SelfTest(appContext, this) }

    // -- lifecycle ---------------------------------------------------------

    fun start() {
        notifier.ensureChannels()
        applicationScope.launch {
            settingsRepository.settings.collectLatest { cachedSettings = it }
        }
        // Watches the network from here on, and reads whatever is waiting as
        // soon as one is up.
        instantLane.start()
        // The same for the web mirror: a timer, and a live connection that
        // hears about a change made in the browser or in PM.
        syncLane.start()
    }

    /** Human-readable app name for a package, for prompts and the log. */
    fun appLabel(packageName: String?): String {
        if (packageName.isNullOrBlank()) return "Message"
        return runCatching {
            val pm = appContext.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }.getOrElse { packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() } }
    }

    val packageManager: PackageManager get() = appContext.packageManager

    /** Application context, for the few call sites that must schedule work. */
    val context: Context get() = appContext

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun get(context: Context): AppContainer =
            instance ?: synchronized(this) {
                instance ?: AppContainer(context).also { instance = it }
            }
    }
}
