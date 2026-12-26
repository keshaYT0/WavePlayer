package com.waveplayer.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.waveplayer.app.core.database.PlaylistEntity
import com.waveplayer.app.core.database.PlaylistTrackEntity
import com.waveplayer.app.model.AppPreferences
import com.waveplayer.app.model.LibraryTab
import com.waveplayer.app.model.Track
import com.waveplayer.app.ui.components.TrackRow

@Composable
fun LibraryScreen(
    tracks: List<Track>,
    currentTrackId: String?,
    favoriteIds: Set<String>,
    playlists: List<PlaylistEntity>,
    playlistEntries: List<PlaylistTrackEntity>,
    preferences: AppPreferences,
    hasAudioPermission: Boolean,
    libraryMessage: String?,
    onDismissMessage: () -> Unit,
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit,
    onPickFiles: () -> Unit,
    onDownloadUrl: (String, String, String) -> Unit,
    onOpenOnline: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onStartWave: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onAddToPlaylist: (Long, String) -> Unit,
    onRemoveDownloaded: (String) -> Unit
) {
    var selectedTab by remember { mutableStateOf(LibraryTab.TRACKS) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showAddTrackDialog by remember { mutableStateOf(false) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var directUrl by remember { mutableStateOf("") }
    var directTitle by remember { mutableStateOf("") }
    var directArtist by remember { mutableStateOf("") }
    var trackForMenu by remember { mutableStateOf<Track?>(null) }
    var selectedGroupTitle by remember { mutableStateOf<String?>(null) }
    var selectedGroupTracks by remember { mutableStateOf<List<Track>>(emptyList()) }

    val filtered = remember(tracks, searchQuery) {
        if (searchQuery.isBlank()) tracks
        else tracks.filter {
            it.title.contains(searchQuery, true) ||
                it.displayArtist.contains(searchQuery, true) ||
                it.displayAlbum.contains(searchQuery, true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(10.dp))

        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "WavePlayer",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "${tracks.size} треков · 100% офлайн",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showAddTrackDialog = true }) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = "Добавить треки",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) searchQuery = "" }) {
                    Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, contentDescription = "Поиск")
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "Обновить")
                }
            }
        }

        libraryMessage?.let { msg ->
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismissMessage, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Скрыть", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        if (searchOpen) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Поиск треков, исполнителей...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            )
        }

        // Permission banner if needed
        if (!hasAudioPermission) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Разрешите доступ к аудио, чтобы видеть скачанную музыку на телефоне",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    Button(onClick = onRequestPermission, shape = RoundedCornerShape(12.dp)) {
                        Text("Разрешить")
                    }
                }
            }
        }

        // Tabs strip
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            items(LibraryTab.entries) { tab ->
                val active = tab == selectedTab && selectedGroupTitle == null
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                        .clickable {
                            selectedTab = tab
                            selectedGroupTitle = null
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        tab.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }

        // Group drill-down view
        if (selectedGroupTitle != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { selectedGroupTitle = null }) { Text("← Назад") }
                Text(
                    selectedGroupTitle.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(bottom = 140.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(selectedGroupTracks) { idx, tr ->
                    TrackRow(
                        track = tr,
                        isCurrent = tr.id == currentTrackId,
                        isFavorite = tr.id in favoriteIds,
                        compact = preferences.compactList,
                        cornerRadius = preferences.coverCornerDp.dp,
                        onClick = { onPlayTracks(selectedGroupTracks, idx) },
                        onFavoriteClick = { onToggleFavorite(tr) },
                        onMenuClick = { trackForMenu = tr }
                    )
                }
            }
            return
        }

        when (selectedTab) {
            LibraryTab.TRACKS -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    item {
                        // Wave quick launcher banner
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                            MaterialTheme.colorScheme.surface
                                        )
                                    )
                                )
                                .clickable(onClick = onStartWave)
                                .padding(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.GraphicEq,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            "Запустить Мою волну",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "Умный подбор похожих треков офлайн",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                                }
                            }
                        }
                    }

                    if (filtered.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "Треки пока не найдены. Скачайте музыку на вкладке «Онлайн» или добавьте файлы на телефон.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        itemsIndexed(filtered, key = { _, t -> t.id }) { idx, track ->
                            TrackRow(
                                track = track,
                                isCurrent = track.id == currentTrackId,
                                isFavorite = track.id in favoriteIds,
                                compact = preferences.compactList,
                                cornerRadius = preferences.coverCornerDp.dp,
                                onClick = { onPlayTracks(filtered, idx) },
                                onFavoriteClick = { onToggleFavorite(track) },
                                onMenuClick = { trackForMenu = track }
                            )
                        }
                    }
                }
            }

            LibraryTab.FAVORITES -> {
                val favs = filtered.filter { it.id in favoriteIds }
                LazyColumn(contentPadding = PaddingValues(bottom = 140.dp)) {
                    if (favs.isEmpty()) {
                        item {
                            Text(
                                "Здесь появятся треки, отмеченные сердечком.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp)
                            )
                        }
                    } else {
                        itemsIndexed(favs, key = { _, t -> t.id }) { idx, track ->
                            TrackRow(
                                track = track,
                                isCurrent = track.id == currentTrackId,
                                isFavorite = true,
                                compact = preferences.compactList,
                                cornerRadius = preferences.coverCornerDp.dp,
                                onClick = { onPlayTracks(favs, idx) },
                                onFavoriteClick = { onToggleFavorite(track) },
                                onMenuClick = { trackForMenu = track }
                            )
                        }
                    }
                }
            }

            LibraryTab.ALBUMS -> {
                val groups = filtered.groupBy { it.displayAlbum }.entries.sortedBy { it.key }
                GroupList(groups, Icons.Default.Album) { name, list ->
                    selectedGroupTitle = name
                    selectedGroupTracks = list
                }
            }

            LibraryTab.ARTISTS -> {
                val groups = filtered.groupBy { it.displayArtist }.entries.sortedBy { it.key }
                GroupList(groups, Icons.Default.Person) { name, list ->
                    selectedGroupTitle = name
                    selectedGroupTracks = list
                }
            }

            LibraryTab.FOLDERS -> {
                val groups = filtered.groupBy { it.folderName }.entries.sortedBy { it.key }
                GroupList(groups, Icons.Default.Folder) { name, list ->
                    selectedGroupTitle = name
                    selectedGroupTracks = list
                }
            }

            LibraryTab.PLAYLISTS -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Button(
                            onClick = { showCreatePlaylist = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Создать плейлист")
                        }
                    }
                    items(playlists, key = { it.id }) { pl ->
                        val ids = playlistEntries.filter { it.playlistId == pl.id }.map { it.trackId }.toSet()
                        val plTracks = tracks.filter { it.id in ids }
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedGroupTitle = pl.name
                                    selectedGroupTracks = plTracks
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pl.name, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${plTracks.size} треков",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeletePlaylist(pl.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylist) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylist = false },
            title = { Text("Новый плейлист") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text("Название") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onCreatePlaylist(newPlaylistName)
                    newPlaylistName = ""
                    showCreatePlaylist = false
                }) { Text("Создать") }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylist = false }) { Text("Отмена") }
            }
        )
    }

    trackForMenu?.let { tr ->
        AlertDialog(
            onDismissRequest = { trackForMenu = null },
            title = { Text(tr.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Добавить в плейлист:", style = MaterialTheme.typography.labelMedium)
                    if (playlists.isEmpty()) {
                        Text(
                            "Сначала создайте плейлист во вкладке «Плейлисты»",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        playlists.forEach { pl ->
                            TextButton(
                                onClick = {
                                    onAddToPlaylist(pl.id, tr.id)
                                    trackForMenu = null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(pl.name)
                            }
                        }
                    }
                    if (tr.isDownloaded) {
                        TextButton(
                            onClick = {
                                onRemoveDownloaded(tr.id)
                                trackForMenu = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Удалить с устройства", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { trackForMenu = null }) { Text("Закрыть") }
            }
        )
    }

    if (showAddTrackDialog) {
        AlertDialog(
            onDismissRequest = { showAddTrackDialog = false },
            title = { Text("Добавить треки") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            showAddTrackDialog = false
                            onPickFiles()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Выбрать файлы с телефона")
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showAddTrackDialog = false
                                showUrlDialog = true
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Скачать по прямой ссылке (URL)", fontWeight = FontWeight.SemiBold)
                            Text(
                                "MP3, FLAC, M4A, WAV — сохранится в офлайн",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showAddTrackDialog = false
                                onOpenOnline()
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Найти в Онлайн-каталоге", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Поиск по Audius и Internet Archive",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddTrackDialog = false }) { Text("Закрыть") }
            }
        )
    }

    if (showUrlDialog) {
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("Скачать по ссылке") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = directUrl,
                        onValueChange = { directUrl = it },
                        label = { Text("Прямая ссылка на аудио") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = directTitle,
                        onValueChange = { directTitle = it },
                        label = { Text("Название (необязательно)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = directArtist,
                        onValueChange = { directArtist = it },
                        label = { Text("Исполнитель (необязательно)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onDownloadUrl(directUrl, directTitle, directArtist)
                    directUrl = ""
                    directTitle = ""
                    directArtist = ""
                    showUrlDialog = false
                }) { Text("Скачать") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun GroupList(
    groups: List<Map.Entry<String, List<Track>>>,
    icon: ImageVector,
    onSelect: (String, List<Track>) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(groups, key = { it.key }) { entry ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(entry.key, entry.value) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.key, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${entry.value.size} треков",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
