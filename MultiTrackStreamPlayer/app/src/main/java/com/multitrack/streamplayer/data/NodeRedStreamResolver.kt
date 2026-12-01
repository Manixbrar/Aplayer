package com.multitrack.streamplayer.data

import com.multitrack.streamplayer.model.StreamPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ResolvedStreamConfig(
    val streamUrl: String,
    val title: String?,
    val headers: Map<String, String> = emptyMap(),
    val discoveredPresets: List<StreamPreset> = emptyList(),
    val diagnosticNotes: List<String> = emptyList()
)

object NodeRedStreamResolver {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val directMediaExtensions = listOf(".m3u8", ".mpd", ".mp4", ".mkv", ".webm", ".ts")

    fun looksLikeDirectStream(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val pathOnly = lower.substringBefore('?')
        return directMediaExtensions.any { pathOnly.endsWith(it) } ||
            lower.contains("t=m3u8") ||
            lower.contains("format=m3u8") ||
            lower.contains("format=mpd")
    }

    /**
     * Resolves either a direct HLS/DASH stream URL or a Node-RED HTTP endpoint
     * (e.g., http://192.168.1.50:1880/stream) returning JSON, playlist config, or plain-text URL.
     */
    suspend fun resolve(
        inputUrl: String,
        requestHeaders: Map<String, String>,
        forceEndpointFetch: Boolean = false
    ): Result<ResolvedStreamConfig> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = inputUrl.trim()
            require(trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                "URL must start with http:// or https://"
            }

            if (!forceEndpointFetch && looksLikeDirectStream(trimmed)) {
                return@runCatching ResolvedStreamConfig(
                    streamUrl = trimmed,
                    title = null,
                    diagnosticNotes = listOf("Direct media stream URL detected; passing straight to Media3 ExoPlayer.")
                )
            }

            val reqBuilder = Request.Builder().url(trimmed).get()
            requestHeaders.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) {
                    reqBuilder.header(k.trim(), v.trim())
                }
            }

            client.newCall(reqBuilder.build()).execute().use { response ->
                val statusCode = response.code
                val contentType = response.header("Content-Type").orEmpty()
                val bodyText = response.body?.string().orEmpty().trim()

                if (!response.isSuccessful) {
                    error("Endpoint returned HTTP $statusCode (${response.message})")
                }

                val notes = mutableListOf<String>()
                notes += "Endpoint HTTP $statusCode · Content-Type: ${contentType.ifBlank { "unknown" }} · ${bodyText.length} bytes"

                // Case 1: Endpoint directly served an HLS or DASH manifest
                if (
                    bodyText.startsWith("#EXTM3U") ||
                    bodyText.startsWith("<MPD") ||
                    bodyText.contains("<MPD ") ||
                    contentType.contains("mpegurl", ignoreCase = true) ||
                    contentType.contains("dash+xml", ignoreCase = true)
                ) {
                    if (bodyText.startsWith("#EXTM3U")) {
                        val audioMediaTags = bodyText.lineSequence().count {
                            it.startsWith("#EXT-X-MEDIA") && it.contains("TYPE=AUDIO", ignoreCase = true)
                        }
                        val variantTags = bodyText.lineSequence().count { it.startsWith("#EXT-X-STREAM-INF") }
                        notes += "HLS manifest inspected: $variantTags video variant(s), $audioMediaTags declared #EXT-X-MEDIA audio rendition(s)."
                        if (audioMediaTags == 0) {
                            notes += "No #EXT-X-MEDIA audio renditions in playlist — ExoPlayer will probe muxed segment PIDs (chunkless preparation disabled)."
                        }
                    }
                    return@runCatching ResolvedStreamConfig(
                        streamUrl = trimmed,
                        title = null,
                        diagnosticNotes = notes
                    )
                }

                // Case 2: Node-RED JSON Object
                if (bodyText.startsWith("{")) {
                    val json = JSONObject(bodyText)
                    val resolvedUrl = extractUrlFromJsonObject(json)
                        ?: error("Node-RED JSON response did not contain a stream URL field (url, streamUrl, src, manifest, hls, dash).")

                    val title = json.optString("title").ifBlank { json.optString("name").ifBlank { null } }
                    val extraHeaders = mutableMapOf<String, String>()
                    json.optJSONObject("headers")?.let { hObj ->
                        hObj.keys().forEach { key ->
                            val value = hObj.optString(key)
                            if (value.isNotBlank()) extraHeaders[key] = value
                        }
                    }

                    val presets = mutableListOf<StreamPreset>()
                    val listKey = listOf("streams", "presets", "playlist", "channels")
                        .firstOrNull { json.optJSONArray(it) != null }
                    if (listKey != null) {
                        val arr = json.getJSONArray(listKey)
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            val itemUrl = extractUrlFromJsonObject(item) ?: continue
                            val itemName = item.optString("title")
                                .ifBlank { item.optString("name") }
                                .ifBlank { "Node-RED Stream ${i + 1}" }
                            presets += StreamPreset(name = itemName, url = itemUrl, isNodeRedEndpoint = false)
                        }
                    }

                    notes += "Resolved stream URL from Node-RED JSON: $resolvedUrl"
                    if (extraHeaders.isNotEmpty()) {
                        notes += "Applied ${extraHeaders.size} custom header(s) from Node-RED response."
                    }

                    return@runCatching ResolvedStreamConfig(
                        streamUrl = resolvedUrl,
                        title = title,
                        headers = extraHeaders,
                        discoveredPresets = presets,
                        diagnosticNotes = notes
                    )
                }

                // Case 3: Node-RED JSON Array of stream configs
                if (bodyText.startsWith("[")) {
                    val arr = JSONArray(bodyText)
                    val presets = mutableListOf<StreamPreset>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i)
                        if (obj != null) {
                            val itemUrl = extractUrlFromJsonObject(obj) ?: continue
                            val itemName = obj.optString("title")
                                .ifBlank { obj.optString("name") }
                                .ifBlank { "Node-RED Preset ${i + 1}" }
                            presets += StreamPreset(name = itemName, url = itemUrl)
                        } else {
                            val rawStr = arr.optString(i).trim()
                            if (rawStr.startsWith("http://") || rawStr.startsWith("https://")) {
                                presets += StreamPreset(name = "Node-RED Stream ${i + 1}", url = rawStr)
                            }
                        }
                    }
                    val first = presets.firstOrNull()
                        ?: error("Node-RED JSON array contained no valid http(s) stream URLs.")
                    notes += "Loaded ${presets.size} stream preset(s) from Node-RED JSON array."
                    return@runCatching ResolvedStreamConfig(
                        streamUrl = first.url,
                        title = first.name,
                        discoveredPresets = presets,
                        diagnosticNotes = notes
                    )
                }

                // Case 4: Plain-text response containing a stream URL
                val textUrl = bodyText.lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
                    ?: error("Endpoint response did not contain a recognizable stream URL or JSON payload.")

                notes += "Extracted stream URL from plain-text Node-RED response: $textUrl"
                ResolvedStreamConfig(
                    streamUrl = textUrl,
                    title = "Node-RED Stream",
                    diagnosticNotes = notes
                )
            }
        }
    }

    private fun extractUrlFromJsonObject(obj: JSONObject): String? {
        val candidateKeys = listOf("streamUrl", "stream_url", "url", "src", "manifest", "hls", "dash", "stream", "uri")
        for (key in candidateKeys) {
            val value = obj.optString(key).trim()
            if (value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)) {
                return value
            }
        }
        return null
    }
}
