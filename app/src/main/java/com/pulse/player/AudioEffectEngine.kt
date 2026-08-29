package com.pulse.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import kotlin.math.roundToInt

/**
 * Process-local audio-effect bridge for Pulse playback.
 * Effects are attached to ExoPlayer's current audio session.
 */
object AudioEffectEngine {
    private var sessionId: Int = 0
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null

    @Synchronized
    fun attach(audioSessionId: Int, store: AppStateStore) {
        if (audioSessionId <= 0) return
        if (audioSessionId == sessionId && (equalizer != null || bassBoost != null || virtualizer != null)) {
            applyStored(store)
            return
        }
        release()
        sessionId = audioSessionId
        equalizer = runCatching { Equalizer(0, audioSessionId).apply { enabled = store.eqEnabled } }.getOrNull()
        bassBoost = runCatching { BassBoost(0, audioSessionId).apply { enabled = store.bassEnabled } }.getOrNull()
        virtualizer = runCatching { Virtualizer(0, audioSessionId).apply { enabled = store.virtualizerEnabled } }.getOrNull()
        applyStored(store)
    }

    @Synchronized
    fun applyStored(store: AppStateStore) {
        setEqEnabled(store.eqEnabled)
        store.eqBands.forEachIndexed { index, value -> setLogicalBand(index, value) }
        setBassEnabled(store.bassEnabled)
        setBassStrength(store.bassStrength)
        setVirtualizerEnabled(store.virtualizerEnabled)
        setVirtualizerStrength(store.virtualizerStrength)
    }

    @Synchronized
    fun setEqEnabled(enabled: Boolean): Boolean {
        return runCatching { equalizer?.enabled = enabled; equalizer != null }.getOrDefault(false)
    }

    /** value is normalized from -1f to +1f. */
    @Synchronized
    fun setLogicalBand(logicalIndex: Int, value: Float): Boolean {
        val eq = equalizer ?: return false
        return runCatching {
            val bandCount = eq.numberOfBands.toInt().coerceAtLeast(1)
            val physicalIndex = if (bandCount == 1) 0 else
                (logicalIndex.coerceIn(0, 9) * (bandCount - 1) / 9f).roundToInt()
            val range = eq.bandLevelRange
            val min = range[0].toInt()
            val max = range[1].toInt()
            val normalized = value.coerceIn(-1f, 1f)
            val level = if (normalized >= 0f) {
                (normalized * max).roundToInt()
            } else {
                ((-normalized) * min).roundToInt()
            }.coerceIn(min, max)
            eq.setBandLevel(physicalIndex.toShort(), level.toShort())
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun setBassEnabled(enabled: Boolean): Boolean = runCatching {
        bassBoost?.enabled = enabled
        bassBoost != null
    }.getOrDefault(false)

    /** strength from 0f to 1f */
    @Synchronized
    fun setBassStrength(strength: Float): Boolean = runCatching {
        bassBoost?.setStrength((strength.coerceIn(0f, 1f) * 1000).roundToInt().toShort())
        bassBoost != null
    }.getOrDefault(false)

    @Synchronized
    fun setVirtualizerEnabled(enabled: Boolean): Boolean = runCatching {
        virtualizer?.enabled = enabled
        virtualizer != null
    }.getOrDefault(false)

    /** strength from 0f to 1f */
    @Synchronized
    fun setVirtualizerStrength(strength: Float): Boolean = runCatching {
        virtualizer?.setStrength((strength.coerceIn(0f, 1f) * 1000).roundToInt().toShort())
        virtualizer != null
    }.getOrDefault(false)

    fun capabilities(): Triple<Boolean, Boolean, Boolean> = Triple(equalizer != null, bassBoost != null, virtualizer != null)

    @Synchronized
    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        sessionId = 0
    }
}
