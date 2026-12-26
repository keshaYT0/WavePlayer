package com.waveplayer.app.core.audio

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.util.Log
import com.waveplayer.app.model.AppPreferences

data class EqualizerBandInfo(
    val index: Int,
    val centerFreqHz: Int,
    val levelDb: Int
)

object BuiltInEqPresets {
    val presets: Map<String, List<Int>> = linkedMapOf(
        "Обычный" to listOf(0, 0, 0, 0, 0),
        "Бас" to listOf(5, 4, 1, 0, 2),
        "Рок" to listOf(4, 2, -1, 2, 4),
        "Поп" to listOf(-1, 2, 4, 2, 0),
        "Электроника" to listOf(5, 3, 0, 2, 4),
        "Вокал" to listOf(-2, -1, 4, 3, 1),
        "Джаз" to listOf(2, 1, 0, 2, 3),
        "Классика" to listOf(3, 2, 0, 1, 3)
    )
}

class EqualizerManager {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var attachedSessionId: Int = 0

    var minLevelMb: Int = -1500
        private set
    var maxLevelMb: Int = 1500
        private set
    var bandFreqsHz: List<Int> = listOf(60, 230, 910, 3600, 14000)
        private set

    fun attachToSession(sessionId: Int) {
        if (sessionId <= 0 || sessionId == attachedSessionId) return
        release()
        attachedSessionId = sessionId
        try {
            equalizer = Equalizer(0, sessionId).apply {
                val range = bandLevelRange
                if (range != null && range.size >= 2) {
                    minLevelMb = range[0].toInt()
                    maxLevelMb = range[1].toInt()
                }
                val num = numberOfBands.toInt()
                bandFreqsHz = (0 until num).map { band ->
                    getCenterFreq(band.toShort()) / 1000
                }
            }
        } catch (e: Throwable) {
            Log.w("EqualizerManager", "Equalizer unavailable: ${e.message}")
            equalizer = null
        }

        try {
            bassBoost = BassBoost(0, sessionId)
        } catch (e: Throwable) {
            Log.w("EqualizerManager", "BassBoost unavailable: ${e.message}")
            bassBoost = null
        }

        try {
            virtualizer = Virtualizer(0, sessionId)
        } catch (e: Throwable) {
            Log.w("EqualizerManager", "Virtualizer unavailable: ${e.message}")
            virtualizer = null
        }
    }

    fun apply(preferences: AppPreferences) {
        val enabled = preferences.eqEnabled
        try {
            equalizer?.let { eq ->
                eq.enabled = enabled
                val count = eq.numberOfBands.toInt()
                for (i in 0 until count) {
                    val db = preferences.eqBandsDb.getOrElse(i) { 0 }.coerceIn(-6, 6)
                    val mb = (db * 100).coerceIn(minLevelMb, maxLevelMb)
                    eq.setBandLevel(i.toShort(), mb.toShort())
                }
            }
        } catch (e: Throwable) {
            Log.w("EqualizerManager", "Failed to apply EQ bands: ${e.message}")
        }

        try {
            bassBoost?.let { bb ->
                bb.enabled = enabled && preferences.bassBoostStrength > 0
                if (bb.strengthSupported) {
                    bb.setStrength((preferences.bassBoostStrength * 10).coerceIn(0, 1000).toShort())
                }
            }
        } catch (e: Throwable) {
            Log.w("EqualizerManager", "Failed to apply BassBoost: ${e.message}")
        }

        try {
            virtualizer?.let { v ->
                v.enabled = enabled && preferences.virtualizerStrength > 0
                if (v.strengthSupported) {
                    v.setStrength((preferences.virtualizerStrength * 10).coerceIn(0, 1000).toShort())
                }
            }
        } catch (e: Throwable) {
            Log.w("EqualizerManager", "Failed to apply Virtualizer: ${e.message}")
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        attachedSessionId = 0
    }
}
