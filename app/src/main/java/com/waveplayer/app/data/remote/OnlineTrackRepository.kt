package com.waveplayer.app.data.remote

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.google.gson.JsonParser
import com.waveplayer.app.core.database.DownloadedTrackDao
import com.waveplayer.app.core.database.DownloadedTrackEntity
import com.waveplayer.app.model.Track
import com.waveplayer.app.model.TrackMetadataNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

data class OnlineSearchResponse(
    val tracks: List<Track>,
    val error: String? = null
)

data class OnlineFeedSection(
    val title: String,
    val subtitle: String,
    val tracks: List<Track>
)

data class OnlineFeedResponse(
    val sections: List<OnlineFeedSection>,
    val fromCache: Boolean = false,
    val updatedAtMs: Long = 0L,
    val error: String? = null
)

interface OnlineMusicProvider {
    suspend fun search(query: String): OnlineSearchResponse
    suspend fun trending(): OnlineSearchResponse
}

class AudiusMusicProvider(private val client: OkHttpClient) : OnlineMusicProvider {
    private val appName = "WavePlayer"
    private val fallbackHost = "https://discoveryprovider.audius.co"

    @Volatile
    private var cachedHost: String? = null

    @Volatile
    private var hostFetchedAtMs: Long = 0L

    private fun resolveHost(): String {
        val now = System.currentTimeMillis()
        val current = cachedHost
        if (current != null && now - hostFetchedAtMs < 3_600_000L) {
            return current
        }
        val req = Request.Builder()
            .url("https://api.audius.co")
            .header("Accept", "application/json")
            .build()
        val discovered = runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                JsonParser.parseString(body).asJsonObject
                    .getAsJsonArray("data")
                    ?.firstOrNull()
                    ?.asString
                    ?.trimEnd('/')
            }
        }.getOrNull()
        val chosen = discovered?.takeIf { it.startsWith("https://") } ?: fallbackHost
        cachedHost = chosen
        hostFetchedAtMs = now
        return chosen
    }

    override suspend fun search(query: String): OnlineSearchResponse = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext trending()
        val host = resolveHost()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        fetchTracks("$host/v1/tracks/search?query=$encoded&app_name=$appName&limit=25", host)
    }

    override suspend fun trending(): OnlineSearchResponse = withContext(Dispatchers.IO) {
        val host = resolveHost()
        fetchTracks("$host/v1/tracks/trending?app_name=$appName&limit=20", host)
    }

    private fun fetchTracks(url: String, host: String): OnlineSearchResponse {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "WavePlayer-Android/1.2")
            .build()

        return try {
            client.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    return OnlineSearchResponse(emptyList(), "Лимит запросов Audius (429), попробуйте чуть позже")
                }
                if (!resp.isSuccessful) {
                    return OnlineSearchResponse(emptyList(), "Ошибка сервера Audius (HTTP ${resp.code})")
                }
                val body = resp.body?.string().orEmpty()
                val root = JsonParser.parseString(body).asJsonObject
                val data = root.getAsJsonArray("data") ?: return OnlineSearchResponse(emptyList())
                val tracks = data.mapNotNull { el ->
                    runCatching {
                        val obj = el.asJsonObject
                        val id = obj.get("id")?.asString ?: return@runCatching null
                        val title = obj.get("title")?.asString ?: return@runCatching null
                        val artist = obj.getAsJsonObject("user")?.get("name")?.asString ?: ""
                        val genre = obj.get("genre")?.asString.orEmpty()
                        val durationSec = obj.get("duration")?.asLong ?: 0L
                        val artwork = obj.getAsJsonObject("artwork")?.get("480x480")?.asString
                            ?: obj.getAsJsonObject("artwork")?.get("150x150")?.asString
                        val streamUrl = "$host/v1/tracks/$id/stream?app_name=$appName"

                        Track(
                            id = "audius_$id",
                            title = title,
                            artist = artist,
                            album = "Audius",
                            genre = genre,
                            durationMs = durationSec * 1000L,
                            uri = streamUrl,
                            artworkUri = artwork,
                            format = "MP3",
                            isDownloaded = false,
                            isOnlineStream = true,
                            onlineSource = "Audius",
                            onlineStreamUrl = streamUrl
                        )
                    }.getOrNull()
                }
                OnlineSearchResponse(tracks)
            }
        } catch (e: Throwable) {
            OnlineSearchResponse(emptyList(), "Нет связи с Audius: ${e.message ?: "ошибка сети"}")
        }
    }
}

class InternetArchiveProvider(private val client: OkHttpClient) {
    private val luceneSpecialRegex = Regex("""([+\-&|!(){}\[\]^"~*?:\\/])""")

    private fun escapeLucene(input: String): String {
        return input.replace(luceneSpecialRegex, """\\$1""").trim()
    }

