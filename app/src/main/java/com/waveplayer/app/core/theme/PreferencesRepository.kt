package com.waveplayer.app.core.theme

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.waveplayer.app.model.AppPreferences
import com.waveplayer.app.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.waveDataStore: DataStore<Preferences> by preferencesDataStore(name = "wave_preferences")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val ARTWORK_COLOR = booleanPreferencesKey("artwork_color")
        val ACCENT_HEX = longPreferencesKey("accent_hex")
        val COVER_CORNER_DP = intPreferencesKey("cover_corner_dp")
        val COMPACT_LIST = booleanPreferencesKey("compact_list")
        val BLUR_LYRICS = booleanPreferencesKey("blur_lyrics")
        val LYRICS_FONT_SP = intPreferencesKey("lyrics_font_sp")
        val MIN_DURATION_SEC = intPreferencesKey("min_duration_sec")
        val WIFI_ONLY_ONLINE_FEED = booleanPreferencesKey("wifi_only_online_feed")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = stringPreferencesKey("eq_preset")
        val EQ_BANDS = stringPreferencesKey("eq_bands")
        val BASS_BOOST = intPreferencesKey("bass_boost")
        val VIRTUALIZER = intPreferencesKey("virtualizer")
    }

    val preferencesFlow: Flow<AppPreferences> = context.waveDataStore.data.map { prefs ->
        val themeMode = runCatching {
            ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.AMOLED.name)
        }.getOrDefault(ThemeMode.AMOLED)

        val bands = (prefs[Keys.EQ_BANDS] ?: "0,0,0,0,0")
            .split(",")
            .mapNotNull { it.toIntOrNull() }
            .ifEmpty { listOf(0, 0, 0, 0, 0) }

        AppPreferences(
            themeMode = themeMode,
            useDynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            useArtworkColor = prefs[Keys.ARTWORK_COLOR] ?: true,
            accentColorHex = prefs[Keys.ACCENT_HEX] ?: 0xFF8B5CF6,
            coverCornerDp = prefs[Keys.COVER_CORNER_DP] ?: 20,
            compactList = prefs[Keys.COMPACT_LIST] ?: false,
            blurInactiveLyrics = prefs[Keys.BLUR_LYRICS] ?: true,
            lyricsFontSizeSp = prefs[Keys.LYRICS_FONT_SP] ?: 22,
            minTrackDurationSec = prefs[Keys.MIN_DURATION_SEC] ?: 20,
            wifiOnlyOnlineFeed = prefs[Keys.WIFI_ONLY_ONLINE_FEED] ?: false,
            eqEnabled = prefs[Keys.EQ_ENABLED] ?: false,
            eqPresetName = prefs[Keys.EQ_PRESET] ?: "Обычный",
            eqBandsDb = bands,
            bassBoostStrength = prefs[Keys.BASS_BOOST] ?: 0,
            virtualizerStrength = prefs[Keys.VIRTUALIZER] ?: 0
        )
    }

    suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        context.waveDataStore.edit { prefs ->
            val current = AppPreferences(
                themeMode = runCatching {
                    ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.AMOLED.name)
                }.getOrDefault(ThemeMode.AMOLED),
                useDynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
                useArtworkColor = prefs[Keys.ARTWORK_COLOR] ?: true,
                accentColorHex = prefs[Keys.ACCENT_HEX] ?: 0xFF8B5CF6,
                coverCornerDp = prefs[Keys.COVER_CORNER_DP] ?: 20,
                compactList = prefs[Keys.COMPACT_LIST] ?: false,
                blurInactiveLyrics = prefs[Keys.BLUR_LYRICS] ?: true,
                lyricsFontSizeSp = prefs[Keys.LYRICS_FONT_SP] ?: 22,
                minTrackDurationSec = prefs[Keys.MIN_DURATION_SEC] ?: 20,
                wifiOnlyOnlineFeed = prefs[Keys.WIFI_ONLY_ONLINE_FEED] ?: false,
                eqEnabled = prefs[Keys.EQ_ENABLED] ?: false,
                eqPresetName = prefs[Keys.EQ_PRESET] ?: "Обычный",
                eqBandsDb = (prefs[Keys.EQ_BANDS] ?: "0,0,0,0,0")
                    .split(",").mapNotNull { it.toIntOrNull() }.ifEmpty { listOf(0, 0, 0, 0, 0) },
                bassBoostStrength = prefs[Keys.BASS_BOOST] ?: 0,
                virtualizerStrength = prefs[Keys.VIRTUALIZER] ?: 0
            )
            val updated = transform(current)
            prefs[Keys.THEME_MODE] = updated.themeMode.name
            prefs[Keys.DYNAMIC_COLOR] = updated.useDynamicColor
            prefs[Keys.ARTWORK_COLOR] = updated.useArtworkColor
            prefs[Keys.ACCENT_HEX] = updated.accentColorHex
            prefs[Keys.COVER_CORNER_DP] = updated.coverCornerDp
            prefs[Keys.COMPACT_LIST] = updated.compactList
            prefs[Keys.BLUR_LYRICS] = updated.blurInactiveLyrics
            prefs[Keys.LYRICS_FONT_SP] = updated.lyricsFontSizeSp
            prefs[Keys.MIN_DURATION_SEC] = updated.minTrackDurationSec
            prefs[Keys.WIFI_ONLY_ONLINE_FEED] = updated.wifiOnlyOnlineFeed
            prefs[Keys.EQ_ENABLED] = updated.eqEnabled
            prefs[Keys.EQ_PRESET] = updated.eqPresetName
            prefs[Keys.EQ_BANDS] = updated.eqBandsDb.joinToString(",")
            prefs[Keys.BASS_BOOST] = updated.bassBoostStrength
            prefs[Keys.VIRTUALIZER] = updated.virtualizerStrength
        }
    }
}
