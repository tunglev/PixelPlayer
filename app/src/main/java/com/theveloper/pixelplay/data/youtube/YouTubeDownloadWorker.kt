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
import kotlinx.coroutines.withContext
import timber.log.Timber

@HiltWorker
class YouTubeDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val engine: YouTubeEngine,
    private val publisher: YouTubeMediaPublisher,
    private val syncManager: SyncManager
) : CoroutineWorker(context, parameters) {
    override suspend fun getForegroundInfo(): ForegroundInfo = notification(-1)

    override suspend fun doWork(): Result {
        val videoId = inputData.getString(VIDEO_ID).orEmpty()
        val format = inputData.getString(FORMAT)?.let { value -> YouTubeDownloadFormat.entries.find { it.name == value } }
        if (!YouTubeInput.isVideoId(videoId) || format == null) {
            return Result.failure(workDataOf(ERROR to "Invalid download request."))
        }
        val video = YouTubeVideo(
            videoId,
            inputData.getString(TITLE) ?: videoId,
            inputData.getString(ARTIST) ?: "YouTube",
            inputData.getLong(DURATION, 0)
        )
        val directory = File(applicationContext.noBackupFilesDir, "youtube-downloads/$id")
        return try {
            setForeground(notification(-1))
            setProgress(workDataOf(PROGRESS to -1))
            var lastUpdate = 0L
            val file = engine.download(video, format, directory, id.toString()) { value ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastUpdate >= 1000) {
                    lastUpdate = now
                    val percent = if (value.isFinite() && value >= 0) value.toInt().coerceIn(0, 99) else -1
                    setProgressAsync(workDataOf(PROGRESS to percent))
                    setForegroundAsync(notification(percent))
                }
            }
            setProgress(workDataOf(PROGRESS to 99))
            val uri = publisher.publish(file, video, format)
            // MediaStore's completed row is now available to the existing library scanner.
            if (format == YouTubeDownloadFormat.AUDIO) syncManager.incrementalSync()
            Result.success(workDataOf(OUTPUT_URI to uri.toString()))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.e(error, "YouTube download failed")
            Result.failure(workDataOf(ERROR to YouTubeErrors.describe(error)))
        } finally {
            // runInterruptible in the engine terminates the native process before cleanup.
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { directory.deleteRecursively() }
        }
    }

    private fun notification(progress: Int): ForegroundInfo {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.youtube_download_channel), NotificationManager.IMPORTANCE_LOW))
        val openApp = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(inputData.getString(TITLE) ?: context.getString(R.string.youtube_title))
            .setContentText(context.getString(R.string.youtube_downloading))
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress.coerceAtLeast(0), progress < 0)
            .addAction(0, context.getString(R.string.youtube_cancel), WorkManager.getInstance(context).createCancelPendingIntent(id))
            .build()
        return ForegroundInfo(id.hashCode() and 0x7fffffff, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        private const val CHANNEL = "youtube-downloads"
        const val TAG = "youtube-download"
        const val VIDEO_ID = "youtube_video_id"
        const val TITLE = "youtube_title"
        const val ARTIST = "youtube_artist"
        const val DURATION = "youtube_duration"
        const val FORMAT = "youtube_format"
        const val PROGRESS = "youtube_progress"
        const val ERROR = "youtube_error"
        const val OUTPUT_URI = "youtube_output_uri"
        const val ID_TAG = "youtube-id:"
        const val TITLE_TAG = "youtube-title:"
        const val ARTIST_TAG = "youtube-artist:"
        const val FORMAT_TAG = "youtube-format:"
        const val DURATION_TAG = "youtube-duration:"

        fun uniqueName(video: YouTubeVideo, format: YouTubeDownloadFormat) = "youtube-${video.id}-${format.name}"

        fun request(video: YouTubeVideo, format: YouTubeDownloadFormat) = OneTimeWorkRequestBuilder<YouTubeDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresStorageNotLow(true).build())
            .setInputData(workDataOf(
                VIDEO_ID to video.id, TITLE to video.title.take(500), ARTIST to video.artist.take(300),
                DURATION to video.durationSeconds, FORMAT to format.name
            ))
            // WorkInfo does not expose inputData. Tags retain display/retry metadata across restarts.
            .addTag(TAG)
            .addTag(ID_TAG + video.id)
            .addTag(TITLE_TAG + video.title.take(500))
            .addTag(ARTIST_TAG + video.artist.take(300))
            .addTag(FORMAT_TAG + format.name)
            .addTag(DURATION_TAG + video.durationSeconds)
            .build()
    }
}

object YouTubeErrors {
    fun describe(error: Throwable): String {
        val detail = error.message.orEmpty().takeLast(3000)
        return when {
            detail.contains("sign in", true) || detail.contains("confirm you're not a bot", true) ->
                "YouTube requires sign-in for this video or network. Try another public video or network."
            detail.contains("requested format", true) -> "This format is unavailable. Update the downloader and try again."
            detail.contains("No space", true) || detail.contains("ENOSPC", true) -> "Not enough storage. Free some space and retry."
            detail.contains("live", true) && detail.contains("filter", true) -> "Live streams and upcoming premieres cannot be downloaded."
            else -> detail.lineSequence().lastOrNull { it.isNotBlank() }?.take(600)
                ?: "Download failed. Check your connection, update the downloader, and retry."
        }
    }
}
