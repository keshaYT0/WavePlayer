package com.waveplayer.app.data.recommendations

import com.waveplayer.app.core.database.TrackStatsEntity
import com.waveplayer.app.model.Track
import com.waveplayer.app.model.WaveMood
import kotlin.random.Random

data class WaveResult(
    val queue: List<Track>,
    val reasons: List<String>
)

object WaveRecommendationEngine {

    fun generate(
        library: List<Track>,
        stats: Map<String, TrackStatsEntity>,
        seedTrack: Track?,
        mood: WaveMood
    ): WaveResult {
        if (library.isEmpty()) {
            return WaveResult(emptyList(), listOf("Добавьте или скачайте треки в медиатеку"))
        }

        val now = System.currentTimeMillis()
        val favoriteArtists = library
            .filter { stats[it.id]?.isFavorite == true }
            .map { it.displayArtist.lowercase() }
            .toSet()
        val favoriteGenres = library
            .filter { stats[it.id]?.isFavorite == true && it.genre.isNotBlank() }
            .map { it.genre.lowercase() }
            .toSet()

        val scored = library.map { track ->
            val st = stats[track.id]
            var score = Random.nextDouble(0.0, 2.5) // light variety

            when (mood) {
                WaveMood.FAVORITES -> {
                    if (st?.isFavorite == true) score += 20.0
                    score += (st?.playCount ?: 0) * 1.5
                    score -= (st?.skipCount ?: 0) * 2.0
                }
                WaveMood.DISCOVERY -> {
                    if ((st?.playCount ?: 0) == 0) score += 12.0
                    else score -= (st?.playCount ?: 0) * 1.8
                    if (track.displayArtist.lowercase() in favoriteArtists) score += 3.0
                }
                WaveMood.SIMILAR -> {
                    if (seedTrack != null) {
                        if (track.id == seedTrack.id) score -= 5.0
                        if (track.displayArtist.equals(seedTrack.displayArtist, true)) score += 14.0
                        if (seedTrack.genre.isNotBlank() && track.genre.equals(seedTrack.genre, true)) score += 10.0
                        if (track.album.isNotBlank() && track.album.equals(seedTrack.album, true)) score += 6.0
                        if (track.folderName.equals(seedTrack.folderName, true)) score += 2.0
                    }
                    if (st?.isFavorite == true) score += 4.0
                    score -= (st?.skipCount ?: 0) * 2.2
                }
                WaveMood.MY_WAVE -> {
                    if (st?.isFavorite == true) score += 8.0
                    score += (st?.playCount ?: 0).coerceAtMost(8) * 1.1
                    score -= (st?.skipCount ?: 0) * 2.5
                    if (track.displayArtist.lowercase() in favoriteArtists) score += 5.0
                    if (track.genre.isNotBlank() && track.genre.lowercase() in favoriteGenres) score += 4.0
                    if (seedTrack != null && track.displayArtist.equals(seedTrack.displayArtist, true)) score += 4.5
                    if (st != null && st.lastPlayedAt > 0L) {
                        val hoursAgo = (now - st.lastPlayedAt) / 3_600_000.0
                        if (hoursAgo < 1.0) score -= 3.0 // avoid immediate repeats
                    }
                }
            }
            track to score
        }

        val queue = scored.sortedByDescending { it.second }.map { it.first }
        val reasons = buildList {
            when (mood) {
                WaveMood.FAVORITES -> add("Приоритет избранным и часто прослушиваемым трекам")
                WaveMood.DISCOVERY -> add("Подняты треки, которые вы ещё редко или ни разу не слушали")
                WaveMood.SIMILAR -> {
                    if (seedTrack != null) add("Похоже на ${seedTrack.displayArtist} — ${seedTrack.title}")
                    else add("Подобрано по общим исполнителям, альбомам и папкам")
                }
                WaveMood.MY_WAVE -> {
                    if (favoriteArtists.isNotEmpty()) add("Учтены любимые исполнители (${favoriteArtists.size})")
                    if (seedTrack != null) add("Опора на текущий трек: ${seedTrack.displayArtist} — ${seedTrack.title}")
                    add("Пропущенные треки автоматически понижаются в очереди")
                }
            }
        }
        return WaveResult(queue, reasons)
    }
}
