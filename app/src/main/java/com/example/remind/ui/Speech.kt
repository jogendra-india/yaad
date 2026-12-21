package com.example.remind.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import com.example.remind.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Read-aloud preferences: chosen voice (empty = pick the best automatically) and speed. */
object SpeechPrefs {
    private const val FILE = "speech"
    private const val KEY_VOICE = "voice"
    private const val KEY_RATE = "rate"
    const val DEFAULT_RATE = 0.95f

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun voice(context: Context): String = prefs(context).getString(KEY_VOICE, "").orEmpty()
    fun setVoice(context: Context, name: String) = prefs(context).edit().putString(KEY_VOICE, name).apply()
    fun rate(context: Context): Float = prefs(context).getFloat(KEY_RATE, DEFAULT_RATE)
    fun setRate(context: Context, rate: Float) = prefs(context).edit().putFloat(KEY_RATE, rate).apply()
}

/** A voice offered in Settings. */
data class VoiceOption(val name: String, val label: String)

/**
 * Reads text aloud with the phone's text-to-speech engine, preferring Google's engine and the
 * best installed Indian English voice: Hinglish is written in Roman script, and an en-IN voice
 * says both its English and its Hindi words most naturally. The user can pick another voice and
 * the speed in Settings.
 *
 * Before speaking, text is tidied for the ear (symbols, emoji, links, code names), and short
 * pauses separate paragraphs and headings. Long text is queued in pieces the engine accepts.
 */
class Speaker(context: Context) : TextToSpeech.OnInitListener {
    private val main = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext

    /** Created on the first tap, so screens with many cards don't each start an engine. */
    private var engine: TextToSpeech? = null
    private val tts: TextToSpeech
        get() = engine ?: TextToSpeech(appContext, this, GOOGLE_TTS).also { engine = it }
    private var ready = false
    private var failed = false
    private var pending: String? = null

    var speaking by mutableStateOf(false)
        private set

    /** Voices worth offering (English, installed), best first. Filled once the engine is ready. */
    var voices by mutableStateOf<List<VoiceOption>>(emptyList())
        private set

    /** Starts the engine without speaking, e.g. to list voices in Settings. */
    fun warmUp() {
        if (engine == null && !failed) tts
    }

    override fun onInit(status: Int) {
        main.post {
            // Screen already closed (shut down before the engine was ready).
            val e = engine ?: return@post
            if (status != TextToSpeech.SUCCESS) {
                failed = true
                if (pending != null) notAvailable()
                pending = null
                speaking = false
                return@post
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
            voices = runCatching { rankedVoices(e).map { VoiceOption(it.name, describe(it)) } }.getOrDefault(emptyList())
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
                warmUp() // onInit speaks the pending text
            }
            else -> start(clean)
        }
    }

    /** Applies the saved voice and speed; called before every reading so Settings changes apply at once. */
    private fun applyPrefs(e: TextToSpeech) {
        val wanted = SpeechPrefs.voice(appContext)
        val all = runCatching { e.voices.orEmpty() }.getOrDefault(emptySet())
        val chosen = all.firstOrNull { it.name == wanted && usable(it) } ?: rankedVoices(e).firstOrNull()
        if (chosen != null) {
            e.voice = chosen
        } else {
            val india = e.setLanguage(Locale("en", "IN"))
            if (india == TextToSpeech.LANG_MISSING_DATA || india == TextToSpeech.LANG_NOT_SUPPORTED) e.setLanguage(Locale.US)
        }
        e.setSpeechRate(SpeechPrefs.rate(appContext))
        e.setPitch(1.0f)
    }

