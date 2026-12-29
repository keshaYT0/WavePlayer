package com.waveplayer.app.core.lyrics

import com.google.gson.JsonParser
import com.waveplayer.app.core.database.CachedLyricsDao
import com.waveplayer.app.core.database.CachedLyricsEntity
import com.waveplayer.app.model.LyricLine
import com.waveplayer.app.model.LyricWord
import com.waveplayer.app.model.LyricsData
import com.waveplayer.app.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object LrcParser {
    private val lineTimestampRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val wordTimestampRegex = Regex("""<(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?>([^<]*)""")

    private fun toMillis(min: String, sec: String, frac: String?): Long {
        val m = min.toLongOrNull() ?: 0L
        val s = sec.toLongOrNull() ?: 0L
        val f = when (frac?.length) {
            1 -> (frac.toLongOrNull() ?: 0L) * 100L
            2 -> (frac.toLongOrNull() ?: 0L) * 10L
            3 -> frac.toLongOrNull() ?: 0L
            else -> 0L
        }
        return m * 60_000L + s * 1_000L + f
    }

    fun parse(trackId: String, raw: String, isSyncedHint: Boolean, source: String): LyricsData {
        val rawLines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val timed = mutableListOf<Pair<Long, Pair<String, List<LyricWord>>>>()

        for (line in rawLines) {
            val matches = lineTimestampRegex.findAll(line).toList()
            if (matches.isEmpty()) continue
            val contentAfterTags = line.replace(lineTimestampRegex, "").trim()
            if (contentAfterTags.isBlank()) continue

            val wordMatches = wordTimestampRegex.findAll(contentAfterTags).toList()
            val cleanText: String
            val words = mutableListOf<LyricWord>()

            if (wordMatches.isNotEmpty()) {
                val sb = StringBuilder()
                for (i in wordMatches.indices) {
                    val wm = wordMatches[i]
                    val startMs = toMillis(wm.groupValues[1], wm.groupValues[2], wm.groupValues[3])
                    val nextStartMs = wordMatches.getOrNull(i + 1)?.let {
                        toMillis(it.groupValues[1], it.groupValues[2], it.groupValues[3])
                    } ?: (startMs + 600L)
                    val token = wm.groupValues[4].trim()
                    if (token.isNotEmpty()) {
                        if (sb.isNotEmpty()) sb.append(' ')
                        sb.append(token)
                        words.add(LyricWord(token, startMs, nextStartMs.coerceAtLeast(startMs + 120L)))
                    }
                }
                cleanText = sb.toString()
            } else {
                cleanText = contentAfterTags
            }

            for (m in matches) {
                val timeMs = toMillis(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                timed.add(timeMs to (cleanText to words))
            }
        }

        if (timed.isNotEmpty()) {
            timed.sortBy { it.first }
            val resultLines = timed.mapIndexed { idx, (timeMs, pair) ->
                val endMs = timed.getOrNull(idx + 1)?.first?.coerceAtLeast(timeMs + 800L)
                    ?: (timeMs + 4000L)
                val (text, explicitWords) = pair
                val finalWords = if (explicitWords.isNotEmpty()) {
                    explicitWords
                } else {
                    interpolateWords(text, timeMs, endMs)
                }
                LyricLine(timeMs = timeMs, endTimeMs = endMs, text = text, words = finalWords)
            }
            return LyricsData(trackId = trackId, lines = resultLines, isSynced = true, source = source)
        }

        // Fallback: unsynced plain lyrics
        val plainLines = rawLines.mapIndexed { idx, text ->
            val start = idx * 3500L
            val end = start + 3500L
            LyricLine(
                timeMs = start,
                endTimeMs = end,
                text = text,
                words = interpolateWords(text, start, end)
            )
        }
        return LyricsData(trackId = trackId, lines = plainLines, isSynced = isSyncedHint && false, source = source)
    }

    private fun interpolateWords(text: String, startMs: Long, endMs: Long): List<LyricWord> {
        val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        val totalSpan = (endMs - startMs).coerceAtLeast(600L)
        val totalWeight = tokens.sumOf { it.length.coerceAtLeast(2) }.coerceAtLeast(1)
        var cursor = startMs
        return tokens.mapIndexed { idx, word ->
            val weight = word.length.coerceAtLeast(2)
            val wordSpan = if (idx == tokens.lastIndex) {
                (endMs - cursor).coerceAtLeast(100L)
            } else {
                (totalSpan * weight / totalWeight).coerceAtLeast(90L)
            }
            val wStart = cursor
            val wEnd = (cursor + wordSpan).coerceAtMost(endMs.coerceAtLeast(cursor + 90L))
            cursor = wEnd
            LyricWord(word, wStart, wEnd)
        }
    }
}

class LyricsRepository(private val cachedLyricsDao: CachedLyricsDao) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun getLyrics(track: Track, forceRefresh: Boolean = false): LyricsData? = withContext(Dispatchers.IO) {
        // 1. Offline Room cache
        if (!forceRefresh) {
            cachedLyricsDao.getByTrackId(track.id)?.let { cached ->
                return@withContext LrcParser.parse(track.id, cached.rawLrc, cached.isSynced, cached.source)
            }
        }

        // 2. Local sidecar .lrc file next to audio file
        findSidecarLrc(track)?.let { lrcText ->
            cachedLyricsDao.upsert(
                CachedLyricsEntity(track.id, lrcText, isSynced = true, source = "Локальный .LRC")
            )
            return@withContext LrcParser.parse(track.id, lrcText, true, "Локальный .LRC")
        }

        // 3. Global uncensored LRCLIB API (no API key, no RF region restrictions)
        val remote = fetchFromLrcLib(track)
        if (remote != null) {
            cachedLyricsDao.upsert(
                CachedLyricsEntity(track.id, remote.first, remote.second, "LRCLIB • Оригинал")
            )
            return@withContext LrcParser.parse(track.id, remote.first, remote.second, "LRCLIB • Оригинал")
        }

        null
    }

    private fun findSidecarLrc(track: Track): String? {
        return runCatching {
            val filePath = if (track.uri.startsWith("file://")) {
                File(java.net.URI(track.uri)).absolutePath
            } else {
                return null
            }
            val lrcFile = File(filePath.substringBeforeLast('.') + ".lrc")
            if (lrcFile.exists() && lrcFile.canRead()) lrcFile.readText() else null
        }.getOrNull()
    }

    private fun fetchFromLrcLib(track: Track): Pair<String, Boolean>? {
        val (parsedArtist, parsedTitle) = com.waveplayer.app.model.TrackMetadataNormalizer.parseArtistAndTitle(
            track.title,
            track.artist
        )
        val cleanTitle = parsedTitle
            .replace(Regex("""\((?:feat|ft)\.?.*?\)""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleanTitle.isBlank()) return null

        val encodedTrack = URLEncoder.encode(cleanTitle, "UTF-8")
        val url = if (parsedArtist.isNotBlank() && !com.waveplayer.app.model.TrackMetadataNormalizer.isUnknownArtist(parsedArtist)) {
            val encodedArtist = URLEncoder.encode(com.waveplayer.app.model.TrackMetadataNormalizer.primaryArtist(parsedArtist), "UTF-8")
            "https://lrclib.net/api/search?track_name=$encodedTrack&artist_name=$encodedArtist"
        } else {
            "https://lrclib.net/api/search?track_name=$encodedTrack"
        }

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "WavePlayer-Android/1.0 (https://waveplayer.local)")
            .build()

        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                val arr = JsonParser.parseString(body).asJsonArray
                if (arr.size() == 0) return null

                // Prefer synced lyrics over plain lyrics (original uncensored versions)
                var bestSynced: String? = null
                var bestPlain: String? = null
                for (el in arr) {
                    val obj = el.asJsonObject
                    val synced = obj.get("syncedLyrics")?.takeIf { !it.isJsonNull }?.asString
                    val plain = obj.get("plainLyrics")?.takeIf { !it.isJsonNull }?.asString
                    if (!synced.isNullOrBlank() && bestSynced == null) {
                        bestSynced = synced
                    }
                    if (!plain.isNullOrBlank() && bestPlain == null) {
                        bestPlain = plain
                    }
                }
                when {
                    !bestSynced.isNullOrBlank() -> bestSynced to true
                    !bestPlain.isNullOrBlank() -> bestPlain to false
                    else -> null
                }
            }
        }.getOrNull()
    }
}