    suspend fun search(query: String): OnlineSearchResponse = withContext(Dispatchers.IO) {
        val cleaned = escapeLucene(query)
        if (cleaned.isBlank()) return@withContext OnlineSearchResponse(emptyList())
        val encoded = URLEncoder.encode("mediatype:audio AND ($cleaned)", "UTF-8")
        val url = "https://archive.org/advancedsearch.php?q=$encoded&fl[]=identifier&fl[]=title&fl[]=creator&rows=5&output=json"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "WavePlayer-Android/1.2")
            .build()

        try {
            val rawDocs = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext OnlineSearchResponse(emptyList(), "Ошибка Internet Archive (HTTP ${resp.code})")
                }
                val body = resp.body?.string().orEmpty()
                val arr = JsonParser.parseString(body)
                    .asJsonObject
                    .getAsJsonObject("response")
                    ?.getAsJsonArray("docs") ?: return@withContext OnlineSearchResponse(emptyList())
                arr.mapNotNull { el ->
                    runCatching {
                        val obj = el.asJsonObject
                        val id = obj.get("identifier")?.asString ?: return@runCatching null
                        val title = obj.get("title")?.asString ?: id
                        val creator = when {
                            obj.get("creator")?.isJsonArray == true ->
                                obj.getAsJsonArray("creator").firstOrNull()?.asString ?: ""
                            obj.get("creator")?.isJsonPrimitive == true ->
                                obj.get("creator").asString
                            else -> ""
                        }
                        Triple(id, title, creator)
                    }.getOrNull()
                }
            }

            // Resolve metadata in parallel (max 5 items)
            val resolved = coroutineScope {
                rawDocs.map { (id, title, creator) ->
                    async(Dispatchers.IO) {
                        val meta = resolveFirstMusicAudio(id) ?: return@async null
                        val (streamUrl, durationMs) = meta
                        Track(
                            id = "archive_$id",
                            title = TrackMetadataNormalizer.cleanText(title).ifBlank { title },
                            artist = creator,
                            album = "Internet Archive",
                            durationMs = durationMs,
                            uri = streamUrl,
                            artworkUri = "https://archive.org/services/img/$id",
                            format = streamUrl.substringAfterLast('.', "MP3").uppercase().take(4),
                            isDownloaded = false,
                            isOnlineStream = true,
                            onlineSource = "Archive",
                            onlineStreamUrl = streamUrl
                        )
                    }
                }.awaitAll().filterNotNull()
            }
            OnlineSearchResponse(resolved)
        } catch (e: Throwable) {
            OnlineSearchResponse(emptyList(), "Нет связи с Archive: ${e.message ?: "ошибка сети"}")
        }
    }

    private fun resolveFirstMusicAudio(identifier: String): Pair<String, Long>? {
        val metaUrl = "https://archive.org/metadata/$identifier"
        return runCatching {
            val req = Request.Builder().url(metaUrl).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val files = JsonParser.parseString(resp.body?.string().orEmpty())
                    .asJsonObject.getAsJsonArray("files") ?: return@use null

                for (f in files) {
                    val obj = f.asJsonObject
                    val name = obj.get("name")?.asString ?: continue
                    val lower = name.lowercase(Locale.ROOT)
                    if (!(lower.endsWith(".mp3") || lower.endsWith(".m4a"))) continue
                    // Skip podcasts / audiobooks / long mixes (> 15 min)
                    val lenSec = obj.get("length")?.asString?.toDoubleOrNull()?.toLong() ?: 0L
                    if (lenSec > 900L) continue
                    val streamUrl = "https://archive.org/download/$identifier/${URLEncoder.encode(name, "UTF-8").replace("+", "%20")}"
                    return@use streamUrl to (lenSec * 1000L)
                }
                null
            }
        }.getOrNull()
    }
}

object OnlineSearchRanker {
    private val noisyVariants = listOf("slowed", "reverb", "nightcore", "8d", "karaoke", "cover", "instrumental", "sped up")

