package com.multitrack.streamplayer.data

import android.content.Context
import com.multitrack.streamplayer.model.DEFAULT_STREAM_URL
import com.multitrack.streamplayer.model.HttpHeaderEntry
import com.multitrack.streamplayer.model.SAMPLE_NODE_RED_URL
import com.multitrack.streamplayer.model.StreamPreset
import org.json.JSONArray
import org.json.JSONObject

class StreamPresetStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadPresets(): List<StreamPreset> {
        val raw = prefs.getString(KEY_PRESETS, null) ?: return defaultPresets()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<StreamPreset>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list += StreamPreset(
                    name = obj.optString("name", "Saved Stream"),
                    url = obj.optString("url", ""),
                    isNodeRedEndpoint = obj.optBoolean("isNodeRedEndpoint", false)
                )
            }
            list.filter { it.url.isNotBlank() }.ifEmpty { defaultPresets() }
        }.getOrElse { defaultPresets() }
    }

    fun savePresets(presets: List<StreamPreset>) {
        val arr = JSONArray()
        presets.take(15).forEach { preset ->
            arr.put(
                JSONObject().apply {
                    put("name", preset.name)
                    put("url", preset.url)
                    put("isNodeRedEndpoint", preset.isNodeRedEndpoint)
                }
            )
        }
        prefs.edit().putString(KEY_PRESETS, arr.toString()).apply()
    }

    fun loadHeaders(): List<HttpHeaderEntry> {
        val raw = prefs.getString(KEY_HEADERS, null) ?: return defaultHeaders()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<HttpHeaderEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list += HttpHeaderEntry(
                    key = obj.optString("key", ""),
                    value = obj.optString("value", "")
                )
            }
            list.ifEmpty { defaultHeaders() }
        }.getOrElse { defaultHeaders() }
    }

    fun saveHeaders(headers: List<HttpHeaderEntry>) {
        val arr = JSONArray()
        headers.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("key", entry.key)
                    put("value", entry.value)
                }
            )
        }
        prefs.edit().putString(KEY_HEADERS, arr.toString()).apply()
    }

    private fun defaultPresets(): List<StreamPreset> = listOf(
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
    )

    private fun defaultHeaders(): List<HttpHeaderEntry> = listOf(
        HttpHeaderEntry("User-Agent", "MultiTrackStreamPlayer/1.0 (Android; Media3)"),
        HttpHeaderEntry("Referer", ""),
        HttpHeaderEntry("Authorization", "")
    )

    companion object {
        private const val PREFS_NAME = "multitrack_stream_player_prefs"
        private const val KEY_PRESETS = "saved_presets_json"
        private const val KEY_HEADERS = "saved_headers_json"
    }
}
