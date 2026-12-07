package com.theveloper.pixelplay.data.youtube

import android.content.Context
import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Uses a synthetic, locally generated AAC fixture; no YouTube connection is needed. */
@RunWith(AndroidJUnit4::class)
class YouTubeMediaPublisherTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val publisher = YouTubeMediaPublisher(context)
    private val created = mutableSetOf<Uri>()
    private val video = YouTubeVideo("TestAudio01", "Synthetic test tone", "PixelPlayer tests", 12)

    @After fun cleanup() {
        created.forEach { context.contentResolver.delete(it, null, null) }
        File(context.cacheDir, "youtube-test.m4a").delete()
    }

    @Test fun publishesPlayableAudioAndReusesTheExistingFile() = runBlocking {
        val file = File(context.cacheDir, "youtube-test.m4a")
        InstrumentationRegistry.getInstrumentation().context.assets.open("youtube-test.m4a").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        val first = publisher.publish(file, video, YouTubeDownloadFormat.AUDIO)
        created.add(first)
        val second = publisher.publish(file, video.copy(title = "Changed title"), YouTubeDownloadFormat.AUDIO)
        assertEquals(first, second)
        context.contentResolver.openInputStream(first).use { input ->
            assertNotNull(input)
            assertEquals(file.length(), input!!.readBytes().size.toLong())
        }
        context.contentResolver.query(first, arrayOf(MediaStore.MediaColumns.IS_PENDING, MediaStore.MediaColumns.MIME_TYPE), null, null, null)!!.use {
            assertTrue(it.moveToFirst())
            assertEquals(0, it.getInt(0))
            assertEquals("audio/mp4", it.getString(1))
        }
    }

    @Test fun aCopyFailureRemovesThePendingMediaStoreRow() = runBlocking {
        val failedVideo = video.copy(id = "TestError01")
        var failed = false
        try {
            publisher.publish(File(context.cacheDir, "nonexistent-youtube-fixture.m4a"), failedVideo, YouTubeDownloadFormat.AUDIO)
        } catch (_: java.io.FileNotFoundException) {
            failed = true
        }
        assertTrue(failed)
        context.contentResolver.query(
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            arrayOf(MediaStore.MediaColumns._ID), Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DISPLAY_NAME} = ?")
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("TestError01.m4a"))
            }, null
        )!!.use { assertEquals(0, it.count) }
    }
}
