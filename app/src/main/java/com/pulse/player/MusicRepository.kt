package com.pulse.player

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import java.util.Locale

class MusicRepository(private val context: Context) {
    fun scan(): List<Song> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED
        )

        // Some Android/OEM MediaStore databases can temporarily contain more than
        // one row for the same physical audio file after downloads, renames or rescans.
        // Keep one row per real storage identity so Pulse never shows phantom duplicates.
        val uniqueSongs = LinkedHashMap<String, Song>()

        context.contentResolver.query(
            collection,
            projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        )?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val album = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val duration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val path = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val displayName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val size = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val added = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

            while (c.moveToNext()) {
                val mediaId = c.getLong(id)
                val relativePath = c.getString(path) ?: "Music"
                val fileName = c.getString(displayName).orEmpty()
                val fileSize = c.getLong(size)
                val durationMs = c.getLong(duration)
                val songTitle = c.getString(title) ?: "Unknown title"
                val songArtist = c.getString(artist) ?: "Unknown artist"

                val song = Song(
                    id = mediaId,
                    title = songTitle,
                    artist = songArtist,
                    album = c.getString(album) ?: "Unknown album",
                    albumId = c.getLong(albumId),
                    durationMs = durationMs,
                    uri = ContentUris.withAppendedId(collection, mediaId).toString(),
                    folder = relativePath,
                    dateAddedSeconds = c.getLong(added)
                )

                // Primary key = physical storage location + filename. Size/duration are
                // included to avoid collapsing genuinely different files with odd metadata.
                val storageKey = buildString {
                    append(relativePath.lowercase(Locale.ROOT))
                    append('|')
                    append(fileName.lowercase(Locale.ROOT))
                    append('|')
                    append(fileSize)
                    append('|')
                    append(durationMs)
                }

                // If an OEM returns an empty DISPLAY_NAME, fall back to a conservative
                // metadata key. This still removes obvious duplicated MediaStore rows.
                val key = if (fileName.isNotBlank()) storageKey else {
                    "meta|${songTitle.lowercase(Locale.ROOT)}|${songArtist.lowercase(Locale.ROOT)}|$durationMs|$fileSize"
                }

                uniqueSongs.putIfAbsent(key, song)
            }
        }

        return uniqueSongs.values.toList()
    }
}
