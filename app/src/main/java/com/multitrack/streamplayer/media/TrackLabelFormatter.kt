package com.multitrack.streamplayer.media

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import java.util.Locale

object TrackLabelFormatter {

    private val isoLanguageOverrides = mapOf(
        "hi" to "Hindi",
        "hin" to "Hindi",
        "ta" to "Tamil",
        "tam" to "Tamil",
        "te" to "Telugu",
        "tel" to "Telugu",
        "ml" to "Malayalam",
        "mal" to "Malayalam",
        "kn" to "Kannada",
        "kan" to "Kannada",
        "bn" to "Bengali",
        "ben" to "Bengali",
        "mr" to "Marathi",
        "mar" to "Marathi",
        "gu" to "Gujarati",
        "guj" to "Gujarati",
        "pa" to "Punjabi",
        "pan" to "Punjabi",
        "ur" to "Urdu",
        "urd" to "Urdu",
        "en" to "English",
        "eng" to "English",
        "es" to "Spanish",
        "spa" to "Spanish",
        "fr" to "French",
        "fra" to "French",
        "fre" to "French",
        "de" to "German",
        "deu" to "German",
        "ger" to "German",
        "ja" to "Japanese",
        "jpn" to "Japanese",
        "ko" to "Korean",
        "kor" to "Korean",
        "zh" to "Chinese",
        "zho" to "Chinese",
        "chi" to "Chinese",
        "ar" to "Arabic",
        "ara" to "Arabic",
        "pt" to "Portuguese",
        "por" to "Portuguese",
        "ru" to "Russian",
        "rus" to "Russian"
    )

    fun resolveLanguageName(languageTag: String?): String? {
        if (languageTag.isNullOrBlank()) return null
        val cleaned = languageTag.trim().lowercase(Locale.US)
        if (cleaned == C.LANGUAGE_UNDETERMINED || cleaned == "und" || cleaned == "unknown") {
            return null
        }
        isoLanguageOverrides[cleaned]?.let { return it }
        val baseCode = cleaned.substringBefore('-').substringBefore('_')
        isoLanguageOverrides[baseCode]?.let { return it }

        val locale = Locale.forLanguageTag(languageTag.replace('_', '-'))
        val display = locale.getDisplayLanguage(Locale.ENGLISH)
        return if (display.isNotBlank() && !display.equals(cleaned, ignoreCase = true)) {
            display.replaceFirstChar { it.uppercaseChar() }
        } else {
            languageTag.uppercase(Locale.US)
        }
    }

    fun formatChannelLayout(channelCount: Int): String? {
        return when {
            channelCount == 1 -> "Mono"
            channelCount == 2 -> "Stereo"
            channelCount == 6 -> "5.1 Surround"
            channelCount == 8 -> "7.1 Surround"
            channelCount > 2 -> "${channelCount}ch Surround"
            else -> null
        }
    }

    fun formatCodec(format: Format): String? {
        val sampleMime = format.sampleMimeType
        val codecs = format.codecs?.lowercase(Locale.US).orEmpty()
        return when {
            sampleMime == MimeTypes.AUDIO_AAC || codecs.startsWith("mp4a") -> "AAC"
            sampleMime == MimeTypes.AUDIO_AC3 || codecs.contains("ac-3") -> "AC-3"
            sampleMime == MimeTypes.AUDIO_E_AC3 || sampleMime == MimeTypes.AUDIO_E_AC3_JOC || codecs.contains("ec-3") -> "Dolby Digital+"
            sampleMime == MimeTypes.AUDIO_OPUS || codecs.contains("opus") -> "Opus"
            sampleMime == MimeTypes.AUDIO_MPEG -> "MP3"
            sampleMime == MimeTypes.AUDIO_FLAC -> "FLAC"
            sampleMime == MimeTypes.VIDEO_H264 || codecs.startsWith("avc1") -> "H.264"
            sampleMime == MimeTypes.VIDEO_H265 || codecs.startsWith("hvc1") || codecs.startsWith("hev1") -> "HEVC"
            sampleMime == MimeTypes.VIDEO_AV1 || codecs.startsWith("av01") -> "AV1"
            sampleMime == MimeTypes.VIDEO_VP9 || codecs.startsWith("vp09") -> "VP9"
            sampleMime == MimeTypes.TEXT_VTT -> "WebVTT"
            sampleMime == MimeTypes.APPLICATION_SUBRIP -> "SRT"
            sampleMime == MimeTypes.APPLICATION_CEA608 -> "CEA-608"
            sampleMime == MimeTypes.APPLICATION_CEA708 -> "CEA-708"
            sampleMime == MimeTypes.APPLICATION_TTML -> "TTML"
            !sampleMime.isNullOrBlank() -> sampleMime.substringAfter('/').uppercase(Locale.US)
            else -> null
        }
    }

