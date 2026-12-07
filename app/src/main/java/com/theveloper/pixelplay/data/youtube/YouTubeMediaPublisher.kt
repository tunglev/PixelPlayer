package com.theveloper.pixelplay.data.youtube

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Singleton
class YouTubeMediaPublisher @Inject constructor(@ApplicationContext private val context: Context) {
    suspend fun findExisting(video: YouTubeVideo, format: YouTubeDownloadFormat): Uri? = withContext(Dispatchers.IO) {
        val collection = when (format) {
            YouTubeDownloadFormat.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            YouTubeDownloadFormat.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val directory = when (format) {
            YouTubeDownloadFormat.AUDIO -> Environment.DIRECTORY_MUSIC
            YouTubeDownloadFormat.VIDEO -> Environment.DIRECTORY_MOVIES
        } + "/PixelPlayer/YouTube/"
        context.contentResolver.query(
            collection, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND " +
                "${MediaStore.MediaColumns.IS_PENDING} = 0 AND ${MediaStore.MediaColumns.SIZE} > 0",
            arrayOf(directory, "${video.id}.${format.extension}"), null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                return@withContext android.content.ContentUris.withAppendedId(collection, cursor.getLong(0))
            }
        }
        null
    }

    /** A pending MediaStore row keeps incomplete files out of the library and other apps. */
    suspend fun publish(file: File, video: YouTubeVideo, format: YouTubeDownloadFormat): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val collection = when (format) {
            YouTubeDownloadFormat.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            YouTubeDownloadFormat.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val directory = when (format) {
            YouTubeDownloadFormat.AUDIO -> Environment.DIRECTORY_MUSIC
            YouTubeDownloadFormat.VIDEO -> Environment.DIRECTORY_MOVIES
        } + "/PixelPlayer/YouTube/"
        // Stable IDs avoid duplicate files when a title changes or a completed job is retried.
        val name = "${video.id}.${format.extension}"
        findExisting(video, format)?.let { return@withContext it }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.TITLE, video.title)
            put(MediaStore.MediaColumns.MIME_TYPE, format.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, directory)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (format == YouTubeDownloadFormat.AUDIO) {
                put(MediaStore.Audio.Media.ARTIST, video.artist)
                put(MediaStore.Audio.Media.ALBUM, "YouTube")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
            }
        }
        val uri = checkNotNull(resolver.insert(collection, values)) { "Could not create the downloaded media file." }
        var complete = false
        try {
            file.inputStream().use { input ->
                checkNotNull(resolver.openOutputStream(uri, "w")) { "Could not open the downloaded media file." }.use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) > 0) {
                "Could not finish saving the downloaded media file."
            }
            complete = true
            uri
        } finally {
            if (!complete) resolver.delete(uri, null, null)
        }
    }
}
