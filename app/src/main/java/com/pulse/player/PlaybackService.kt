package com.pulse.player

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlin.math.sqrt

class PlaybackService : MediaSessionService(), SensorEventListener {
    private var mediaSession: MediaSession? = null
    private val handler = Handler(Looper.getMainLooper())
    private var playbackPlayer: ExoPlayer? = null
    private var sensorManager: SensorManager? = null
    private var lastShakeAt = 0L

    private val keepAlive = object : Runnable {
        override fun run() {
            val store = AppStateStore(this@PlaybackService)
            val player = playbackPlayer

            // Keep the outside overlay alive only while playback is active.
            val shouldShow = player?.isPlaying == true && store.systemWideEdgeLighting && Settings.canDrawOverlays(this@PlaybackService)
            val overlay = Intent(this@PlaybackService, EdgeOverlayService::class.java)
            if (shouldShow) startService(overlay) else stopService(overlay)

            // Persist the active queue and exact position even while paused. This lets Pulse
            // restore the last song after the app/service is closed and later reopened.
            if (player != null && player.mediaItemCount > 0) {
                player.currentMediaItem?.mediaId?.toLongOrNull()?.let { store.resumeMediaId = it }
                store.resumePositionMs = player.currentPosition.coerceAtLeast(0L)
                store.resumeQueueIds = (0 until player.mediaItemCount).mapNotNull { index ->
                    player.getMediaItemAt(index).mediaId.toLongOrNull()
                }
                store.resumeShuffle = player.shuffleModeEnabled
                store.resumeRepeatMode = player.repeatMode
            }

            // Pulse v2.5 sleep timer with a gradual fade-out.
            val end = store.sleepTimerEndMs
            if (end > 0L && player != null) {
                val now = System.currentTimeMillis()
                val remaining = end - now
                val fadeMs = store.sleepFadeMinutes.coerceIn(1, 5) * 60_000L
                player.volume = when {
                    remaining > fadeMs -> 1f
                    remaining > 0L -> (remaining.toFloat() / fadeMs.toFloat()).coerceIn(.05f, 1f)
                    store.sleepStopAtTrackEnd -> .12f
                    else -> 0f
                }

                if (remaining <= 0L) {
                    if (store.sleepStopAtTrackEnd) {
                        val duration = player.duration
                        val nearEnd = duration > 0L && duration - player.currentPosition <= 1_200L
                        if (nearEnd || player.playbackState == Player.STATE_ENDED) {
                            player.pause(); player.volume = 1f; store.sleepTimerEndMs = 0L
                        }
                    } else {
                        player.pause(); player.volume = 1f; store.sleepTimerEndMs = 0L
                    }
                }
            } else if (player != null && player.volume < .99f) {
                player.volume = 1f
            }
            handler.postDelayed(this, 750L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val stateStore = AppStateStore(this)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (stateStore.smartCaching) 30_000 else 10_000,
                if (stateStore.smartCaching) 60_000 else 20_000,
                1_000,
                2_000
            ).build()

        val player = ExoPlayer.Builder(this).setLoadControl(loadControl).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(), true
            )
            setHandleAudioBecomingNoisy(true)
            setPlaybackSpeed(stateStore.playbackSpeed)
        }
        playbackPlayer = player

