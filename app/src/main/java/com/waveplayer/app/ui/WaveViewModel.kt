package com.waveplayer.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.palette.graphics.Palette
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.waveplayer.app.WavePlayerApp
import com.waveplayer.app.core.audio.BuiltInEqPresets
import com.waveplayer.app.core.audio.PlaybackUiState
import com.waveplayer.app.core.audio.PlayerController
import com.waveplayer.app.core.audio.TrackListenReport
import com.waveplayer.app.core.database.DownloadedTrackEntity
import com.waveplayer.app.core.database.EqPresetEntity
import com.waveplayer.app.core.database.PlaylistEntity
import com.waveplayer.app.core.database.PlaylistTrackEntity
import com.waveplayer.app.core.database.TrackStatsEntity
import com.waveplayer.app.data.recommendations.WaveRecommendationEngine
import com.waveplayer.app.data.remote.OnlineFeedSection
import com.waveplayer.app.model.AppPreferences
import com.waveplayer.app.model.LyricsData
import com.waveplayer.app.model.Track
import com.waveplayer.app.model.TrackMetadataNormalizer
import com.waveplayer.app.model.WaveMood
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class OnlineUiState(
    val isNetworkAvailable: Boolean = false,
    val isOnWifi: Boolean = false,
    val query: String = "",
    val isSearching: Boolean = false,
    val isLoadingFeed: Boolean = false,
    val feedSections: List<OnlineFeedSection> = emptyList(),
    val feedFromCache: Boolean = false,
    val results: List<Track> = emptyList(),
    val downloadingIds: Set<String> = emptySet(),
    val message: String? = null
)

class WaveViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WavePlayerApp
    private val db = app.database

    private var searchJob: Job? = null
    private var feedJob: Job? = null

    val preferences: StateFlow<AppPreferences> = app.preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())

    private val localTracks = MutableStateFlow<List<Track>>(emptyList())

    val downloadedTracks: StateFlow<List<Track>> = db.downloadedTrackDao().observeAll()
        .combine(localTracks) { entities, _ ->
            entities.map { e ->
                Track(
                    id = e.id,
                    title = e.title,
                    artist = e.artist,
                    album = e.album,
                    genre = e.genre,
                    durationMs = e.durationMs,
                    uri = File(e.localPath).toURI().toString(),
                    artworkUri = e.artworkUrl,
                    folderPath = File(e.localPath).parent.orEmpty(),
                    format = e.format,
                    isDownloaded = true,
                    isOnlineStream = false,
                    onlineSource = e.source
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Deduplicate by both ID and normalized metadata fingerprint
    val allTracks: StateFlow<List<Track>> = combine(downloadedTracks, localTracks) { downloaded, local ->
        val seenIds = HashSet<String>()
        val seenFingerprints = HashSet<String>()
        buildList {
            for (t in downloaded + local) {
                if (!seenIds.add(t.id)) continue
                val fp = TrackMetadataNormalizer.fingerprint(t.title, t.artist, t.durationMs)
                val hasStrongFp = fp.length > 4 && !fp.startsWith("|") && !fp.endsWith("|0")
                if (hasStrongFp && !seenFingerprints.add(fp)) continue
                add(t)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val statsMap: StateFlow<Map<String, TrackStatsEntity>> = db.trackStatsDao().observeAll()
        .combine(MutableStateFlow(Unit)) { list, _ -> list.associateBy { it.trackId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val favoriteIds: StateFlow<Set<String>> = db.trackStatsDao().observeFavoriteIds()
        .combine(MutableStateFlow(Unit)) { list, _ -> list.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val playlists: StateFlow<List<PlaylistEntity>> = db.playlistDao().observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlistEntries: StateFlow<List<PlaylistTrackEntity>> = db.playlistDao().observeAllEntries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val customEqPresets: StateFlow<List<EqPresetEntity>> = db.eqPresetDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playerController = PlayerController(
        context = app,
        onTrackStarted = { track ->
            loadLyricsForTrack(track)
            extractArtworkAccent(track.artworkUri)
            markTrackStarted(track)
        },
        onTrackListenReport = { report ->
            recordListenReport(report)
        }
    )

    val playbackState: StateFlow<PlaybackUiState> = playerController.state

    private val _lyrics = MutableStateFlow<LyricsData?>(null)
    val lyrics: StateFlow<LyricsData?> = _lyrics.asStateFlow()

    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    private val _artworkAccent = MutableStateFlow<Color?>(null)
    val artworkAccent: StateFlow<Color?> = _artworkAccent.asStateFlow()

    private val _onlineState = MutableStateFlow(
        OnlineUiState(
            isNetworkAvailable = app.onlineTrackRepository.isNetworkAvailable(),
            isOnWifi = app.onlineTrackRepository.isOnWifi()
        )
    )
    val onlineState: StateFlow<OnlineUiState> = _onlineState.asStateFlow()

    private val _waveMood = MutableStateFlow(WaveMood.MY_WAVE)
    val waveMood: StateFlow<WaveMood> = _waveMood.asStateFlow()

    private val _waveReasons = MutableStateFlow<List<String>>(emptyList())
    val waveReasons: StateFlow<List<String>> = _waveReasons.asStateFlow()

    private val _hasAudioPermission = MutableStateFlow(false)
    val hasAudioPermission: StateFlow<Boolean> = _hasAudioPermission.asStateFlow()

    private val _libraryMessage = MutableStateFlow<String?>(null)
    val libraryMessage: StateFlow<String?> = _libraryMessage.asStateFlow()

    init {
        playerController.connect()
        viewModelScope.launch {
            app.onlineTrackRepository.observeNetworkAvailable().collectLatest { available ->
                val onWifi = app.onlineTrackRepository.isOnWifi()
                _onlineState.update { it.copy(isNetworkAvailable = available, isOnWifi = onWifi) }
            }
        }
    }

    fun setHasAudioPermission(granted: Boolean) {
        _hasAudioPermission.value = granted
        if (granted) refreshLocalLibrary()
    }

    fun refreshLocalLibrary() {
        viewModelScope.launch {
            val minDur = preferences.value.minTrackDurationSec
            localTracks.value = app.localMediaRepository.loadLocalTracks(minDur)
        }
    }

    fun clearLibraryMessage() {
        _libraryMessage.value = null
    }

    fun importLocalFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val importedCount = withContext(Dispatchers.IO) {
                val musicDir = File(app.filesDir, "offline_music").apply { mkdirs() }
                var count = 0
                for (uri in uris) {
                    runCatching {
                        val displayName = queryDisplayName(uri) ?: "track_${System.currentTimeMillis()}.mp3"
                        val ext = displayName.substringAfterLast('.', "mp3").lowercase().let {
                            if (it in setOf("mp3", "m4a", "flac", "wav", "aac", "ogg")) it else "mp3"
                        }
                        val id = "imp_${UUID.randomUUID().toString().take(8)}"
                        val outFile = File(musicDir, "$id.$ext")

                        app.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(outFile).use { output ->
                                input.copyTo(output)
                            }
                        } ?: return@runCatching

                        val retriever = MediaMetadataRetriever()
                        var rawTitle = displayName.substringBeforeLast('.').ifBlank { "Без названия" }
                        var rawArtist = ""
                        var album = "Импорт"
                        var genre = ""
                        var durationMs = 0L

                        runCatching {
                            retriever.setDataSource(outFile.absolutePath)
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                                ?.takeIf { it.isNotBlank() }?.let { rawTitle = it }
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                                ?.takeIf { it.isNotBlank() }?.let { rawArtist = it }
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                                ?.takeIf { it.isNotBlank() }?.let { album = it }
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                                ?.takeIf { it.isNotBlank() }?.let { genre = it }
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                                ?.toLongOrNull()?.let { durationMs = it }
                        }
                        runCatching { retriever.release() }

                        val (cleanArtist, cleanTitle) = TrackMetadataNormalizer.parseArtistAndTitle(rawTitle, rawArtist)
                        db.downloadedTrackDao().insert(
                            DownloadedTrackEntity(
                                id = id,
                                title = cleanTitle,
                                artist = cleanArtist,
                                album = album,
                                genre = genre,
                                durationMs = durationMs,
                                localPath = outFile.absolutePath,
                                artworkUrl = null,
                                format = ext.uppercase(),
                                source = "Импорт"
                            )
                        )
                        count++
                    }
                }
                count
            }
            _libraryMessage.value = if (importedCount > 0) {
                "Добавлено треков в офлайн: $importedCount"
            } else {
                "Не удалось добавить выбранные файлы"
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
        }.getOrNull()
    }

    fun refreshNetworkStatus() {
        val available = app.onlineTrackRepository.isNetworkAvailable()
        val onWifi = app.onlineTrackRepository.isOnWifi()
        _onlineState.update { it.copy(isNetworkAvailable = available, isOnWifi = onWifi) }
    }

    fun loadOnlineFeedIfAllowed(forceRefresh: Boolean = false) {
        refreshNetworkStatus()
        val st = _onlineState.value
        val wifiOnly = preferences.value.wifiOnlyOnlineFeed
        if (!forceRefresh && wifiOnly && !st.isOnWifi && st.feedSections.isEmpty()) {
            _onlineState.update { it.copy(message = "Включён режим «Только Wi-Fi» — нажмите обновить, чтобы загрузить каталог") }
            return
        }
        feedJob?.cancel()
        feedJob = viewModelScope.launch {
            _onlineState.update { it.copy(isLoadingFeed = true, message = null) }
            val plIds = playlistEntries.value.map { it.trackId }.toSet()
            val seeds = WaveRecommendationEngine.topSeedArtists(
                library = allTracks.value,
                stats = statsMap.value,
                playlistTrackIds = plIds,
                limit = 3
            )
            val resp = app.onlineTrackRepository.loadPersonalizedFeed(seeds, forceRefresh = forceRefresh)
            _onlineState.update {
                it.copy(
                    isLoadingFeed = false,
                    feedSections = resp.sections,
                    feedFromCache = resp.fromCache,
                    message = resp.error
                )
            }
        }
    }

    fun playTracks(tracks: List<Track>, index: Int) {
        playerController.playQueue(tracks, index)
    }

    fun startWave(mood: WaveMood = _waveMood.value) {
        _waveMood.value = mood
        val plIds = playlistEntries.value.map { it.trackId }.toSet()
        val result = WaveRecommendationEngine.generate(
            library = allTracks.value,
            stats = statsMap.value,
            seedTrack = playbackState.value.currentTrack,
            mood = mood,
            playlistTrackIds = plIds
        )
        _waveReasons.value = result.reasons
        if (result.queue.isNotEmpty()) {
            playerController.playQueue(result.queue, 0)
        }
    }

    fun toggleFavorite(track: Track) {
        viewModelScope.launch {
            val current = db.trackStatsDao().getById(track.id) ?: TrackStatsEntity(track.id)
            val safeArtist = if (TrackMetadataNormalizer.isUnknownArtist(track.artist)) "" else track.artist
            db.trackStatsDao().upsert(
                current.copy(
                    isFavorite = !current.isFavorite,
                    lastArtist = safeArtist.ifBlank { current.lastArtist },
                    lastGenre = track.genre.ifBlank { current.lastGenre }
                )
            )
        }
    }

    private fun markTrackStarted(track: Track) {
        viewModelScope.launch {
            val current = db.trackStatsDao().getById(track.id) ?: TrackStatsEntity(track.id)
            val safeArtist = if (TrackMetadataNormalizer.isUnknownArtist(track.artist)) "" else track.artist
            db.trackStatsDao().upsert(
                current.copy(
                    lastPlayedAt = System.currentTimeMillis(),
                    lastArtist = safeArtist.ifBlank { current.lastArtist },
                    lastGenre = track.genre.ifBlank { current.lastGenre }
                )
            )
        }
    }

    private fun recordListenReport(report: TrackListenReport) {
        viewModelScope.launch {
            val track = report.track
            val current = db.trackStatsDao().getById(track.id) ?: TrackStatsEntity(track.id)
            val safeArtist = if (TrackMetadataNormalizer.isUnknownArtist(track.artist)) "" else track.artist
            val thresholdMs = if (report.durationMs > 0L) minOf(30_000L, (report.durationMs * 0.5f).toLong()) else 20_000L
            val countedPlay = if (report.listenedMs >= thresholdMs) 1 else 0
            val countedCompleted = if (report.completed || (report.durationMs > 0L && report.listenedMs >= report.durationMs * 0.8f)) 1 else 0
            val countedSkip = if (report.explicitSkip) 1 else 0

            db.trackStatsDao().upsert(
                current.copy(
                    playCount = current.playCount + countedPlay,
                    skipCount = current.skipCount + countedSkip,
                    explicitSkips = current.explicitSkips + countedSkip,
                    completedPlays = current.completedPlays + countedCompleted,
                    totalListenedMs = current.totalListenedMs + report.listenedMs,
                    lastPlayedAt = System.currentTimeMillis(),
                    lastArtist = safeArtist.ifBlank { current.lastArtist },
                    lastGenre = track.genre.ifBlank { current.lastGenre }
                )
            )
        }
    }

    fun loadLyricsForTrack(track: Track, forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _lyricsLoading.value = true
            _lyrics.value = app.lyricsRepository.getLyrics(track, forceRefresh)
            _lyricsLoading.value = false
        }
    }

    private fun extractArtworkAccent(artworkUri: String?) {
        if (artworkUri.isNullOrBlank()) {
            _artworkAccent.value = null
            return
        }
        viewModelScope.launch {
            runCatching {
                val loader = ImageLoader(app)
                val req = ImageRequest.Builder(app)
                    .data(artworkUri)
                    .allowHardware(false)
                    .size(128)
                    .build()
                val res = loader.execute(req)
                val bmp: Bitmap? = ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                if (bmp != null) {
                    val palette = Palette.from(bmp).generate()
                    val rgb = palette.getVibrantColor(palette.getMutedColor(0))
                    if (rgb != 0) _artworkAccent.value = Color(rgb)
                }
            }
        }
    }

    // Playlists
    fun createPlaylist(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            db.playlistDao().insertPlaylist(PlaylistEntity(name = trimmed))
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            db.playlistDao().deletePlaylist(playlistId)
        }
    }

    fun addTrackToPlaylist(playlistId: Long, trackId: String) {
        viewModelScope.launch {
            db.playlistDao().addTrackToPlaylist(PlaylistTrackEntity(playlistId, trackId))
        }
    }

    // Online search & download
    fun updateOnlineQuery(query: String) {
        _onlineState.update { it.copy(query = query) }
        if (query.isBlank()) {
            searchJob?.cancel()
            _onlineState.update { it.copy(results = emptyList(), isSearching = false, message = null) }
        }
    }

    fun searchOnline(query: String = _onlineState.value.query) {
        refreshNetworkStatus()
        if (!_onlineState.value.isNetworkAvailable) {
            _onlineState.update { it.copy(message = "Нет подключения к интернету") }
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _onlineState.update { it.copy(isSearching = true, message = null) }
            val resp = app.onlineTrackRepository.search(query)
            _onlineState.update {
                it.copy(
                    isSearching = false,
                    results = resp.tracks,
                    message = resp.error ?: if (resp.tracks.isEmpty()) "Ничего не найдено" else null
                )
            }
        }
    }

    fun downloadOnlineTrack(track: Track) {
        viewModelScope.launch {
            _onlineState.update { it.copy(downloadingIds = it.downloadingIds + track.id, message = null) }
            val result = app.onlineTrackRepository.downloadTrack(track)
            _onlineState.update { st ->
                st.copy(
                    downloadingIds = st.downloadingIds - track.id,
                    message = if (result.isSuccess) "«${track.title}» сохранён в офлайн" else "Не удалось скачать: ${result.exceptionOrNull()?.message}"
                )
            }
        }
    }

    fun downloadFromUrl(url: String, title: String, artist: String) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _onlineState.update { it.copy(isSearching = true, message = null) }
            val result = app.onlineTrackRepository.downloadFromDirectUrl(url, title, artist)
            _onlineState.update {
                it.copy(
                    isSearching = false,
                    message = if (result.isSuccess) "Трек загружен в офлайн-библиотеку" else "Ошибка: ${result.exceptionOrNull()?.message}"
                )
            }
        }
    }

    fun removeDownloadedTrack(trackId: String) {
        viewModelScope.launch {
            app.onlineTrackRepository.removeDownloaded(trackId)
        }
    }

    // Preferences & EQ
    fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        viewModelScope.launch {
            app.preferencesRepository.update(transform)
        }
    }

    fun applyEqPreset(name: String, bands: List<Int>, bass: Int? = null, virt: Int? = null) {
        updatePreferences { prefs ->
            prefs.copy(
                eqEnabled = true,
                eqPresetName = name,
                eqBandsDb = bands,
                bassBoostStrength = bass ?: prefs.bassBoostStrength,
                virtualizerStrength = virt ?: prefs.virtualizerStrength
            )
        }
    }

    fun saveCustomEqPreset(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val prefs = preferences.value
        viewModelScope.launch {
            db.eqPresetDao().upsert(
                EqPresetEntity(
                    name = trimmed,
                    bandsCsv = prefs.eqBandsDb.joinToString(","),
                    bassBoost = prefs.bassBoostStrength,
                    virtualizer = prefs.virtualizerStrength
                )
            )
            updatePreferences { it.copy(eqPresetName = trimmed) }
        }
    }

    fun applyBuiltInPreset(name: String) {
        val bands = BuiltInEqPresets.presets[name] ?: return
        applyEqPreset(name, bands)
    }

    override fun onCleared() {
        playerController.release()
        super.onCleared()
    }
}
