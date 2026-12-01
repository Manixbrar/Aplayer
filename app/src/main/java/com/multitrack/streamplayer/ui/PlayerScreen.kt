package com.multitrack.streamplayer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.multitrack.streamplayer.media.TrackLabelFormatter
import com.multitrack.streamplayer.player.StreamPlayerViewModel
import com.multitrack.streamplayer.ui.components.AppIcons
import com.multitrack.streamplayer.ui.components.AudioTrackBottomSheet
import com.multitrack.streamplayer.ui.components.DiagnosticsPanel
import com.multitrack.streamplayer.ui.components.SubtitleTrackBottomSheet
import com.multitrack.streamplayer.ui.components.VideoQualityBottomSheet

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    viewModel: StreamPlayerViewModel,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showAudioSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showHeadersSection by remember { mutableStateOf(false) }
    var showControlsOverlay by remember { mutableStateOf(true) }

    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.attachLocalSubtitleUri(uri)
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearSnackbar()
        }
    }

    if (showAudioSheet) {
        AudioTrackBottomSheet(
            tracks = uiState.audioTracks,
            onSelect = { viewModel.selectAudioTrack(it) },
            onDismiss = { showAudioSheet = false }
        )
    }

    if (showQualitySheet) {
        VideoQualityBottomSheet(
            qualities = uiState.videoQualities,
            onSelect = { viewModel.selectVideoQuality(it) },
            onDismiss = { showQualitySheet = false }
        )
    }

    if (showSubtitleSheet) {
        SubtitleTrackBottomSheet(
            subtitles = uiState.subtitleTracks,
            onSelect = { viewModel.selectSubtitleTrack(it) },
            onPickLocalSubtitle = {
                subtitlePickerLauncher.launch(
                    arrayOf("text/vtt", "application/x-subrip", "text/plain", "*/*")
                )
            },
            onDismiss = { showSubtitleSheet = false }
        )
    }

    if (isFullscreen) {
        VideoPlayerSurface(
            viewModel = viewModel,
            isPlaying = uiState.isPlaying,
            isBuffering = uiState.isBuffering,
            isMuted = uiState.isMuted,
            positionMs = uiState.currentPositionMs,
            bufferedMs = uiState.bufferedPositionMs,
            durationMs = uiState.durationMs,
            isFullscreen = true,
            showControls = showControlsOverlay,
            onToggleControls = { showControlsOverlay = !showControlsOverlay },
            onToggleFullscreen = onToggleFullscreen,
            modifier = Modifier.fillMaxSize()
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            // 16:9 Media3 Player Surface
            VideoPlayerSurface(
                viewModel = viewModel,
                isPlaying = uiState.isPlaying,
                isBuffering = uiState.isBuffering,
                isMuted = uiState.isMuted,
                positionMs = uiState.currentPositionMs,
                bufferedMs = uiState.bufferedPositionMs,
                durationMs = uiState.durationMs,
                isFullscreen = false,
                showControls = showControlsOverlay,
                onToggleControls = { showControlsOverlay = !showControlsOverlay },
                onToggleFullscreen = onToggleFullscreen,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Track Controls & External Player ("Open with / v2") Action Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { showAudioSheet = true },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Icon(AppIcons.Audiotrack, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Audio", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    FilledTonalButton(
                        onClick = { showQualitySheet = true },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Icon(AppIcons.HighQuality, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Quality", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    FilledTonalButton(
                        onClick = { showSubtitleSheet = true },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Icon(AppIcons.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Subtitles", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // External Video Player Chooser ("Open with / v2")
                OutlinedButton(
                    onClick = { viewModel.openInExternalPlayer(context) },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Icon(
                        imageVector = AppIcons.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open with / v2 (External Video Player)")
                }

                // Live Telemetry & Status Strip
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TelemetryCell(label = "Status", value = uiState.playbackStateLabel, modifier = Modifier.weight(1f))
                            TelemetryCell(label = "Resolution", value = uiState.currentResolution, modifier = Modifier.weight(1f))
                            TelemetryCell(
                                label = "Buffered",
                                value = TrackLabelFormatter.formatDuration(uiState.bufferedPositionMs),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TelemetryCell(label = "Active Audio", value = uiState.activeAudioLabel, modifier = Modifier.weight(1f))
                            TelemetryCell(label = "Subtitles", value = uiState.activeSubtitleLabel, modifier = Modifier.weight(1f))
                        }

                        if (!uiState.lastError.isNullOrBlank()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            Text(
                                text = "Error: ${uiState.lastError}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                // Stream URL & Node-RED Loader Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Stream URL or Node-RED Endpoint",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )

                        OutlinedTextField(
                            value = uiState.inputUrl,
                            onValueChange = { viewModel.updateInputUrl(it) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = false,
                            maxLines = 3,
                            label = { Text("HLS (.m3u8), DASH (.mpd), or http://<host>:1880/...") },
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { viewModel.loadFromInputUrl(forceEndpointFetch = false, autoPlay = true) },
                                enabled = !uiState.isLoadingEndpoint,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (uiState.isLoadingEndpoint) "Loading..." else "Load Stream")
                            }

                            OutlinedButton(
                                onClick = { viewModel.loadFromInputUrl(forceEndpointFetch = true, autoPlay = true) },
                                enabled = !uiState.isLoadingEndpoint,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Fetch Node-RED")
                            }
                        }

                        // Collapsible Custom HTTP Headers
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showHeadersSection = !showHeadersSection }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Custom HTTP Headers (${uiState.customHeaders.count { it.value.isNotBlank() }} active)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Icon(
                                imageVector = if (showHeadersSection) AppIcons.ExpandLess else AppIcons.ExpandMore,
                                contentDescription = null
                            )
                        }

                        AnimatedVisibility(visible = showHeadersSection) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                uiState.customHeaders.forEachIndexed { index, entry ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = entry.key,
                                            onValueChange = { viewModel.updateHeader(index, it, entry.value) },
                                            label = { Text("Header") },
                                            singleLine = true,
                                            modifier = Modifier.weight(0.42f)
                                        )
                                        OutlinedTextField(
                                            value = entry.value,
                                            onValueChange = { viewModel.updateHeader(index, entry.key, it) },
                                            label = { Text("Value") },
                                            singleLine = true,
                                            modifier = Modifier.weight(0.58f)
                                        )
                                        IconButton(onClick = { viewModel.removeHeader(index) }) {
                                            Icon(AppIcons.Close, contentDescription = "Remove header")
                                        }
                                    }
                                }

                                OutlinedButton(onClick = { viewModel.addEmptyHeader() }) {
                                    Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add Header")
                                }
                            }
                        }
                    }
                }

                // Saved Recent URLs & Presets
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Recent URLs & Presets",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        uiState.recentPresets.forEachIndexed { idx, preset ->
                            if (idx > 0) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.selectPreset(preset) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = preset.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = preset.url,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { viewModel.removePreset(preset) }) {
                                    Icon(
                                        AppIcons.Close,
                                        contentDescription = "Remove preset",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Collapsible Diagnostics & Track Group Log
                DiagnosticsPanel(
                    trackGroups = uiState.trackGroupDiagnostics,
                    logs = uiState.logs,
                    chunklessPrepDisabled = uiState.chunklessPreparationDisabled,
                    onToggleChunklessPrepDisabled = { viewModel.toggleChunklessPreparationDisabled(it) },
                    onCopyDiagnostics = {
                        clipboard.setText(AnnotatedString(viewModel.exportDiagnosticsText()))
                    },
                    onClearLogs = { viewModel.clearLogs() }
                )

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoPlayerSurface(
    viewModel: StreamPlayerViewModel,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isMuted: Boolean,
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    isFullscreen: Boolean,
    showControls: Boolean,
    onToggleControls: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableFloatStateOf(0f) }

    val sliderValue = if (isScrubbing) {
        scrubPosition
    } else if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .clickable { onToggleControls() }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = viewModel.exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                }
            },
            update = { view ->
                if (view.player !== viewModel.exoPlayer) {
                    view.player = viewModel.exoPlayer
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary
            )
        }

        AnimatedVisibility(
            visible = showControls,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.45f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.80f)
                            )
                        )
                    )
            ) {
                // Center transport controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { viewModel.seekBy(-10_000L) }) {
                        Icon(
                            imageVector = AppIcons.Replay10,
                            contentDescription = "Rewind 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    IconButton(onClick = { viewModel.togglePlayPause() }) {
                        Icon(
                            imageVector = if (isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                    IconButton(onClick = { viewModel.seekBy(10_000L) }) {
                        Icon(
                            imageVector = AppIcons.Forward10,
                            contentDescription = "Forward 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                // Bottom seekbar & controls
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Slider(
                        value = sliderValue,
                        onValueChange = { fraction ->
                            isScrubbing = true
                            scrubPosition = fraction
                        },
                        onValueChangeFinished = {
                            if (durationMs > 0L) {
                                viewModel.seekTo((scrubPosition * durationMs).toLong())
                            }
                            isScrubbing = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val displayPos = if (isScrubbing && durationMs > 0L) {
                            (scrubPosition * durationMs).toLong()
                        } else {
                            positionMs
                        }
                        Text(
                            text = "${TrackLabelFormatter.formatDuration(displayPos)} / ${TrackLabelFormatter.formatDuration(durationMs)} · Buf ${TrackLabelFormatter.formatDuration(bufferedMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = Color.White
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { viewModel.toggleMute() }) {
                                Icon(
                                    imageVector = if (isMuted) AppIcons.VolumeOff else AppIcons.VolumeUp,
                                    contentDescription = if (isMuted) "Unmute" else "Mute",
                                    tint = Color.White
                                )
                            }
                            IconButton(onClick = onToggleFullscreen) {
                                Icon(
                                    imageVector = if (isFullscreen) AppIcons.FullscreenExit else AppIcons.Fullscreen,
                                    contentDescription = if (isFullscreen) "Exit fullscreen" else "Enter fullscreen",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(end = 8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
