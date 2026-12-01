package com.multitrack.streamplayer.model

import androidx.media3.common.TrackGroup

const val DEFAULT_STREAM_URL =
    "https://mni.rollme.net/mani/proxy/manifest.m3u8?movid=10340991364655110&vid=10340991364721634&t=m3u8"

const val SAMPLE_NODE_RED_URL = "http://192.168.1.100:1880/api/stream"

enum class LogSeverity {
    INFO,
    SUCCESS,
    WARNING,
    ERROR
}

data class AudioTrackOption(
    val id: String,
    val label: String,
    val detail: String,
    val groupIndex: Int = -1,
    val trackIndex: Int = -1,
    val trackGroup: TrackGroup? = null,
    val isSelected: Boolean = false,
    val isAuto: Boolean = false,
    val isNone: Boolean = false
)

data class VideoQualityOption(
    val id: String,
    val label: String,
    val detail: String,
    val height: Int = 0,
    val bitrateBps: Int = 0,
    val groupIndex: Int = -1,
    val trackIndex: Int = -1,
    val trackGroup: TrackGroup? = null,
    val isSelected: Boolean = false,
    val isAuto: Boolean = false
)

data class SubtitleTrackOption(
    val id: String,
    val label: String,
    val detail: String,
    val groupIndex: Int = -1,
    val trackIndex: Int = -1,
    val trackGroup: TrackGroup? = null,
    val isSelected: Boolean = false,
    val isOff: Boolean = false,
    val isExternalLocal: Boolean = false
)

data class LocalSubtitleInfo(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val cueCount: Int
)

data class HttpHeaderEntry(
    val key: String,
    val value: String
)

data class StreamPreset(
    val name: String,
    val url: String,
    val isNodeRedEndpoint: Boolean = false
)

data class DiagnosticLogEntry(
    val timestamp: String,
    val severity: LogSeverity,
    val tag: String,
    val message: String
)

data class TrackGroupDiagnostic(
    val index: Int,
    val typeName: String,
    val trackCount: Int,
    val isSelected: Boolean,
    val isAdaptiveSupported: Boolean,
    val formatsSummary: List<String>
)

data class PlayerUiState(
    val inputUrl: String = DEFAULT_STREAM_URL,
    val activeStreamUrl: String = DEFAULT_STREAM_URL,
    val streamTitle: String = "Default Proxy Stream",
    val isLoadingEndpoint: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isMuted: Boolean = false,
    val playbackStateLabel: String = "Idle",
    val currentPositionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val currentResolution: String = "—",
    val activeAudioLabel: String = "Auto",
    val activeQualityLabel: String = "Auto (ABR)",
    val activeSubtitleLabel: String = "Off",
    val audioTracks: List<AudioTrackOption> = listOf(
        AudioTrackOption(
            id = "audio_auto",
            label = "Auto",
            detail = "Let ExoPlayer choose default audio track",
            isSelected = true,
            isAuto = true
        )
    ),
    val videoQualities: List<VideoQualityOption> = listOf(
        VideoQualityOption(
            id = "video_auto",
            label = "Auto (ABR)",
            detail = "Adaptive bitrate based on bandwidth",
            isSelected = true,
            isAuto = true
        )
    ),
    val subtitleTracks: List<SubtitleTrackOption> = listOf(
        SubtitleTrackOption(
            id = "sub_off",
            label = "Off",
            detail = "Disable subtitles and closed captions",
            isSelected = true,
            isOff = true
        )
    ),
    val attachedLocalSubtitles: List<LocalSubtitleInfo> = emptyList(),
    val customHeaders: List<HttpHeaderEntry> = listOf(
        HttpHeaderEntry("User-Agent", "MultiTrackStreamPlayer/1.0 (Android; Media3)"),
        HttpHeaderEntry("Referer", ""),
        HttpHeaderEntry("Authorization", "")
    ),
    val recentPresets: List<StreamPreset> = listOf(
        StreamPreset(
            name = "Default Proxy Stream (HLS)",
            url = DEFAULT_STREAM_URL,
            isNodeRedEndpoint = false
        ),
        StreamPreset(
            name = "Node-RED Local Endpoint Template",
            url = SAMPLE_NODE_RED_URL,
            isNodeRedEndpoint = true
        )
    ),
    val trackGroupDiagnostics: List<TrackGroupDiagnostic> = emptyList(),
    val logs: List<DiagnosticLogEntry> = emptyList(),
    val lastError: String? = null,
    val snackbarMessage: String? = null,
    val chunklessPreparationDisabled: Boolean = true
)
