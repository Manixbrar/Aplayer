package com.multitrack.streamplayer.media

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

sealed class ExternalPlayerLaunchResult {
    data class Launched(val streamUrl: String) : ExternalPlayerLaunchResult()
    data class Error(val message: String) : ExternalPlayerLaunchResult()
}

object ExternalPlayerHelper {

    /**
     * Launches Android's external video player chooser ("Open with / v2") for the active stream URL.
     * Invokes [onBeforeLaunch] first so internal ExoPlayer playback is paused/released cleanly
     * and audio does not overlap in the background.
     */
    fun launchExternalPlayerChooser(
        context: Context,
        streamUrl: String,
        title: String? = null,
        customHeaders: Map<String, String> = emptyMap(),
        onBeforeLaunch: () -> Unit
    ): ExternalPlayerLaunchResult {
        val trimmedUrl = streamUrl.trim()
        if (trimmedUrl.isBlank()) {
            return ExternalPlayerLaunchResult.Error("No active stream URL to open in an external player.")
        }

        // Pause/release internal ExoPlayer cleanly before handing off to external player
        onBeforeLaunch()

        return try {
            val streamUri = Uri.parse(trimmedUrl)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(streamUri, "video/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (!title.isNullOrBlank()) {
                    putExtra("title", title)
                }
                // Optional header extras recognized by VLC / MX Player while staying standard ACTION_VIEW
                val nonEmptyHeaders = customHeaders.filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                if (nonEmptyHeaders.isNotEmpty()) {
                    val flatHeaders = nonEmptyHeaders.entries.flatMap { listOf(it.key, it.value) }.toTypedArray()
                    putExtra("headers", flatHeaders)
                }
            }

            val chooserIntent = Intent.createChooser(viewIntent, "Open with").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            context.startActivity(chooserIntent)
            ExternalPlayerLaunchResult.Launched(trimmedUrl)
        } catch (e: ActivityNotFoundException) {
            ExternalPlayerLaunchResult.Error(
                "No compatible external video player found (install VLC, MPV, or a system video player)."
            )
        } catch (e: Exception) {
            ExternalPlayerLaunchResult.Error(
                "Unable to open external player: ${e.localizedMessage ?: e.javaClass.simpleName}"
            )
        }
    }
}
