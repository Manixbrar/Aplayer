package com.multitrack.streamplayer.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import com.multitrack.streamplayer.model.LocalSubtitleInfo
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale

data class ParsedSubtitleResult(
    val info: LocalSubtitleInfo,
    val configuration: MediaItem.SubtitleConfiguration,
    val diagnosticNote: String
)

object SubtitleLoader {

    fun loadFromDocumentUri(context: Context, uri: Uri): Result<ParsedSubtitleResult> {
        return runCatching {
            val displayName = resolveDisplayName(context, uri)
            val contentText = readTextContent(context, uri)
            val mimeType = detectSubtitleMimeType(displayName, contentText)
            val cueCount = countSubtitleCues(contentText)

            val config = MediaItem.SubtitleConfiguration.Builder(uri)
                .setMimeType(mimeType)
                .setLanguage("und")
                .setLabel(displayName)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()

            val info = LocalSubtitleInfo(
                uriString = uri.toString(),
                displayName = displayName,
                mimeType = mimeType,
                cueCount = cueCount
            )

            val formatLabel = if (mimeType == MimeTypes.TEXT_VTT) "WebVTT (.vtt)" else "SubRip (.srt)"
            ParsedSubtitleResult(
                info = info,
                configuration = config,
                diagnosticNote = "Loaded local subtitle '$displayName' ($formatLabel, $cueCount cues detected)"
            )
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val colIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (colIndex >= 0) {
                    val name = cursor.getString(colIndex)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "External Subtitle"
    }

    private fun readTextContent(context: Context, uri: Uri): String {
        val stream = context.contentResolver.openInputStream(uri)
            ?: error("Unable to open selected subtitle file")
        stream.use { input ->
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                val sb = StringBuilder()
                var line: String?
                var lineCount = 0
                while (reader.readLine().also { line = it } != null && lineCount < 25_000) {
                    sb.append(line).append('\n')
                    lineCount++
                }
                return sb.toString()
            }
        }
    }

    private fun detectSubtitleMimeType(fileName: String, content: String): String {
        val lowerName = fileName.lowercase(Locale.US)
        val trimmedContent = content.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return when {
            lowerName.endsWith(".vtt") || trimmedContent.startsWith("WEBVTT", ignoreCase = true) ->
                MimeTypes.TEXT_VTT
            lowerName.endsWith(".srt") ->
                MimeTypes.APPLICATION_SUBRIP
            trimmedContent.contains("-->") && trimmedContent.contains(",") ->
                MimeTypes.APPLICATION_SUBRIP
            else ->
                MimeTypes.TEXT_VTT
        }
    }

    private fun countSubtitleCues(content: String): Int {
        return content.lineSequence().count { line -> line.contains("-->") }
    }
}
