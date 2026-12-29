package com.waveplayer.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.waveplayer.app.core.theme.WavePlayerTheme
import com.waveplayer.app.ui.WaveViewModel
import com.waveplayer.app.ui.components.MiniPlayerBar
import com.waveplayer.app.ui.equalizer.EqualizerScreen
import com.waveplayer.app.ui.library.LibraryScreen
import com.waveplayer.app.ui.online.OnlineScreen
import com.waveplayer.app.ui.player.PlayerScreen
import com.waveplayer.app.ui.settings.CustomizationScreen
import com.waveplayer.app.ui.wave.WaveScreen

private enum class MainDestination(val label: String, val icon: ImageVector) {
    LIBRARY("Музыка", Icons.Default.LibraryMusic),
    WAVE("Волна", Icons.Default.GraphicEq),
    ONLINE("Онлайн", Icons.Default.CloudDownload),
    EQ("EQ", Icons.Default.Equalizer),
    THEME("Вид", Icons.Default.Palette)
}

class MainActivity : ComponentActivity() {
    private val viewModel: WaveViewModel by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val type = intent.type.orEmpty()
        if (type.startsWith("audio/")) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri != null) {
                viewModel.importLocalFiles(listOf(uri))
            }
        } else if (type.startsWith("text/")) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
            val urlRegex = Regex("""https?://\S+""")
            val url = urlRegex.find(sharedText)?.value
            if (!url.isNullOrBlank()) {
                viewModel.downloadFromUrl(url, "", "")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleShareIntent(intent)

        setContent {
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            val artworkAccent by viewModel.artworkAccent.collectAsStateWithLifecycle()
            val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
            val downloadedTracks by viewModel.downloadedTracks.collectAsStateWithLifecycle()
            val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
            val playlists by viewModel.playlists.collectAsStateWithLifecycle()
            val playlistEntries by viewModel.playlistEntries.collectAsStateWithLifecycle()
            val customEqPresets by viewModel.customEqPresets.collectAsStateWithLifecycle()
            val playback by viewModel.playbackState.collectAsStateWithLifecycle()
            val lyrics by viewModel.lyrics.collectAsStateWithLifecycle()
            val lyricsLoading by viewModel.lyricsLoading.collectAsStateWithLifecycle()
            val onlineState by viewModel.onlineState.collectAsStateWithLifecycle()
            val waveMood by viewModel.waveMood.collectAsStateWithLifecycle()
            val waveReasons by viewModel.waveReasons.collectAsStateWithLifecycle()
            val hasPermission by viewModel.hasAudioPermission.collectAsStateWithLifecycle()
            val libraryMessage by viewModel.libraryMessage.collectAsStateWithLifecycle()

            var currentDest by remember { mutableStateOf(MainDestination.LIBRARY) }
            var showPlayer by remember { mutableStateOf(false) }

            val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }

            val permLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { results ->
                val granted = results[audioPermission] == true
                viewModel.setHasAudioPermission(granted)
            }

            val audioPickerLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                if (uris.isNotEmpty()) {
                    viewModel.importLocalFiles(uris)
                }
            }

            LaunchedEffect(Unit) {
                val granted = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    audioPermission
                ) == PackageManager.PERMISSION_GRANTED
                viewModel.setHasAudioPermission(granted)
                if (!granted) {
                    val toRequest = buildList {
                        add(audioPermission)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    permLauncher.launch(toRequest.toTypedArray())
                }
            }

            WavePlayerTheme(preferences = prefs, artworkAccent = artworkAccent) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.background,
                        bottomBar = {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                playback.errorMessage?.let { err ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                err,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(onClick = { viewModel.playerController.clearError() }) {
                                                Icon(
                                                    Icons.Default.Close,
                                                    contentDescription = "Скрыть",
                                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                            }
                                        }
                                    }
                                }
                                playback.currentTrack?.let { current ->
                                    MiniPlayerBar(
                                        track = current,
                                        isPlaying = playback.isPlaying,
                                        positionMs = playback.positionMs,
                                        durationMs = playback.durationMs,
                                        cornerRadius = prefs.coverCornerDp.dp,
                                        onOpen = { showPlayer = true },
                                        onPlayPause = { viewModel.playerController.togglePlayPause() },
                                        onNext = { viewModel.playerController.next() }
                                    )
                                }
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ) {
                                    MainDestination.entries.forEach { dest ->
                                        NavigationBarItem(
                                            selected = currentDest == dest,
                                            onClick = {
                                                currentDest = dest
                                                if (dest == MainDestination.ONLINE) {
                                                    viewModel.loadOnlineFeedIfAllowed(forceRefresh = false)
                                                }
                                            },
                                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                                            label = { Text(dest.label, style = MaterialTheme.typography.labelSmall) }
                                        )
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .padding(bottom = innerPadding.calculateBottomPadding()),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            when (currentDest) {
                                MainDestination.LIBRARY -> LibraryScreen(
                                    tracks = allTracks,
                                    currentTrackId = playback.currentTrack?.id,
                                    favoriteIds = favoriteIds,
                                    playlists = playlists,
                                    playlistEntries = playlistEntries,
                                    preferences = prefs,
                                    hasAudioPermission = hasPermission,
                                    libraryMessage = libraryMessage,
                                    onDismissMessage = { viewModel.clearLibraryMessage() },
                                    onRequestPermission = { permLauncher.launch(arrayOf(audioPermission)) },
                                    onRefresh = { viewModel.refreshLocalLibrary() },
                                    onPickFiles = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                                    onDownloadUrl = { url, title, artist ->
                                        viewModel.downloadFromUrl(url, title, artist)
                                        currentDest = MainDestination.ONLINE
                                    },
                                    onOpenOnline = {
                                        currentDest = MainDestination.ONLINE
                                        viewModel.loadOnlineFeedIfAllowed(forceRefresh = false)
                                    },
                                    onPlayTracks = { list, idx -> viewModel.playTracks(list, idx) },
                                    onToggleFavorite = { viewModel.toggleFavorite(it) },
                                    onStartWave = {
                                        viewModel.startWave()
                                        currentDest = MainDestination.WAVE
                                    },
                                    onCreatePlaylist = { viewModel.createPlaylist(it) },
                                    onDeletePlaylist = { viewModel.deletePlaylist(it) },
                                    onAddToPlaylist = { plId, tId -> viewModel.addTrackToPlaylist(plId, tId) },
                                    onRemoveDownloaded = { viewModel.removeDownloadedTrack(it) }
                                )

                                MainDestination.WAVE -> WaveScreen(
                                    selectedMood = waveMood,
                                    isPlaying = playback.isPlaying,
                                    reasons = waveReasons,
                                    totalTracks = allTracks.size,
                                    onSelectAndPlayMood = { mood -> viewModel.startWave(mood) },
                                    onTogglePlay = { viewModel.playerController.togglePlayPause() }
                                )

                                MainDestination.ONLINE -> OnlineScreen(
                                    state = onlineState,
                                    downloadedIds = downloadedTracks.map { it.id }.toSet(),
                                    onQueryChange = { viewModel.updateOnlineQuery(it) },
                                    onSearch = { viewModel.searchOnline() },
                                    onRefreshFeed = { viewModel.loadOnlineFeedIfAllowed(forceRefresh = true) },
                                    onPlayQueue = { list, idx -> viewModel.playTracks(list, idx) },
                                    onDownloadTrack = { tr -> viewModel.downloadOnlineTrack(tr) },
                                    onDownloadUrl = { url, title, artist -> viewModel.downloadFromUrl(url, title, artist) }
                                )

                                MainDestination.EQ -> EqualizerScreen(
                                    preferences = prefs,
                                    customPresets = customEqPresets,
                                    onToggleEnabled = { enabled ->
                                        viewModel.updatePreferences { it.copy(eqEnabled = enabled) }
                                    },
                                    onBandChange = { idx, db ->
                                        viewModel.updatePreferences { p ->
                                            val next = p.eqBandsDb.toMutableList()
                                            while (next.size <= idx) next.add(0)
                                            next[idx] = db
                                            p.copy(eqBandsDb = next, eqPresetName = "Свой")
                                        }
                                    },
                                    onBassBoostChange = { v ->
                                        viewModel.updatePreferences { it.copy(bassBoostStrength = v) }
                                    },
                                    onVirtualizerChange = { v ->
                                        viewModel.updatePreferences { it.copy(virtualizerStrength = v) }
                                    },
                                    onApplyBuiltInPreset = { viewModel.applyBuiltInPreset(it) },
                                    onApplyCustomPreset = { preset ->
                                        val bands = preset.bandsCsv.split(",").mapNotNull { it.toIntOrNull() }
                                        viewModel.applyEqPreset(preset.name, bands, preset.bassBoost, preset.virtualizer)
                                    },
                                    onSaveCustomPreset = { viewModel.saveCustomEqPreset(it) }
                                )

                                MainDestination.THEME -> CustomizationScreen(
                                    preferences = prefs,
                                    onUpdate = { viewModel.updatePreferences(it) },
                                    onMinDurationChanged = { viewModel.refreshLocalLibrary() }
                                )
                            }
                        }
                    }

                    // Full-screen animated Player overlay
                    AnimatedVisibility(
                        visible = showPlayer && playback.currentTrack != null,
                        enter = slideInVertically(initialOffsetY = { it }),
                        exit = slideOutVertically(targetOffsetY = { it })
                    ) {
                        PlayerScreen(
                            playbackState = playback,
                            preferences = prefs,
                            lyrics = lyrics,
                            lyricsLoading = lyricsLoading,
                            isFavorite = playback.currentTrack?.id in favoriteIds,
                            onCollapse = { showPlayer = false },
                            onOpenEq = {
                                showPlayer = false
                                currentDest = MainDestination.EQ
                            },
                            onTogglePlayPause = { viewModel.playerController.togglePlayPause() },
                            onNext = { viewModel.playerController.next() },
                            onPrevious = { viewModel.playerController.previous() },
                            onSeekTo = { viewModel.playerController.seekTo(it) },
                            onToggleShuffle = { viewModel.playerController.toggleShuffle() },
                            onCycleRepeat = { viewModel.playerController.cycleRepeatMode() },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onRetryLyrics = { viewModel.loadLyricsForTrack(it, forceRefresh = true) },
                            onSetSleepTimer = { viewModel.playerController.startSleepTimer(it) }
                        )
                    }
                }
            }
        }
    }
}
