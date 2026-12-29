package com.waveplayer.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.waveplayer.app.model.AccentPresets
import com.waveplayer.app.model.AppPreferences
import com.waveplayer.app.model.ThemeMode

@Composable
fun CustomizationScreen(
    preferences: AppPreferences,
    onUpdate: ((AppPreferences) -> AppPreferences) -> Unit,
    onMinDurationChanged: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Column {
            Text(
                "Кастомизация",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Темы, цвета, стиль плеера и текста",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Theme mode
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Тема оформления", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        val active = preferences.themeMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { onUpdate { it.copy(themeMode = mode) } }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                mode.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Accent color picker
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Акцентный цвет", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    AccentPresets.forEach { preset ->
                        val selected = preferences.accentColorHex == preset.colorHex && !preferences.useDynamicColor
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(preset.colorHex))
                                .then(
                                    if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, CircleShape)
                                    else Modifier
                                )
                                .clickable {
                                    onUpdate {
                                        it.copy(
                                            accentColorHex = preset.colorHex,
                                            useDynamicColor = false,
                                            useArtworkColor = false
                                        )
                                    }
                                }
                        )
                    }
                }
                SwitchRow(
                    title = "Цвет под обложку трека",
                    subtitle = "Плавная адаптация акцента по текущей обложке",
                    checked = preferences.useArtworkColor
                ) { checked -> onUpdate { it.copy(useArtworkColor = checked) } }
                SwitchRow(
                    title = "Dynamic Color (Material You)",
                    subtitle = "Использовать цвета обоев системы (Android 12+)",
                    checked = preferences.useDynamicColor
                ) { checked -> onUpdate { it.copy(useDynamicColor = checked) } }
            }
        }

        // Appearance & lyrics
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Внешний вид и тексты", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Скругление обложек", style = MaterialTheme.typography.bodyMedium)
                        Text("${preferences.coverCornerDp} dp", color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = preferences.coverCornerDp.toFloat(),
                        onValueChange = { v -> onUpdate { it.copy(coverCornerDp = v.toInt()) } },
                        valueRange = 4f..32f
                    )
                }
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Размер шрифта текста песен", style = MaterialTheme.typography.bodyMedium)
                        Text("${preferences.lyricsFontSizeSp} sp", color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = preferences.lyricsFontSizeSp.toFloat(),
                        onValueChange = { v -> onUpdate { it.copy(lyricsFontSizeSp = v.toInt()) } },
                        valueRange = 16f..30f
                    )
                }
                SwitchRow(
                    title = "Размытие неактивных строк",
                    subtitle = "Усиливает фокус на волновой строке",
                    checked = preferences.blurInactiveLyrics
                ) { checked -> onUpdate { it.copy(blurInactiveLyrics = checked) } }
                SwitchRow(
                    title = "Компактный список треков",
                    subtitle = "Помещается больше треков на одном экране",
                    checked = preferences.compactList
                ) { checked -> onUpdate { it.copy(compactList = checked) } }
            }
        }

        // Filter short audio files
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Скрывать короткие звуки (< сек)", style = MaterialTheme.typography.bodyMedium)
                    Text("${preferences.minTrackDurationSec} сек", color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = preferences.minTrackDurationSec.toFloat(),
                    onValueChange = { v ->
                        onUpdate { it.copy(minTrackDurationSec = v.toInt()) }
                    },
                    onValueChangeFinished = onMinDurationChanged,
                    valueRange = 0f..90f
                )
                SwitchRow(
                    title = "Автообновлять «Онлайн» только по Wi-Fi",
                    subtitle = "Экономит мобильный трафик (поиск и кнопка обновления работают всегда)",
                    checked = preferences.wifiOnlyOnlineFeed
                ) { checked -> onUpdate { it.copy(wifiOnlyOnlineFeed = checked) } }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
