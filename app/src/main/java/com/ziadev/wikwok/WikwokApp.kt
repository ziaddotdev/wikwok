package com.ziadev.wikwok

import android.app.Application
import com.ziadev.wikwok.data.SettingsRepository
import com.ziadev.wikwok.data.StickerPackRepository
import com.ziadev.wikwok.data.WikwokDatabase
import com.ziadev.wikwok.media.CacheManager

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