    fun rank(query: String, tracks: List<Track>): List<Track> {
        val normQuery = TrackMetadataNormalizer.normalizeForMatch(query)
        if (normQuery.isBlank()) return tracks
        val queryTokens = TrackMetadataNormalizer.tokenize(query)

        return tracks.sortedByDescending { track ->
            var score = 0.0
            val normTitle = TrackMetadataNormalizer.normalizeForMatch(track.title)
            val normArtist = TrackMetadataNormalizer.normalizeForMatch(track.artist)
            val fullNorm = "$normArtist $normTitle".trim()

            when {
                normTitle == normQuery -> score += 100.0
                fullNorm == normQuery -> score += 110.0
                normTitle.startsWith(normQuery) -> score += 55.0
                fullNorm.contains(normQuery) -> score += 40.0
            }

            if (queryTokens.isNotEmpty()) {
                val trackTokens = TrackMetadataNormalizer.tokenize("$normArtist $normTitle")
                val overlap = queryTokens.count { it in trackTokens }
                score += (overlap.toDouble() / queryTokens.size) * 45.0
            }

            // Mild penalty for slowed/reverb/cover ONLY if the user did not ask for them
            val rawLower = track.title.lowercase(Locale.ROOT)
            for (variant in noisyVariants) {
                if (rawLower.contains(variant) && !normQuery.contains(variant)) {
                    score -= 18.0
                }
            }

            // Prefer tracks with real duration metadata (1..10 min)
            if (track.durationMs in 60_000L..600_000L) score += 6.0
            if (track.artworkUri != null) score += 3.0
            score
        }
    }
}

