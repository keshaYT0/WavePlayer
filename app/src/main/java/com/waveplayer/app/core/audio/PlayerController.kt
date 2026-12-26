package com.waveplayer.app.core.audio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.waveplayer.app.model.RepeatModeState
import com.waveplayer.app.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeState = RepeatModeState.OFF,
    val sleepTimerRemainingSec: Int? = null
)

class PlayerController(
    private val context: Context,
    private val onTrackPlayed: (Track) -> Unit,
    private val onTrackSkipped: (Track) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var progressJob: Job? = null
    private var sleepJob: Job? = null
    private var lastTrackId: String? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val tracksById = LinkedHashMap<String, Track>()

    fun connect() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            runCatching {
                controller = future.get().also { mc ->
                    mc.addListener(playerListener)
                    syncFromController(mc)
                    startProgressTicker()
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val prevTrack = _state.value.currentTrack
            val mc = controller ?: return
            val nextId = mediaItem?.mediaId
            if (prevTrack != null && prevTrack.id != nextId) {
                val progress = if (mc.duration > 0) _state.value.positionMs.toFloat() / mc.duration else 0f
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && progress < 0.35f) {
                    onTrackSkipped(prevTrack)
                }
            }
            syncFromController(mc)
            val newTrack = _state.value.currentTrack
            if (newTrack != null && newTrack.id != lastTrackId) {
                lastTrackId = newTrack.id
                onTrackPlayed(newTrack)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            controller?.let { syncFromController(it) }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _state.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            val mapped = when (repeatMode) {
                Player.REPEAT_MODE_ALL -> RepeatModeState.ALL
                Player.REPEAT_MODE_ONE -> RepeatModeState.ONE
                else -> RepeatModeState.OFF
            }
            _state.update { it.copy(repeatMode = mapped) }
        }
    }

    private fun syncFromController(mc: MediaController) {
        val currentId = mc.currentMediaItem?.mediaId
        val track = currentId?.let { tracksById[it] } ?: _state.value.currentTrack
        _state.update {
            it.copy(
                currentTrack = track,
                currentIndex = mc.currentMediaItemIndex,
                isPlaying = mc.isPlaying,
                positionMs = mc.currentPosition.coerceAtLeast(0L),
                durationMs = if (mc.duration > 0L) mc.duration else (track?.durationMs ?: 0L),
                shuffleEnabled = mc.shuffleModeEnabled
            )
        }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (true) {
                val mc = controller
                if (mc != null && mc.isPlaying) {
                    _state.update {
                        it.copy(
                            positionMs = mc.currentPosition.coerceAtLeast(0L),
                            durationMs = if (mc.duration > 0L) mc.duration else it.durationMs
                        )
                    }
                }
                delay(50L) // Smooth 20Hz base ticker; lyrics UI interpolates smoothly at 60fps
            }
        }
    }

    fun playQueue(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val mc = controller ?: return
        tracks.forEach { tracksById[it.id] = it }

        val items = tracks.map { track ->
            val extras = Bundle().apply {
                putString("track_id", track.id)
            }
            MediaItem.Builder()
                .setMediaId(track.id)
                .setUri(Uri.parse(track.uri))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.displayArtist)
                        .setAlbumTitle(track.displayAlbum)
                        .setArtworkUri(track.artworkUri?.let { Uri.parse(it) })
                        .setExtras(extras)
                        .build()
                )
                .build()
        }

        val safeIndex = startIndex.coerceIn(0, items.lastIndex)
        mc.setMediaItems(items, safeIndex, 0L)
        mc.prepare()
        mc.play()

        val selected = tracks[safeIndex]
        lastTrackId = selected.id
        onTrackPlayed(selected)

        _state.update {
            it.copy(
                queue = tracks,
                currentTrack = selected,
                currentIndex = safeIndex,
                durationMs = selected.durationMs,
                positionMs = 0L,
                isPlaying = true
            )
        }
    }

    fun togglePlayPause() {
        val mc = controller ?: return
        if (mc.isPlaying) mc.pause() else mc.play()
    }

    fun seekTo(positionMs: Long) {
        val mc = controller ?: return
        mc.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun next() {
        val mc = controller ?: return
        if (mc.hasNextMediaItem()) {
            val current = _state.value.currentTrack
            val ratio = if (_state.value.durationMs > 0) _state.value.positionMs.toFloat() / _state.value.durationMs else 0f
            if (current != null && ratio < 0.35f) {
                onTrackSkipped(current)
            }
            mc.seekToNextMediaItem()
        }
    }

    fun previous() {
        val mc = controller ?: return
        if (mc.currentPosition > 4000L) {
            mc.seekTo(0L)
        } else if (mc.hasPreviousMediaItem()) {
            mc.seekToPreviousMediaItem()
        }
    }

    fun toggleShuffle() {
        val mc = controller ?: return
        mc.shuffleModeEnabled = !mc.shuffleModeEnabled
    }

    fun cycleRepeatMode() {
        val mc = controller ?: return
        mc.repeatMode = when (mc.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun startSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingSec = null) }
            return
        }
        sleepJob = scope.launch {
            var remaining = minutes * 60
            while (remaining > 0) {
                _state.update { it.copy(sleepTimerRemainingSec = remaining) }
                delay(1000L)
                remaining--
            }
            controller?.pause()
            _state.update { it.copy(sleepTimerRemainingSec = null) }
        }
    }

    fun release() {
        progressJob?.cancel()
        sleepJob?.cancel()
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
    }
}
