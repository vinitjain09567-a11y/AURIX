package com.pulse.player

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

class AppStateStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("pulse_state", Context.MODE_PRIVATE)


    var tutorialSeen: Boolean
        get() = prefs.getBoolean("tutorial_seen", false)
        set(value) { prefs.edit().putBoolean("tutorial_seen", value).apply() }

    fun shouldShowFirstRunTutorial(): Boolean {
        if (tutorialSeen) return false
        return runCatching {
            val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            info.firstInstallTime == info.lastUpdateTime
        }.getOrDefault(true)
    }

    fun likedIds(): Set<Long> = prefs.getStringSet("liked", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

    fun toggleLiked(id: Long): Boolean {
        val ids = prefs.getStringSet("liked", emptySet()).orEmpty().toMutableSet()
        val key = id.toString()
        val nowLiked = if (ids.contains(key)) { ids.remove(key); false } else { ids.add(key); true }
        prefs.edit().putStringSet("liked", ids).apply()
        return nowLiked
    }

    fun playCount(id: Long): Int = prefs.getInt("plays_$id", 0)

    fun recordPlay(id: Long) {
        prefs.edit().putInt("plays_$id", playCount(id) + 1).apply()
        val recents = recentIds().toMutableList()
        recents.remove(id)
        recents.add(0, id)
        while (recents.size > 50) recents.removeAt(recents.lastIndex)
        prefs.edit().putString("recents", recents.joinToString(",")).apply()
    }

    fun recentIds(): List<Long> = prefs.getString("recents", "").orEmpty()
        .split(',').mapNotNull { it.toLongOrNull() }

    fun quickQueueIds(): List<Long> = prefs.getString("quick_queue", "").orEmpty()
        .split(',').mapNotNull { it.toLongOrNull() }

    fun addToQuickQueue(id: Long) {
        val queue = quickQueueIds().toMutableList()
        if (!queue.contains(id)) queue.add(id)
        prefs.edit().putString("quick_queue", queue.joinToString(",")).apply()
    }

    fun clearQuickQueue() = prefs.edit().remove("quick_queue").apply()

    var minimalist: Boolean
        get() = prefs.getBoolean("minimalist", false)
        set(value) { prefs.edit().putBoolean("minimalist", value).apply() }

    var pureBlack: Boolean
        get() = prefs.getBoolean("pure_black", false)
        set(value) { prefs.edit().putBoolean("pure_black", value).apply() }

    var dynamicColor: Boolean
        get() = prefs.getBoolean("dynamic_color", true)
        set(value) { prefs.edit().putBoolean("dynamic_color", value).apply() }

    var smartCaching: Boolean
        get() = prefs.getBoolean("smart_caching", true)
        set(value) { prefs.edit().putBoolean("smart_caching", value).apply() }

    var customBackgroundEnabled: Boolean
        get() = prefs.getBoolean("custom_background_enabled", false)
        set(value) { prefs.edit().putBoolean("custom_background_enabled", value).apply() }

    var backgroundColor: Int
        get() = prefs.getInt("background_color", 0xFF000000.toInt())
        set(value) { prefs.edit().putInt("background_color", value).apply() }

    var appLockEnabled: Boolean
        get() = prefs.getBoolean("app_lock_enabled", false)
        set(value) { prefs.edit().putBoolean("app_lock_enabled", value).apply() }

    var biometricUnlockEnabled: Boolean
        get() = prefs.getBoolean("biometric_unlock_enabled", false)
        set(value) { prefs.edit().putBoolean("biometric_unlock_enabled", value).apply() }

    fun hasPin(): Boolean = prefs.contains("pin_hash") && prefs.contains("pin_salt")

    fun setPin(pin: String) {
        require(pin.matches(Regex("\\d{4}"))) { "PIN must be exactly 4 digits" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = pinHash(pin, salt)
        prefs.edit()
            .putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("pin_hash", Base64.encodeToString(hash, Base64.NO_WRAP))
            .apply()
    }

    fun verifyPin(pin: String): Boolean {
        val saltText = prefs.getString("pin_salt", null) ?: return false
        val expectedText = prefs.getString("pin_hash", null) ?: return false
        return runCatching {
            val salt = Base64.decode(saltText, Base64.NO_WRAP)
            val expected = Base64.decode(expectedText, Base64.NO_WRAP)
            MessageDigest.isEqual(expected, pinHash(pin, salt))
        }.getOrDefault(false)
    }

    private fun pinHash(pin: String, salt: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        repeat(12000) { digest.update(pin.toByteArray(Charsets.UTF_8)) }
        return digest.digest()
    }

    var edgeLightingEnabled: Boolean
        get() = prefs.getBoolean("edge_lighting_enabled", true)
        set(value) { prefs.edit().putBoolean("edge_lighting_enabled", value).apply() }

    var edgeLightingColor: Int
        get() = prefs.getInt("edge_lighting_color", 0xFF80D8FF.toInt())
        set(value) { prefs.edit().putInt("edge_lighting_color", value).apply() }

    var edgeLightingWidth: Float
        get() = prefs.getFloat("edge_lighting_width", 8f)
        set(value) { prefs.edit().putFloat("edge_lighting_width", value.coerceIn(3f, 18f)).apply() }

    var edgeLightingIntensity: Float
        get() = prefs.getFloat("edge_lighting_intensity", 0.75f)
        set(value) { prefs.edit().putFloat("edge_lighting_intensity", value.coerceIn(0.25f, 1f)).apply() }

    var edgeLightingSpeed: Float
        get() = prefs.getFloat("edge_lighting_speed", 1f)
        set(value) { prefs.edit().putFloat("edge_lighting_speed", value.coerceIn(0.5f, 2f)).apply() }

    var edgeLightingStyle: String
        get() = prefs.getString("edge_lighting_style", "Wave") ?: "Wave"
        set(value) { prefs.edit().putString("edge_lighting_style", value).apply() }

    var systemWideEdgeLighting: Boolean
        get() = prefs.getBoolean("system_wide_edge", false)
        set(value) { prefs.edit().putBoolean("system_wide_edge", value).apply() }

    var eqEnabled: Boolean
        get() = prefs.getBoolean("eq_enabled", true)
        set(value) { prefs.edit().putBoolean("eq_enabled", value).apply() }

    var eqBands: List<Float>
        get() = (0..9).map { prefs.getFloat("eq_band_$it", 0f) }
        set(values) {
            val e = prefs.edit()
            (0..9).forEach { i -> e.putFloat("eq_band_$i", values.getOrElse(i) { 0f }.coerceIn(-1f, 1f)) }
            e.apply()
        }

    fun setEqBand(index: Int, value: Float) {
        if (index in 0..9) prefs.edit().putFloat("eq_band_$index", value.coerceIn(-1f, 1f)).apply()
    }

    var eqPreset: String
        get() = prefs.getString("eq_preset", "Flat") ?: "Flat"
        set(value) { prefs.edit().putString("eq_preset", value).apply() }

    var bassEnabled: Boolean
        get() = prefs.getBoolean("bass_enabled", false)
        set(value) { prefs.edit().putBoolean("bass_enabled", value).apply() }

    var bassStrength: Float
        get() = prefs.getFloat("bass_strength", 0.5f)
        set(value) { prefs.edit().putFloat("bass_strength", value.coerceIn(0f, 1f)).apply() }

    var virtualizerEnabled: Boolean
        get() = prefs.getBoolean("virtualizer_enabled", false)
        set(value) { prefs.edit().putBoolean("virtualizer_enabled", value).apply() }

    var virtualizerStrength: Float
        get() = prefs.getFloat("virtualizer_strength", 0.35f)
        set(value) { prefs.edit().putFloat("virtualizer_strength", value.coerceIn(0f, 1f)).apply() }

    // Pulse v2.5: outside edge lighting has its own independent customization.
    var outsideEdgeLightingColor: Int
        get() = prefs.getInt("outside_edge_color", edgeLightingColor)
        set(value) { prefs.edit().putInt("outside_edge_color", value).apply() }

    var outsideEdgeLightingWidth: Float
        get() = prefs.getFloat("outside_edge_width", edgeLightingWidth)
        set(value) { prefs.edit().putFloat("outside_edge_width", value.coerceIn(3f, 24f)).apply() }

    var outsideEdgeLightingIntensity: Float
        get() = prefs.getFloat("outside_edge_intensity", edgeLightingIntensity)
        set(value) { prefs.edit().putFloat("outside_edge_intensity", value.coerceIn(0.25f, 1f)).apply() }

    var outsideEdgeLightingSpeed: Float
        get() = prefs.getFloat("outside_edge_speed", edgeLightingSpeed)
        set(value) { prefs.edit().putFloat("outside_edge_speed", value.coerceIn(0.5f, 2f)).apply() }

    var outsideEdgeLightingStyle: String
        get() = prefs.getString("outside_edge_style", edgeLightingStyle) ?: edgeLightingStyle
        set(value) { prefs.edit().putString("outside_edge_style", value).apply() }

    var libraryGridView: Boolean
        get() = prefs.getBoolean("library_grid_view", false)
        set(value) { prefs.edit().putBoolean("library_grid_view", value).apply() }

    var playbackSpeed: Float
        get() = prefs.getFloat("playback_speed", 1f)
        set(value) { prefs.edit().putFloat("playback_speed", value.coerceIn(0.5f, 2f)).apply() }


    // Pulse v2.8: persistent playback resume state.
    var resumeMediaId: Long
        get() = prefs.getLong("resume_media_id", -1L)
        set(value) { prefs.edit().putLong("resume_media_id", value).apply() }

    var resumePositionMs: Long
        get() = prefs.getLong("resume_position_ms", 0L)
        set(value) { prefs.edit().putLong("resume_position_ms", value.coerceAtLeast(0L)).apply() }

    var resumeQueueIds: List<Long>
        get() = prefs.getString("resume_queue_ids", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
        set(value) { prefs.edit().putString("resume_queue_ids", value.joinToString(",")).apply() }

    var resumeShuffle: Boolean
        get() = prefs.getBoolean("resume_shuffle", false)
        set(value) { prefs.edit().putBoolean("resume_shuffle", value).apply() }

    var resumeRepeatMode: Int
        get() = prefs.getInt("resume_repeat_mode", 0)
        set(value) { prefs.edit().putInt("resume_repeat_mode", value).apply() }

    var sleepTimerEndMs: Long
        get() = prefs.getLong("sleep_timer_end", 0L)
        set(value) { prefs.edit().putLong("sleep_timer_end", value).apply() }

    var sleepFadeMinutes: Int
        get() = prefs.getInt("sleep_fade_minutes", 2)
        set(value) { prefs.edit().putInt("sleep_fade_minutes", value.coerceIn(1, 5)).apply() }

    var sleepStopAtTrackEnd: Boolean
        get() = prefs.getBoolean("sleep_stop_at_track_end", false)
        set(value) { prefs.edit().putBoolean("sleep_stop_at_track_end", value).apply() }

    // Pulse v2.9 Advanced Lab settings.
    var waveformZoom: Float
        get() = prefs.getFloat("waveform_zoom", 1f)
        set(value) { prefs.edit().putFloat("waveform_zoom", value.coerceIn(1f, 6f)).apply() }

    var gestureControlsEnabled: Boolean
        get() = prefs.getBoolean("gesture_controls", true)
        set(value) { prefs.edit().putBoolean("gesture_controls", value).apply() }

    var offlineLrcEnabled: Boolean
        get() = prefs.getBoolean("offline_lrc", true)
        set(value) { prefs.edit().putBoolean("offline_lrc", value).apply() }

    var lyricSyncOffsetMs: Long
        get() = prefs.getLong("lyric_sync_offset_ms", 0L)
        set(value) { prefs.edit().putLong("lyric_sync_offset_ms", value.coerceIn(-10_000L, 10_000L)).apply() }

    // Pulse v3.3 automatic offline lyrics.
    var autoLyricsEnabled: Boolean
        get() = prefs.getBoolean("auto_lyrics_enabled", true)
        set(value) { prefs.edit().putBoolean("auto_lyrics_enabled", value).apply() }

    var autoLyricsWifiOnly: Boolean
        get() = prefs.getBoolean("auto_lyrics_wifi_only", true)
        set(value) { prefs.edit().putBoolean("auto_lyrics_wifi_only", value).apply() }

    var autoLyricsOverwrite: Boolean
        get() = prefs.getBoolean("auto_lyrics_overwrite", false)
        set(value) { prefs.edit().putBoolean("auto_lyrics_overwrite", value).apply() }

    var lastAutoLyricsScanMs: Long
        get() = prefs.getLong("last_auto_lyrics_scan_ms", 0L)
        set(value) { prefs.edit().putLong("last_auto_lyrics_scan_ms", value).apply() }

    var reactiveVisualizerEnabled: Boolean
        get() = prefs.getBoolean("reactive_visualizer", true)
        set(value) { prefs.edit().putBoolean("reactive_visualizer", value).apply() }

    var visualizerStyle: String
        get() = prefs.getString("visualizer_style", "Oscilloscope") ?: "Oscilloscope"
        set(value) { prefs.edit().putString("visualizer_style", value).apply() }

    var cyberTheme: String
        get() = prefs.getString("cyber_theme", "Pulse Black") ?: "Pulse Black"
        set(value) { prefs.edit().putString("cyber_theme", value).apply() }

    var djCrossfadeCurve: String
        get() = prefs.getString("dj_crossfade_curve", "Linear") ?: "Linear"
        set(value) { prefs.edit().putString("dj_crossfade_curve", value).apply() }

    var djTempoMatchEnabled: Boolean
        get() = prefs.getBoolean("dj_tempo_match", false)
        set(value) { prefs.edit().putBoolean("dj_tempo_match", value).apply() }

    var pitchBend: Float
        get() = prefs.getFloat("pitch_bend", 0f)
        set(value) { prefs.edit().putFloat("pitch_bend", value.coerceIn(-0.08f, 0.08f)).apply() }

    var glyphSyncEnabled: Boolean
        get() = prefs.getBoolean("glyph_sync", false)
        set(value) { prefs.edit().putBoolean("glyph_sync", value).apply() }

    fun localLrc(mediaId: Long): String? = prefs.getString("local_lrc_$mediaId", null)

    fun setLocalLrc(mediaId: Long, text: String?) {
        val e = prefs.edit()
        if (text.isNullOrBlank()) e.remove("local_lrc_$mediaId") else e.putString("local_lrc_$mediaId", text)
        e.apply()
    }


    // Pulse v3.2 immersive playback controls.
    var cyberHudEnabled: Boolean
        get() = prefs.getBoolean("cyber_hud_enabled", false)
        set(value) { prefs.edit().putBoolean("cyber_hud_enabled", value).apply() }

    var hologramEnabled: Boolean
        get() = prefs.getBoolean("hologram_enabled", false)
        set(value) { prefs.edit().putBoolean("hologram_enabled", value).apply() }

    var hologramModel: String
        get() = prefs.getString("hologram_model", "Sphere") ?: "Sphere"
        set(value) { prefs.edit().putString("hologram_model", value).apply() }

    var bassHapticsEnabled: Boolean
        get() = prefs.getBoolean("bass_haptics_enabled", false)
        set(value) { prefs.edit().putBoolean("bass_haptics_enabled", value).apply() }

    var bassHapticsStrength: Int
        get() = prefs.getInt("bass_haptics_strength", 2)
        set(value) { prefs.edit().putInt("bass_haptics_strength", value.coerceIn(1, 3)).apply() }

    var soundboardEnabled: Boolean
        get() = prefs.getBoolean("soundboard_enabled", true)
        set(value) { prefs.edit().putBoolean("soundboard_enabled", value).apply() }

    var liquidTransitionsEnabled: Boolean
        get() = prefs.getBoolean("liquid_transitions_enabled", true)
        set(value) { prefs.edit().putBoolean("liquid_transitions_enabled", value).apply() }

    var modularWorkspaceEnabled: Boolean
        get() = prefs.getBoolean("modular_workspace_enabled", true)
        set(value) { prefs.edit().putBoolean("modular_workspace_enabled", value).apply() }

    fun moduleX(id: String): Float = prefs.getFloat("module_${id}_x", 0f)
    fun moduleY(id: String): Float = prefs.getFloat("module_${id}_y", 0f)
    fun moduleScale(id: String): Float = prefs.getFloat("module_${id}_scale", 1f)
    fun saveModuleLayout(id: String, x: Float, y: Float, scale: Float) {
        prefs.edit()
            .putFloat("module_${id}_x", x)
            .putFloat("module_${id}_y", y)
            .putFloat("module_${id}_scale", scale.coerceIn(.75f, 1.45f))
            .apply()
    }

}
