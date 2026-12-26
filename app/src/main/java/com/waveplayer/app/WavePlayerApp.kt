package com.waveplayer.app

import android.app.Application
import com.waveplayer.app.core.database.WaveDatabase
import com.waveplayer.app.core.lyrics.LyricsRepository
import com.waveplayer.app.core.theme.PreferencesRepository
import com.waveplayer.app.data.local.LocalMediaRepository
import com.waveplayer.app.data.remote.OnlineTrackRepository
import com.waveplayer.app.model.AppPreferences

class WavePlayerApp : Application() {
    lateinit var database: WaveDatabase
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var localMediaRepository: LocalMediaRepository
        private set
    lateinit var onlineTrackRepository: OnlineTrackRepository
        private set
    lateinit var lyricsRepository: LyricsRepository
        private set

    @Volatile
    var latestPreferences: AppPreferences = AppPreferences()

    override fun onCreate() {
        super.onCreate()
        database = WaveDatabase.getInstance(this)
        preferencesRepository = PreferencesRepository(this)
        localMediaRepository = LocalMediaRepository(this)
        onlineTrackRepository = OnlineTrackRepository(this, database.downloadedTrackDao())
        lyricsRepository = LyricsRepository(database.cachedLyricsDao())
    }
}
