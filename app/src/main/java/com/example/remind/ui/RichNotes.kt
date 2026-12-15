package com.example.remind.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.core.text.HtmlCompat
import com.mohamedrejeb.richeditor.model.rememberRichTextState
import com.mohamedrejeb.richeditor.ui.material3.RichText

/**
 * Note text is stored as HTML written by the rich editor (bold, italic,
 * underline, bullet and numbered lists). Notes saved before formatting existed
 * are plain text; they are wrapped into paragraphs when loaded.
 */
object RichNotes {

    fun isHtml(body: String): Boolean = body.trimStart().startsWith("<")

    /** HTML for the editor / viewer, converting legacy plain text. */
    fun toHtml(body: String): String {
        if (body.isBlank() || isHtml(body)) return body
        return body.lines().joinToString("") { "<p>${escape(it)}</p>" }
    }

    /** Plain text without formatting (notifications, search, auto titles). */
    fun plain(body: String): String {
        if (!isHtml(body)) return body
        return HtmlCompat.fromHtml(body, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim()
    }

    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    // http(s)://… or www.…, stopping at whitespace or a tag.
    private val URL = Regex("""(?i)\b(?:https?://|www\.)[^\s<]+""")
    private val TAG = Regex("<[^>]*>")

    /**
     * Wraps bare URLs in the note's text in <a> tags so the viewer makes them tappable
     * (they open in the phone's browser, or the app that owns the link). Text already
     * inside a link, and the tags themselves, are left alone. Trailing punctuation such
     * as "." or ")" stays outside the link.
     */
    fun linkify(html: String): String {
        val out = StringBuilder(html.length + 64)
        var inLink = false
        var last = 0
        fun text(segment: String) {
            if (inLink) { out.append(segment); return }
            var start = 0
            for (m in URL.findAll(segment)) {
                var url = m.value
                var tail = ""
                while (url.isNotEmpty() && url.last() in ".,;:!?)]}'\"") {
                    tail = url.last() + tail
                    url = url.dropLast(1)
                }
                // Keep "&amp;" as typed but never end the link in the middle of an entity.
                if (url.length < 8) continue
                out.append(segment, start, m.range.first)
                val href = if (url.startsWith("www.", ignoreCase = true)) "https://$url" else url
                out.append("<a href=\"").append(href.replace("\"", "&quot;")).append("\">").append(url).append("</a>").append(tail)
                start = m.range.last + 1
            }
            out.append(segment, start, segment.length)
        }
        for (tag in TAG.findAll(html)) {
            text(html.substring(last, tag.range.first))
            val t = tag.value.lowercase()
            if (t.startsWith("<a ") || t == "<a>") inLink = true
            if (t.startsWith("</a")) inLink = false
            out.append(tag.value)
            last = tag.range.last + 1
        }
        text(html.substring(last))
        return out.toString()
    }
}

/** Read-only formatted note text; bare links become tappable. */
@Composable
fun NotesText(body: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current) {
    val state = rememberRichTextState()
    LaunchedEffect(body) { state.setHtml(RichNotes.linkify(RichNotes.toHtml(body))) }
    RichText(state = state, modifier = modifier, style = style)
}
