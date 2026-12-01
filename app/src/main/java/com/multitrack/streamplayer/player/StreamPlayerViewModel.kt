package com.multitrack.streamplayer.player

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import com.multitrack.streamplayer.data.NodeRedStreamResolver
import com.multitrack.streamplayer.data.StreamPresetStore
import com.multitrack.streamplayer.media.ExternalPlayerHelper
import com.multitrack.streamplayer.media.ExternalPlayerLaunchResult
import com.multitrack.streamplayer.media.SubtitleLoader
import com.multitrack.streamplayer.media.TrackLabelFormatter
import com.multitrack.streamplayer.model.AudioTrackOption
import com.multitrack.streamplayer.model.DEFAULT_STREAM_URL
import com.multitrack.streamplayer.model.DiagnosticLogEntry
import com.multitrack.streamplayer.model.HttpHeaderEntry
import com.multitrack.streamplayer.model.LogSeverity
import com.multitrack.streamplayer.model.PlayerUiState
import com.multitrack.streamplayer.model.StreamPreset
import com.multitrack.streamplayer.model.SubtitleTrackOption
import com.multitrack.streamplayer.model.TrackGroupDiagnostic
import com.multitrack.streamplayer.model.VideoQualityOption
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(UnstableApi::class)
class StreamPlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Context = application.applicationContext
    private val presetStore = StreamPresetStore(appContext)
    private val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _uiState = MutableStateFlow(
        PlayerUiState(
            inputUrl = DEFAULT_STREAM_URL,
            activeStreamUrl = DEFAULT_STREAM_URL,
            customHeaders = presetStore.loadHeaders(),
            recentPresets = presetStore.loadPresets()
        )
    )
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val attachedSubtitleConfigs = mutableListOf<MediaItem.SubtitleConfiguration>()
    private var progressJob: Job? = null
    private var lastNonZeroVolume: Float = 1f

    private val trackSelector = DefaultTrackSelector(appContext).apply {
        parameters = buildUponParameters()
            .setAllowAudioMixedMimeTypeAdaptiveness(true)
            .setAllowAudioMixedSampleRateAdaptiveness(true)
            .setAllowAudioMixedChannelCountAdaptiveness(true)
            .setExceedAudioConstraintsIfNecessary(true)
            .setExceedRendererCapabilitiesIfNecessary(true)
            .build()
    }

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(appContext)
        .setTrackSelector(trackSelector)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    private val playerListener = object : Player.Listener {

        override fun onPlaybackStateChanged(playbackState: Int) {
            val stateLabel = when (playbackState) {
                Player.STATE_IDLE -> "Idle"
                Player.STATE_BUFFERING -> "Buffering"
                Player.STATE_READY -> "Ready"
                Player.STATE_ENDED -> "Ended"
                else -> "Unknown ($playbackState)"
            }

            _uiState.update {
                it.copy(
                    playbackStateLabel = stateLabel,
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                )
            }

            appendLog(LogSeverity.INFO, "STATE", "Playback state -> $stateLabel")
            if (playbackState == Player.STATE_READY) {
                refreshTracksFromPlayer(exoPlayer.currentTracks)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                val res = "${videoSize.width}×${videoSize.height}"
                _uiState.update { it.copy(currentResolution = res) }
                appendLog(LogSeverity.INFO, "VIDEO", "Rendered video size: $res")
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            refreshTracksFromPlayer(tracks)
        }

        override fun onRenderedFirstFrame() {
            appendLog(LogSeverity.SUCCESS, "RENDER", "First video frame rendered cleanly.")
        }

        override fun onPlayerError(error: PlaybackException) {
            val rootCause = error.cause?.let { "${it.javaClass.simpleName}: ${it.message}" }
            val errorMsg = buildString {
                append("${error.errorCodeName}: ${error.message ?: "Playback error"}")
                if (!rootCause.isNullOrBlank()) {
                    append(" ($rootCause)")
                }
            }
            _uiState.update {
                it.copy(
                    lastError = errorMsg,
                    isBuffering = false,
                    playbackStateLabel = "Error"
                )
            }
            appendLog(LogSeverity.ERROR, "EXO_ERROR", errorMsg)
        }
    }

    init {
        exoPlayer.addListener(playerListener)
        startProgressTicker()
        appendLog(
            LogSeverity.INFO,
            "INIT",
            "Media3 ExoPlayer ready. Chunkless HLS preparation disabled so muxed audio tracks inside segments are probed."
        )
        loadFromInputUrl(forceEndpointFetch = false, autoPlay = false)
    }

    fun updateInputUrl(url: String) {
        _uiState.update { it.copy(inputUrl = url) }
    }

    fun updateHeader(index: Int, key: String, value: String) {
        val updated = _uiState.value.customHeaders.toMutableList()
        if (index in updated.indices) {
            updated[index] = HttpHeaderEntry(key, value)
            _uiState.update { it.copy(customHeaders = updated) }
            presetStore.saveHeaders(updated)
        }
    }

    fun addEmptyHeader() {
        val updated = _uiState.value.customHeaders + HttpHeaderEntry("", "")
        _uiState.update { it.copy(customHeaders = updated) }
        presetStore.saveHeaders(updated)
    }

    fun removeHeader(index: Int) {
        val updated = _uiState.value.customHeaders.toMutableList()
        if (index in updated.indices) {
            updated.removeAt(index)
            _uiState.update { it.copy(customHeaders = updated) }
            presetStore.saveHeaders(updated)
        }
    }

    fun toggleChunklessPreparationDisabled(disabled: Boolean) {
        _uiState.update { it.copy(chunklessPreparationDisabled = disabled) }
        appendLog(
            LogSeverity.INFO,
            "HLS_CFG",
            if (disabled) {
                "Muxed track probing ENABLED (allowChunklessPreparation = false)."
            } else {
                "Chunkless preparation ENABLED (faster start, relies on #EXT-X-MEDIA playlist tags)."
            }
        )
    }

    fun selectPreset(preset: StreamPreset) {
        _uiState.update {
            it.copy(
                inputUrl = preset.url,
                streamTitle = preset.name
            )
        }
        loadFromInputUrl(forceEndpointFetch = preset.isNodeRedEndpoint, autoPlay = true)
    }

    fun removePreset(preset: StreamPreset) {
        val updated = _uiState.value.recentPresets.filterNot { it.url == preset.url }
        _uiState.update { it.copy(recentPresets = updated) }
        presetStore.savePresets(updated)
    }

    fun loadFromInputUrl(forceEndpointFetch: Boolean = false, autoPlay: Boolean = true) {
        val rawUrl = _uiState.value.inputUrl.trim()
        if (rawUrl.isBlank()) {
            _uiState.update { it.copy(snackbarMessage = "Enter a stream URL or Node-RED endpoint first.") }
            return
        }

        val headerMap = buildActiveHeaderMap()
        _uiState.update { it.copy(isLoadingEndpoint = true, lastError = null) }
        appendLog(
            LogSeverity.INFO,
            if (forceEndpointFetch) "NODE_RED" else "LOAD",
            "Resolving URL: $rawUrl"
        )

        viewModelScope.launch {
            val result = NodeRedStreamResolver.resolve(
                inputUrl = rawUrl,
                requestHeaders = headerMap,
                forceEndpointFetch = forceEndpointFetch
            )

            result.onSuccess { resolved ->
                resolved.diagnosticNotes.forEach { note ->
                    appendLog(LogSeverity.INFO, "RESOLVER", note)
                }

                // Merge any headers returned by Node-RED response
                if (resolved.headers.isNotEmpty()) {
                    mergeResponseHeaders(resolved.headers)
                }

                // Save recent URL & any discovered Node-RED presets
                saveRecentAndDiscoveredPresets(
                    requestedUrl = rawUrl,
                    resolvedUrl = resolved.streamUrl,
                    title = resolved.title,
                    isNodeRed = forceEndpointFetch || !NodeRedStreamResolver.looksLikeDirectStream(rawUrl),
                    discoveredPresets = resolved.discoveredPresets
                )

                _uiState.update {
                    it.copy(
                        isLoadingEndpoint = false,
                        activeStreamUrl = resolved.streamUrl,
                        streamTitle = resolved.title ?: deriveTitleFromUrl(resolved.streamUrl)
                    )
                }

                // Reset external subtitles when switching to a new stream
                attachedSubtitleConfigs.clear()
                _uiState.update { it.copy(attachedLocalSubtitles = emptyList()) }

                prepareExoPlayer(
                    streamUrl = resolved.streamUrl,
                    startPositionMs = 0L,
                    playWhenReady = autoPlay
                )
            }.onFailure { err ->
                val message = err.localizedMessage ?: "Failed to load stream or Node-RED endpoint."
                _uiState.update {
                    it.copy(
                        isLoadingEndpoint = false,
                        lastError = message,
                        snackbarMessage = message
                    )
                }
                appendLog(LogSeverity.ERROR, "RESOLVER", message)
            }
        }
    }

    private fun prepareExoPlayer(
        streamUrl: String,
        startPositionMs: Long,
        playWhenReady: Boolean
    ) {
        val headerMap = buildActiveHeaderMap()
        val userAgent = headerMap.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?.takeIf { it.isNotBlank() }
            ?: "MultiTrackStreamPlayer/1.0 (Android; Media3)"

        val filteredHeaders = headerMap.filterKeys { !it.equals("User-Agent", ignoreCase = true) }

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(filteredHeaders)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)

        val defaultDataSourceFactory = DefaultDataSource.Factory(appContext, httpDataSourceFactory)

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(streamUrl)

        val lowerUrl = streamUrl.lowercase(Locale.US)
        when {
            lowerUrl.contains(".m3u8") || lowerUrl.contains("t=m3u8") || lowerUrl.contains("format=m3u8") || lowerUrl.contains("manifest") ->
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            lowerUrl.contains(".mpd") || lowerUrl.contains("format=mpd") ->
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
        }

        if (attachedSubtitleConfigs.isNotEmpty()) {
            mediaItemBuilder.setSubtitleConfigurations(attachedSubtitleConfigs.toList())
        }

        val mediaItem = mediaItemBuilder.build()
        val primarySource = buildPrimaryMediaSource(
            streamUrl = streamUrl,
            mediaItem = mediaItem,
            httpDataSourceFactory = httpDataSourceFactory
        )

        // Wrap with MergingMediaSource when local .srt/.vtt subtitle files are attached so
        // custom HlsMediaSource (with muxed-track extractor flags) AND local subtitles work together.
        val finalSource: MediaSource = if (attachedSubtitleConfigs.isNotEmpty()) {
            val subtitleSources = attachedSubtitleConfigs.map { subConfig ->
                SingleSampleMediaSource.Factory(defaultDataSourceFactory)
                    .createMediaSource(subConfig, C.TIME_UNSET)
            }
            MergingMediaSource(primarySource, *subtitleSources.toTypedArray())
        } else {
            primarySource
        }

        exoPlayer.stop()
        exoPlayer.setMediaSource(finalSource)
        if (startPositionMs > 0L) {
            exoPlayer.seekTo(startPositionMs)
        }
        exoPlayer.playWhenReady = playWhenReady
        exoPlayer.prepare()

        appendLog(
            LogSeverity.INFO,
            "MEDIA3",
            "Prepared ${detectStreamKind(streamUrl)} source (${filteredHeaders.size + 1} HTTP header(s), ${attachedSubtitleConfigs.size} local subtitle(s))."
        )
    }

    private fun buildPrimaryMediaSource(
        streamUrl: String,
        mediaItem: MediaItem,
        httpDataSourceFactory: DefaultHttpDataSource.Factory
    ): MediaSource {
        val lower = streamUrl.lowercase(Locale.US)
        return when {
            lower.contains(".mpd") || lower.contains("format=mpd") -> {
                DashMediaSource.Factory(httpDataSourceFactory)
                    .createMediaSource(mediaItem)
            }
            lower.contains(".m3u8") || lower.contains("t=m3u8") || lower.contains("format=m3u8") || lower.contains("manifest") -> {
                val hlsExtractorFactory = DefaultHlsExtractorFactory(
                    DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                        DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS,
                    true
                )
                HlsMediaSource.Factory(httpDataSourceFactory)
                    .setExtractorFactory(hlsExtractorFactory)
                    .setAllowChunklessPreparation(!_uiState.value.chunklessPreparationDisabled)
                    .createMediaSource(mediaItem)
            }
            else -> {
                val extractorsFactory = DefaultExtractorsFactory()
                    .setConstantBitrateSeekingEnabled(true)
                ProgressiveMediaSource.Factory(httpDataSourceFactory, extractorsFactory)
                    .createMediaSource(mediaItem)
            }
        }
    }

    private fun refreshTracksFromPlayer(tracks: Tracks) {
        val params = exoPlayer.trackSelectionParameters
        val isAudioDisabled = params.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO)
        val hasAudioOverride = params.overrides.values.any { it.type == C.TRACK_TYPE_AUDIO }
        val hasVideoOverride = params.overrides.values.any { it.type == C.TRACK_TYPE_VIDEO }
        val isTextDisabled = params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)

        val audioOptions = mutableListOf(
            AudioTrackOption(
                id = "audio_none",
                label = "None",
                detail = "Disable audio playback",
                isSelected = isAudioDisabled,
                isNone = true
            ),
            AudioTrackOption(
                id = "audio_auto",
                label = "Auto",
                detail = "Default ExoPlayer audio selection",
                isSelected = !isAudioDisabled && !hasAudioOverride,
                isAuto = true
            )
        )

        val videoOptions = mutableListOf<VideoQualityOption>()
        val subtitleOptions = mutableListOf(
            SubtitleTrackOption(
                id = "sub_off",
                label = "Off",
                detail = "Subtitles and closed captions disabled",
                isSelected = isTextDisabled,
                isOff = true
            )
        )

        val groupDiagnostics = mutableListOf<TrackGroupDiagnostic>()
        var activeAudioDisplay = if (isAudioDisabled) "None" else "Auto"
        var activeQualityDisplay = "Auto (ABR)"
        var activeSubtitleDisplay = "Off"

        tracks.groups.forEachIndexed { groupIndex, group ->
            val typeName = when (group.type) {
                C.TRACK_TYPE_VIDEO -> "VIDEO"
                C.TRACK_TYPE_AUDIO -> "AUDIO"
                C.TRACK_TYPE_TEXT -> "TEXT"
                C.TRACK_TYPE_METADATA -> "METADATA"
                else -> "OTHER(${group.type})"
            }

            val formatSummaries = mutableListOf<String>()

            for (trackIndex in 0 until group.length) {
                val format = group.getTrackFormat(trackIndex)
                val supported = group.isTrackSupported(trackIndex, /* allowExceedsCapabilities= */ true)
                val selected = group.isTrackSelected(trackIndex)

                formatSummaries += buildString {
                    append("#$trackIndex ")
                    if (group.type == C.TRACK_TYPE_VIDEO) {
                        append("${format.width}x${format.height}")
                    } else if (group.type == C.TRACK_TYPE_AUDIO) {
                        append(TrackLabelFormatter.buildAudioPrimaryLabel(format, trackIndex))
                    } else if (group.type == C.TRACK_TYPE_TEXT) {
                        append(TrackLabelFormatter.buildSubtitlePrimaryLabel(format, trackIndex))
                    }
                    TrackLabelFormatter.formatCodec(format)?.let { append(" [$it]") }
                    TrackLabelFormatter.formatBitrate(format.bitrate)?.let { append(" $it") }
                    if (selected) append(" *ACTIVE*")
                    if (!supported) append(" (unsupported)")
                }

                if (!supported) continue

                when (group.type) {
                    C.TRACK_TYPE_AUDIO -> {
                        val primaryLabel = TrackLabelFormatter.buildAudioPrimaryLabel(format, (audioOptions.size - 2).coerceAtLeast(0))
                        val detail = TrackLabelFormatter.buildAudioDetail(format, groupIndex, trackIndex)
                        if (!isAudioDisabled && selected) {
                            activeAudioDisplay = if (hasAudioOverride) primaryLabel else "Auto ($primaryLabel)"
                        }
                        audioOptions += AudioTrackOption(
                            id = "audio_${groupIndex}_$trackIndex",
                            label = primaryLabel,
                            detail = detail,
                            groupIndex = groupIndex,
                            trackIndex = trackIndex,
                            trackGroup = group.mediaTrackGroup,
                            isSelected = !isAudioDisabled && hasAudioOverride && selected,
                            isAuto = false
                        )
                    }

                    C.TRACK_TYPE_VIDEO -> {
                        val primaryLabel = TrackLabelFormatter.buildVideoPrimaryLabel(format, videoOptions.size)
                        val detail = TrackLabelFormatter.buildVideoDetail(format, groupIndex, trackIndex)
                        if (selected) {
                            activeQualityDisplay = if (hasVideoOverride) primaryLabel else "Auto (${format.height}p)"
                        }
                        videoOptions += VideoQualityOption(
                            id = "video_${groupIndex}_$trackIndex",
                            label = primaryLabel,
                            detail = detail,
                            height = format.height,
                            bitrateBps = format.bitrate,
                            groupIndex = groupIndex,
                            trackIndex = trackIndex,
                            trackGroup = group.mediaTrackGroup,
                            isSelected = hasVideoOverride && selected,
                            isAuto = false
                        )
                    }

                    C.TRACK_TYPE_TEXT -> {
                        val primaryLabel = TrackLabelFormatter.buildSubtitlePrimaryLabel(format, subtitleOptions.size - 1)
                        val detail = TrackLabelFormatter.buildSubtitleDetail(format, groupIndex, trackIndex)
                        val isLocal = attachedSubtitleConfigs.any { it.label == format.label }
                        if (!isTextDisabled && selected) {
                            activeSubtitleDisplay = primaryLabel
                        }
                        subtitleOptions += SubtitleTrackOption(
                            id = "sub_${groupIndex}_$trackIndex",
                            label = primaryLabel,
                            detail = if (isLocal) "Local file · $detail" else detail,
                            groupIndex = groupIndex,
                            trackIndex = trackIndex,
                            trackGroup = group.mediaTrackGroup,
                            isSelected = !isTextDisabled && selected,
                            isOff = false,
                            isExternalLocal = isLocal
                        )
                    }
                }
            }

            groupDiagnostics += TrackGroupDiagnostic(
                index = groupIndex,
                typeName = typeName,
                trackCount = group.length,
                isSelected = group.isSelected,
                isAdaptiveSupported = group.isAdaptiveSupported,
                formatsSummary = formatSummaries
            )
        }

        val sortedVideos = listOf(
            VideoQualityOption(
                id = "video_auto",
                label = "Auto (ABR)",
                detail = "Adaptive bitrate streaming",
                isSelected = !hasVideoOverride,
                isAuto = true
            )
        ) + videoOptions.sortedWith(
            compareByDescending<VideoQualityOption> { it.height }.thenByDescending { it.bitrateBps }
        )

        val audioCount = audioOptions.count { !it.isAuto && !it.isNone }
        val videoCount = sortedVideos.size - 1
        val subCount = subtitleOptions.size - 1

        _uiState.update {
            it.copy(
                audioTracks = audioOptions,
                videoQualities = sortedVideos,
                subtitleTracks = subtitleOptions,
                activeAudioLabel = activeAudioDisplay,
                activeQualityLabel = activeQualityDisplay,
                activeSubtitleLabel = activeSubtitleDisplay,
                trackGroupDiagnostics = groupDiagnostics
            )
        }

        appendLog(
            LogSeverity.SUCCESS,
            "TRACKS",
            "onTracksChanged: ${tracks.groups.size} group(s) -> $audioCount audio, $videoCount video, $subCount subtitle track(s)."
        )
    }

    fun selectAudioTrack(option: AudioTrackOption) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)

        when {
            option.isNone -> {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                appendLog(LogSeverity.INFO, "AUDIO_SW", "Audio disabled (None).")
            }
            !option.isAuto && option.trackGroup != null -> {
                builder
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                    .addOverride(TrackSelectionOverride(option.trackGroup, option.trackIndex))
                appendLog(LogSeverity.INFO, "AUDIO_SW", "Applied TrackSelectionOverride -> ${option.label}")
            }
            else -> {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                appendLog(LogSeverity.INFO, "AUDIO_SW", "Switched audio selection back to Auto.")
            }
        }

        exoPlayer.trackSelectionParameters = builder.build()
        refreshTracksFromPlayer(exoPlayer.currentTracks)
    }

    fun selectVideoQuality(option: VideoQualityOption) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)

        if (!option.isAuto && option.trackGroup != null) {
            builder.addOverride(TrackSelectionOverride(option.trackGroup, option.trackIndex))
            appendLog(LogSeverity.INFO, "VIDEO_SW", "Locked video quality -> ${option.label}")
        } else {
            appendLog(LogSeverity.INFO, "VIDEO_SW", "Restored Auto (ABR) video quality.")
        }

        exoPlayer.trackSelectionParameters = builder.build()
        refreshTracksFromPlayer(exoPlayer.currentTracks)
    }

    fun selectSubtitleTrack(option: SubtitleTrackOption) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)

        if (option.isOff || option.trackGroup == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            appendLog(LogSeverity.INFO, "SUB_SW", "Subtitles turned Off.")
        } else {
            builder
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .addOverride(TrackSelectionOverride(option.trackGroup, option.trackIndex))
            appendLog(LogSeverity.INFO, "SUB_SW", "Selected subtitle track -> ${option.label}")
        }

        exoPlayer.trackSelectionParameters = builder.build()
        refreshTracksFromPlayer(exoPlayer.currentTracks)
    }

    fun attachLocalSubtitleUri(uri: Uri) {
        viewModelScope.launch {
            SubtitleLoader.loadFromDocumentUri(appContext, uri)
                .onSuccess { parsed ->
                    attachedSubtitleConfigs.add(parsed.configuration)
                    _uiState.update { state ->
                        state.copy(
                            attachedLocalSubtitles = state.attachedLocalSubtitles + parsed.info,
                            snackbarMessage = "Attached subtitle: ${parsed.info.displayName} (${parsed.info.cueCount} cues)"
                        )
                    }
                    appendLog(LogSeverity.SUCCESS, "SUBTITLE", parsed.diagnosticNote)

                    // Enable text tracks and re-prepare cleanly at the current playback position
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .build()

                    val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val shouldPlay = exoPlayer.playWhenReady
                    prepareExoPlayer(
                        streamUrl = _uiState.value.activeStreamUrl,
                        startPositionMs = resumePos,
                        playWhenReady = shouldPlay
                    )
                }
                .onFailure { err ->
                    val msg = "Failed to load subtitle file: ${err.localizedMessage ?: "Unknown error"}"
                    _uiState.update { it.copy(snackbarMessage = msg) }
                    appendLog(LogSeverity.ERROR, "SUBTITLE", msg)
                }
        }
    }

    fun openInExternalPlayer(activityContext: Context) {
        val streamUrl = _uiState.value.activeStreamUrl.ifBlank { _uiState.value.inputUrl }
        val result = ExternalPlayerHelper.launchExternalPlayerChooser(
            context = activityContext,
            streamUrl = streamUrl,
            title = _uiState.value.streamTitle,
            customHeaders = buildActiveHeaderMap(),
            onBeforeLaunch = {
                pausePlaybackForExternalHandoff()
            }
        )

        when (result) {
            is ExternalPlayerLaunchResult.Launched -> {
                appendLog(LogSeverity.SUCCESS, "EXT_V2", "Launched Android 'Open with' chooser for: ${result.streamUrl}")
                _uiState.update { it.copy(snackbarMessage = "Paused internal player and opened chooser.") }
            }
            is ExternalPlayerLaunchResult.Error -> {
                appendLog(LogSeverity.ERROR, "EXT_V2", result.message)
                _uiState.update { it.copy(snackbarMessage = result.message, lastError = result.message) }
            }
        }
    }

    fun pausePlaybackForExternalHandoff() {
        exoPlayer.playWhenReady = false
        exoPlayer.pause()
        _uiState.update { it.copy(isPlaying = false) }
        appendLog(LogSeverity.INFO, "HANDOFF", "Internal ExoPlayer paused cleanly for external handoff.")
    }

    fun togglePlayPause() {
        if (exoPlayer.playbackState == Player.STATE_IDLE) {
            loadFromInputUrl(forceEndpointFetch = false, autoPlay = true)
            return
        }
        if (exoPlayer.playbackState == Player.STATE_ENDED) {
            exoPlayer.seekTo(0L)
            exoPlayer.playWhenReady = true
            return
        }
        exoPlayer.playWhenReady = !exoPlayer.isPlaying
    }

    fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        _uiState.update { it.copy(currentPositionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun seekBy(deltaMs: Long) {
        val duration = exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, duration)
        seekTo(target)
    }

    fun toggleMute() {
        if (exoPlayer.volume > 0f) {
            lastNonZeroVolume = exoPlayer.volume
            exoPlayer.volume = 0f
            _uiState.update { it.copy(isMuted = true) }
        } else {
            exoPlayer.volume = lastNonZeroVolume.coerceAtLeast(0.5f)
            _uiState.update { it.copy(isMuted = false) }
        }
    }

    fun pauseOnLifecycleStop() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun clearLogs() {
        _uiState.update { it.copy(logs = emptyList()) }
    }

    fun exportDiagnosticsText(): String {
        val state = _uiState.value
        return buildString {
            appendLine("=== MultiTrack Stream Player Diagnostics ===")
            appendLine("Active URL: ${state.activeStreamUrl}")
            appendLine("State: ${state.playbackStateLabel} | Resolution: ${state.currentResolution}")
            appendLine("Audio: ${state.activeAudioLabel} | Quality: ${state.activeQualityLabel} | Subtitles: ${state.activeSubtitleLabel}")
            appendLine("Chunkless HLS Prep Disabled: ${state.chunklessPreparationDisabled}")
            appendLine()
            appendLine("--- Tracks Groups (${state.trackGroupDiagnostics.size}) ---")
            state.trackGroupDiagnostics.forEach { g ->
                appendLine("Group ${g.index} [${g.typeName}] (${g.trackCount} tracks, selected=${g.isSelected}):")
                g.formatsSummary.forEach { appendLine("  - $it") }
            }
            appendLine()
            appendLine("--- Event Log (${state.logs.size}) ---")
            state.logs.forEach { entry ->
                appendLine("[${entry.timestamp}] [${entry.severity}] [${entry.tag}] ${entry.message}")
            }
        }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            while (isActive) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val buf = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                _uiState.update {
                    it.copy(
                        currentPositionMs = pos,
                        bufferedPositionMs = buf,
                        durationMs = dur
                    )
                }
                delay(500L)
            }
        }
    }

    private fun buildActiveHeaderMap(): Map<String, String> {
        return _uiState.value.customHeaders
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .associate { it.key.trim() to it.value.trim() }
    }

    private fun mergeResponseHeaders(incoming: Map<String, String>) {
        val currentMap = _uiState.value.customHeaders.associate { it.key to it.value }.toMutableMap()
        incoming.forEach { (k, v) -> currentMap[k] = v }
        val mergedList = currentMap.entries.map { HttpHeaderEntry(it.key, it.value) }
        _uiState.update { it.copy(customHeaders = mergedList) }
        presetStore.saveHeaders(mergedList)
    }

    private fun saveRecentAndDiscoveredPresets(
        requestedUrl: String,
        resolvedUrl: String,
        title: String?,
        isNodeRed: Boolean,
        discoveredPresets: List<StreamPreset>
    ) {
        val existing = _uiState.value.recentPresets.toMutableList()
        val entriesToAdd = mutableListOf<StreamPreset>()
        entriesToAdd += StreamPreset(
            name = title ?: deriveTitleFromUrl(requestedUrl),
            url = requestedUrl,
            isNodeRedEndpoint = isNodeRed
        )
        if (resolvedUrl != requestedUrl) {
            entriesToAdd += StreamPreset(
                name = title ?: deriveTitleFromUrl(resolvedUrl),
                url = resolvedUrl,
                isNodeRedEndpoint = false
            )
        }
        entriesToAdd += discoveredPresets

        val deduplicated = (entriesToAdd + existing)
            .distinctBy { it.url }
            .take(12)

        _uiState.update { it.copy(recentPresets = deduplicated) }
        presetStore.savePresets(deduplicated)
    }

    private fun detectStreamKind(url: String): String {
        val lower = url.lowercase(Locale.US)
        return when {
            lower.contains(".mpd") || lower.contains("format=mpd") -> "MPEG-DASH"
            lower.contains(".m3u8") || lower.contains("t=m3u8") || lower.contains("manifest") -> "HLS"
            else -> "Progressive"
        }
    }

    private fun deriveTitleFromUrl(url: String): String {
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        val host = uri?.host ?: "Stream"
        val last = uri?.lastPathSegment?.takeIf { it.isNotBlank() }
        return if (last != null) "$host / $last" else host
    }

    private fun appendLog(severity: LogSeverity, tag: String, message: String) {
        val entry = DiagnosticLogEntry(
            timestamp = timeFormatter.format(Date()),
            severity = severity,
            tag = tag,
            message = message
        )
        _uiState.update { state ->
            state.copy(logs = (listOf(entry) + state.logs).take(120))
        }
    }

    override fun onCleared() {
        progressJob?.cancel()
        exoPlayer.removeListener(playerListener)
        exoPlayer.release()
        super.onCleared()
    }
}
