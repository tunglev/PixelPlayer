package com.theveloper.pixelplay.data.youtube

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class YouTubeEngine @Inject constructor(@ApplicationContext private val context: Context) {
    // Serialize native processes and updates so an update cannot replace a running extractor.
    private val mutex = Mutex()

    private fun initialize() {
        YoutubeDL.getInstance().init(context)
        FFmpeg.getInstance().init(context)
    }

    suspend fun search(input: String): List<YouTubeVideo> {
        val request = YouTubeRequests.search(input)
        return mutex.withLock {
            runInterruptible(Dispatchers.IO) {
                initialize()
                YouTubeSearchParser.parse(YoutubeDL.getInstance().execute(request, "youtube-search", null).out)
            }
        }
    }

    suspend fun searchFirst(phrase: String, processId: String): YouTubeVideo {
        val request = YouTubeRequests.firstSearch(phrase)
        return mutex.withLock {
            runInterruptible(Dispatchers.IO) {
                initialize()
                YouTubeSearchParser.first(YoutubeDL.getInstance().execute(request, processId, null).out)
            }
        }
    }

    suspend fun download(
        video: YouTubeVideo,
        format: YouTubeDownloadFormat,
        directory: File,
        processId: String,
        onProgress: (Float) -> Unit
    ): File = mutex.withLock {
        runInterruptible(Dispatchers.IO) {
            initialize()
            check(directory.exists() || directory.mkdirs()) { "Could not create the download directory." }
            YoutubeDL.getInstance().execute(
                YouTubeRequests.download(video, format, directory),
                processId,
                { progress, _, _ -> onProgress(progress) }
            )
            File(directory, "media.${format.extension}").also {
                check(it.isFile && it.length() > 0) { "The downloader did not produce a ${format.extension.uppercase()} file." }
            }
        }
    }

    suspend fun update(): String = mutex.withLock {
        runInterruptible(Dispatchers.IO) {
            initialize()
            YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.NIGHTLY)
            YoutubeDL.getInstance().versionName(context).orEmpty()
        }
    }
}
