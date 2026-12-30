package com.shishifanyi.classroom

import android.app.Application
import com.shishifanyi.classroom.data.db.AppDatabase
import com.shishifanyi.classroom.data.db.PreloadedEeEvGlossary
import com.shishifanyi.classroom.data.prefs.SettingsRepository
import com.shishifanyi.classroom.translation.HybridTranslationCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VoltCaptionApp : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: AppDatabase
        private set

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var translationCoordinator: HybridTranslationCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getInstance(this)
        settingsRepository = SettingsRepository(this)
        translationCoordinator = HybridTranslationCoordinator()

        applicationScope.launch {
            PreloadedEeEvGlossary.seedIfEmpty(database)
        }
    }
}
