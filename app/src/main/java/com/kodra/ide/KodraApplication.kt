package com.kodra.ide

import android.app.Application
import com.kodra.ide.builder.BuildOrchestrator
import com.kodra.ide.data.db.KodraDatabase
import com.kodra.ide.data.db.KodraRepository
import com.kodra.ide.project.ProjectFileManager
import com.kodra.ide.settings.IdeSettingsStore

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
