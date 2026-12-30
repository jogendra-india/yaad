package com.example.remind

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.remind.data.AppDatabase
import com.example.remind.data.AttachmentStore
import com.example.remind.data.AttachmentType
import com.example.remind.data.DraftAttachment
import com.example.remind.data.Repository
import com.example.remind.data.SyncedNote
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Temporary notes against a real Room database (in memory). Run it on an emulator, not on a phone
 * with your notes: the test run installs and removes the app.
 */
@RunWith(AndroidJUnit4::class)
class TemporaryNotesTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private val store = AttachmentStore(context)
    private val repo = Repository(context, db, store)
    private val now = 1_800_000_000_000L

    @After
    fun close() = db.close()

    private suspend fun sync(id: String, expiresAt: Long?, key: String? = null): String {
        val file = store.newFile("txt").apply { writeText(id) }
        repo.saveSyncedNote(
            SyncedNote(
                remoteId = id, title = id, body = "", subject = "Temporary", keywords = emptyList(), createdAt = 0,
                noteKey = key, position = null, related = emptyList(),
                attachments = listOf(DraftAttachment(file.name, AttachmentType.DOCUMENT)), expiresAt = expiresAt,
            )
        )
        return file.name
    }

    private suspend fun titles() = db.notes().allNotes().map { it.title }

    @Test
    fun onlyTemporaryNotesPastTheirTimeAreDeleted() = runBlocking {
        val gone = sync("gone", now)
        val later = sync("later", now + 1)
        val ordinary = sync("ordinary", null)

        repo.deleteExpired(now)
        assertEquals(listOf("later", "ordinary"), titles())
        assertFalse(store.file(gone).exists())
        assertTrue(store.file(later).exists())
        assertEquals(now + 1, db.notes().nextExpiry())

        repo.deleteExpired(Long.MAX_VALUE)
        assertEquals(listOf("ordinary"), titles())
        assertTrue(store.file(ordinary).exists())
        store.delete(ordinary)
    }

    @Test
    fun aSyncNeverMakesAnOrdinaryNoteTemporary() = runBlocking {
        sync("first", null, key = "k/1")
        val file = sync("second", now, key = "k/1")

        repo.deleteExpired(Long.MAX_VALUE)
        assertEquals(listOf("second"), titles())
        store.delete(file)
    }
}
