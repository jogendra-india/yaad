package com.example.remind.sync

import com.example.remind.RemindApp
import com.example.remind.tr
import com.example.remind.ui.RichNotes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Posts the list of notes in one deck (titles, keys, keywords and the start of each note; never
 * files) to the sync server and returns a read-only share link. Paste that link into an LLM before
 * asking it for new notes, so it can see what this phone already has and not repeat it.
 * Sharing a deck again replaces the snapshot and retires the previous link.
 */
object DeckShare {
    data class Shared(val url: String, val count: Int)

    private const val MAX_TITLE = 300
    private const val MAX_DECK = 120
    private const val MAX_KEYWORD = 60
    private const val MAX_KEYWORDS = 30
    private const val MAX_SUMMARY = 500

    suspend fun share(app: RemindApp, deck: String): Result<Shared> = withContext(Dispatchers.IO) {
        runCatching {
            val config = InboxSync.config(app)
            if (!config.isComplete) {
                throw IOException(tr("Pehle Settings → Sync me server URL aur key daalo", "Add the server URL and key in Settings → Sync first"))
            }
            val notes = app.repository.notesInDeck(deck)
            val payload = JSONObject()
                .put("deck", deck.take(MAX_DECK))
                .put(
                    "notes",
                    JSONArray(
                        notes.map { note ->
                            JSONObject()
                                .put("title", note.title.take(MAX_TITLE))
                                .put("key", note.noteKey.orEmpty())
                                .put("position", note.position ?: JSONObject.NULL)
                                .put("keywords", JSONArray(note.keywords.take(MAX_KEYWORDS).map { it.take(MAX_KEYWORD) }))
                                .put("summary", RichNotes.plain(note.body).take(MAX_SUMMARY))
                                .put("mastered", note.mastered)
                        }
                    ),
                )
            val response = post("${config.url}/decks/", config.key, payload)
            Shared(response.getString("share_url"), response.optInt("count", notes.size))
        }
    }

    private fun post(url: String, key: String, body: JSONObject): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("X-Yaad-Key", key)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", "Yaad-Android")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            when (val code = conn.responseCode) {
                in 200..299 -> return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                HttpURLConnection.HTTP_UNAUTHORIZED -> throw IOException(tr("Key galat hai", "Wrong key"))
                HttpURLConnection.HTTP_NOT_FOUND -> throw IOException(
                    tr("Server pe deck share abhi available nahi (404)", "Deck sharing isn't available on the server yet (404)")
                )
                else -> throw IOException("HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }
}