    fun formatBitrate(bitrateBps: Int): String? {
        if (bitrateBps <= 0) return null
        return if (bitrateBps >= 1_000_000) {
            String.format(Locale.US, "%.2f Mbps", bitrateBps / 1_000_000.0)
        } else {
            "${bitrateBps / 1000} kbps"
        }
    }

    fun buildAudioPrimaryLabel(format: Format, fallbackIndex: Int): String {
        val langName = resolveLanguageName(format.language)
        val rawLabel = format.label?.trim()?.takeIf { it.isNotBlank() }
        val channels = formatChannelLayout(format.channelCount)

        val baseTitle = when {
            langName != null && rawLabel != null && !rawLabel.contains(langName, ignoreCase = true) ->
                "$langName ($rawLabel)"
            rawLabel != null -> rawLabel
            langName != null -> langName
            else -> "Audio Track ${fallbackIndex + 1}"
        }

        return if (channels != null && !baseTitle.contains(channels, ignoreCase = true)) {
            "$baseTitle, $channels"
        } else {
            baseTitle
        }
    }

    fun buildAudioDetail(format: Format, groupIndex: Int, trackIndex: Int): String {
        val parts = mutableListOf<String>()
        formatCodec(format)?.let { parts += it }
        formatBitrate(format.bitrate)?.let { parts += it }
        if (format.sampleRate > 0) {
            parts += String.format(Locale.US, "%.1f kHz", format.sampleRate / 1000.0)
        }
        format.id?.takeIf { it.isNotBlank() }?.let { parts += "ID $it" }
        parts += "Group $groupIndex / Track $trackIndex"
        return parts.joinToString(" · ")
    }

    fun buildVideoPrimaryLabel(format: Format, fallbackIndex: Int): String {
        val height = format.height
        val bitrate = formatBitrate(format.bitrate)
        return when {
            height > 0 && bitrate != null -> "${height}p ($bitrate)"
            height > 0 -> "${height}p"
            bitrate != null -> bitrate
            else -> "Video Track ${fallbackIndex + 1}"
        }
    }

    fun buildVideoDetail(format: Format, groupIndex: Int, trackIndex: Int): String {
        val parts = mutableListOf<String>()
        if (format.width > 0 && format.height > 0) {
            parts += "${format.width}×${format.height}"
        }
        if (format.frameRate > 0f) {
            parts += "${format.frameRate.toInt()} fps"
        }
        formatCodec(format)?.let { parts += it }
        formatBitrate(format.bitrate)?.let { parts += it }
        parts += "Group $groupIndex / Track $trackIndex"
        return parts.joinToString(" · ")
    }

    fun buildSubtitlePrimaryLabel(format: Format, fallbackIndex: Int): String {
        val langName = resolveLanguageName(format.language)
        val rawLabel = format.label?.trim()?.takeIf { it.isNotBlank() }
        return when {
            langName != null && rawLabel != null && !rawLabel.contains(langName, ignoreCase = true) ->
                "$langName — $rawLabel"
            rawLabel != null -> rawLabel
            langName != null -> langName
            else -> "Subtitle Track ${fallbackIndex + 1}"
        }
    }

    fun buildSubtitleDetail(format: Format, groupIndex: Int, trackIndex: Int): String {
        val parts = mutableListOf<String>()
        formatCodec(format)?.let { parts += it }
        format.language?.takeIf { it.isNotBlank() && it != "und" }?.let { parts += it.uppercase(Locale.US) }
        parts += "Group $groupIndex / Track $trackIndex"
        return parts.joinToString(" · ")
    }

    fun formatDuration(ms: Long): String {
        if (ms <= 0L || ms == C.TIME_UNSET) return "00:00"
        val totalSeconds = ms / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
