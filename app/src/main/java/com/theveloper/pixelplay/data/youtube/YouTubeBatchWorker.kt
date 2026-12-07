package com.theveloper.pixelplay.data.youtube

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.theveloper.pixelplay.MainActivity
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.worker.SyncManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import timber.log.Timber

@HiltWorker
class YouTubeBatchWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val repository: YouTubeBatchRepository,
    private val engine: YouTubeEngine,
    private val publisher: YouTubeMediaPublisher,
    private val syncManager: SyncManager
) : CoroutineWorker(context, parameters) {
    override suspend fun getForegroundInfo(): ForegroundInfo = notification(repository.load(), -1)

    override suspend fun doWork(): Result {
        val batchId = inputData.getString(BATCH_ID) ?: return Result.failure()
        val workerId = id.toString()
        try {
            val initial = repository.load()?.takeIf { it.id == batchId } ?: return Result.failure()
            setForeground(notification(initial, -1))
            val claimed = repository.claim(batchId, workerId) ?: return Result.failure()
            YouTubeBatchProcessor.run(
                initial = claimed,
                resolveFirst = { phrase -> engine.searchFirst(phrase, "$workerId-search") },
                saveAudio = { index, video, onSaving ->
                    val directory = File(applicationContext.noBackupFilesDir, "youtube-batch/staging/$batchId/$workerId/$index")
                    try {
                        val existing = publisher.findExisting(video, YouTubeDownloadFormat.AUDIO)
                        if (existing != null) {
                            onSaving()
                            syncManager.incrementalSync()
                            YouTubeBatchSavedAudio(existing.toString(), reused = true)
                        } else {
                            var lastUpdate = 0L
                            val file = engine.download(video, YouTubeDownloadFormat.AUDIO, directory, "$workerId-$index") { value ->
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastUpdate >= 1000) {
                                    lastUpdate = now
                                    val percent = if (value.isFinite() && value >= 0) value.toInt().coerceIn(0, 99) else -1
                                    setProgressAsync(workDataOf(PROGRESS_INDEX to index, PROGRESS_PERCENT to percent))
                                    setForegroundAsync(notification(repository.batch.value, percent))
                                }
                            }
                            onSaving()
                            val uri = publisher.publish(file, video, YouTubeDownloadFormat.AUDIO)
                            syncManager.incrementalSync()
                            YouTubeBatchSavedAudio(uri.toString())
                        }
                    } finally {
                        withContext(NonCancellable + Dispatchers.IO) { directory.deleteRecursively() }
                    }
                },
                checkpoint = { next ->
                    if (!repository.checkpoint(next, workerId)) throw CancellationException("The song list was replaced or paused.")
                    val index = next.items.indexOfFirst { !it.phase.isFinished }
                    setProgress(workDataOf(PROGRESS_INDEX to index, PROGRESS_PERCENT to -1))
                    setForeground(notification(next, -1))
                },
                describeError = YouTubeErrors::describe
            )
            return Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.e(error, "Song-list download stopped")
            return Result.failure(workDataOf(ERROR to YouTubeErrors.describe(error)))
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    repository.pause(batchId, workerId)
                } catch (error: Exception) {
                    Timber.e(error, "Could not checkpoint the paused song list")
                }
            }
        }
    }

    private fun notification(batch: YouTubeBatch?, itemPercent: Int): ForegroundInfo {
        val context = applicationContext
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.youtube_batch_title), NotificationManager.IMPORTANCE_LOW)
        )
        val index = batch?.items?.indexOfFirst { !it.phase.isFinished } ?: -1
        val done = (batch?.savedCount ?: 0) + (batch?.failedCount ?: 0)
        val total = batch?.items?.size ?: 1
        val progress = ((done + itemPercent.coerceAtLeast(0) / 100f) * 100 / total).toInt().coerceIn(0, 100)
        val title = if (index >= 0) context.getString(R.string.youtube_batch_notification, index + 1, total)
            else context.getString(R.string.youtube_batch_title)
        val openApp = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(batch?.items?.getOrNull(index)?.query ?: context.getString(R.string.youtube_batch_finishing))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, false)
            .addAction(0, context.getString(R.string.youtube_batch_pause), WorkManager.getInstance(context).createCancelPendingIntent(id))
            .build()
        return ForegroundInfo(id.hashCode() and 0x7fffffff, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val WORK_NAME = "youtube-song-list"
        const val BATCH_TAG = "youtube-batch:"
        const val BATCH_ID = "youtube_batch_id"
        const val PROGRESS_INDEX = "youtube_batch_index"
        const val PROGRESS_PERCENT = "youtube_batch_percent"
        const val ERROR = "youtube_batch_error"
        private const val CHANNEL = "youtube-batch-downloads"

        fun request(batchId: String) = OneTimeWorkRequestBuilder<YouTubeBatchWorker>()
            .setInputData(workDataOf(BATCH_ID to batchId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresStorageNotLow(true).build())
            .addTag(BATCH_TAG + batchId)
            .build()
    }
}
