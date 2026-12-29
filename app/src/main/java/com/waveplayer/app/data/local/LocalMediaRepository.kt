package com.waveplayer.app.data.local

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.waveplayer.app.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class LocalMediaRepository(private val context: Context) {

    suspend fun loadLocalTracks(minDurationSec: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val result = mutableListOf<Track>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.DATA)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.GENRE)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 " +
            "AND ${MediaStore.Audio.Media.IS_RINGTONE} = 0 " +
            "AND ${MediaStore.Audio.Media.IS_NOTIFICATION} = 0 " +
            "AND ${MediaStore.Audio.Media.IS_ALARM} = 0 " +
            "AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val selectionArgs = arrayOf((minDurationSec * 1000L).toString())
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val displayNameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    -1
                }
                val genreCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
                } else {
                    -1
                }

                val albumArtBase = Uri.parse("content://media/external/audio/albumart")

                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataCol).orEmpty()
                    val relativePath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty() else ""
                    val displayName = cursor.getString(displayNameCol).orEmpty()

                    if (isNonMusicAudio(path = path, relativePath = relativePath, displayName = displayName)) {
                        continue
                    }

                    val id = cursor.getLong(idCol)
                    val rawTitle = cursor.getString(titleCol).orEmpty().ifBlank {
                        displayName.substringBeforeLast('.').ifBlank { "Без названия" }
                    }
                    val rawArtist = cursor.getString(artistCol).orEmpty()
                    val (parsedArtist, parsedTitle) = com.waveplayer.app.model.TrackMetadataNormalizer.parseArtistAndTitle(
                        rawTitle = rawTitle,
                        rawArtist = rawArtist
                    )
                    val album = cursor.getString(albumCol).orEmpty().let {
                        if (it == "<unknown>") "" else it
                    }
                    val genre = if (genreCol >= 0) cursor.getString(genreCol).orEmpty().trim() else ""
                    val albumId = cursor.getLong(albumIdCol)
                    val durationMs = cursor.getLong(durationCol)
                    val ext = displayName.substringAfterLast('.', "MP3").uppercase()
                    val folder = if (path.isNotBlank()) File(path).parent.orEmpty() else relativePath

                    val contentUri = ContentUris.withAppendedId(collection, id)
                    val artUri = ContentUris.withAppendedId(albumArtBase, albumId).toString()

                    result.add(
                        Track(
                            id = "local_$id",
                            title = parsedTitle,
                            artist = parsedArtist,
                            album = album,
                            genre = genre,
                            durationMs = durationMs,
                            uri = contentUri.toString(),
                            artworkUri = artUri,
                            folderPath = folder,
                            format = ext.take(5),
                            isDownloaded = false,
                            isOnlineStream = false
                        )
                    )
                }
            }
        }
        result
    }

    private fun isNonMusicAudio(path: String, relativePath: String, displayName: String): Boolean {
        val fullPath = "$relativePath/$path".lowercase()
        val fileName = displayName.ifBlank { File(path).name }.lowercase()

        // Exclude .ogg files (commonly unpacked game/FNF audio assets)
        if (fileName.endsWith(".ogg") || path.lowercase().endsWith(".ogg")) {
            return true
        }

        val excludedFolderKeywords = listOf(
            "whatsapp",
            "com.whatsapp",
            "telegram",
            "org.telegram",
            "viber",
            "signal",
            "voice notes",
            "voicenotes",
            "voice_notes",
            "voice recorder",
            "voicerecorder",
            "sound_recorder",
            "soundrecorder",
            "recordings",
            "call recordings",
            "callrecording",
            "call_rec",
            "audio_notes",
            "/ringtones",
            "/notifications",
            "/alarms"
        )
        if (excludedFolderKeywords.any { fullPath.contains(it) }) {
            return true
        }

        // WhatsApp voice/audio files even if moved/copied to Download/
        val isWhatsAppFileName =
            Regex("""^(ptt|aud)-\d{8}-wa\d+""", RegexOption.IGNORE_CASE).containsMatchIn(fileName)
        if (isWhatsAppFileName) return true

        val excludedPrefixes = listOf("ptt-", "call_rec", "voice_note", "voicenote")
        if (excludedPrefixes.any { fileName.startsWith(it) }) {
            return true
        }

        return false
    }
}
