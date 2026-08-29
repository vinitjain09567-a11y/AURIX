package com.pulse.player

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long = -1L,
    val durationMs: Long,
    val uri: String,
    val folder: String,
    val dateAddedSeconds: Long = 0L
)
