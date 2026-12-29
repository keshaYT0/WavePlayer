package com.waveplayer.app.data.recommendations

import com.waveplayer.app.core.database.TrackStatsEntity
import com.waveplayer.app.model.Track
import com.waveplayer.app.model.TrackMetadataNormalizer
import com.waveplayer.app.model.WaveMood
import java.util.Locale
import kotlin.random.Random

data class WaveResult(
    val queue: List<Track>,
    val reasons: List<String>
)

object WaveRecommendationEngine {

    /**
     * Picks the user's top clean artist seeds from favorites, playlists, completed plays, and library.
     */
    fun topSeedArtists(
        library: List<Track>,
        stats: Map<String, TrackStatsEntity>,
        playlistTrackIds: Set<String> = emptySet(),
        limit: Int = 3
    ): List<String> {
        val scores = mutableMapOf<String, Pair<String, Double>>() // normalized -> (display, score)
        for (track in library) {
            val primary = TrackMetadataNormalizer.primaryArtist(track.artist)
            if (primary.length < 2 || TrackMetadataNormalizer.isUnknownArtist(primary)) continue
            val norm = TrackMetadataNormalizer.normalizeForMatch(primary)
            if (norm.isBlank()) continue

            val st = stats[track.id]
            var weight = 1.0
            if (st?.isFavorite == true) weight += 6.0
            if (track.id in playlistTrackIds) weight += 4.0
            if (track.isDownloaded) weight += 2.0
            weight += (st?.completedPlays ?: 0).coerceAtMost(5) * 2.0
            weight += ((st?.totalListenedMs ?: 0L) / 60_000.0).coerceAtMost(10.0) * 0.5
            weight -= (st?.explicitSkips ?: 0).coerceAtMost(5) * 1.2

            val existing = scores[norm]
            if (existing == null) {
                scores[norm] = primary to weight
            } else {
                scores[norm] = existing.first to (existing.second + weight)
            }
        }
        return scores.entries
            .sortedByDescending { it.value.second }
            .filter { it.value.second > 0.5 }
            .take(limit)
            .map { it.value.first }
    }

