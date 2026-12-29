package com.waveplayer.app.model

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String = "",
    val year: Int = 0,
    val durationMs: Long,
    val uri: String,
    val artworkUri: String? = null,
    val folderPath: String = "",
    val format: String = "MP3",
    val isDownloaded: Boolean = false,
    val isOnlineStream: Boolean = false,
    val onlineSource: String? = null,
    val onlineStreamUrl: String? = null
) {
    val displayArtist: String
        get() = artist.ifBlank { "Неизвестный исполнитель" }

    val displayAlbum: String
        get() = album.ifBlank { "Без альбома" }

    val folderName: String
        get() = folderPath.trimEnd('/').substringAfterLast('/').ifBlank { "Музыка" }
}

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long
)

data class LyricLine(
    val timeMs: Long,
    val endTimeMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList()
)

data class LyricsData(
    val trackId: String,
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val source: String
)

enum class ThemeMode(val label: String) {
    SYSTEM("Системная"),
    LIGHT("Светлая"),
    DARK("Тёмная"),
    AMOLED("AMOLED")
}

enum class RepeatModeState {
    OFF, ALL, ONE
}

enum class WaveMood(val label: String) {
    MY_WAVE("Моя волна"),
    FAVORITES("Любимое"),
    DISCOVERY("Незнакомое"),
    SIMILAR("Похожее")
}

enum class LibraryTab(val label: String) {
    TRACKS("Треки"),
    ALBUMS("Альбомы"),
    ARTISTS("Исполнители"),
    FOLDERS("Папки"),
    PLAYLISTS("Плейлисты"),
    FAVORITES("Избранное")
}

data class AccentPreset(
    val key: String,
    val name: String,
    val colorHex: Long
)

val AccentPresets = listOf(
    AccentPreset("violet", "Фиолетовый", 0xFF8B5CF6),
    AccentPreset("emerald", "Изумрудный", 0xFF10B981),
    AccentPreset("amber", "Янтарный", 0xFFF97316),
    AccentPreset("sky", "Небесный", 0xFF0EA5E9),
    AccentPreset("rose", "Розовый", 0xFFEC4899),
    AccentPreset("indigo", "Индиго", 0xFF6366F1)
)

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.AMOLED,
    val useDynamicColor: Boolean = false,
    val useArtworkColor: Boolean = true,
    val accentColorHex: Long = 0xFF8B5CF6,
    val coverCornerDp: Int = 20,
    val compactList: Boolean = false,
    val blurInactiveLyrics: Boolean = true,
    val lyricsFontSizeSp: Int = 22,
    val minTrackDurationSec: Int = 20,
    val wifiOnlyOnlineFeed: Boolean = false,
    val eqEnabled: Boolean = false,
    val eqPresetName: String = "Обычный",
    val eqBandsDb: List<Int> = listOf(0, 0, 0, 0, 0),
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0
)

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%d:%02d".format(min, sec)
}