    private fun start(text: String) {
        val e = engine ?: return
        applyPrefs(e)
        val max = TextToSpeech.getMaxSpeechInputLength().coerceAtMost(3_500)
        // Paragraphs become separate utterances with a short silence between them.
        val paragraphs = forSpeech(text).split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (paragraphs.isEmpty()) {
            speaking = false
            return
        }
        var first = true
        paragraphs.forEachIndexed { p, paragraph ->
            val parts = chunks(paragraph, max)
            parts.forEachIndexed { i, part ->
                val isLast = p == paragraphs.lastIndex && i == parts.lastIndex
                e.speak(part, if (first) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, if (isLast) LAST else "p$p-$i")
                first = false
            }
            if (p != paragraphs.lastIndex) e.playSilentUtterance(PARAGRAPH_PAUSE_MS, TextToSpeech.QUEUE_ADD, "gap$p")
        }
        speaking = true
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
            tr(
                "Phone me text-to-speech nahi mila. Play Store se \"Speech Services by Google\" install karo.",
                "No text-to-speech engine on this phone. Install \"Speech Services by Google\" from the Play Store.",
            ),
            Toast.LENGTH_LONG,
        ).show()
    }

    companion object {
        private const val LAST = "last"
        private const val GOOGLE_TTS = "com.google.android.tts"
        private const val PARAGRAPH_PAUSE_MS = 350L

        private fun usable(v: Voice): Boolean =
            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in v.features.orEmpty()

        /**
         * Installed English voices, best first: Indian English before other English, then
         * offline before online (works without internet, starts faster), then higher quality.
         */
        fun rankedVoices(e: TextToSpeech): List<Voice> {
            val all = runCatching { e.voices.orEmpty() }.getOrDefault(emptySet())
            return all.filter { it.locale.language == "en" && usable(it) }
                .sortedWith(
                    compareByDescending<Voice> { it.locale.country == "IN" }
                        .thenBy { it.isNetworkConnectionRequired }
                        .thenByDescending { it.quality }
                        .thenBy { it.latency }
                        .thenBy { it.name },
                )
        }

        private fun describe(v: Voice): String {
            val region = when (v.locale.country) {
                "IN" -> "India"
                "US" -> "US"
                "GB" -> "UK"
                "AU" -> "Australia"
                else -> v.locale.displayCountry.ifBlank { v.locale.country }
            }
            val quality = when {
                v.quality >= Voice.QUALITY_VERY_HIGH -> tr("bahut achhi", "very high")
                v.quality >= Voice.QUALITY_HIGH -> tr("achhi", "high")
                else -> tr("normal", "normal")
            }
            val online = if (v.isNetworkConnectionRequired) tr(", internet chahiye", ", needs internet") else ""
            // Google names voices like "en-in-x-ena-local": the "ena" part tells voices apart.
            val id = v.name.split('-').getOrNull(3)?.uppercase().orEmpty()
            return "English ($region) $id · $quality$online".replace("  ", " ")
        }

        /** Splits at sentence, then word boundaries so no piece exceeds [max]. */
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

/**
 * Tidies text for the ear: what a voice would read badly or literally ("right arrow",
 * "smiling face", "h t t p s colon slash slash") is replaced or dropped, keeping the meaning.
 */
fun forSpeech(text: String): String {
    var s = text
    // Links: say nothing for the address itself.
    s = s.replace(Regex("https?://\\S+"), " ")
    // Arrows and comparison signs, the way one would say them in Hinglish notes.
    s = s.replace(Regex("\\s*(→|⟶|->|=>|⇒)\\s*"), ", phir ")
        .replace(Regex("\\s*(←|<-)\\s*"), ", ")
        .replace(Regex("\\s*[↑↓↔]\\s*"), " ")
        .replace(Regex("\\s*≈\\s*"), " lagbhag ")
        .replace(Regex("\\s*≠\\s*"), " not equal to ")
        .replace(Regex("\\s*≥\\s*"), " at least ")
        .replace(Regex("\\s*≤\\s*"), " at most ")
        .replace(Regex("\\s*×\\s*"), " into ")
        .replace(Regex("(?<=\\s)=(?=\\s)"), " matlab ")
        .replace(Regex("(?<=\\s)&(?=\\s)"), " and ")
        .replace(Regex("\\bvs\\.?(?=\\s)", RegexOption.IGNORE_CASE), "versus")
        .replace(Regex("\\be\\.g\\.", RegexOption.IGNORE_CASE), "for example")
        .replace(Regex("\\bi\\.e\\.", RegexOption.IGNORE_CASE), "that is")
        .replace(Regex("\\betc\\.", RegexOption.IGNORE_CASE), "etcetera")
    // Circled numbers (① ②) as plain numbers.
    s = Regex("[\\u2460-\\u2473]").replace(s) { "${it.value[0] - '①' + 1}." }
    // Check marks and crosses carry meaning; other emoji and pictographs are just decoration.
    s = s.replace("✅", " yes, ").replace("✔", " yes, ").replace("❌", " no, ").replace("✗", " no, ").replace("⚠️", " dhyan do: ").replace("⚠", " dhyan do: ")
    s = s.replace(Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}]"), " ")
    // Code-style names read as words: snake_case, kebab-case ids, dotted calls.
    s = s.replace(Regex("(?<=\\w)_(?=\\w)"), " ")
        .replace(Regex("(?<=[a-z])\\.(?=[a-z]+\\()"), " dot ")
        .replace(Regex("[{}\\[\\]<>`#*|\\\\]"), " ")
        .replace(Regex("(?<=\\w)\\(\\)"), "")
    // Separators a voice would name: "Face/QR" -> "Face ya QR", "~45 sec" -> "lagbhag 45 sec".
    s = s.replace(Regex("\\s+/\\s+"), ", ")
        .replace(Regex("(?<=[A-Za-z])/(?=[A-Za-z])"), " ya ")
        .replace(Regex("~(?=\\d)"), "lagbhag ")
        .replace("·", ", ")
        .replace("…", "...")
    // Lines that are only punctuation or separators, and source lists, are not worth hearing.
    s = s.lines()
        .filterNot { it.isNotBlank() && it.none(Char::isLetterOrDigit) }
        .filterNot { it.trim().startsWith("Sources:", ignoreCase = true) || it.trim().startsWith("Source:", ignoreCase = true) }
        .joinToString("\n")
    return s.replace(Regex("\\b(phir)(\\s*,?\\s*phir\\b)+", RegexOption.IGNORE_CASE), "phir")
        .replace(Regex("[ \\t]{2,}"), " ")
        .replace(Regex(" ,"), ",")
        .replace(Regex(",\\s*,"), ",")
        .replace(Regex("^\\s*,\\s*", RegexOption.MULTILINE), "")
        .trim()
}

