package com.theveloper.pixelplay.data.youtube

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class YouTubeBatchRepositoryTest {
    private val application = ApplicationProvider.getApplicationContext<Context>()
    private val directory = File(application.cacheDir, "batch-test-${UUID.randomUUID()}").apply { mkdirs() }
    private val context = object : ContextWrapper(application) {
        override fun getNoBackupFilesDir(): File = directory
    }

    @After fun cleanup() { directory.deleteRecursively() }

    @Test fun progressSurvivesRepositoryRecreation() = runBlocking {
        val repository = YouTubeBatchRepository(context)
        val batch = repository.create("  Exact phrase  \nAnother phrase")
        val claimed = repository.claim(batch.id, "worker-one")!!
        val next = claimed.copy(items = listOf(
            claimed.items[0].copy(phase = YouTubeBatchPhase.SAVED, uri = "content://saved"), claimed.items[1]))
        assertTrue(repository.checkpoint(next, "worker-one"))
        assertEquals(next, YouTubeBatchRepository(context).load())
    }

    @Test fun anOldWorkerCannotOverwriteAResumedOrNewList() = runBlocking {
        val repository = YouTubeBatchRepository(context)
        val first = repository.create("First list")
        val stale = repository.claim(first.id, "old-worker")!!
        repository.pause(first.id)
        val current = repository.claim(first.id, "new-worker")!!
        assertFalse(repository.checkpoint(stale, "old-worker"))
        assertFalse(repository.pause(first.id, "old-worker"))
        assertEquals(current, repository.load())
        val replacement = repository.create("Replacement list")
        assertFalse(repository.checkpoint(current, "new-worker"))
        assertEquals(replacement, repository.load())
    }
}
