package com.example.remind.data

import android.content.Context
import androidx.room.withTransaction
import com.example.remind.Lang
import com.example.remind.notify.DigestScheduler
import com.example.remind.notify.Notifications
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class ThemeMode { SYSTEM, LIGHT, DARK }

fun today(): Long = LocalDate.now().toEpochDay()

/** What a review would do to a note: next stage and due day, plus the FSRS state when that is on. */
data class ReviewOutcome(
    val stage: Int,
    val nextDueDay: Long,
    val mastered: Boolean,
    val stability: Double?,
    val difficulty: Double?,
)

/** A note as it arrives from the inbox, files already downloaded into the store. */
data class SyncedNote(
    val remoteId: String,
    val title: String,
    val body: String,
    val subject: String,
    val keywords: List<String>,
    val createdAt: Long,
    val noteKey: String?,
    val position: Int?,
    val related: List<String>,
    val attachments: List<DraftAttachment>,
    /** Set on temporary notes only, see [Note.expiresAt]. */
    val expiresAt: Long? = null,
)

enum class SyncSave { ADDED, UPDATED, ALREADY_HAD }

/** An attachment picked in the editor; its file already exists in the store. */
data class DraftAttachment(val fileName: String, val type: AttachmentType, val existingId: Long? = null)

class Repository(
    private val context: Context,
    private val db: AppDatabase,
    val store: AttachmentStore,
) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var defaultIntervals: List<Int>
        get() = prefs.getString(KEY_INTERVALS, null)?.let(Scheduler::parseIntervals) ?: Scheduler.DEFAULT_INTERVALS
        set(value) = prefs.edit().putString(KEY_INTERVALS, Scheduler.formatIntervals(value)).apply()

    private val _themeMode = MutableStateFlow(
        runCatching { ThemeMode.valueOf(prefs.getString(KEY_THEME, null) ?: "") }.getOrDefault(ThemeMode.SYSTEM)
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode

    private val _dynamicColor = MutableStateFlow(prefs.getBoolean(KEY_DYNAMIC, false))
    val dynamicColor: StateFlow<Boolean> = _dynamicColor

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _themeMode.value = mode
    }

    /** Atkinson Hyperlegible Next everywhere (default); off = the phone's system font. */
    private val _readingFont = MutableStateFlow(prefs.getBoolean(KEY_READING_FONT, true))
    val readingFont: StateFlow<Boolean> = _readingFont

    fun setReadingFont(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_READING_FONT, enabled).apply()
        _readingFont.value = enabled
    }

    /** Smart schedule (FSRS) instead of the fixed gap list. */
    private val _fsrs = MutableStateFlow(prefs.getBoolean(KEY_FSRS, false))
    val fsrs: StateFlow<Boolean> = _fsrs

    fun setFsrs(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FSRS, enabled).apply()
        _fsrs.value = enabled
    }

    fun setDynamicColor(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC, enabled).apply()
        _dynamicColor.value = enabled
    }

    fun setEnglish(english: Boolean) {
        prefs.edit().putBoolean(Lang.KEY_ENGLISH, english).apply()
        Lang.english = english
    }

    private val _remindersEnabled = MutableStateFlow(prefs.getBoolean(KEY_REMINDERS, true))
    /** Master switch for all digest notifications. */
    val remindersEnabled: StateFlow<Boolean> = _remindersEnabled

    suspend fun setRemindersEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REMINDERS, enabled).apply()
        _remindersEnabled.value = enabled
        rescheduleDigests()
    }

    fun observeDue(today: Long) = db.notes().observeDue(today)
    fun observeUpcoming(today: Long) = db.notes().observeUpcoming(today)
    fun observeAll() = db.notes().observeAll()
    fun observe(id: Long) = db.notes().observe(id)
    fun observeSubjects() = db.notes().observeSubjects()
    fun observeReviewDays(): Flow<List<Long>> = db.reviewLogs().observeDays()
    fun observeLogs(noteId: Long) = db.reviewLogs().observeForNote(noteId)
    fun observeDecks(today: Long) = db.notes().observeDecks(today)
    fun observeStarredCount() = db.notes().observeStarredCount()

    suspend fun idsInDeck(subject: String) = db.notes().idsInDeck(subject)
    suspend fun freshInDeck(subject: String) = db.notes().freshInDeck(subject)
    suspend fun notesInDeck(subject: String) = db.notes().notesInDeck(subject)
    suspend fun notesByKeys(keys: List<String>): List<Note> =
        if (keys.isEmpty()) emptyList() else keys.chunked(500).flatMap { db.notes().byKeys(it) }

    /** Walkthrough: the note has been read once; from now on it is revised like any other. */
    suspend fun introduce(note: Note) {
        db.notes().introduce(note.id, Scheduler.firstDueDay(note.intervals, today()))
    }

    /** Registers a deck name so the picker offers it even before (or after) it has notes. */
    suspend fun addDeck(name: String) {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) db.decks().insert(Deck(trimmed))
    }

    /**
     * Adds a file that is already in the store to a note (e.g. a recorded practice answer).
     * A temporary note can run out while it is on screen; the file then goes too.
     */
    suspend fun addAttachment(noteId: Long, fileName: String, type: AttachmentType) {
        val added = db.withTransaction {
            val exists = db.notes().get(noteId) != null
            if (exists) db.attachments().insert(Attachment(noteId = noteId, fileName = fileName, type = type))
            exists
        }
        if (!added) store.delete(fileName)
    }
    suspend fun starredIds() = db.notes().starredIds()
    suspend fun setStarred(id: Long, starred: Boolean) = db.notes().setStarred(id, starred)

    suspend fun get(id: Long) = db.notes().get(id)
    suspend fun dueIds() = db.notes().dueIds(today())
    suspend fun dueTitles() = db.notes().dueTitles(today())
    suspend fun dueNotes() = db.notes().dueNotes(today())

    // Notification history

    fun observeNotificationLog() = db.notificationLogs().observeAll()

    suspend fun logNotification(note: Note, detail: String) {
        db.notificationLogs().insert(
            NotificationLog(noteId = note.id, title = note.title, detail = detail, postedAt = System.currentTimeMillis())
        )
    }

    suspend fun pruneNotificationLog() {
        db.notificationLogs().deleteOlderThan(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
    }

    suspend fun clearNotificationLog() = db.notificationLogs().deleteAll()

    /** A rating tapped on a notification. Ignored if the note was already revised in the app. */
    suspend fun reviewFromNotification(noteId: Long, result: ReviewResult) {
        val note = db.notes().get(noteId)?.note ?: return
        if (!note.mastered && note.nextDueDay <= today()) review(noteId, result)
        db.notificationLogs().setResponse(noteId, result.name)
    }

    suspend fun saveNote(
        existing: Note?,
        title: String,
        body: String,
        subject: String,
        keywords: List<String>,
        intervals: List<Int>,
        attachments: List<DraftAttachment>,
        removed: List<Attachment>,
    ): Long {
        val noteId = db.withTransaction {
            // A temporary note that ran out while it was being edited stays deleted.
            if (existing != null && db.notes().get(existing.id) == null) return@withTransaction null
            val id = if (existing == null) {
                db.notes().insert(
                    Note(
                        title = title,
                        body = body,
                        subject = subject,
                        keywords = keywords,
                        intervals = intervals,
                        nextDueDay = Scheduler.firstDueDay(intervals, today()),
                    )
                )
            } else {
                db.notes().update(
                    existing.copy(
                        title = title,
                        body = body,
                        subject = subject,
                        keywords = keywords,
                        intervals = intervals,
                        stage = existing.stage.coerceAtMost(intervals.size),
                    )
                )
                existing.id
            }
            if (subject.isNotBlank()) db.decks().insert(Deck(subject))
            removed.forEach { db.attachments().delete(it) }
            attachments.filter { it.existingId == null }.forEach {
                db.attachments().insert(Attachment(noteId = id, fileName = it.fileName, type = it.type))
            }
            id
        }
        if (noteId == null) {
            attachments.filter { it.existingId == null }.forEach { store.delete(it.fileName) }
            return existing!!.id
        }
        removed.forEach { store.delete(it.fileName) }
        return noteId
    }

    // Inbox sync

    /** Chunked: SQLite caps bound parameters per query (999 on older devices). */
    suspend fun existingRemoteIds(remoteIds: List<String>): Set<String> =
        remoteIds.chunked(500).flatMap { db.notes().existingRemoteIds(it) }.toSet()

    /**
     * Saves a note pulled from the inbox together with its already-downloaded files, in one
     * transaction. A note with the same [SyncedNote.noteKey] is updated in place: text, deck,
     * order and files are replaced (voice recordings stay), its review schedule is kept. For [SyncSave.ALREADY_HAD]
     * nothing was saved and the caller drops the downloaded files.
     */
    suspend fun saveSyncedNote(entry: SyncedNote): SyncSave {
        var replaced: List<Attachment> = emptyList()
        val outcome = db.withTransaction {
            if (db.notes().existingRemoteIds(listOf(entry.remoteId)).isNotEmpty()) {
                SyncSave.ALREADY_HAD
            } else {
                if (entry.subject.isNotBlank()) db.decks().insert(Deck(entry.subject))
                // A keyed note may replace one pushed before keys existed: same deck, same title.
                // Adopting it keeps its review history instead of making a duplicate.
                val existing = entry.noteKey?.let { key ->
                    db.notes().byKey(key) ?: db.notes().keylessInDeck(entry.subject)
                        .firstOrNull { sameTitle(it.title, entry.title) }
                }
                val id = if (existing != null) {
                    db.notes().update(
                        existing.copy(
                            title = entry.title,
                            body = entry.body,
                            subject = entry.subject,
                            keywords = entry.keywords,
                            position = entry.position,
                            related = entry.related,
                            remoteId = entry.remoteId,
                            noteKey = entry.noteKey,
                            expiresAt = Expiry.afterUpdate(existing.expiresAt, entry.expiresAt),
                        )
                    )
                    // Voice recordings are the user's own (e.g. saved practice answers): keep them.
                    replaced = db.attachments().forNote(existing.id).filter { it.type != AttachmentType.AUDIO }
                    replaced.forEach { db.attachments().delete(it) }
                    existing.id
                } else {
                    val intervals = defaultIntervals
                    db.notes().insert(
                        Note(
                            title = entry.title,
                            body = entry.body,
                            subject = entry.subject,
                            keywords = entry.keywords,
                            intervals = intervals,
                            nextDueDay = Scheduler.firstDueDay(intervals, today()),
                            createdAt = entry.createdAt,
                            remoteId = entry.remoteId,
                            noteKey = entry.noteKey,
                            position = entry.position,
                            related = entry.related,
                            // Notes sent in a reading order wait in the deck's walkthrough first.
                            introduced = entry.position == null,
                            expiresAt = entry.expiresAt,
                        )
                    )
                }
                entry.attachments.forEach {
                    db.attachments().insert(Attachment(noteId = id, fileName = it.fileName, type = it.type))
                }
                if (existing != null) SyncSave.UPDATED else SyncSave.ADDED
            }
        }
        replaced.forEach { store.delete(it.fileName) }
        return outcome
    }

    /** What rating [result] would do to [note] today, under the fixed gaps or FSRS. */
    fun outcomeFor(note: Note, result: ReviewResult, day: Long = today()): ReviewOutcome {
        if (!_fsrs.value) {
            val o = Scheduler.review(note.stage, note.intervals, result, day)
            return ReviewOutcome(o.stage, o.nextDueDay, o.mastered, note.stability, note.difficulty)
        }
        val lastDay = note.lastReviewedAt?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        }
        val elapsed = if (lastDay == null) 0L else (day - lastDay).coerceAtLeast(0L)
        // A note already some way up the fixed ladder starts FSRS from its current gap.
        val seedStability = note.stability ?: if (note.stage > 0 && note.intervals.isNotEmpty()) {
            note.intervals[(note.stage - 1).coerceIn(0, note.intervals.lastIndex)].toDouble()
        } else {
            null
        }
        val seedDifficulty = note.difficulty ?: if (seedStability != null) 5.0 else null
        val state = Fsrs.next(seedStability, seedDifficulty, elapsed, result)
        val stage = when (result) {
            ReviewResult.FORGOT -> 0
            ReviewResult.HARD -> note.stage
            ReviewResult.GOOD -> note.stage + 1
        }.coerceIn(0, note.intervals.size)
        return ReviewOutcome(
            stage = stage,
            nextDueDay = day + state.intervalDays,
            mastered = state.intervalDays >= Fsrs.MASTERED_DAYS,
            stability = state.stability,
            difficulty = state.difficulty,
        )
    }

    suspend fun review(noteId: Long, result: ReviewResult) {
        val day = today()
        val now = System.currentTimeMillis()
        db.withTransaction {
            val note = db.notes().get(noteId)?.note ?: return@withTransaction
            val outcome = outcomeFor(note, result, day)
            db.notes().update(
                note.copy(
                    stage = outcome.stage,
                    nextDueDay = outcome.nextDueDay,
                    mastered = outcome.mastered,
                    lastReviewedAt = now,
                    stability = outcome.stability,
                    difficulty = outcome.difficulty,
                )
            )
            db.reviewLogs().insert(ReviewLog(noteId = noteId, reviewedAt = now, day = day, result = result))
        }
    }

    suspend fun resetProgress(note: Note) {
        db.notes().update(
            note.copy(
                stage = 0,
                mastered = false,
                introduced = true,
                stability = null,
                difficulty = null,
                nextDueDay = Scheduler.firstDueDay(note.intervals, today()),
            )
        )
    }

    suspend fun makeDueToday(note: Note) {
        db.notes().update(note.copy(nextDueDay = today(), mastered = false, introduced = true))
    }

    suspend fun delete(item: NoteWithAttachments) {
        db.notes().delete(item.note)
        item.attachments.forEach { store.delete(it.fileName) }
    }

    /**
     * Deletes the temporary notes whose time is up, with their files and notifications, and sets
     * the alarm for the next one. Works offline. Called when the app starts or comes to the front,
     * on that alarm, before reminders, and after a sync, an import, a reboot or a clock change, so
     * a missed alarm only delays the delete until the next of these.
     */
    suspend fun deleteExpired(now: Long = System.currentTimeMillis()) {
        val expired = db.withTransaction {
            db.notes().expired(now).onEach { db.notes().delete(it.note) }
        }
        expired.forEach { item ->
            item.attachments.forEach { store.delete(it.fileName) }
            Notifications.cancelNote(context, item.note.id)
        }
        DigestScheduler.scheduleExpiry(context, db.notes().nextExpiry())
    }

    // Digests

    fun observeDigests() = db.digests().observeAll()

    suspend fun digest(id: Long) = db.digests().get(id)

    suspend fun addDigest(hour: Int, minute: Int) {
        val id = db.digests().insert(Digest(hour = hour, minute = minute))
        applyDigest(Digest(id, hour, minute, true))
    }

    suspend fun setDigestEnabled(digest: Digest, enabled: Boolean) {
        val updated = digest.copy(enabled = enabled)
        db.digests().update(updated)
        applyDigest(updated)
    }

    suspend fun removeDigest(digest: Digest) {
        db.digests().delete(digest)
        DigestScheduler.cancel(context, digest)
    }

    suspend fun rescheduleDigests() {
        db.digests().all().forEach { applyDigest(it) }
        if (_remindersEnabled.value && _randomEnabled.value) {
            DigestScheduler.scheduleRandom(context, randomPlan())
        } else {
            DigestScheduler.cancelRandom(context)
        }
    }

    /** Schedules the digest, or cancels it when it, the master switch or fixed-time mode is off. */
    fun applyDigest(digest: Digest) {
        if (_remindersEnabled.value && !_randomEnabled.value) {
            DigestScheduler.schedule(context, digest)
        } else {
            DigestScheduler.cancel(context, digest)
        }
    }

    // Random reminder times (opt-in): `count` reminders a day at random minutes between start and end.

    private val _randomEnabled = MutableStateFlow(prefs.getBoolean(KEY_RANDOM, false))
    val randomEnabled: StateFlow<Boolean> = _randomEnabled
    private val _randomStart = MutableStateFlow(prefs.getInt(KEY_RANDOM_START, 8 * 60))
    val randomStart: StateFlow<Int> = _randomStart
    private val _randomEnd = MutableStateFlow(prefs.getInt(KEY_RANDOM_END, 23 * 60))
    val randomEnd: StateFlow<Int> = _randomEnd
    private val _randomCount = MutableStateFlow(prefs.getInt(KEY_RANDOM_COUNT, 3))
    val randomCount: StateFlow<Int> = _randomCount

    fun randomPlan(): DigestScheduler.RandomPlan {
        var seed = prefs.getLong(KEY_RANDOM_SEED, 0L)
        if (seed == 0L) {
            seed = kotlin.random.Random.nextLong()
            prefs.edit().putLong(KEY_RANDOM_SEED, seed).apply()
        }
        return DigestScheduler.RandomPlan(_randomStart.value, _randomEnd.value, _randomCount.value, seed)
    }

    suspend fun setRandom(enabled: Boolean? = null, start: Int? = null, end: Int? = null, count: Int? = null) {
        val editor = prefs.edit()
        enabled?.let { editor.putBoolean(KEY_RANDOM, it); _randomEnabled.value = it }
        start?.let { editor.putInt(KEY_RANDOM_START, it); _randomStart.value = it }
        end?.let { editor.putInt(KEY_RANDOM_END, it); _randomEnd.value = it }
        count?.let { editor.putInt(KEY_RANDOM_COUNT, it); _randomCount.value = it }
        editor.apply()
        rescheduleDigests()
    }

    /** First launch: one evening digest at 8 PM. */
    suspend fun seedIfNeeded() {
        if (prefs.getBoolean(KEY_SEEDED, false)) return
        if (db.digests().all().isEmpty()) db.digests().insert(Digest(hour = 20, minute = 0))
        if (db.notes().allNotes().isEmpty()) seedWelcomeDeck()
        prefs.edit().putBoolean(KEY_SEEDED, true).apply()
    }

    /**
     * First install only: a small "Welcome" deck, due today, so the app is not empty and the
     * first review shows how Yaad works. The user deletes the notes when done.
     */
    private suspend fun seedWelcomeDeck() {
        val deck = "Welcome"
        db.withTransaction {
            db.decks().insert(Deck(deck))
            WELCOME_NOTES.forEachIndexed { i, (title, keywords, body) ->
                db.notes().insert(
                    Note(
                        title = title,
                        body = body,
                        subject = deck,
                        keywords = keywords,
                        nextDueDay = today(),
                        noteKey = "welcome/${i + 1}",
                        position = i + 1,
                    )
                )
            }
        }
    }

    internal val database get() = db

    private companion object {
        val WELCOME_NOTES = listOf(
            Triple(
                "How does Yaad help me remember?",
                listOf("spaced repetition", "growing gaps"),
                "<p>Save anything you study as a note. Yaad brings it back for revision after growing gaps: 1, 2, 4, 7, 15, 30 and 60 days.</p>" +
                    "<p>Each revision makes the memory last longer, so the next gap can be longer too.</p>",
            ),
            Triple(
                "What do the three rating buttons mean?",
                listOf("Forgot", "Partly", "Remembered"),
                "<ul><li><b>Forgot</b> (Bhool gaya): the note starts its schedule again.</li>" +
                    "<li><b>Partly</b> (Thoda): the same gap repeats.</li>" +
                    "<li><b>Remembered</b> (Yaad tha): the note moves on to the next, longer gap.</li></ul>" +
                    "<p>Each button shows when the note will come back.</p>",
            ),
            Triple(
                "Why does Yaad show only the title first?",
                listOf("active recall"),
                "<p>Trying to recall the answer before you see it is what makes it stick. Think of the answer, then tap to reveal it.</p>" +
                    "<p>Add your own notes with the + button. Once you know your way around, delete these three Welcome notes.</p>",
            ),
        )

        const val KEY_INTERVALS = "default_intervals"
        const val KEY_SEEDED = "seeded"
        const val KEY_THEME = "theme_mode"
        const val KEY_DYNAMIC = "dynamic_color"
        const val KEY_READING_FONT = "reading_font"
        const val KEY_FSRS = "fsrs_enabled"
        const val KEY_REMINDERS = "reminders_enabled"
        const val KEY_RANDOM = "random_enabled"
        const val KEY_RANDOM_START = "random_start_minute"
        const val KEY_RANDOM_END = "random_end_minute"
        const val KEY_RANDOM_COUNT = "random_count"
        const val KEY_RANDOM_SEED = "random_seed"
    }
}

/** Titles match when their letters and digits match, ignoring case, spaces and punctuation. */
internal fun sameTitle(a: String, b: String): Boolean {
    fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    return norm(a).isNotEmpty() && norm(a) == norm(b)
}
