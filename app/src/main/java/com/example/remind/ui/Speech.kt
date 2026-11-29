package com.example.remind.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.text.HtmlCompat
import com.example.remind.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Reads text aloud with the phone's text-to-speech engine. Hinglish is written in Roman script,
 * so an Indian English voice reads it best; it falls back to the default English voice.
 * Long text is split into pieces the engine accepts and queued one after another.
 */
class Speaker(context: Context) : TextToSpeech.OnInitListener {
    private val main = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext
    /** Created on the first tap, so screens with many cards don't each start an engine. */
    private var engine: TextToSpeech? = null
    private val tts: TextToSpeech
        get() = engine ?: TextToSpeech(appContext, this).also { engine = it }
    private var ready = false
    private var failed = false
    private var pending: String? = null

    var speaking by mutableStateOf(false)
        private set

    override fun onInit(status: Int) {
        main.post {
            if (status != TextToSpeech.SUCCESS) {
                failed = true
                if (pending != null) notAvailable()
                pending = null
                speaking = false
                return@post
            }
            // Screen already closed (shut down before the engine was ready).
            val e = engine ?: return@post
            val india = e.setLanguage(Locale("en", "IN"))
            if (india == TextToSpeech.LANG_MISSING_DATA || india == TextToSpeech.LANG_NOT_SUPPORTED) {
                e.setLanguage(Locale.US)
            }
            e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == LAST) main.post { speaking = false }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    main.post { speaking = false }
                }
                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    main.post { speaking = false }
                }
            })
            ready = true
            pending?.let { start(it) }
            pending = null
        }
    }

    fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        when {
            failed -> notAvailable()
            !ready -> {
                pending = clean
                speaking = true
                tts // starts the engine; onInit speaks the pending text
            }
            else -> start(clean)
        }
    }

    private fun start(text: String) {
        val pieces = chunks(text, TextToSpeech.getMaxSpeechInputLength().coerceAtMost(3_500))
        pieces.forEachIndexed { i, piece ->
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            tts.speak(piece, mode, null, if (i == pieces.lastIndex) LAST else "part-$i")
        }
        speaking = pieces.isNotEmpty()
    }

    fun stop() {
        pending = null
        if (ready) engine?.stop()
        speaking = false
    }

    fun shutdown() {
        pending = null
        val e = engine ?: return
        engine = null
        runCatching {
            e.stop()
            e.shutdown()
        }
    }

    private fun notAvailable() {
        Toast.makeText(
            appContext,
            tr("Phone me text-to-speech nahi mila. Settings → Text-to-speech me engine install karo.", "No text-to-speech engine on this phone. Install one in Settings → Text-to-speech."),
            Toast.LENGTH_LONG,
        ).show()
    }

    companion object {
        private const val LAST = "last"

        /** Splits at paragraph, then sentence, then word boundaries so no piece exceeds [max]. */
        fun chunks(text: String, max: Int): List<String> {
            val out = mutableListOf<String>()
            val current = StringBuilder()
            fun flush() {
                if (current.isNotBlank()) out += current.toString().trim()
                current.clear()
            }
            val sentences = text.split(Regex("(?<=[.!?।])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
            for (sentence in sentences) {
                var s = sentence
                while (s.length > max) {
                    val cut = s.lastIndexOf(' ', max).takeIf { it > 0 } ?: max
                    flush()
                    out += s.substring(0, cut).trim()
                    s = s.substring(cut).trim()
                }
                if (current.length + s.length + 1 > max) flush()
                if (current.isNotEmpty()) current.append(' ')
                current.append(s)
            }
            flush()
            return out
        }
    }
}

/** Plain words to read aloud from a note's body (rich-text HTML or plain text). */
fun speechTextOfNote(title: String, body: String): String {
    val text = RichNotes.plain(body)
    return if (text.isBlank()) title else "$title.\n$text"
}

/** Plain words to read aloud from a Markdown, text or HTML file. */
fun speechTextOfFile(file: File): String {
    val raw = runCatching { file.readText() }.getOrDefault("")
    return when (file.extension.lowercase()) {
        "html", "htm", "xhtml" -> {
            val withoutCode = raw
                .replace(Regex("(?is)<(script|style|svg|head)\\b.*?</\\1>"), " ")
                .replace(Regex("(?i)<br\\s*/?>|</(p|div|li|h[1-6]|tr)>"), "\n")
            HtmlCompat.fromHtml(withoutCode, HtmlCompat.FROM_HTML_MODE_COMPACT).toString()
        }
        "md", "markdown", "mdown", "mkd" -> markdownToSpeech(raw)
        else -> raw
    }
}

/** Markdown without the symbols a voice would read out: fences, tables, links, emphasis. */
fun markdownToSpeech(md: String): String {
    val lines = mutableListOf<String>()
    var inCode = false
    for (line in md.lines()) {
        val t = line.trim()
        if (t.startsWith("```") || t.startsWith("~~~")) {
            inCode = !inCode
            continue
        }
        if (inCode) continue
        // Table separator rows (|---|---|) carry nothing to read.
        if (t.matches(Regex("^\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)*\\|?$"))) continue
        var s = t
            .replace(Regex("^#{1,6}\\s+"), "")
            .replace(Regex("^>\\s?"), "")
            .replace(Regex("^([-*+]|\\d+[.)])\\s+"), "")
            .replace(Regex("^\\[[ xX]\\]\\s+"), "")
            .replace(Regex("!\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
            .replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1")
            .replace(Regex("(\\*\\*|__|\\*|_|~~|`)"), "")
            .replace(Regex("<[^>]+>"), "")
        if (s.contains('|')) s = s.trim('|').split('|').joinToString(", ") { it.trim() }
        if (s.isNotBlank()) lines += s
    }
    return lines.joinToString("\n")
}

@Composable
fun rememberSpeaker(): Speaker {
    val context = LocalContext.current
    val speaker = remember { Speaker(context) }
    DisposableEffect(speaker) { onDispose { speaker.shutdown() } }
    return speaker
}

/** "Suno": reads [text] aloud; tap again to stop. [text] is built only when tapped. */
@Composable
fun SpeakButton(modifier: Modifier = Modifier, text: suspend () -> String) {
    val speaker = rememberSpeaker()
    val scope = rememberCoroutineScope()
    IconButton(
        modifier = modifier,
        onClick = {
            if (speaker.speaking) {
                speaker.stop()
            } else {
                scope.launch { speaker.speak(withContext(Dispatchers.IO) { text() }) }
            }
        },
    ) {
        Icon(
            if (speaker.speaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
            contentDescription = if (speaker.speaking) tr("Bolna band karo", "Stop reading") else tr("Suno (padh ke sunao)", "Read aloud"),
        )
    }
}
