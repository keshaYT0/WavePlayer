package com.waveplayer.app.model

import java.util.Locale

/**
 * Cleans messy local filenames/titles (e.g. "Artist - Song (Official Video) [320kbps].mp3")
 * and generates stable fingerprints for deduplication & search ranking.
 */
object TrackMetadataNormalizer {
    private val noisePatterns = listOf(
        Regex("""\((?:official\s*(?:music\s*)?video|official\s*audio|lyric(?:s)?\s*video|visualizer|hq|hd|audio|video|clip|klip|премьера|клип|текст).*?\)""", RegexOption.IGNORE_CASE),
        Regex("""\[(?:official\s*(?:music\s*)?video|official\s*audio|\d{2,3}\s*kbps|flac|mp3|hq|hd|master|explicit|clean).*?]""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:y2mate\.com|mp3party\.net|muzmo\.ru|zaycev\.net|muzfm\.kz|hitmo\.top|skysound7\.com)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:320\s*kbps|256\s*kbps|192\s*kbps|128\s*kbps|flac)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:final\s*v\d+|v\d+_final|mix_final)\b""", RegexOption.IGNORE_CASE)
    )

    private val featRegex = Regex("""\s+(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
    private val multiSpaceRegex = Regex("""\s+""")
    private val punctuationRegex = Regex("""[^\p{L}\p{N}\s]""")
    private val artistSplitRegex = Regex("""\s*(?:,|&|/|;|\bx\b|\bfeat\.?\b|\bft\.?\b)\s*""", RegexOption.IGNORE_CASE)

    fun cleanText(raw: String): String {
        var result = raw
            .replace('_', ' ')
            .replace(Regex("""\.(?:mp3|m4a|flac|wav|aac|ogg)$""", RegexOption.IGNORE_CASE), "")
        for (pattern in noisePatterns) {
            result = result.replace(pattern, " ")
        }
        return result.replace(multiSpaceRegex, " ").trim(' ', '-', '_', '.')
    }

    fun isUnknownArtist(raw: String): Boolean {
        val norm = raw.trim().lowercase(Locale.ROOT)
        return norm.isBlank() ||
            norm == "<unknown>" ||
            norm == "unknown" ||
            norm == "unknown artist" ||
            norm == "неизвестный исполнитель" ||
            norm == "неизвестен"
    }

    /**
     * Attempts to split "Artist - Title" when metadata artist is empty/unknown.
     */
    fun parseArtistAndTitle(rawTitle: String, rawArtist: String): Pair<String, String> {
        val cleanedArtist = if (isUnknownArtist(rawArtist)) "" else cleanText(rawArtist)
        val cleanedTitle = cleanText(rawTitle)

        if (cleanedArtist.isEmpty() && cleanedTitle.contains(" - ")) {
            val parts = cleanedTitle.split(" - ", limit = 2)
            val parsedArtist = parts[0].trim()
            val parsedTitle = parts[1].trim()
            if (parsedArtist.isNotEmpty() && parsedTitle.isNotEmpty()) {
                return parsedArtist to parsedTitle
            }
        }
        return cleanedArtist to cleanedTitle.ifBlank { rawTitle.trim() }
    }

    fun primaryArtist(rawArtist: String): String {
        if (isUnknownArtist(rawArtist)) return ""
        return cleanText(rawArtist)
            .split(artistSplitRegex)
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
    }

    fun normalizeForMatch(raw: String): String {
        return cleanText(raw)
            .replace(featRegex, "")
            .lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace(punctuationRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    fun tokenize(raw: String): Set<String> {
        return normalizeForMatch(raw)
            .split(' ')
            .filter { it.length >= 2 }
            .toSet()
    }

    fun fingerprint(title: String, artist: String, durationMs: Long): String {
        val t = normalizeForMatch(title)
        val a = normalizeForMatch(primaryArtist(artist))
        val roundedSec = if (durationMs > 0L) (durationMs / 3000L) * 3L else 0L
        return "$a|$t|$roundedSec"
    }
}