class OnlineTrackRepository(
    private val context: Context,
    private val downloadedTrackDao: DownloadedTrackDao
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val audius = AudiusMusicProvider(client)
    private val archive = InternetArchiveProvider(client)

    @Volatile
    private var cachedFeed: OnlineFeedResponse? = null

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun observeNetworkAvailable(): Flow<Boolean> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            trySend(false)
            close()
            return@callbackFlow
        }
        trySend(isNetworkAvailable())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(isNetworkAvailable())
            }

            override fun onLost(network: Network) {
                trySend(isNetworkAvailable())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val ok = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                trySend(ok)
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
        awaitClose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }

    suspend fun search(query: String): OnlineSearchResponse = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) {
            return@withContext OnlineSearchResponse(emptyList(), "Нет подключения к интернету")
        }
        val audiusResp = audius.search(query)
        val archiveResp = if (query.isNotBlank() && audiusResp.tracks.size < 8) {
            archive.search(query)
        } else {
            OnlineSearchResponse(emptyList())
        }
        val combined = audiusResp.tracks + archiveResp.tracks
        val ranked = if (query.isNotBlank()) OnlineSearchRanker.rank(query, combined) else combined
        val error = if (ranked.isEmpty()) (audiusResp.error ?: archiveResp.error) else null
        OnlineSearchResponse(ranked, error)
    }

    suspend fun loadPersonalizedFeed(
        seedArtists: List<String>,
        forceRefresh: Boolean = false
    ): OnlineFeedResponse = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val prev = cachedFeed
        val cacheValid = prev != null && (now - prev.updatedAtMs) < 6 * 3_600_000L
        if (!forceRefresh && cacheValid) {
            return@withContext prev!!.copy(fromCache = true)
        }
        if (!isNetworkAvailable()) {
            return@withContext prev?.copy(fromCache = true, error = "Вы офлайн — показан сохранённый каталог")
                ?: OnlineFeedResponse(emptyList(), error = "Нет подключения к интернету")
        }

        val cleanSeeds = seedArtists
            .map { TrackMetadataNormalizer.primaryArtist(it) }
            .filter { it.length >= 2 && !TrackMetadataNormalizer.isUnknownArtist(it) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(3)

        val sections = mutableListOf<OnlineFeedSection>()
        val seenIds = HashSet<String>()

        coroutineScope {
            val trendingDeferred = async(Dispatchers.IO) { audius.trending() }
            val seedDeferreds = cleanSeeds.map { artist ->
                artist to async(Dispatchers.IO) { audius.search(artist) }
            }

            for ((artist, def) in seedDeferreds) {
                val resp = def.await()
                val diverse = capPerArtist(
                    OnlineSearchRanker.rank(artist, resp.tracks).filter { seenIds.add(it.id) },
                    maxPerArtist = 2
                ).take(8)
                if (diverse.isNotEmpty()) {
                    sections.add(
                        OnlineFeedSection(
                            title = "Похоже на $artist",
                            subtitle = "На основе вашей библиотеки и лайков",
                            tracks = diverse
                        )
                    )
                }
            }

            val trendingResp = trendingDeferred.await()
            val trendingTracks = capPerArtist(
                trendingResp.tracks.filter { seenIds.add(it.id) },
                maxPerArtist = 2
            ).take(12)
            if (trendingTracks.isNotEmpty()) {
                sections.add(
                    OnlineFeedSection(
                        title = "Сейчас в тренде",
                        subtitle = "Открытый каталог Audius · можно скачать офлайн",
                        tracks = trendingTracks
                    )
                )
            }

            val error = if (sections.isEmpty()) trendingResp.error ?: "Не удалось загрузить каталог" else null
            val response = OnlineFeedResponse(
                sections = sections,
                fromCache = false,
                updatedAtMs = now,
                error = error
            )
            if (sections.isNotEmpty()) cachedFeed = response
            response
        }
    }

    private fun capPerArtist(tracks: List<Track>, maxPerArtist: Int): List<Track> {
        val counts = mutableMapOf<String, Int>()
        return tracks.filter { tr ->
            val key = TrackMetadataNormalizer.normalizeForMatch(tr.artist).ifBlank { tr.id }
            val c = counts.getOrDefault(key, 0)
            if (c < maxPerArtist) {
                counts[key] = c + 1
                true
            } else {
                false
            }
        }
    }

    suspend fun downloadTrack(track: Track): Result<Track> = withContext(Dispatchers.IO) {
        var tmpFile: File? = null
        runCatching {
            val url = track.onlineStreamUrl ?: track.uri
            val musicDir = File(context.filesDir, "offline_music").apply { mkdirs() }
            val ext = track.format.lowercase(Locale.ROOT).let {
                if (it in setOf("mp3", "m4a", "flac", "wav", "aac")) it else "mp3"
            }
            val safeName = track.id.replace(Regex("[^a-zA-Z0-9_-]"), "_") + "." + ext
            val outFile = File(musicDir, safeName)
            tmpFile = File(musicDir, "$safeName.tmp")

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "WavePlayer-Android/1.2")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Ошибка загрузки: HTTP ${resp.code}")
                }
                val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (contentType.contains("text/html")) {
                    error("Ссылка ведёт на веб-страницу, а не на аудиофайл")
                }
                val body = resp.body ?: error("Пустой ответ от сервера")
                FileOutputStream(tmpFile).use { fos ->
                    body.byteStream().copyTo(fos)
                }
            }

            if (tmpFile!!.length() < 4096L) {
                error("Загруженный файл слишком мал или повреждён")
            }

            if (outFile.exists()) outFile.delete()
            if (!tmpFile!!.renameTo(outFile)) {
                tmpFile!!.copyTo(outFile, overwrite = true)
                tmpFile!!.delete()
            }

            // Compute actual duration & fallback metadata from downloaded file
            var finalDurationMs = track.durationMs
            var finalTitle = track.title
            var finalArtist = track.artist
            val retriever = MediaMetadataRetriever()
            runCatching {
                retriever.setDataSource(outFile.absolutePath)
                if (finalDurationMs <= 0L) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.let { finalDurationMs = it }
                }
                if (TrackMetadataNormalizer.isUnknownArtist(finalArtist)) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.takeIf { !TrackMetadataNormalizer.isUnknownArtist(it) }
                        ?.let { finalArtist = it }
                }
                if (finalTitle.isBlank()) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                        ?.takeIf { it.isNotBlank() }?.let { finalTitle = it }
                }
            }
            runCatching { retriever.release() }

            val entity = DownloadedTrackEntity(
                id = track.id,
                title = TrackMetadataNormalizer.cleanText(finalTitle).ifBlank { finalTitle },
                artist = finalArtist,
                album = track.displayAlbum,
                genre = track.genre,
                durationMs = finalDurationMs,
                localPath = outFile.absolutePath,
                artworkUrl = track.artworkUri,
                format = ext.uppercase(Locale.ROOT),
                source = track.onlineSource ?: "URL"
            )
            downloadedTrackDao.insert(entity)

            track.copy(
                title = entity.title,
                artist = entity.artist,
                durationMs = finalDurationMs,
                uri = outFile.toURI().toString(),
                folderPath = musicDir.absolutePath,
                format = entity.format,
                isDownloaded = true,
                isOnlineStream = false
            )
        }.onFailure {
            runCatching { tmpFile?.delete() }
        }
    }

    suspend fun downloadFromDirectUrl(
        url: String,
        title: String,
        artist: String
    ): Result<Track> {
        val cleanUrl = url.trim()
        val id = "url_${UUID.randomUUID().toString().take(8)}"
        val ext = cleanUrl.substringBefore('?').substringAfterLast('.', "mp3").uppercase(Locale.ROOT).take(4)
        val rawTitle = title.ifBlank { cleanUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Аудио из сети" } }
        val (parsedArtist, parsedTitle) = TrackMetadataNormalizer.parseArtistAndTitle(rawTitle, artist)
        val tempTrack = Track(
            id = id,
            title = parsedTitle,
            artist = parsedArtist,
            album = "Загрузки",
            durationMs = 0L,
            uri = cleanUrl,
            format = ext,
            isOnlineStream = true,
            onlineSource = "URL",
            onlineStreamUrl = cleanUrl
        )
        return downloadTrack(tempTrack)
    }

    suspend fun removeDownloaded(trackId: String) = withContext(Dispatchers.IO) {
        val existing = downloadedTrackDao.getAll().firstOrNull { it.id == trackId }
        if (existing != null) {
            runCatching { File(existing.localPath).delete() }
            downloadedTrackDao.deleteById(trackId)
        }
    }
}
