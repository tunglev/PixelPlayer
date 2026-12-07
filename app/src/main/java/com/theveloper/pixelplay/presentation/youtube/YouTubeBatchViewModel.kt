package com.theveloper.pixelplay.presentation.youtube

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.theveloper.pixelplay.data.youtube.YouTubeBatch
import com.theveloper.pixelplay.data.youtube.YouTubeBatchRepository
import com.theveloper.pixelplay.data.youtube.YouTubeBatchWorker
import com.theveloper.pixelplay.data.youtube.YouTubeErrors
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class YouTubeBatchUiState(
    val batch: YouTubeBatch? = null,
    val work: WorkInfo? = null,
    val draft: String = "",
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null
) {
    val active: Boolean get() = work != null && !work.state.isFinished
}

private data class BatchControls(val draft: String = "", val loading: Boolean = true, val busy: Boolean = false, val error: String? = null)

@HiltViewModel
class YouTubeBatchViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val repository: YouTubeBatchRepository
) : ViewModel() {
    private val workManager = WorkManager.getInstance(context)
    private val controls = MutableStateFlow(BatchControls())
    private val jobs = workManager.getWorkInfosForUniqueWorkFlow(YouTubeBatchWorker.WORK_NAME)
        .map { it to true }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList<WorkInfo>() to false)
    val state = combine(repository.batch, jobs, controls) { batch, jobsState, controls ->
        val matching = jobsState.first.filter { it.tags.contains(YouTubeBatchWorker.BATCH_TAG + batch?.id) }
        val work = matching.firstOrNull { !it.state.isFinished }
            ?: matching.firstOrNull { it.id.toString() == batch?.runnerId } ?: matching.lastOrNull()
        YouTubeBatchUiState(batch, work, controls.draft, controls.loading || !jobsState.second, controls.busy,
            controls.error ?: work?.takeIf { it.state == WorkInfo.State.FAILED }?.outputData?.getString(YouTubeBatchWorker.ERROR))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, YouTubeBatchUiState())

    init {
        viewModelScope.launch {
            try {
                val saved = repository.load()
                controls.update { it.copy(loading = false, draft = saved?.items?.joinToString("\n") { it.query }.orEmpty()) }
            } catch (error: Exception) {
                controls.update { it.copy(loading = false, error = YouTubeErrors.describe(error)) }
            }
        }
    }

    fun edit(text: String) { controls.update { it.copy(draft = text, error = null) } }

    fun start() = operation {
        val batch = repository.create(controls.value.draft)
        enqueue(batch.id)
    }

    fun resume() = operation { state.value.batch?.let { enqueue(it.id) } }

    fun retryFailed() = operation {
        state.value.batch?.let {
            if (repository.retryFailed(it.id)) enqueue(it.id)
        }
    }

    fun pause() {
        val current = state.value
        if (current.loading || current.busy) return
        controls.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                current.work?.let { workManager.cancelWorkById(it.id) }
                current.batch?.let { repository.pause(it.id) }
            } catch (error: Exception) {
                controls.update { it.copy(error = YouTubeErrors.describe(error)) }
            } finally {
                controls.update { it.copy(busy = false) }
            }
        }
    }

    private fun operation(block: suspend () -> Unit) {
        if (state.value.active || state.value.loading || controls.value.busy) return
        controls.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                controls.update { it.copy(error = YouTubeErrors.describe(error)) }
            } finally {
                controls.update { it.copy(busy = false) }
            }
        }
    }

    private fun enqueue(batchId: String) {
        workManager.enqueueUniqueWork(YouTubeBatchWorker.WORK_NAME, ExistingWorkPolicy.REPLACE, YouTubeBatchWorker.request(batchId))
    }
}
