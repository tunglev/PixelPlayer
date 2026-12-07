package com.theveloper.pixelplay.data.youtube

import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

object YouTubeBatchInput {
    const val MAX_ITEMS = 500
    const val MAX_QUERY_LENGTH = 500

    fun validateQuery(query: String) {
        require(query.isNotBlank()) { "Enter a song search phrase." }
        require(query.length <= MAX_QUERY_LENGTH) { "Each search phrase can contain up to $MAX_QUERY_LENGTH characters." }
        require(query.none { it.isISOControl() && it != '\t' }) { "A search phrase contains an unsupported control character." }
    }

    fun parse(text: String): List<String> {
        val queries = mutableListOf<String>()
        text.lineSequence().forEachIndexed { index, line ->
            if (line.isNotBlank()) {
                try {
                    validateQuery(line)
                } catch (error: IllegalArgumentException) {
                    throw IllegalArgumentException("Line ${index + 1}: ${error.message}")
                }
                require(queries.size < MAX_ITEMS) { "A list can contain up to $MAX_ITEMS songs." }
                // Preserve the phrase, punctuation, spacing, case and repeated lines verbatim.
                queries.add(line)
            }
        }
        require(queries.isNotEmpty()) { "Enter at least one song, one search phrase per line." }
        return queries
    }
}

enum class YouTubeBatchPhase {
    QUEUED, SEARCHING, DOWNLOADING, SAVING, SAVED, FAILED;
    val isFinished: Boolean get() = this == SAVED || this == FAILED
}

enum class YouTubeBatchStatus { READY, RUNNING, PAUSED, FINISHED }

data class YouTubeBatchItem(
    val query: String,
    val phase: YouTubeBatchPhase = YouTubeBatchPhase.QUEUED,
    val video: YouTubeVideo? = null,
    val uri: String? = null,
    val error: String? = null,
    val reused: Boolean = false
)

data class YouTubeBatch(
    val id: String,
    val items: List<YouTubeBatchItem>,
    val status: YouTubeBatchStatus = YouTubeBatchStatus.READY,
    val runnerId: String? = null,
    val schemaVersion: Int = 1
) {
    val savedCount: Int get() = items.count { it.phase == YouTubeBatchPhase.SAVED }
    val failedCount: Int get() = items.count { it.phase == YouTubeBatchPhase.FAILED }
    val remainingCount: Int get() = items.count { !it.phase.isFinished }

    fun retryFailed(): YouTubeBatch = copy(
        status = YouTubeBatchStatus.READY,
        runnerId = null,
        items = items.map { if (it.phase == YouTubeBatchPhase.FAILED) YouTubeBatchItem(it.query) else it }
    )

    companion object {
        fun create(text: String) = YouTubeBatch(UUID.randomUUID().toString(), YouTubeBatchInput.parse(text).map { YouTubeBatchItem(it) })
    }
}

data class YouTubeBatchSavedAudio(val uri: String, val reused: Boolean = false)

/** Sequential, checkpointed policy. A failed first result never changes the selected video. */
object YouTubeBatchProcessor {
    suspend fun run(
        initial: YouTubeBatch,
        resolveFirst: suspend (String) -> YouTubeVideo,
        saveAudio: suspend (Int, YouTubeVideo, suspend () -> Unit) -> YouTubeBatchSavedAudio,
        checkpoint: suspend (YouTubeBatch) -> Unit,
        describeError: (Throwable) -> String = { it.message?.take(600) ?: "This song could not be downloaded." }
    ): YouTubeBatch {
        var batch = initial.copy(status = YouTubeBatchStatus.RUNNING)
        suspend fun update(index: Int, item: YouTubeBatchItem) {
            currentCoroutineContext().ensureActive()
            batch = batch.copy(items = batch.items.mapIndexed { i, previous -> if (i == index) item else previous })
            checkpoint(batch)
        }

        for (index in batch.items.indices) {
            currentCoroutineContext().ensureActive()
            var item = batch.items[index]
            if (item.phase.isFinished) continue
            var video = item.video
            if (video == null) {
                item = item.copy(phase = YouTubeBatchPhase.SEARCHING, error = null)
                update(index, item)
                video = try {
                    resolveFirst(item.query)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    update(index, item.copy(phase = YouTubeBatchPhase.FAILED, error = describeError(error)))
                    continue
                }
                currentCoroutineContext().ensureActive()
            }
            item = item.copy(phase = YouTubeBatchPhase.DOWNLOADING, video = video, error = null)
            update(index, item)
            val saved = try {
                saveAudio(index, video) {
                    item = item.copy(phase = YouTubeBatchPhase.SAVING)
                    update(index, item)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                update(index, item.copy(phase = YouTubeBatchPhase.FAILED, error = describeError(error)))
                continue
            }
            update(index, item.copy(phase = YouTubeBatchPhase.SAVED, uri = saved.uri, reused = saved.reused))
        }
        batch = batch.copy(status = YouTubeBatchStatus.FINISHED)
        checkpoint(batch)
        return batch
    }
}
