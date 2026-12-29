package com.waveplayer.app.core.audio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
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

data class TrackListenReport(
    val track: Track,
    val listenedMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val explicitSkip: Boolean
)

data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeState = RepeatModeState.OFF,
    val sleepTimerRemainingSec: Int? = null,
    val errorMessage: String? = null
)

class PlayerController(
    private val context: Context,
    private val onTrackStarted: (Track) -> Unit,
    private val onTrackListenReport: (TrackListenReport) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var progressJob: Job? = null
    private var sleepJob: Job? = null

    private var activeTrack: Track? = null
    private var activeDurationMs: Long = 0L
    private var accumulatedListenMs: Long = 0L
    private var lastTickRealtimeMs: Long = 0L
    private var lastLoggedRepeatOneAt: Long = 0L
    private var explicitSkipFlag: Boolean = false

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

    private fun accumulateTick(isCurrentlyPlaying: Boolean) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (isCurrentlyPlaying && lastTickRealtimeMs > 0L) {
            val delta = (now - lastTickRealtimeMs).coerceIn(0L, 1000L)
            accumulatedListenMs += delta
        }
        lastTickRealtimeMs = now
    }

    private fun flushActiveTrackReport(completed: Boolean, explicitSkip: Boolean) {
        val prev = activeTrack ?: return
        val listened = accumulatedListenMs
        val dur = activeDurationMs.takeIf { it > 0L } ?: prev.durationMs
        accumulatedListenMs = 0L
        explicitSkipFlag = false

        // Ignore tiny accidental touches (< 1s) unless it was an explicit skip after > 3s
        val shouldReport = listened >= 1_000L || (explicitSkip && listened >= 500L)
        if (shouldReport) {
            onTrackListenReport(
                TrackListenReport(
                    track = prev,
                    listenedMs = listened,
                    durationMs = dur,
                    completed = completed,
                    explicitSkip = explicitSkip
                )
            )
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            accumulateTick(!isPlaying) // capture final slice before pausing
            if (isPlaying) {
                lastTickRealtimeMs = android.os.SystemClock.elapsedRealtime()
            } else {
                lastTickRealtimeMs = 0L
            }
            _state.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val mc = controller ?: return
            val nextId = mediaItem?.mediaId
            val nextTrack = nextId?.let { tracksById[it] }

            val prev = activeTrack
            val isSameTrackRepeat = reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT && prev?.id == nextId
            if (prev != null && isSameTrackRepeat) {
                // Guard REPEAT_ONE from spamming rapid stats
                val now = System.currentTimeMillis()
                if (now - lastLoggedRepeatOneAt > 15_000L) {
                    lastLoggedRepeatOneAt = now
                    flushActiveTrackReport(completed = true, explicitSkip = false)
                } else {
                    accumulatedListenMs = 0L
                }
            } else if (prev != null && prev.id != nextId) {
                val completed = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                val isSkip = explicitSkipFlag ||
                    (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK &&
                        activeDurationMs > 0L &&
                        accumulatedListenMs < (activeDurationMs * 0.35f))
                flushActiveTrackReport(completed = completed, explicitSkip = isSkip)
            }

            syncFromController(mc)
            if (nextTrack != null && (prev?.id != nextTrack.id)) {
                activeTrack = nextTrack
                activeDurationMs = nextTrack.durationMs
                accumulatedListenMs = 0L
                lastTickRealtimeMs = if (mc.isPlaying) android.os.SystemClock.elapsedRealtime() else 0L
                _state.update { it.copy(errorMessage = null) }
                onTrackStarted(nextTrack)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val mc = controller ?: return
            if (playbackState == Player.STATE_READY && mc.duration > 0L) {
                activeDurationMs = mc.duration
            }
            if (playbackState == Player.STATE_ENDED) {
                flushActiveTrackReport(completed = true, explicitSkip = false)
            }
            syncFromController(mc)
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update {
                it.copy(
                    isPlaying = false,
                    errorMessage = "Не удалось воспроизвести: ${error.errorCodeName}"
                )
            }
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
        val dur = if (mc.duration > 0L) mc.duration else (track?.durationMs ?: 0L)
        if (dur > 0L && track?.id == activeTrack?.id) {
            activeDurationMs = dur
        }
        _state.update {
            it.copy(
                currentTrack = track,
                currentIndex = mc.currentMediaItemIndex,
                isPlaying = mc.isPlaying,
                positionMs = mc.currentPosition.coerceAtLeast(0L),
                durationMs = dur,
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
                    accumulateTick(isCurrentlyPlaying = true)
                    val dur = if (mc.duration > 0L) mc.duration else _state.value.durationMs
                    if (dur > 0L) activeDurationMs = dur
                    _state.update {
                        it.copy(
                            positionMs = mc.currentPosition.coerceAtLeast(0L),
                            durationMs = dur
                        )
                    }
                }
                delay(50L)
            }
        }
    }

    fun playQueue(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val mc = controller ?: return

        // Flush previous track report before replacing queue
        if (activeTrack != null) {
            val isSkip = activeDurationMs > 0L && accumulatedListenMs < (activeDurationMs * 0.35f)
            flushActiveTrackReport(completed = false, explicitSkip = isSkip)
        }

        tracks.forEach { tracksById[it.id] = it }

        val items = tracks.map { track ->
            val extras = Bundle().apply { putString("track_id", track.id) }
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
        val selected = tracks[safeIndex]
        activeTrack = selected
        activeDurationMs = selected.durationMs
        accumulatedListenMs = 0L
        lastTickRealtimeMs = android.os.SystemClock.elapsedRealtime()
        explicitSkipFlag = false

        mc.setMediaItems(items, safeIndex, 0L)
        mc.prepare()
        mc.play()

        onTrackStarted(selected)

        _state.update {
            it.copy(
                queue = tracks,
                currentTrack = selected,
                currentIndex = safeIndex,
                durationMs = selected.durationMs,
                positionMs = 0L,
                isPlaying = true,
                errorMessage = null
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
            // Set flag so onMediaItemTransition reports skip ONCE (no double count!)
            explicitSkipFlag = activeDurationMs <= 0L || accumulatedListenMs < (activeDurationMs * 0.35f)
            mc.seekToNextMediaItem()
        }
    }

    fun previous() {
        val mc = controller ?: return
        if (mc.currentPosition > 4000L) {
            mc.seekTo(0L)
        } else if (mc.hasPreviousMediaItem()) {
            explicitSkipFlag = false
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

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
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
        flushActiveTrackReport(completed = false, explicitSkip = false)
        progressJob?.cancel()
        sleepJob?.cancel()
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
    }
}
