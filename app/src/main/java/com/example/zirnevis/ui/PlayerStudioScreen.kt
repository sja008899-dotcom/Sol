package com.example.zirnevis.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.ui.theme.StudioAmber
import com.example.zirnevis.model.ExportUiState
import com.example.zirnevis.model.RetranslateUiState
import com.example.zirnevis.model.SrtFormatter
import com.example.zirnevis.model.SubtitleCue
import com.example.zirnevis.model.TranslationMode
import kotlinx.coroutines.delay

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerStudioScreen(
    projectId: String,
    viewModel: StudioViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val retranslateState by viewModel.retranslateState.collectAsStateWithLifecycle()

    val project = remember(projects, projectId) {
        projects.firstOrNull { it.id == projectId }
    }

    if (project == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("پروژه پیدا نشد.")
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = onBack) { Text(stringResource(R.string.action_back)) }
            }
        }
        return
    }

    val styleConfig = preferences.styleConfig

    val exoPlayer = remember(project.videoUriString) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(project.videoUriString)))
            prepare()
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    var currentPositionMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(exoPlayer) {
        while (true) {
            currentPositionMs = exoPlayer.currentPosition
            delay(120L)
        }
    }

    val activeCue = remember(project.cues, currentPositionMs, project.subtitleOffsetMs) {
        project.cues.firstOrNull { cue ->
            val start = cue.startMs + project.subtitleOffsetMs
            val end = cue.endMs + project.subtitleOffsetMs
            currentPositionMs in start..end
        }
    }

    var cueBeingEdited by remember { mutableStateOf<SubtitleCue?>(null) }
    var editedPersianDraft by remember { mutableStateOf("") }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        // Proceed with MP4 export regardless of notification grant; ForegroundService degrades cleanly
        viewModel.exportMp4WithBurnedSubtitles(project)
    }

    fun startMp4Export() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.exportMp4WithBurnedSubtitles(project)
    }

    fun shareUri(uriString: String, mimeType: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, Uri.parse(uriString))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "اشتراک‌گذاری"))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TopAppBar(
            title = {
                Text(
                    text = project.videoTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("studio_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        )

        // Video player + Live Persian RTL Subtitle Overlay
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .aspectRatio(16f / 9f)
                .background(Color.Black),
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            if (activeCue != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = styleConfig.backgroundAlpha.coerceIn(0f, 0.92f)))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = activeCue.persianText.ifBlank { activeCue.englishText },
                            color = if (styleConfig.useAmberText) StudioAmber else Color.White,
                            fontSize = styleConfig.fontSizeSp.sp,
                            lineHeight = (styleConfig.fontSizeSp * 1.4f).sp,
                            textAlign = TextAlign.Center,
                        )
                        if (styleConfig.showEnglishAlongside &&
                            activeCue.englishText.isNotBlank() &&
                            activeCue.persianText.isNotBlank()
                        ) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = activeCue.englishText,
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = (styleConfig.fontSizeSp * 0.78f).coerceAtLeast(11f).sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Export Actions
            Button(
                onClick = { startMp4Export() },
                enabled = exportState !is ExportUiState.ExportingMp4,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("export_mp4_button"),
                shape = MaterialTheme.shapes.medium,
            ) {
                Icon(Icons.Filled.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.export_mp4_btn))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { viewModel.exportSrt(project) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_srt_button"),
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.export_srt_btn))
                }

                FilterChip(
                    selected = styleConfig.showEnglishAlongside,
                    onClick = {
                        viewModel.updateStyleConfig(
                            styleConfig.copy(showEnglishAlongside = !styleConfig.showEnglishAlongside),
                        )
                    },
                    label = { Text("انگلیسی + فارسی") },
                    leadingIcon = {
                        Icon(Icons.Filled.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("toggle_dual_lang_chip"),
                )
            }

            // Quick Re-translate Row (Online Gemini vs Offline Sentence-Context ML Kit)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { viewModel.retranslateProject(project.id, TranslationMode.GEMINI_TEXT_ONLY) },
                    enabled = retranslateState !is RetranslateUiState.Translating,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("retranslate_online_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.retranslate_online_btn),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }

                OutlinedButton(
                    onClick = { viewModel.retranslateProject(project.id, TranslationMode.OFFLINE_ML_KIT) },
                    enabled = retranslateState !is RetranslateUiState.Translating,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("retranslate_offline_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.retranslate_offline_btn),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            when (val rt = retranslateState) {
                is RetranslateUiState.Translating -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.retranslate_progress_fmt, rt.progressPercent),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        LinearProgressIndicator(
                            progress = { rt.progressPercent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                is RetranslateUiState.Error -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = rt.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { viewModel.resetRetranslateState() }) {
                                Text("بستن")
                            }
                        }
                    }
                }

                RetranslateUiState.Idle -> Unit
            }

            // Timing offset controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(
                        R.string.sync_offset_fmt,
                        project.subtitleOffsetMs / 1000f,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.adjustSubtitleOffset(project.id, -500L) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("offset_minus_button"),
                    ) {
                        Text("-۰.۵ث")
                    }
                    OutlinedButton(
                        onClick = { viewModel.adjustSubtitleOffset(project.id, 500L) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("offset_plus_button"),
                    ) {
                        Text("+۰.۵ث")
                    }
                }
            }

            // Export Progress / Feedback card
            when (val ex = exportState) {
                is ExportUiState.ExportingMp4 -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.export_in_progress_fmt, ex.progressPercent),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                TextButton(onClick = { viewModel.cancelMp4Export() }) {
                                    Text(stringResource(R.string.export_cancel))
                                }
                            }
                            LinearProgressIndicator(
                                progress = { ex.progressPercent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                is ExportUiState.SuccessMp4 -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.export_done_gallery),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { shareUri(ex.outputUriString, "video/mp4") }) {
                                Icon(Icons.Filled.Share, contentDescription = "اشتراک‌گذاری ویدئو")
                            }
                        }
                    }
                }

                is ExportUiState.SuccessSrt -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "فایل زیرنویس ذخیره شد: ${ex.savedLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { shareUri(ex.srtUriString, "application/x-subrip") }) {
                                Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.share_srt_btn))
                            }
                        }
                    }
                }

                is ExportUiState.Error -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = ex.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { viewModel.resetExportState() }) {
                                Text("بستن")
                            }
                        }
                    }
                }

                ExportUiState.Idle -> Unit
            }
        }

        // Subtitle Timeline & Inline Editor
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .weight(1f),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(project.cues, key = { it.id }) { cue ->
                val isActive = activeCue?.id == cue.id
                Card(
                    shape = MaterialTheme.shapes.small,
                    colors = CardDefaults.cardColors(
                        containerColor = if (isActive) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                    ),
                    border = if (isActive) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable {
                            val targetMs = (cue.startMs + project.subtitleOffsetMs).coerceAtLeast(0L)
                            exoPlayer.seekTo(targetMs)
                            if (!exoPlayer.isPlaying) exoPlayer.play()
                        }
                        .testTag("cue_row_${cue.index}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = SrtFormatter.formatReadableDuration(cue.startMs + project.subtitleOffsetMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = cue.persianText.ifBlank { cue.englishText },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (cue.englishText.isNotBlank() && cue.persianText.isNotBlank()) {
                                Text(
                                    text = cue.englishText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                cueBeingEdited = cue
                                editedPersianDraft = cue.persianText.ifBlank { cue.englishText }
                            },
                            modifier = Modifier.testTag("edit_cue_${cue.index}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = stringResource(R.string.edit_cue_title),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    cueBeingEdited?.let { editing ->
        AlertDialog(
            onDismissRequest = { cueBeingEdited = null },
            title = { Text(stringResource(R.string.edit_cue_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${stringResource(R.string.edit_cue_english_label)}: ${editing.englishText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = editedPersianDraft,
                        onValueChange = { editedPersianDraft = it },
                        label = { Text(stringResource(R.string.edit_cue_persian_label)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_cue_input"),
                        maxLines = 4,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateCuePersianText(project.id, editing.id, editedPersianDraft)
                        cueBeingEdited = null
                    },
                    modifier = Modifier.testTag("save_cue_button"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { cueBeingEdited = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
