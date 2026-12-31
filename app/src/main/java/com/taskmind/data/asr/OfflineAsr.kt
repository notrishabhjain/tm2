package com.taskmind.data.asr

import android.content.Context
import com.taskmind.ai.AiResult
import com.taskmind.ai.InferenceRecorder
import com.taskmind.ai.RecordedCall
import com.taskmind.ai.Transcriber
import com.taskmind.ai.errorText
import com.taskmind.core.LogLevel
import com.taskmind.core.SpeechPieces
import com.taskmind.core.Stage
import com.taskmind.data.ModelFile
import com.taskmind.data.ModelFiles
import com.taskmind.data.repo.ActivityLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

/**
 * Transcribes calls on the phone with TinyASR (Telegram, Apache 2.0), for
 * Hindi and English. The audio never leaves the phone. The models are
 * downloaded once, about 71 MB.
 */
class OfflineAsr(
    context: Context,
    private val http: OkHttpClient,
    private val logger: ActivityLogger,
    private val recorder: InferenceRecorder,
    private val scope: CoroutineScope,
) : Transcriber {

    sealed interface Download {
        object Missing : Download
        data class Running(val fraction: Float) : Download
        object Ready : Download
        data class Failed(val message: String) : Download
    }

    override val label: String get() = "on this phone"

    private val dir = File(context.filesDir, "models/tinyasr")
    private val guard = context.getSharedPreferences("tinyasr", Context.MODE_PRIVATE)

    private val _download = MutableStateFlow<Download>(Download.Missing)
    val download: StateFlow<Download> = _download.asStateFlow()

    private val downloading = Mutex()
    private val engine = Mutex()
    private var handle = 0L
    private var idleClose: Job? = null

    val supported: Boolean get() = TinyAsrNative.available

    fun ready(): Boolean = supported && MODELS.all { File(dir, it.name).length() == it.unpacked }

    fun refresh() {
        if (_download.value !is Download.Running) {
            _download.value = when {
                ready() -> Download.Ready
                _download.value is Download.Failed -> _download.value
                else -> Download.Missing
            }
        }
    }

    suspend fun downloadModels() = withContext(Dispatchers.IO) {
        if (!downloading.tryLock()) return@withContext
        try {
            dir.mkdirs()
            val total = MODELS.sumOf { it.file.bytes }.toFloat()
            var before = 0L
            _download.value = Download.Running(0f)
            for (model in MODELS) {
                val target = File(dir, model.name)
                if (target.length() != model.unpacked) {
                    val packed = File(dir, model.file.name)
                    ModelFiles.fetch(http, model.file, packed) { got ->
                        _download.value = Download.Running(((before + got) / total).coerceIn(0f, 1f))
                    }
                    val part = File(dir, model.name + ".part")
                    GZIPInputStream(packed.inputStream()).use { input -> part.outputStream().use { input.copyTo(it) } }
                    packed.delete()
                    if (!part.renameTo(target)) throw IllegalStateException("Could not save ${model.name}.")
                }
                before += model.file.bytes
            }
            _download.value = Download.Ready
            logger.write(Stage.SYSTEM, LogLevel.INFO, "offline transcription downloaded")
        } catch (t: Throwable) {
            _download.value = Download.Failed(t.message ?: t.javaClass.simpleName)
            logger.write(Stage.SYSTEM, LogLevel.WARN, "offline transcription download failed", t.toString())
        } finally {
            downloading.unlock()
        }
    }

    suspend fun remove() = withContext(Dispatchers.IO) {
        engine.withLock {
            close()
            dir.deleteRecursively()
        }
        _download.value = Download.Missing
    }

    /** Lets it try again after it was held back for stopping the app. */
    fun resetGuard() {
        guard.edit().remove(UNFINISHED).apply()
    }

    override suspend fun transcribe(audio: File, languageCode: String): AiResult<String> = withContext(Dispatchers.Default) {
        val startedAt = System.currentTimeMillis()
        val result = engine.withLock { run(audio) }
        recorder.record(
            RecordedCall(
                kind = RecordedCall.KIND_ASR,
                baseUrl = label,
                model = "tinyasr",
                startedAt = startedAt,
                durationMillis = System.currentTimeMillis() - startedAt,
                userPrompt = "audio chunk: ${audio.name}",
                httpStatus = null,
                ok = result is AiResult.Ok,
                responseBody = RecordedCall.clip((result as? AiResult.Ok)?.value),
                errorText = result.errorText,
                sourceLabel = audio.name,
            ),
        )
        result
    }

    private fun run(audio: File): AiResult<String> {
        if (!ready()) return AiResult.BadResponse("the offline transcription files are not downloaded")
        // A crash in native code takes the app with it. Three in a row and
        // this stops trying, so a bad recording cannot keep the app closing.
        val unfinished = guard.getInt(UNFINISHED, 0)
        if (unfinished >= MAX_UNFINISHED) {
            return AiResult.BadResponse("offline transcription kept stopping the app; turn it off and on to try again")
        }
        guard.edit().putInt(UNFINISHED, unfinished + 1).commit()
        return try {
            idleClose?.cancel()
            if (handle == 0L) {
                val path = MODELS.map { File(dir, it.name).absolutePath }
                handle = TinyAsrNative.open(path[0], path[1], path[2], path[3])
            }
            if (handle == 0L) {
                AiResult.BadResponse("the offline transcription files could not be loaded; remove and download them again")
            } else {
                read(audio)
            }
        } finally {
            guard.edit().putInt(UNFINISHED, 0).apply()
            idleClose = scope.launch {
                delay(IDLE_CLOSE_MILLIS)
                engine.withLock { close() }
            }
        }
    }

    private fun read(audio: File): AiResult<String> {
        val bytes = audio.readBytes()
        val samples = ShortArray((bytes.size - WAV_HEADER).coerceAtLeast(0) / 2)
        ByteBuffer.wrap(bytes, WAV_HEADER.coerceAtMost(bytes.size), samples.size * 2)
            .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        val words = mutableListOf<String>()
        for (piece in SpeechPieces.cut(samples)) {
            val lines = TinyAsrNative.read(handle, SpeechPieces.samples(samples, piece)) ?: return AiResult.BadResponse("offline transcription failed")
            lines.decodeToString().lineSequence().filter { it.isNotBlank() }.forEach { line ->
                Json.parseToJsonElement(line).jsonArray.forEach {
                    words.add(it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty().trim())
                }
            }
        }
        return AiResult.Ok(words.filter { it.isNotEmpty() }.joinToString(" "))
    }

    private fun close() {
        if (handle != 0L) TinyAsrNative.close(handle)
        handle = 0L
    }

    private data class Model(val file: ModelFile, val unpacked: Long) {
        val name: String get() = file.name.removeSuffix(".gz")
    }

    companion object {
        // Pinned to one commit, so the files can never change underneath us.
        private const val BASE = "https://raw.githubusercontent.com/dkaraush/tinyasr/c2e03f26442ab2e4b9e14c3919a85eede2f86d84/models"

        private fun model(name: String, bytes: Long, sha256: String, unpacked: Long) =
            Model(ModelFile(name, "$BASE/$name", bytes, sha256), unpacked)

        // In the order TinyAsrNative.open takes them.
        private val MODELS = listOf(
            model("hi-mr-ur.tzf.gz", 31_845_599L, "5f537351717b1770462a9d5b5c073e02a8f861b7610afcf517f7b7127cff3840", 42_916_681L),
            model("en-ru-uk.tzf.gz", 33_400_935L, "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53", 38_257_705L),
            model("silero_vad.onnx.gz", 1_936_861L, "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13", 2_204_103L),
            model("tinylid.bin.gz", 3_878_012L, "3c5a84e8ef21c8245f07a9fe1f3ea2c0bf1366b2a2db7ecc26668d491ecf8e79", 4_443_098L),
        )

        const val DOWNLOAD_MB = 71

        private const val UNFINISHED = "unfinished"
        private const val MAX_UNFINISHED = 3
        private const val WAV_HEADER = 44
        private const val IDLE_CLOSE_MILLIS = 60_000L
    }
}
