package com.taskmind.ui.today

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.taskmind.core.DayReading
import com.taskmind.ui.design.Space
import com.taskmind.ui.design.TextButton
import java.util.Locale

/**
 * Speaks with the phone's own voice. Only voices that work without the
 * internet are used, so task titles never leave the phone to be read.
 */
internal class DaySpeaker(private val context: Context, private val onMessage: (String) -> Unit) {
    var speaking by mutableStateOf(false)
        private set

    private var engine: TextToSpeech? = null
    private var ready = false
    private var waitingLines: List<DayReading.Line>? = null
    private var last = ""

    fun speak(lines: List<DayReading.Line>) {
        speaking = true
        val tts = engine
        if (tts != null && ready) return say(tts, lines)
        waitingLines = lines
        if (tts != null) return
        engine = TextToSpeech(context.applicationContext) { status ->
            // Posted: the engine can answer before the constructor returns.
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val started = engine ?: return@post
                if (status != TextToSpeech.SUCCESS) {
                    shutdown()
                    onMessage("This phone has no voice to read with")
                    return@post
                }
                ready = true
                waitingLines?.let { say(started, it) }
                waitingLines = null
            }
        }
    }

    private fun say(tts: TextToSpeech, lines: List<DayReading.Line>) {
        val english = offlineVoice(tts, "en")
        if (english == null) {
            speaking = false
            onMessage("No offline voice found. In phone Settings, search \"Text-to-speech\" and download English (India).")
            return
        }
        val hindi = offlineVoice(tts, "hi")
        val spoken = lines.filter { !it.hindi || hindi != null }
        if (spoken.size < lines.size) onMessage("Hindi titles skipped. Download the Hindi voice in phone Settings under Text-to-speech.")
        last = "line-${spoken.lastIndex}"
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                if (utteranceId == last) speaking = false
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                speaking = false
            }
        })
        tts.stop()
        spoken.forEachIndexed { i, line ->
            tts.voice = if (line.hindi) hindi else english
            tts.speak(line.text, TextToSpeech.QUEUE_ADD, null, "line-$i")
        }
    }

    /** The Indian voice where there is one, otherwise any offline voice in the language. */
    private fun offlineVoice(tts: TextToSpeech, language: String): Voice? =
        runCatching { tts.voices }.getOrNull().orEmpty()
            .filter {
                it.locale.language == Locale(language).language &&
                    !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            }
            .sortedWith(compareBy({ it.locale.country != "IN" }, { -it.quality }, { it.name }))
            .firstOrNull()

    fun stop() {
        waitingLines = null
        engine?.stop()
        speaking = false
    }

    fun shutdown() {
        stop()
        engine?.shutdown()
        engine = null
        ready = false
    }
}

@Composable
internal fun ReadMyDayButton(lines: () -> List<DayReading.Line>, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val speaker = remember { DaySpeaker(context, onMessage) }
    androidx.compose.runtime.DisposableEffect(speaker) { onDispose { speaker.shutdown() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { speaker.stop() }
    TextButton(
        onClick = { if (speaker.speaking) speaker.stop() else speaker.speak(lines()) },
        modifier = Modifier.padding(horizontal = Space.snug),
    ) {
        Icon(
            if (speaker.speaking) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(Space.tight))
        Text(if (speaker.speaking) "Stop reading" else "Read my day")
    }
}
