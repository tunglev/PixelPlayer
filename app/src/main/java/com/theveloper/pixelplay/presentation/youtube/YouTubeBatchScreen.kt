package com.theveloper.pixelplay.presentation.youtube

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.youtube.YouTubeBatchItem
import com.theveloper.pixelplay.data.youtube.YouTubeBatchPhase
import com.theveloper.pixelplay.data.youtube.YouTubeBatchWorker

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeBatchScreen(
    paddingValues: PaddingValues,
    onBack: () -> Unit,
    onLibrary: () -> Unit,
    viewModel: YouTubeBatchViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val batch = state.batch
    val count = remember(state.draft) { state.draft.lineSequence().count { it.isNotBlank() } }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.youtube_batch_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.youtube_back))
                }
            },
            actions = { TextButton(onClick = onLibrary) { Text(stringResource(R.string.youtube_batch_library)) } }
        )
    }) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp,
                bottom = paddingValues.calculateBottomPadding() + 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Text(stringResource(R.string.youtube_batch_help), style = MaterialTheme.typography.bodyMedium) }
            if (state.loading || state.busy) {
                item { CircularProgressIndicator(Modifier.size(24.dp)) }
            }
            state.error?.let { error -> item { Text(error, color = MaterialTheme.colorScheme.error) } }
            if (batch != null) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val status = when {
                                state.active && state.work?.state == WorkInfo.State.RUNNING -> R.string.youtube_batch_running
                                state.active -> R.string.youtube_batch_waiting
                                batch.remainingCount == 0 -> R.string.youtube_batch_finished
                                else -> R.string.youtube_batch_paused
                            }
                            Text(stringResource(status), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.youtube_batch_summary, batch.savedCount, batch.failedCount, batch.remainingCount))
                            LinearProgressIndicator(
                                progress = { (batch.savedCount + batch.failedCount).toFloat() / batch.items.size },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (state.active) {
                                batch.items.firstOrNull { !it.phase.isFinished }?.let {
                                    Text(it.query, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(onClick = viewModel::pause, enabled = !state.busy) {
                                    Text(stringResource(R.string.youtube_batch_pause))
                                }
                            } else if (!state.loading) {
                                if (batch.remainingCount > 0) {
                                    Button(onClick = viewModel::resume, enabled = !state.busy) {
                                        Text(stringResource(R.string.youtube_batch_resume))
                                    }
                                }
                                if (batch.failedCount > 0) {
                                    TextButton(onClick = viewModel::retryFailed, enabled = !state.busy) {
                                        Text(stringResource(R.string.youtube_batch_retry))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!state.active) {
                item {
                    OutlinedTextField(
                        value = state.draft,
                        onValueChange = viewModel::edit,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.youtube_batch_input)) },
                        placeholder = { Text(stringResource(R.string.youtube_batch_placeholder)) },
                        minLines = 6,
                        maxLines = 12,
                        enabled = !state.loading && !state.busy,
                        supportingText = { Text(stringResource(R.string.youtube_batch_count, count)) }
                    )
                    Button(onClick = viewModel::start,
                        enabled = count > 0 && !state.loading && !state.busy,
                        modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(if (batch == null) R.string.youtube_batch_start else R.string.youtube_batch_start_new))
                    }
                }
            } else {
                item { Text(stringResource(R.string.youtube_batch_background), style = MaterialTheme.typography.bodySmall) }
            }
            if (batch != null) {
                item { Text(stringResource(R.string.youtube_batch_items), style = MaterialTheme.typography.titleMedium) }
                itemsIndexed(batch.items, key = { index, _ -> "${batch.id}:$index" }) { index, item ->
                    val percent = if (state.active && state.work?.progress?.getInt(YouTubeBatchWorker.PROGRESS_INDEX, -1) == index)
                        state.work?.progress?.getInt(YouTubeBatchWorker.PROGRESS_PERCENT, -1) ?: -1 else -1
                    BatchItemCard(index, item, percent)
                }
            }
            item { Text(stringResource(R.string.youtube_batch_footer), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun BatchItemCard(index: Int, item: YouTubeBatchItem, percent: Int) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${index + 1}. ${item.query}", style = MaterialTheme.typography.titleSmall)
            item.video?.let {
                Text(stringResource(R.string.youtube_batch_match, it.title), style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val label = when (item.phase) {
                YouTubeBatchPhase.QUEUED -> R.string.youtube_queued
                YouTubeBatchPhase.SEARCHING -> R.string.youtube_batch_searching
                YouTubeBatchPhase.DOWNLOADING -> R.string.youtube_downloading
                YouTubeBatchPhase.SAVING -> R.string.youtube_batch_saving
                YouTubeBatchPhase.SAVED -> if (item.reused) R.string.youtube_batch_reused else R.string.youtube_saved
                YouTubeBatchPhase.FAILED -> R.string.youtube_failed
            }
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall)
            if (item.phase == YouTubeBatchPhase.DOWNLOADING) {
                if (percent >= 0) {
                    LinearProgressIndicator(progress = { percent.coerceIn(0, 99) / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.youtube_progress, percent), style = MaterialTheme.typography.bodySmall)
                } else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            item.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
