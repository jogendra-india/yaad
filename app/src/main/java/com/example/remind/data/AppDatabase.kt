package com.example.remind.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverters
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Transaction
    @Query("SELECT * FROM notes WHERE mastered = 0 AND introduced = 1 AND nextDueDay <= :today ORDER BY nextDueDay, createdAt")
    fun observeDue(today: Long): Flow<List<NoteWithAttachments>>

    @Transaction
    @Query("SELECT * FROM notes WHERE mastered = 0 AND introduced = 1 AND nextDueDay > :today ORDER BY nextDueDay, createdAt LIMIT 30")
    fun observeUpcoming(today: Long): Flow<List<NoteWithAttachments>>

    @Transaction
    @Query("SELECT * FROM notes ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<NoteWithAttachments>>

    @Transaction
    @Query("SELECT * FROM notes WHERE id = :id")
    fun observe(id: Long): Flow<NoteWithAttachments?>

    @Transaction
    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun get(id: Long): NoteWithAttachments?

    @Query("SELECT id FROM notes WHERE mastered = 0 AND introduced = 1 AND nextDueDay <= :today ORDER BY nextDueDay, createdAt")
    suspend fun dueIds(today: Long): List<Long>

    @Query("SELECT title FROM notes WHERE mastered = 0 AND introduced = 1 AND nextDueDay <= :today ORDER BY nextDueDay, createdAt")
    suspend fun dueTitles(today: Long): List<String>

    @Query("SELECT * FROM notes WHERE mastered = 0 AND introduced = 1 AND nextDueDay <= :today ORDER BY nextDueDay, createdAt")
    suspend fun dueNotes(today: Long): List<Note>

    /** Every deck: the ones registered in `decks` (made here or synced) and any used by a note. */
    @Query(
        """SELECT name AS deck FROM decks WHERE name != ''
        UNION SELECT subject AS deck FROM notes WHERE subject != ''
        ORDER BY deck COLLATE NOCASE"""
    )
    fun observeSubjects(): Flow<List<String>>

    @Query(
        """SELECT subject, COUNT(*) AS total,
        SUM(CASE WHEN mastered = 0 AND introduced = 1 AND nextDueDay <= :today THEN 1 ELSE 0 END) AS due,
        SUM(CASE WHEN mastered = 1 THEN 1 ELSE 0 END) AS mastered,
        SUM(CASE WHEN introduced = 0 THEN 1 ELSE 0 END) AS fresh
        FROM notes GROUP BY subject ORDER BY subject = '', subject COLLATE NOCASE"""
    )
    fun observeDecks(today: Long): Flow<List<DeckSummary>>

    @Query("SELECT COUNT(*) FROM notes WHERE starred = 1")
    fun observeStarredCount(): Flow<Int>

    @Query("SELECT id FROM notes WHERE subject = :subject ORDER BY position IS NULL, position, createdAt")
    suspend fun idsInDeck(subject: String): List<Long>

    @Query("SELECT * FROM notes WHERE subject = :subject ORDER BY position IS NULL, position, createdAt")
    suspend fun notesInDeck(subject: String): List<Note>

    /** The deck's walkthrough: notes not read yet, in reading order. */
    @Transaction
    @Query("SELECT * FROM notes WHERE subject = :subject AND introduced = 0 ORDER BY position IS NULL, position, createdAt")
    suspend fun freshInDeck(subject: String): List<NoteWithAttachments>

    @Query("UPDATE notes SET introduced = 1, stage = 0, mastered = 0, nextDueDay = :nextDueDay WHERE id = :id")
    suspend fun introduce(id: Long, nextDueDay: Long)

    @Query("SELECT * FROM notes WHERE noteKey = :key LIMIT 1")
    suspend fun byKey(key: String): Note?

    @Query("SELECT * FROM notes WHERE noteKey IS NULL AND subject = :subject COLLATE NOCASE")
    suspend fun keylessInDeck(subject: String): List<Note>

    @Query("SELECT * FROM notes WHERE noteKey IN (:keys)")
    suspend fun byKeys(keys: List<String>): List<Note>

    @Query("SELECT id FROM notes WHERE starred = 1 ORDER BY createdAt")
    suspend fun starredIds(): List<Long>

    @Query("UPDATE notes SET starred = :starred WHERE id = :id")
    suspend fun setStarred(id: Long, starred: Boolean)

    @Query("SELECT * FROM notes")
    suspend fun allNotes(): List<Note>

    @Query("SELECT remoteId FROM notes WHERE remoteId IN (:remoteIds)")
    suspend fun existingRemoteIds(remoteIds: List<String>): List<String>

    @Insert
    suspend fun insert(note: Note): Long

    @Update
    suspend fun update(note: Note)

    @Delete
    suspend fun delete(note: Note)

    /** Temporary notes whose time is up. Notes without an expiry never match. */
    @Transaction
    @Query("SELECT * FROM notes WHERE expiresAt IS NOT NULL AND expiresAt <= :now")
    suspend fun expired(now: Long): List<NoteWithAttachments>

    /** When the next temporary note runs out; null when there is none. */
    @Query("SELECT MIN(expiresAt) FROM notes")
    suspend fun nextExpiry(): Long?

    @Query("DELETE FROM notes")
    suspend fun deleteAll()
}

