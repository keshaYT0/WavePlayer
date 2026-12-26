package com.waveplayer.app.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.gson.JsonParser
import com.waveplayer.app.core.database.DownloadedTrackDao
import com.waveplayer.app.core.database.DownloadedTrackEntity
import com.waveplayer.app.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

interface OnlineMusicProvider {
    suspend fun search(query: String): List<Track>
    suspend fun trending(): List<Track>
}

class AudiusMusicProvider(private val client: OkHttpClient) : OnlineMusicProvider {
    private val host = "https://discoveryprovider.audius.co"
    private val appName = "WavePlayer"

    override suspend fun search(query: String): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext trending()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$host/v1/tracks/search?query=$encoded&app_name=$appName&limit=25"
        fetchTracks(url)
    }

    override suspend fun trending(): List<Track> = withContext(Dispatchers.IO) {
        val url = "$host/v1/tracks/trending?app_name=$appName&limit=20"
        fetchTracks(url)
    }

    private fun fetchTracks(url: String): List<Track> {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "WavePlayer-Android/1.0")
            .build()

        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string().orEmpty()
                val root = JsonParser.parseString(body).asJsonObject
                val data = root.getAsJsonArray("data") ?: return emptyList()
                data.mapNotNull { el ->
                    runCatching {
                        val obj = el.asJsonObject
                        val id = obj.get("id")?.asString ?: return@runCatching null
                        val title = obj.get("title")?.asString ?: return@runCatching null
                        val artist = obj.getAsJsonObject("user")?.get("name")?.asString ?: "Unknown"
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
            }
        }.getOrDefault(emptyList())
    }
}

class InternetArchiveProvider(private val client: OkHttpClient) {
    suspend fun search(query: String): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val encoded = URLEncoder.encode("mediatype:audio AND ($query)", "UTF-8")
        val url = "https://archive.org/advancedsearch.php?q=$encoded&fl[]=identifier&fl[]=title&fl[]=creator&rows=10&output=json"
        val req = Request.Builder().url(url).build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body?.string().orEmpty()
                val docs = JsonParser.parseString(body)
                    .asJsonObject
                    .getAsJsonObject("response")
                    ?.getAsJsonArray("docs") ?: return@withContext emptyList()

                docs.mapNotNull { el ->
                    runCatching {
                        val obj = el.asJsonObject
                        val id = obj.get("identifier")?.asString ?: return@runCatching null
                        val title = obj.get("title")?.asString ?: id
                        val creator = when {
                            obj.get("creator")?.isJsonArray == true ->
                                obj.getAsJsonArray("creator").firstOrNull()?.asString ?: "Archive"
                            obj.get("creator")?.isJsonPrimitive == true ->
                                obj.get("creator").asString
                            else -> "Archive"
                        }
                        val metaUrl = "https://archive.org/metadata/$id"
                        val streamUrl = resolveFirstAudioUrl(metaUrl, id) ?: return@runCatching null
                        Track(
                            id = "archive_$id",
                            title = title,
                            artist = creator,
                            album = "Internet Archive",
                            durationMs = 0L,
                            uri = streamUrl,
                            artworkUri = "https://archive.org/services/img/$id",
                            format = streamUrl.substringAfterLast('.', "MP3").uppercase().take(4),
                            isDownloaded = false,
                            isOnlineStream = true,
                            onlineSource = "Archive",
                            onlineStreamUrl = streamUrl
                        )
                    }.getOrNull()
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun resolveFirstAudioUrl(metaUrl: String, identifier: String): String? {
        return runCatching {
            val req = Request.Builder().url(metaUrl).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val files = JsonParser.parseString(resp.body?.string().orEmpty())
                    .asJsonObject.getAsJsonArray("files") ?: return null
                val audioName = files.mapNotNull { f ->
                    val name = f.asJsonObject.get("name")?.asString ?: return@mapNotNull null
                    if (name.endsWith(".mp3", true) || name.endsWith(".m4a", true) || name.endsWith(".ogg", true)) name else null
                }.firstOrNull() ?: return null
                "https://archive.org/download/$identifier/$audioName"
            }
        }.getOrNull()
    }
}

class OnlineTrackRepository(
    private val context: Context,
    private val downloadedTrackDao: DownloadedTrackDao
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val audius = AudiusMusicProvider(client)
    private val archive = InternetArchiveProvider(client)

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun search(query: String): List<Track> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext emptyList()
        val audiusResults = audius.search(query)
        val archiveResults = if (query.isNotBlank() && audiusResults.size < 10) {
            archive.search(query)
        } else {
            emptyList()
        }
        audiusResults + archiveResults
    }

    suspend fun downloadTrack(track: Track): Result<Track> = withContext(Dispatchers.IO) {
        runCatching {
            val url = track.onlineStreamUrl ?: track.uri
            val musicDir = File(context.filesDir, "offline_music").apply { mkdirs() }
            val ext = track.format.lowercase().let {
                if (it in setOf("mp3", "m4a", "flac", "ogg", "wav", "aac")) it else "mp3"
            }
            val safeName = track.id.replace(Regex("[^a-zA-Z0-9_-]"), "_") + "." + ext
            val outFile = File(musicDir, safeName)

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "WavePlayer-Android/1.0")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Ошибка загрузки: HTTP ${resp.code}")
                }
                val body = resp.body ?: error("Пустой ответ от сервера")
                FileOutputStream(outFile).use { fos ->
                    body.byteStream().copyTo(fos)
                }
            }

            val entity = DownloadedTrackEntity(
                id = track.id,
                title = track.title,
                artist = track.displayArtist,
                album = track.displayAlbum,
                genre = track.genre,
                durationMs = track.durationMs,
                localPath = outFile.absolutePath,
                artworkUrl = track.artworkUri,
                format = ext.uppercase(),
                source = track.onlineSource ?: "URL"
            )
            downloadedTrackDao.insert(entity)

            track.copy(
                uri = outFile.toURI().toString(),
                folderPath = musicDir.absolutePath,
                format = ext.uppercase(),
                isDownloaded = true,
                isOnlineStream = false
            )
        }
    }

    suspend fun downloadFromDirectUrl(
        url: String,
        title: String,
        artist: String
    ): Result<Track> {
        val id = "url_${UUID.randomUUID().toString().take(8)}"
        val ext = url.substringBefore('?').substringAfterLast('.', "mp3").uppercase().take(4)
        val tempTrack = Track(
            id = id,
            title = title.ifBlank { url.substringAfterLast('/').substringBefore('?').ifBlank { "Аудио из сети" } },
            artist = artist.ifBlank { "Загружено" },
            album = "Загрузки",
            durationMs = 0L,
            uri = url.trim(),
            format = ext,
            isOnlineStream = true,
            onlineSource = "URL",
            onlineStreamUrl = url.trim()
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