/** Plain words to read aloud from a note's body (rich-text HTML or plain text). */
fun speechTextOfNote(title: String, body: String): String {
    val text = RichNotes.plain(body)
    return if (text.isBlank()) title else "$title\n\n$text"
}

/** Plain words to read aloud from a Markdown, text or HTML file. */
fun speechTextOfFile(file: File): String {
    val raw = runCatching { file.readText() }.getOrDefault("")
    return when (file.extension.lowercase()) {
        "html", "htm", "xhtml" -> {
            val withoutCode = raw
                .replace(Regex("(?is)<(script|style|svg|head|pre|code)\\b.*?</\\1>"), " ")
                .replace(Regex("(?i)<br\\s*/?>|</(p|div|li|h[1-6]|tr|section|table)>"), "\n")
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
        // Table separator rows (|---|---|) and rules carry nothing to read.
        if (t.matches(Regex("^\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)*\\|?$")) || t.matches(Regex("^([-*_]\\s*){3,}$"))) continue
        val heading = t.startsWith("#")
        var s = t
            .replace(Regex("^#{1,6}\\s+"), "")
            .replace(Regex("^>\\s?"), "")
            .replace(Regex("^([-*+]|\\d+[.)])\\s+"), "")
            .replace(Regex("^\\[[ xX]\\]\\s+"), "")
            .replace(Regex("!\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
            .replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1")
            .replace(Regex("(\\*\\*|__|~~|`)"), "")
            .replace(Regex("(?<![\\w*])\\*(?!\\s)|(?<!\\s)\\*(?![\\w*])"), "")
            .replace(Regex("(?<!\\w)_(?=\\S)|(?<=\\S)_(?!\\w)"), "")
            .replace(Regex("<[^>]+>"), "")
        if (s.contains('|')) s = s.trim('|').split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
        if (s.isBlank()) continue
        // A heading stands as its own paragraph, so a pause comes before and after it.
        if (heading) {
            lines += ""
            lines += s
            lines += ""
        } else {
            lines += s
        }
    }
    return lines.joinToString("\n").replace(Regex("\\n{3,}"), "\n\n").trim()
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

/** Voice sample, in the app's language (read at call time so it follows the setting). */
private val SAMPLE: String
    get() = tr(
        "Agent matlab LLM, tools aur ek loop. Asli farak ye hai ki agla step kaun decide karta hai. " +
            "In a workflow, code decides; in an agent, the model decides.",
        "An agent is an LLM, tools and a loop. The real difference is who decides the next step. " +
            "In a workflow, code decides; in an agent, the model decides.",
    )

/** Settings: which voice reads notes aloud, how fast, and a sample to hear the choice. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadAloudSettings(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val speaker = rememberSpeaker()
    LaunchedEffect(Unit) { speaker.warmUp() }
    var voice by remember { mutableStateOf(SpeechPrefs.voice(context)) }
    var rate by remember { mutableFloatStateOf(SpeechPrefs.rate(context)) }
    var open by remember { mutableStateOf(false) }

    val options = listOf(VoiceOption("", tr("Apne aap sabse achhi (recommended)", "Best available (recommended)"))) + speaker.voices
    val current = options.firstOrNull { it.name == voice } ?: options.first()

    Column(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
            OutlinedTextField(
                value = current.label,
                onValueChange = {},
                readOnly = true,
                label = { Text(tr("Awaaz", "Voice")) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            voice = option.name
                            SpeechPrefs.setVoice(context, option.name)
                            open = false
                            speaker.speak(SAMPLE)
                        },
                    )
                }
            }
        }
        if (speaker.voices.isEmpty()) {
            Text(
                tr(
                    "Achhi awaaz ke liye phone ki Settings → Text-to-speech me \"Speech Services by Google\" chuno aur English (India) voice download karo.",
                    "For the best voice, pick \"Speech Services by Google\" in the phone's Settings → Text-to-speech and download an English (India) voice.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Speed", "Speed"), style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = rate,
                onValueChange = { rate = (it * 20).toInt() / 20f },
                onValueChangeFinished = { SpeechPrefs.setRate(context, rate) },
                valueRange = 0.6f..1.5f,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            )
            Text("%.2fx".format(rate), style = MaterialTheme.typography.labelLarge)
        }
        OutlinedButton(onClick = { if (speaker.speaking) speaker.stop() else speaker.speak(SAMPLE) }) {
            Icon(if (speaker.speaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
            Text(if (speaker.speaking) tr("  Band karo", "  Stop") else tr("  Sun ke dekho", "  Play a sample"))
        }
    }
}
