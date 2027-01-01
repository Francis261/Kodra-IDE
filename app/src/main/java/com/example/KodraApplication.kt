package com.example

import android.app.Application
import com.example.build.BuildOrchestrator
import com.example.data.db.KodraDatabase
import com.example.data.db.KodraRepository
import com.example.project.ProjectFileManager
import com.example.settings.IdeSettingsStore

class AppContainer(application: Application) {
    val database: KodraDatabase by lazy { KodraDatabase.getInstance(application) }
    val repository: KodraRepository by lazy { KodraRepository(database) }
    val fileManager: ProjectFileManager by lazy { ProjectFileManager(application) }
    val settingsStore: IdeSettingsStore by lazy { IdeSettingsStore(application) }
    val buildOrchestrator: BuildOrchestrator by lazy { BuildOrchestrator(application, fileManager) }
}

class KodraApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
