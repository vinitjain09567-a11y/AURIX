package com.pulse.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Pulse v3.3: batch-downloads lyrics for the local library and keeps them in app-private storage. */
object AutoLyricsManager {
    data class Result(val total: Int, val downloaded: Int, val alreadyCached: Int, val notFound: Int)

    private fun dir(context: Context): File = File(context.filesDir, "offline_lyrics").apply { mkdirs() }
    private fun file(context: Context, mediaId: Long): File = File(dir(context), "$mediaId.lrc")

    fun cached(context: Context, mediaId: Long): String? = runCatching {
        file(context, mediaId).takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun hasCached(context: Context, mediaId: Long): Boolean = file(context, mediaId).let { it.exists() && it.length() > 0L }

    fun remove(context: Context, mediaId: Long) { runCatching { file(context, mediaId).delete() } }

    fun clear(context: Context) { runCatching { dir(context).listFiles()?.forEach { it.delete() } } }

    fun isOnWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    suspend fun downloadAll(
        context: Context,
        songs: List<Song>,
        overwrite: Boolean = false,
        onProgress: (done: Int, total: Int, title: String) -> Unit = { _, _, _ -> }
    ): Result = withContext(Dispatchers.IO) {
        var downloaded = 0
        var cached = 0
        var notFound = 0
        val total = songs.size
        songs.forEachIndexed { index, song ->
            withContext(Dispatchers.Main) { onProgress(index, total, song.title) }
            if (!overwrite && hasCached(context, song.id)) {
                cached++
            } else {
                val lyric = LyricsRepository.fetch(
                    song.title,
                    song.artist,
                    song.album,
                    (song.durationMs / 1000L).coerceAtLeast(0L)
                )
                if (!lyric.isNullOrBlank()) {
                    runCatching { file(context, song.id).writeText(lyric) }
                    downloaded++
                } else {
                    notFound++
                }
            }
            withContext(Dispatchers.Main) { onProgress(index + 1, total, song.title) }
        }
        Result(total, downloaded, cached, notFound)
    }
}
