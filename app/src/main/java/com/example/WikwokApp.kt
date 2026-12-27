package com.example

import android.app.Application
import com.example.data.SettingsRepository
import com.example.data.StickerPackRepository
import com.example.data.WikwokDatabase
import com.example.media.CacheManager

class AppContainer(app: Application) {
    val database: WikwokDatabase by lazy { WikwokDatabase.getInstance(app) }
    val packRepository: StickerPackRepository by lazy { StickerPackRepository(app, database.stickerDao()) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(app) }
}

class WikwokApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // Hard rule #4: sweep temporary encode cache on every app start
        CacheManager.sweepTempCache(this)
        container = AppContainer(this)
    }
}