        // Restore the previous session as PAUSED. Pressing Play continues from the exact
        // saved position instead of starting the track from 0:00.
        runCatching {
            val savedId = stateStore.resumeMediaId
            if (savedId >= 0L) {
                val availableSongs = MusicRepository(this).scan()
                val byId = availableSongs.associateBy { it.id }
                val restoredSongs = stateStore.resumeQueueIds.mapNotNull { byId[it] }.ifEmpty {
                    listOfNotNull(byId[savedId])
                }
                if (restoredSongs.isNotEmpty()) {
                    val items = restoredSongs.map { song ->
                        MediaItem.Builder()
                            .setUri(song.uri)
                            .setMediaId(song.id.toString())
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle(song.title)
                                    .setArtist(song.artist)
                                    .setAlbumTitle(song.album)
                                    .build()
                            )
                            .build()
                    }
                    val index = restoredSongs.indexOfFirst { it.id == savedId }.coerceAtLeast(0)
                    player.setMediaItems(items, index, stateStore.resumePositionMs.coerceAtLeast(0L))
                    player.shuffleModeEnabled = stateStore.resumeShuffle
                    player.repeatMode = stateStore.resumeRepeatMode
                    player.prepare()
                    player.pause()
                }
            }
        }

        handler.post(keepAlive)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AudioEffectEngine.attach(audioSessionId, stateStore)
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val i = Intent(this@PlaybackService, EdgeOverlayService::class.java)
                if (isPlaying && stateStore.systemWideEdgeLighting && Settings.canDrawOverlays(this@PlaybackService)) startService(i)
                else stopService(i)
            }
        })
        mediaSession = MediaSession.Builder(this, player).build()
    }

    // Shake-to-extend: when a sleep timer is active, a deliberate shake adds 5 minutes.
    override fun onSensorChanged(event: SensorEvent?) {
        val e = event ?: return
        if (e.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = e.values[0] / SensorManager.GRAVITY_EARTH
        val y = e.values[1] / SensorManager.GRAVITY_EARTH
        val z = e.values[2] / SensorManager.GRAVITY_EARTH
        val force = sqrt(x * x + y * y + z * z)
        val now = System.currentTimeMillis()
        if (force > 2.7f && now - lastShakeAt > 2500L) {
            val store = AppStateStore(this)
            if (store.sleepTimerEndMs > now) {
                store.sleepTimerEndMs += 5 * 60_000L
                lastShakeAt = now
            }
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val player = playbackPlayer
        val store = AppStateStore(this)
        when (intent?.action) {
            ACTION_TOGGLE -> if (player?.isPlaying == true) player.pause() else player?.play()
            ACTION_PREVIOUS -> player?.seekToPreviousMediaItem()
            ACTION_NEXT -> player?.seekToNextMediaItem()
            ACTION_SPEED -> {
                val next = when {
                    store.playbackSpeed < .99f -> 1f
                    store.playbackSpeed < 1.24f -> 1.25f
                    store.playbackSpeed < 1.49f -> 1.5f
                    store.playbackSpeed < 1.99f -> 2f
                    else -> .75f
                }
                store.playbackSpeed = next; player?.setPlaybackSpeed(next)
            }
            ACTION_SLEEP_10 -> {
                val now = System.currentTimeMillis()
                store.sleepTimerEndMs = maxOf(store.sleepTimerEndMs, now) + 10 * 60_000L
            }
            ACTION_LIKE -> player?.currentMediaItem?.mediaId?.toLongOrNull()?.let { store.toggleLiked(it) }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        playbackPlayer?.let { player ->
            if (player.mediaItemCount > 0) {
                val store = AppStateStore(this)
                player.currentMediaItem?.mediaId?.toLongOrNull()?.let { store.resumeMediaId = it }
                store.resumePositionMs = player.currentPosition.coerceAtLeast(0L)
                store.resumeQueueIds = (0 until player.mediaItemCount).mapNotNull { index ->
                    player.getMediaItemAt(index).mediaId.toLongOrNull()
                }
                store.resumeShuffle = player.shuffleModeEnabled
                store.resumeRepeatMode = player.repeatMode
            }
        }
        handler.removeCallbacks(keepAlive)
        sensorManager?.unregisterListener(this)
        playbackPlayer = null
        stopService(Intent(this, EdgeOverlayService::class.java))
        AudioEffectEngine.release()
        mediaSession?.run { player.release(); release() }
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_TOGGLE = "com.pulse.player.TOGGLE"
        const val ACTION_PREVIOUS = "com.pulse.player.PREVIOUS"
        const val ACTION_NEXT = "com.pulse.player.NEXT"
        const val ACTION_SPEED = "com.pulse.player.SPEED"
        const val ACTION_SLEEP_10 = "com.pulse.player.SLEEP_10"
        const val ACTION_LIKE = "com.pulse.player.LIKE"
    }

}
