package com.waveplayer.app.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.waveplayer.app.model.LyricLine
import com.waveplayer.app.model.LyricsData
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WaveLyricsView(
    lyrics: LyricsData?,
    isLoading: Boolean,
    positionMs: Long,
    isPlaying: Boolean,
    fontSizeSp: Int,
    blurInactive: Boolean,
    onSeekTo: (Long) -> Unit,
    onRetryLoad: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (isLoading) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text(
                    "Ищем оригинальный текст...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    if (lyrics == null || lyrics.lines.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "Текст для этого трека пока не найден",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onRetryLoad) {
                    Text("Попробовать найти онлайн (LRCLIB)")
                }
            }
        }
        return
    }

    // 60fps interpolated playback clock between 50ms ExoPlayer ticks so the wave fills like butter
    var smoothPosMs by remember { mutableLongStateOf(positionMs) }
    LaunchedEffect(positionMs, isPlaying) {
        val startPos = positionMs
        val startNano = withFrameNanos { it }
        smoothPosMs = startPos
        if (isPlaying) {
            while (true) {
                val frameNano = withFrameNanos { it }
                val elapsedMs = (frameNano - startNano) / 1_000_000L
                smoothPosMs = startPos + elapsedMs
            }
        }
    }

    val activeIndex = remember(lyrics, smoothPosMs) {
        val idx = lyrics.lines.indexOfLast { it.timeMs <= smoothPosMs }
        if (idx >= 0) idx else 0
    }

    val listState = rememberLazyListState()
    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0 && activeIndex < lyrics.lines.size) {
            val target = (activeIndex - 2).coerceAtLeast(0)
            listState.animateScrollToItem(target)
        }
    }

    val accent = MaterialTheme.colorScheme.primary
    val baseTextColor = MaterialTheme.colorScheme.onBackground
    val unfilledColor = baseTextColor.copy(alpha = 0.28f)
    val crestColor = if (baseTextColor == Color(0xFF14141C)) baseTextColor else Color.White

    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = "${lyrics.source} • ${if (lyrics.isSynced) "Волна по словам" else "Обычный текст"}",
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = 8.dp)
        )

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 48.dp, horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            itemsIndexed(lyrics.lines) { idx, line ->
                val distance = abs(idx - activeIndex)
                val isActive = idx == activeIndex && lyrics.isSynced
                val targetAlpha = when {
                    isActive -> 1f
                    !lyrics.isSynced -> 0.9f
                    distance == 1 -> 0.55f
                    else -> 0.28f
                }
                val animAlpha by animateFloatAsState(
                    targetValue = targetAlpha,
                    animationSpec = tween(durationMillis = 320),
                    label = "lyricAlpha"
                )
                val animScale by animateFloatAsState(
                    targetValue = if (isActive) 1.05f else 0.97f,
                    animationSpec = tween(durationMillis = 360),
                    label = "lyricScale"
                )
                val blurRadius = if (blurInactive && lyrics.isSynced && !isActive) {
                    (distance.coerceAtMost(2) * 1.1f).dp
                } else {
                    0.dp
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = animScale
                            scaleY = animScale
                        }
                        .alpha(animAlpha)
                        .then(if (blurRadius > 0.dp) Modifier.blur(blurRadius) else Modifier)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSeekTo(line.timeMs) }
                ) {
                    if (isActive && line.words.isNotEmpty()) {
                        // Wave-fill glowing gradient sweeping across each word with gentle lift
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            line.words.forEach { word ->
                                val span = (word.endMs - word.startMs).coerceAtLeast(100L).toFloat()
                                val local = ((smoothPosMs - word.startMs).toFloat() / span).coerceIn(0f, 1f)
                                val lift = sin(local * PI).toFloat()

                                val brush = when {
                                    local >= 1f -> Brush.horizontalGradient(listOf(accent, accent))
                                    local <= 0f -> Brush.horizontalGradient(listOf(unfilledColor, unfilledColor))
                                    else -> {
                                        val lead = (local - 0.08f).coerceIn(0f, 1f)
                                        val trail = (local + 0.16f).coerceIn(0f, 1f)
                                        Brush.horizontalGradient(
                                            colorStops = arrayOf(
                                                0f to accent,
                                                lead to accent,
                                                local to crestColor,
                                                trail to unfilledColor,
                                                1f to unfilledColor
                                            )
                                        )
                                    }
                                }

                                Text(
                                    text = word.text,
                                    style = TextStyle(
                                        brush = brush,
                                        fontSize = fontSizeSp.sp,
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = (fontSizeSp + 7).sp
                                    ),
                                    modifier = Modifier.graphicsLayer {
                                        translationY = -7f * lift
                                        val s = 1f + 0.07f * lift
                                        scaleX = s
                                        scaleY = s
                                    }
                                )
                            }
                        }
                    } else {
                        Text(
                            text = line.text,
                            fontSize = fontSizeSp.sp,
                            lineHeight = (fontSizeSp + 7).sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            color = baseTextColor
                        )
                    }
                }
            }
        }
    }
}
