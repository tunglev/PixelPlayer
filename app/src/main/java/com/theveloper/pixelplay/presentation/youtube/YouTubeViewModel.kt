package com.theveloper.pixelplay.presentation.youtube

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.theveloper.pixelplay.data.youtube.YouTubeDownloadFormat
import com.theveloper.pixelplay.data.youtube.YouTubeDownloadWorker
import com.theveloper.pixelplay.data.youtube.YouTubeEngine
import com.theveloper.pixelplay.data.youtube.YouTubeErrors
import com.theveloper.pixelplay.data.youtube.YouTubeVideo
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class YouTubeUiState(
    val searching: Boolean = false,
    val updating: Boolean = false,
    val searched: Boolean = false,
    val videos: List<YouTubeVideo> = emptyList(),
    val error: String? = null,
    val updatedVersion: String? = null
)

data class YouTubeDownload(val video: YouTubeVideo, val format: YouTubeDownloadFormat, val work: WorkInfo)

@HiltViewModel
class YouTubeViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val engine: YouTubeEngine
) : ViewModel() {
    private val workManager = WorkManager.getInstance(context)
    private val mutableState = MutableStateFlow(YouTubeUiState())
    val state = mutableState.asStateFlow()
    private var searchJob: Job? = null

    val downloads = workManager.getWorkInfosByTagFlow(YouTubeDownloadWorker.TAG).map { infos ->
        infos.mapNotNull { info ->
            fun tag(prefix: String) = info.tags.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)
            val id = tag(YouTubeDownloadWorker.ID_TAG) ?: return@mapNotNull null
            val format = YouTubeDownloadFormat.entries.find { it.name == tag(YouTubeDownloadWorker.FORMAT_TAG) }
                ?: return@mapNotNull null
            YouTubeDownload(
                YouTubeVideo(id, tag(YouTubeDownloadWorker.TITLE_TAG) ?: id, tag(YouTubeDownloadWorker.ARTIST_TAG) ?: "YouTube",
                    tag(YouTubeDownloadWorker.DURATION_TAG)?.toLongOrNull() ?: 0),
                format, info
            )
        }.sortedWith(compareBy<YouTubeDownload> { it.work.state.isFinished }.thenBy { it.video.title })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun search(input: String) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            mutableState.update { it.copy(searching = true, searched = true, error = null, videos = emptyList(), updatedVersion = null) }
            try {
                val results = engine.search(input)
                mutableState.update { it.copy(searching = false, videos = results) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(searching = false, error = YouTubeErrors.describe(error)) }
            }
        }
    }

    fun download(video: YouTubeVideo, format: YouTubeDownloadFormat) {
        workManager.enqueueUniqueWork(
            YouTubeDownloadWorker.uniqueName(video, format), ExistingWorkPolicy.KEEP,
            YouTubeDownloadWorker.request(video, format)
        )
    }

    fun cancel(item: YouTubeDownload) { workManager.cancelWorkById(item.work.id) }

    fun updateDownloader() {
        if (state.value.updating) return
        viewModelScope.launch {
            mutableState.update { it.copy(updating = true, error = null, updatedVersion = null) }
            try {
                val version = engine.update()
                mutableState.update { it.copy(updating = false, updatedVersion = version) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(updating = false, error = YouTubeErrors.describe(error)) }
            }
        }
    }
}