@Dao
interface AttachmentDao {
    @Insert
    suspend fun insert(attachment: Attachment): Long

    @Delete
    suspend fun delete(attachment: Attachment)

    @Query("SELECT * FROM attachments")
    suspend fun all(): List<Attachment>

    @Query("SELECT * FROM attachments WHERE noteId = :noteId")
    suspend fun forNote(noteId: Long): List<Attachment>
}

@Dao
interface DeckDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(deck: Deck)

    @Query("SELECT * FROM decks")
    suspend fun all(): List<Deck>

    @Query("DELETE FROM decks")
    suspend fun deleteAll()
}

@Dao
interface ReviewLogDao {
    @Insert
    suspend fun insert(log: ReviewLog): Long

    @Query("SELECT DISTINCT day FROM review_logs")
    fun observeDays(): Flow<List<Long>>

    @Query("SELECT * FROM review_logs WHERE noteId = :noteId ORDER BY reviewedAt DESC")
    fun observeForNote(noteId: Long): Flow<List<ReviewLog>>

    @Query("SELECT * FROM review_logs")
    suspend fun all(): List<ReviewLog>
}

@Dao
interface DigestDao {
    @Query("SELECT * FROM digests ORDER BY hour, minute")
    fun observeAll(): Flow<List<Digest>>

    @Query("SELECT * FROM digests")
    suspend fun all(): List<Digest>

    @Query("SELECT * FROM digests WHERE id = :id")
    suspend fun get(id: Long): Digest?

    @Insert
    suspend fun insert(digest: Digest): Long

    @Update
    suspend fun update(digest: Digest)

    @Delete
    suspend fun delete(digest: Digest)

    @Query("DELETE FROM digests")
    suspend fun deleteAll()
}

@Dao
interface NotificationLogDao {
    @Insert
    suspend fun insert(log: NotificationLog): Long

    @Query("SELECT * FROM notification_log ORDER BY postedAt DESC LIMIT 500")
    fun observeAll(): Flow<List<NotificationLog>>

    @Query("UPDATE notification_log SET response = :response WHERE id = (SELECT MAX(id) FROM notification_log WHERE noteId = :noteId)")
    suspend fun setResponse(noteId: Long, response: String)

    @Query("DELETE FROM notification_log WHERE postedAt < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("DELETE FROM notification_log")
    suspend fun deleteAll()
}

/** v2 adds the notification history table. */
private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `notification_log` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `noteId` INTEGER, `title` TEXT NOT NULL, " +
                "`detail` TEXT NOT NULL, `postedAt` INTEGER NOT NULL, `response` TEXT)"
        )
    }
}

/** v3 records which inbox entry a synced note came from. */
private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `remoteId` TEXT")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_notes_remoteId` ON `notes` (`remoteId`)")
    }
}

/**
 * v4: note key, walkthrough position and state, related keys, FSRS memory state, and a decks
 * table (filled from the decks notes already use).
 */
private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `noteKey` TEXT")
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `position` INTEGER")
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `introduced` INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `related` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `stability` REAL")
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `difficulty` REAL")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_notes_noteKey` ON `notes` (`noteKey`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `decks` (`name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`name`))"
        )
        db.execSQL(
            "INSERT OR IGNORE INTO `decks` (`name`, `createdAt`) " +
                "SELECT `subject`, MIN(`createdAt`) FROM `notes` WHERE `subject` != '' GROUP BY `subject`"
        )
    }
}

/** v5: when a temporary note deletes itself. Notes already on the phone get null: never. */
private val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `notes` ADD COLUMN `expiresAt` INTEGER")
    }
}

@Database(
    entities = [Note::class, Attachment::class, ReviewLog::class, Digest::class, NotificationLog::class, Deck::class],
    version = 5,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun notes(): NoteDao
    abstract fun attachments(): AttachmentDao
    abstract fun reviewLogs(): ReviewLogDao
    abstract fun digests(): DigestDao
    abstract fun notificationLogs(): NotificationLogDao
    abstract fun decks(): DeckDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "remind.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
    }
}
