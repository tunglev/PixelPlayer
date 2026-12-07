package com.theveloper.pixelplay.presentation.youtube

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import coil.compose.AsyncImage
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.youtube.YouTubeDownloadFormat
import com.theveloper.pixelplay.data.youtube.YouTubeDownloadWorker
import com.theveloper.pixelplay.data.youtube.YouTubeVideo
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeScreen(
    paddingValues: PaddingValues,
    onBack: () -> Unit,
    onLibrary: () -> Unit,
    onBatch: () -> Unit,
    viewModel: YouTubeViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var formatName by rememberSaveable { mutableStateOf(YouTubeDownloadFormat.AUDIO.name) }
    val format = YouTubeDownloadFormat.valueOf(formatName)
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val submit = {
        keyboard?.hide()
        viewModel.search(query)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.youtube_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.youtube_back))
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp,
                bottom = paddingValues.calculateBottomPadding() + 100.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Button(onClick = onBatch, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.youtube_batch_entry))
                }
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(500) },
                    label = { Text(stringResource(R.string.youtube_query)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() })
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { submit() }, enabled = query.isNotBlank() && !state.searching) {
                        Text(stringResource(R.string.youtube_search))
                    }
                    TextButton(onClick = viewModel::updateDownloader, enabled = !state.updating) {
                        Text(stringResource(if (state.updating) R.string.youtube_updating else R.string.youtube_update))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = format == YouTubeDownloadFormat.AUDIO,
                        onClick = { formatName = YouTubeDownloadFormat.AUDIO.name },
                        label = { Text(stringResource(R.string.youtube_audio)) }
                    )
                    FilterChip(
                        selected = format == YouTubeDownloadFormat.VIDEO,
                        onClick = { formatName = YouTubeDownloadFormat.VIDEO.name },
                        label = { Text(stringResource(R.string.youtube_video)) }
                    )
                }
                Text(
                    stringResource(if (format == YouTubeDownloadFormat.AUDIO) R.string.youtube_audio_help else R.string.youtube_video_help),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (state.searching || state.updating) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text(stringResource(if (state.searching) R.string.youtube_searching else R.string.youtube_updating_help))
                    }
                }
            }
            state.error?.let { error ->
                item { Text(error, color = MaterialTheme.colorScheme.error) }
            }
            state.updatedVersion?.let { version ->
                item { Text(stringResource(R.string.youtube_updated, version)) }
            }
            if (state.videos.isNotEmpty()) {
                item { Text(stringResource(R.string.youtube_results), style = MaterialTheme.typography.titleMedium) }
                items(state.videos, key = { "video-${it.id}" }) { video ->
                    val downloading = downloads.any { it.video.id == video.id && it.format == format && !it.work.state.isFinished }
                    VideoCard(video, downloading) { viewModel.download(video, format) }
                }
            } else if (state.searched && !state.searching && state.error == null) {
                item { Text(stringResource(R.string.youtube_no_results)) }
            }
            if (downloads.isNotEmpty()) {
                item { Text(stringResource(R.string.youtube_downloads), style = MaterialTheme.typography.titleMedium) }
                items(downloads, key = { "download-${it.work.id}" }) { item ->
                    DownloadCard(
                        item = item,
                        onCancel = { viewModel.cancel(item) },
                        onRetry = { viewModel.download(item.video, item.format) },
                        onOpen = {
                            if (item.format == YouTubeDownloadFormat.AUDIO) {
                                onLibrary()
                            } else {
                                val uri = item.work.outputData.getString(YouTubeDownloadWorker.OUTPUT_URI)
                                if (uri != null) {
                                    try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(Uri.parse(uri), "video/mp4")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        })
                                    } catch (_: ActivityNotFoundException) {
                                        scope.launch { snackbar.showSnackbar(context.getString(R.string.youtube_no_video_player)) }
                                    } catch (_: SecurityException) {
                                        scope.launch { snackbar.showSnackbar(context.getString(R.string.youtube_open_failed)) }
                                    }
                                }
                            }
                        }
                    )
                }
            }
            item { Text(stringResource(R.string.youtube_footer), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun VideoCard(video: YouTubeVideo, downloading: Boolean, onDownload: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AsyncImage(
                    model = video.thumbnail,
                    contentDescription = null,
                    modifier = Modifier.size(80.dp, 56.dp),
                    contentScale = ContentScale.Crop
                )
                Column(Modifier.weight(1f)) {
                    Text(video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(video.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (video.durationSeconds > 0) {
                        val minutes = video.durationSeconds / 60
                        val seconds = (video.durationSeconds % 60).toString().padStart(2, '0')
                        Text("$minutes:$seconds", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Button(onClick = onDownload, enabled = !downloading, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(if (downloading) R.string.youtube_queued else R.string.youtube_download))
            }
        }
    }
}

@Composable
private fun DownloadCard(item: YouTubeDownload, onCancel: () -> Unit, onRetry: () -> Unit, onOpen: () -> Unit) {
    val work = item.work
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val status = when (work.state) {
                WorkInfo.State.SUCCEEDED -> R.string.youtube_saved
                WorkInfo.State.FAILED -> R.string.youtube_failed
                WorkInfo.State.CANCELLED -> R.string.youtube_cancelled
                WorkInfo.State.RUNNING -> R.string.youtube_downloading
                else -> R.string.youtube_waiting
            }
            Text(
                stringResource(if (item.format == YouTubeDownloadFormat.AUDIO) R.string.youtube_audio else R.string.youtube_video) +
                    " · " + stringResource(status),
                style = MaterialTheme.typography.bodySmall
            )
            if (work.state == WorkInfo.State.RUNNING) {
                val progress = work.progress.getInt(YouTubeDownloadWorker.PROGRESS, -1)
                if (progress >= 0) {
                    LinearProgressIndicator(progress = { progress.coerceIn(0, 100) / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.youtube_progress, progress), style = MaterialTheme.typography.bodySmall)
                } else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (work.state == WorkInfo.State.FAILED) {
                work.outputData.getString(YouTubeDownloadWorker.ERROR)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                when {
                    !work.state.isFinished -> TextButton(onClick = onCancel) { Text(stringResource(R.string.youtube_cancel)) }
                    work.state == WorkInfo.State.SUCCEEDED -> TextButton(onClick = onOpen) {
                        Text(stringResource(if (item.format == YouTubeDownloadFormat.AUDIO) R.string.youtube_open_library else R.string.youtube_open_video))
                    }
                    else -> TextButton(onClick = onRetry) { Text(stringResource(R.string.youtube_retry)) }
                }
            }
        }
    }
}
