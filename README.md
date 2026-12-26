# WavePlayer (Android)

Offline-first Android audio player built with **Kotlin + Jetpack Compose + Material 3 + Media3 (ExoPlayer) + Room + DataStore**.

Current version: **v1.1.0** (`versionCode = 5`)

## Features
- **Offline playback & background service** (`Media3 / ExoPlayer + MediaSessionService`): notifications, lock screen, Bluetooth controls, queue, shuffle, repeat, sleep timer.
- **Local library** (`MediaStore` + app offline storage): Tracks, Albums, Artists, Folders, Playlists, Favorites, search, short-audio filter.
- **Smart filtering**: automatically excludes WhatsApp/Telegram voice notes, call recordings, ringtones/notifications/alarms, and `.ogg` game audio assets.
- **Manual track import (`+` button in Library)**: import one or more local audio files (MP3, M4A, FLAC, WAV, AAC) with automatic metadata extraction (`MediaMetadataRetriever`), download by direct URL, or jump to the online catalog.
- **Wave-animated synced lyrics** (`WaveLyricsView`): 60 FPS word-by-word glowing wave fill with gentle vertical lift, tap-to-seek, optional inactive-line blur, local `.lrc` sidecar + Room cache + uncensored global **LRCLIB** API.
- **Built-in equalizer** (`Equalizer`, `BassBoost`, `Virtualizer`): 5 bands, built-in presets, custom presets saved in Room.
- **UI customization**: System / Light / Dark / AMOLED themes, Material You Dynamic Color, adaptive color from album artwork (`Palette`), accent palette picker, artwork corner radius, compact list mode, lyrics font size & blur.
- **My Wave (offline recommendations)**: scores local tracks using favorites, artists, genres, play counts, and skips.
- **Online catalog**: search & download from **Audius** and **Internet Archive** or via direct URL into offline storage.

## How to open locally
1. Open the `WavePlayer` folder in **Android Studio**.
2. Let Android Studio generate `local.properties` and run **Gradle Sync**.
3. Run on a device/emulator (Android 8.0 / API 26+).