    fun generate(
        library: List<Track>,
        stats: Map<String, TrackStatsEntity>,
        seedTrack: Track?,
        mood: WaveMood,
        playlistTrackIds: Set<String> = emptySet()
    ): WaveResult {
        if (library.isEmpty()) {
            return WaveResult(emptyList(), listOf("Добавьте или скачайте треки в медиатеку"))
        }

        val now = System.currentTimeMillis()
        val seedPrimaryArtist = seedTrack?.let {
            TrackMetadataNormalizer.normalizeForMatch(TrackMetadataNormalizer.primaryArtist(it.artist))
        }.orEmpty()

        val likedOrPlaylistArtists = library
            .filter { stats[it.id]?.isFavorite == true || it.id in playlistTrackIds }
            .mapNotNull { t ->
                val p = TrackMetadataNormalizer.primaryArtist(t.artist)
                if (p.isBlank() || TrackMetadataNormalizer.isUnknownArtist(p)) null
                else TrackMetadataNormalizer.normalizeForMatch(p)
            }
            .toSet()

        val favoriteGenres = library
            .filter { (stats[it.id]?.isFavorite == true || it.id in playlistTrackIds) && it.genre.isNotBlank() }
            .map { it.genre.lowercase(Locale.ROOT) }
            .toSet()

        val scored = library.map { track ->
            val st = stats[track.id]
            val trackPrimaryArtist = TrackMetadataNormalizer.normalizeForMatch(
                TrackMetadataNormalizer.primaryArtist(track.artist)
            )
            val inPlaylist = track.id in playlistTrackIds
            val listenedMin = ((st?.totalListenedMs ?: 0L) / 60_000.0).coerceAtMost(20.0)
            val completed = (st?.completedPlays ?: 0).coerceAtMost(10)
            val skips = (st?.explicitSkips ?: 0).coerceAtMost(10)

            var score = Random.nextDouble(0.0, 2.8) // organic variety

            when (mood) {
                WaveMood.FAVORITES -> {
                    if (st?.isFavorite == true) score += 20.0
                    if (inPlaylist) score += 8.0
                    score += completed * 2.0 + listenedMin * 0.6
                    score -= skips * 2.2
                }
                WaveMood.DISCOVERY -> {
                    if (completed == 0 && (st?.totalListenedMs ?: 0L) < 20_000L) score += 12.0
                    else score -= completed * 1.8
                    if (trackPrimaryArtist.isNotBlank() && trackPrimaryArtist in likedOrPlaylistArtists) score += 3.5
                    if (track.genre.isNotBlank() && track.genre.lowercase(Locale.ROOT) in favoriteGenres) score += 2.5
                }
                WaveMood.SIMILAR -> {
                    if (seedTrack != null) {
                        if (track.id == seedTrack.id) score -= 8.0
                        if (seedPrimaryArtist.isNotBlank() && trackPrimaryArtist == seedPrimaryArtist) score += 14.0
                        if (seedTrack.genre.isNotBlank() && track.genre.equals(seedTrack.genre, true)) score += 10.0
                        if (seedTrack.album.isNotBlank() && track.album.equals(seedTrack.album, true)) score += 6.0
                        if (track.folderName.equals(seedTrack.folderName, true)) score += 2.0
                    }
                    if (st?.isFavorite == true) score += 3.5
                    if (inPlaylist) score += 2.5
                    score -= skips * 2.0
                }
                WaveMood.MY_WAVE -> {
                    if (st?.isFavorite == true) score += 7.5
                    if (inPlaylist) score += 4.5
                    score += completed * 1.4 + listenedMin * 0.4
                    score -= skips * 2.6
                    if (trackPrimaryArtist.isNotBlank() && trackPrimaryArtist in likedOrPlaylistArtists) score += 4.5
                    if (track.genre.isNotBlank() && track.genre.lowercase(Locale.ROOT) in favoriteGenres) score += 4.0
                    if (seedPrimaryArtist.isNotBlank() && trackPrimaryArtist == seedPrimaryArtist) score += 3.5
                    if (st != null && st.lastPlayedAt > 0L) {
                        val hoursAgo = (now - st.lastPlayedAt) / 3_600_000.0
                        if (hoursAgo < 1.0) score -= 4.0
                    }
                }
            }
            track to score
        }

        // Prevent echo chamber: interleave so the same artist doesn't dominate consecutive slots
        val sorted = scored.sortedByDescending { it.second }.map { it.first }
        val diversified = diversifyByArtist(sorted, maxRun = 1)

        val reasons = buildList {
            when (mood) {
                WaveMood.FAVORITES -> add("Приоритет избранным, трекам из плейлистов и дослушанным")
                WaveMood.DISCOVERY -> add("Подняты треки, которые вы ещё почти не слушали")
                WaveMood.SIMILAR -> {
                    if (seedTrack != null && !TrackMetadataNormalizer.isUnknownArtist(seedTrack.artist)) {
                        add("Похоже на ${seedTrack.artist} — ${seedTrack.title}")
                    } else if (seedTrack != null) {
                        add("Похоже на «${seedTrack.title}»")
                    } else {
                        add("Подобрано по общим исполнителям, жанрам и альбомам")
                    }
                }
                WaveMood.MY_WAVE -> {
                    if (likedOrPlaylistArtists.isNotEmpty()) {
                        add("Учтены любимые исполнители и плейлисты (${likedOrPlaylistArtists.size})")
                    }
                    if (favoriteGenres.isNotEmpty()) {
                        add("Учтены жанры: ${favoriteGenres.take(3).joinToString(", ")}")
                    }
                    add("Учитываются реальные дослушивания, скипы и разнообразие артистов")
                }
            }
        }
        return WaveResult(diversified, reasons)
    }

    private fun diversifyByArtist(sorted: List<Track>, maxRun: Int): List<Track> {
        if (sorted.size <= 3) return sorted
        val remaining = sorted.toMutableList()
        val output = mutableListOf<Track>()
        var lastArtist = ""
        var runCount = 0

        while (remaining.isNotEmpty()) {
            val idx = remaining.indexOfFirst { tr ->
                val a = TrackMetadataNormalizer.normalizeForMatch(TrackMetadataNormalizer.primaryArtist(tr.artist))
                a.isBlank() || a != lastArtist || runCount < maxRun
            }.takeIf { it >= 0 } ?: 0

            val chosen = remaining.removeAt(idx)
            val chosenArtist = TrackMetadataNormalizer.normalizeForMatch(TrackMetadataNormalizer.primaryArtist(chosen.artist))
            if (chosenArtist.isNotBlank() && chosenArtist == lastArtist) {
                runCount++
            } else {
                lastArtist = chosenArtist
                runCount = 1
            }
            output.add(chosen)
        }
        return output
    }
}
