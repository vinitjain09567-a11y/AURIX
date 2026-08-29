package com.pulse.player

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object LyricsRepository {
    private const val USER_AGENT = "Pulse/2.2 Android"

    /**
     * Returns clean lyric text, or null when the provider has no usable match.
     * Network failures are intentionally returned as null; the UI separately
     * checks connectivity so it does not incorrectly say Wi-Fi is disconnected.
     */
    fun fetch(title: String, artist: String, album: String?, durationSeconds: Long): String? {
        if (title.isBlank()) return null

        // First try LRCLIB's exact endpoint.
        val exact = buildString {
            append("https://lrclib.net/api/get?track_name=").append(Uri.encode(title.trim()))
            append("&artist_name=").append(Uri.encode(artist.trim().ifBlank { "Unknown Artist" }))
            if (!album.isNullOrBlank() && !album.equals("Unknown album", ignoreCase = true)) {
                append("&album_name=").append(Uri.encode(album.trim()))
            }
            if (durationSeconds > 0) append("&duration=").append(durationSeconds)
        }
        requestObject(exact)?.let { extractLyrics(it) }?.let { return it }

        // Exact metadata often differs for downloaded/local files. Fall back to
        // LRCLIB search and use the first result that actually contains lyrics.
        val search = buildString {
            append("https://lrclib.net/api/search?track_name=").append(Uri.encode(title.trim()))
            if (artist.isNotBlank() && !artist.startsWith("<unknown", ignoreCase = true)) {
                append("&artist_name=").append(Uri.encode(artist.trim()))
            }
        }
        val array = requestArray(search) ?: return null
        for (i in 0 until minOf(array.length(), 8)) {
            val candidate = array.optJSONObject(i) ?: continue
            extractLyrics(candidate)?.let { return it }
        }
        return null
    }

    private fun requestObject(url: String): JSONObject? = runCatching {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) return@runCatching null
            JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    private fun requestArray(url: String): JSONArray? = runCatching {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) return@runCatching null
            JSONArray(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 9000
            readTimeout = 9000
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }

    private fun extractLyrics(obj: JSONObject): String? {
        fun usable(key: String): String? {
            if (obj.isNull(key)) return null
            val s = obj.optString(key, "").trim()
            if (s.isBlank() || s.equals("null", ignoreCase = true)) return null
            return s
        }
        return usable("syncedLyrics") ?: usable("plainLyrics")
    }

    fun withoutTimings(raw: String): String {
        if (raw.isBlank() || raw.trim().equals("null", ignoreCase = true)) return ""
        return raw
            .lineSequence()
            .map { line -> line.replace(Regex("\\[[0-9]{1,2}:[0-9]{2}(?:[.:][0-9]{1,3})?]"), "").trim() }
            .filter { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            .joinToString("\n")
            .trim()
    }
}
