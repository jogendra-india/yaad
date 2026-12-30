package com.example.remind.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import androidx.room.TypeConverter

@Entity(
    tableName = "notes",
    indices = [Index(value = ["remoteId"], unique = true), Index(value = ["noteKey"], unique = true)],
)
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String = "",
    val subject: String = "",
    val keywords: List<String> = emptyList(),
    val intervals: List<Int> = Scheduler.DEFAULT_INTERVALS,
    val stage: Int = 0,
    val nextDueDay: Long,
    val mastered: Boolean = false,
    val starred: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val lastReviewedAt: Long? = null,
    /** Inbox entry id when the note came in through sync; guards against importing it twice. */
    val remoteId: String? = null,
    /**
     * Stable id chosen by whoever sent the note (e.g. "agentic-ai/q01"). A later sync with the same
     * key updates this note in place and keeps its review schedule.
     */
    val noteKey: String? = null,
    /** Reading order inside the deck for the guided walkthrough; null = no particular order. */
    val position: Int? = null,
    /**
     * False while the note waits in the deck's walkthrough ("Seekho"): it is not due and not
     * reviewed until it has been read once. Notes made on the phone start out true.
     */
    @ColumnInfo(defaultValue = "1")
    val introduced: Boolean = true,
    /** Keys ([noteKey]) of other notes worth opening next to this one. */
    @ColumnInfo(defaultValue = "''")
    val related: List<String> = emptyList(),
    /** FSRS memory state, set once the note is reviewed with the smart schedule on. */
    val stability: Double? = null,
    val difficulty: Double? = null,
    /**
     * When a temporary note deletes itself (epoch millis), as set by the server it came from.
     * Null on every other note, and a note with null here is never deleted by the app.
     */
    val expiresAt: Long? = null,
)

/**
 * A deck name that exists on this phone, even with no notes in it yet, so the deck picker can
 * offer every deck: ones made here and ones that arrived through sync.
 */
@Entity(tableName = "decks")
data class Deck(
    @PrimaryKey val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/** DOCUMENT is any other file: PDF, Markdown, text and HTML open in Yaad's viewer, the rest (Word, PowerPoint…) in another app. */
enum class AttachmentType { PHOTO, HANDWRITING, AUDIO, VIDEO, DOCUMENT }

@Entity(
    tableName = "attachments",
    foreignKeys = [ForeignKey(
        entity = Note::class,
        parentColumns = ["id"],
        childColumns = ["noteId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("noteId")],
)
data class Attachment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    /** File name inside filesDir/attachments. */
    val fileName: String,
    val type: AttachmentType,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "review_logs",
    foreignKeys = [ForeignKey(
        entity = Note::class,
        parentColumns = ["id"],
        childColumns = ["noteId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("noteId"), Index("day")],
)
data class ReviewLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val reviewedAt: Long,
    val day: Long,
    val result: ReviewResult,
)

@Entity(tableName = "digests")
data class Digest(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean = true,
)

/** One reminder notification that was shown, and what was tapped on it. */
@Entity(tableName = "notification_log")
data class NotificationLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long?,
    val title: String,
    val detail: String,
    val postedAt: Long,
    /** ReviewResult name when a rating was tapped on the notification. */
    val response: String? = null,
)

/** Notes grouped by subject ("deck"). */
data class DeckSummary(
    val subject: String,
    val total: Int,
    val due: Int,
    val mastered: Int,
    /** Notes still waiting in the walkthrough. */
    val fresh: Int = 0,
)

data class NoteWithAttachments(
    @Embedded val note: Note,
    @Relation(parentColumn = "id", entityColumn = "noteId")
    val attachments: List<Attachment>,
)

class Converters {
    @TypeConverter
    fun keywordsToString(list: List<String>): String = list.joinToString("\n")

    @TypeConverter
    fun stringToKeywords(value: String): List<String> =
        if (value.isEmpty()) emptyList() else value.split("\n")

    @TypeConverter
    fun intervalsToString(list: List<Int>): String = list.joinToString(",")

    @TypeConverter
    fun stringToIntervals(value: String): List<Int> =
        value.split(",").mapNotNull { it.trim().toIntOrNull() }.ifEmpty { Scheduler.DEFAULT_INTERVALS }

    @TypeConverter
    fun typeToString(type: AttachmentType): String = type.name

    @TypeConverter
    fun stringToType(value: String): AttachmentType = AttachmentType.valueOf(value)

    @TypeConverter
    fun resultToString(result: ReviewResult): String = result.name

    @TypeConverter
    fun stringToResult(value: String): ReviewResult = ReviewResult.valueOf(value)
}
