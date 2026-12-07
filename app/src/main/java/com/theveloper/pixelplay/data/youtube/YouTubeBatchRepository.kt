package com.theveloper.pixelplay.data.youtube

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Singleton
class YouTubeBatchRepository @Inject constructor(@ApplicationContext context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "youtube-batch/state.json"))
    private val gson = Gson()
    private val mutex = Mutex()
    private val mutableBatch = MutableStateFlow<YouTubeBatch?>(null)
    val batch = mutableBatch.asStateFlow()
    private var loaded = false

    suspend fun load(): YouTubeBatch? = mutex.withLock {
        withContext(Dispatchers.IO) {
            loadOnce()
            mutableBatch.value
        }
    }

    suspend fun create(text: String): YouTubeBatch = mutex.withLock {
        val next = YouTubeBatch.create(text)
        withContext(Dispatchers.IO) {
            loadOnce()
            write(next)
        }
        next
    }

    suspend fun claim(batchId: String, workerId: String): YouTubeBatch? = mutex.withLock {
        withContext(Dispatchers.IO) {
            loadOnce()
            val current = mutableBatch.value?.takeIf { it.id == batchId } ?: return@withContext null
            current.copy(status = YouTubeBatchStatus.RUNNING, runnerId = workerId).also { write(it) }
        }
    }

    suspend fun checkpoint(next: YouTubeBatch, workerId: String): Boolean = mutate(next.id, workerId) {
        next.copy(runnerId = workerId)
    }

    suspend fun pause(batchId: String, workerId: String? = null): Boolean = mutate(batchId, workerId) {
        it.copy(status = if (it.remainingCount == 0) YouTubeBatchStatus.FINISHED else YouTubeBatchStatus.PAUSED, runnerId = null)
    }

    suspend fun retryFailed(batchId: String): Boolean = mutate(batchId) { it.retryFailed() }

    private suspend fun mutate(
        batchId: String,
        workerId: String? = null,
        transform: (YouTubeBatch) -> YouTubeBatch
    ): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            loadOnce()
            val current = mutableBatch.value ?: return@withContext false
            if (current.id != batchId || (workerId != null && current.runnerId != workerId)) return@withContext false
            write(transform(current))
            true
        }
    }

    private fun loadOnce() {
        if (loaded) return
        if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) {
            val value = checkNotNull(gson.fromJson(String(file.readFully(), Charsets.UTF_8), YouTubeBatch::class.java))
            check(value.schemaVersion == 1 && value.id.isNotBlank() && value.items.isNotEmpty() && value.items.size <= YouTubeBatchInput.MAX_ITEMS) {
                "The saved song list is invalid."
            }
            value.items.forEach { YouTubeBatchInput.validateQuery(it.query) }
            mutableBatch.value = value
        }
        loaded = true
    }

    private fun write(value: YouTubeBatch) {
        check(file.baseFile.parentFile!!.let { it.exists() || it.mkdirs() }) { "Could not save the song list." }
        val stream = file.startWrite()
        try {
            stream.write(gson.toJson(value).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
        mutableBatch.value = value
        loaded = true
    }
}
