package com.pulse.player

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore

class VideoRepository(private val context: Context) {
    fun scan(): List<VideoItem> {
        val out = mutableListOf<VideoItem>()
        val p = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.TITLE, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.RELATIVE_PATH)
        context.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, p, null, null, "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { c ->
            val id=c.getColumnIndexOrThrow(MediaStore.Video.Media._ID); val title=c.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
            val dur=c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION); val path=c.getColumnIndexOrThrow(MediaStore.Video.Media.RELATIVE_PATH)
            while(c.moveToNext()) { val mid=c.getLong(id); out += VideoItem(mid,c.getString(title)?:"Video",ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,mid).toString(),c.getLong(dur),c.getString(path)?:"Videos") }
        }
        return out
    }
}
