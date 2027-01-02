package com.kodra.ide.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kodra.ide.compiler.CompilationSnapshot
import com.kodra.ide.KodraApplication
import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.builder.BuildProgress
import com.kodra.ide.builder.BuildRequest
import com.kodra.ide.builder.BuildResult
import com.kodra.ide.builder.BuildType
import com.kodra.ide.builder.ToolchainStatus
import com.kodra.ide.compiler.diagnostics.Diagnostic
import com.kodra.ide.compiler.migration.DslMigrationResult
import com.kodra.ide.compiler.migration.KodraJsonToDslMigrator
import com.kodra.ide.compiler.parser.JsonFormatter
import com.kodra.ide.data.db.BuildHistoryEntity
import com.kodra.ide.data.db.KodraProjectEntity
import com.kodra.ide.devtools.KodraTestRunner
import com.kodra.ide.devtools.KodraTestSuiteResult
import com.kodra.ide.editor.AutoFixAction
import com.kodra.ide.editor.KodraAutoFixEngine
import com.kodra.ide.project.ProjectFileEntry
import com.kodra.ide.project.ProjectTemplates
import com.kodra.ide.settings.IdeSettings
import com.kodra.ide.terminal.TerminalEngine
import com.kodra.ide.terminal.TerminalLine
import com.kodra.ide.terminal.TerminalLineKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class WorkspaceTab(val label: String) {
    EDITOR("Code"),
    INSPECTOR("Inspect"),
    AI("AI"),
    BUILD("Build"),
    TERMINAL("Term"),
    PREVIEW("Live")
}

data class EditorTab(
    val relativePath: String,
    val content: String,
    val isDirty: Boolean = false
) {
    val fileName: String get() = relativePath.substringAfterLast('/')
}

data class FileClipboard(
    val sourcePath: String,
    val isCut: Boolean
)

data class WorkspaceUiState(
    val activeProject: KodraProjectEntity? = null,
    val activeTab: WorkspaceTab = WorkspaceTab.EDITOR,
    val fileTree: List<ProjectFileEntry> = emptyList(),
    val explorerQuery: String = "",
    val clipboard: FileClipboard? = null,
    val openTabs: List<EditorTab> = emptyList(),
    val activeFilePath: String? = null,
    val compilation: CompilationSnapshot? = null,
    val jumpToLine: Int? = null,
    val isBuilding: Boolean = false,
    val buildProgress: BuildProgress? = null,
    val lastBuildResult: BuildResult? = null,
    val liveBuildLogs: List<String> = emptyList(),
    val selectedBuildType: BuildType = BuildType.DEBUG,
    val terminalLines: List<TerminalLine> = emptyList(),
    val commandHistory: List<String> = emptyList(),
    val isCompilingLive: Boolean = false,
    val lastTestResult: KodraTestSuiteResult? = null,
    val lastIosExportSummary: String? = null,
    val pendingAiPrompt: String? = null,
    val migrationPreview: DslMigrationResult? = null
) {
    val hasLegacyJsonManifest: Boolean
        get() = fileTree.any { !it.isDirectory && it.relativePath.equals("kodra.json", ignoreCase = true) }
    val activeEditorTab: EditorTab?
        get() = openTabs.firstOrNull { it.relativePath == activeFilePath }
}

sealed class IdeEvent {
    data class Toast(val message: String) : IdeEvent()
    data class ShareFile(val file: File, val mimeType: String) : IdeEvent()
    data class ExportZipReady(val file: File, val suggestedName: String) : IdeEvent()
    data class InstallApk(val file: File) : IdeEvent()
}

class KodraIdeViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as KodraApplication).container
    private val repo = container.repository
    private val fileManager = container.fileManager
    private val settingsStore = container.settingsStore
    private val buildOrchestrator = container.buildOrchestrator
    private val terminalEngine = TerminalEngine(fileManager)

    val projects: StateFlow<List<KodraProjectEntity>> = repo.allProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val buildHistory: StateFlow<List<BuildHistoryEntity>> = repo.allBuilds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<IdeSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), IdeSettings())

    private val _toolchainStatus = MutableStateFlow(buildOrchestrator.inspectToolchain())
    val toolchainStatus: StateFlow<ToolchainStatus> = _toolchainStatus.asStateFlow()

    private val _workspace = MutableStateFlow(WorkspaceUiState())
    val workspace: StateFlow<WorkspaceUiState> = _workspace.asStateFlow()

    private val _events = MutableSharedFlow<IdeEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<IdeEvent> = _events.asSharedFlow()

    private var liveCompileJob: Job? = null
    private var autoSaveJob: Job? = null
    private var activeBuildJob: Job? = null

    init {
        seedShowcaseProjectIfEmpty()
    }

    private fun seedShowcaseProjectIfEmpty() {
        viewModelScope.launch {
            if (repo.projectCount() == 0) {
                val tpl = ProjectTemplates.byId("pulse_counter")
                createProjectInternal(
                    name = "PulseCounter",
                    packageName = "com.example.pulsecounter",
                    templateId = tpl.id,
                    description = tpl.subtitle,
                    openAfter = false
                )
            }
        }
    }

    fun createProject(name: String, packageName: String, templateId: String, onCreated: (KodraProjectEntity) -> Unit = {}) {
        viewModelScope.launch {
            val tpl = ProjectTemplates.byId(templateId)
            val entity = createProjectInternal(name.trim(), packageName.trim(), tpl.id, tpl.subtitle, openAfter = true)
            _events.tryEmit(IdeEvent.Toast("Created project '${entity.name}'"))
            onCreated(entity)
        }
    }

    private suspend fun createProjectInternal(
        name: String,
        packageName: String,
        templateId: String,
        description: String,
        openAfter: Boolean
    ): KodraProjectEntity {
        val id = "proj_" + UUID.randomUUID().toString().take(8)
        val tpl = ProjectTemplates.byId(templateId)
        val files = tpl.buildFiles(name, packageName)
        val rootPath = fileManager.writeProjectFiles(id, files)
        val snap = KodraCompilerPipeline.compile(files)
        val entity = KodraProjectEntity(
            id = id,
            name = name,
            packageName = packageName,
            rootPath = rootPath,
            templateId = tpl.id,
            description = description,
            iconColorHex = tpl.iconColorHex,
            lastModified = System.currentTimeMillis(),
            lastBuildStatus = if (snap.success) "READY" else "FAILED"
        )
        repo.upsertProject(entity)
        if (openAfter) openProject(entity)
        return entity
    }

    fun openProject(project: KodraProjectEntity) {
        viewModelScope.launch {
            val tree = fileManager.listTree(project.id)
            val allFiles = fileManager.readAllSourceFiles(project.id)
            val initialFile = when {
                allFiles.containsKey("src/main.kod") -> "src/main.kod"
                allFiles.containsKey("src/main/main.kod") -> "src/main/main.kod"
                allFiles.containsKey("src/main/home.kod") -> "src/main/home.kod"
                allFiles.containsKey("screens/home.kod") -> "screens/home.kod"
                allFiles.containsKey("kodra.toml") -> "kodra.toml"
                allFiles.containsKey("screens/home.kodra") -> "screens/home.kodra"
                allFiles.containsKey("kodra.json") -> "kodra.json"
                else -> allFiles.keys.firstOrNull { !it.endsWith(".zip") && !it.endsWith(".kpkg") }
            }
            val tabs = initialFile?.let { path ->
                listOf(EditorTab(path, allFiles[path] ?: ""))
            } ?: emptyList()

            val snap = KodraCompilerPipeline.compile(allFiles)
            val welcome = listOf(
                terminalEngine.makeLine("Kodra IDE Controlled Shell v1.0", TerminalLineKind.INFO),
                terminalEngine.makeLine("Project: ${project.name} (${project.packageName})", TerminalLineKind.STDOUT),
                terminalEngine.makeLine("Type 'help' for file & compiler commands.", TerminalLineKind.STDOUT)
            )

            _workspace.value = WorkspaceUiState(
                activeProject = project,
                activeTab = WorkspaceTab.EDITOR,
                fileTree = tree,
                openTabs = tabs,
                activeFilePath = initialFile,
                compilation = snap,
                terminalLines = welcome
            )
            if (initialFile != null) {
                repo.recordOpenedFile(project.id, initialFile)
            }
        }
    }

    fun deleteProject(project: KodraProjectEntity) {
        viewModelScope.launch {
            fileManager.deleteProjectFiles(project.id)
            repo.deleteProject(project.id)
            if (_workspace.value.activeProject?.id == project.id) {
                _workspace.value = WorkspaceUiState()
            }
            _events.tryEmit(IdeEvent.Toast("Deleted '${project.name}'"))
        }
    }

    fun togglePinProject(project: KodraProjectEntity) {
        viewModelScope.launch {
            repo.togglePin(project.id, !project.isPinned)
        }
    }

    fun setWorkspaceTab(tab: WorkspaceTab) {
        _workspace.update { it.copy(activeTab = tab) }
        if (tab == WorkspaceTab.INSPECTOR || tab == WorkspaceTab.PREVIEW) {
            triggerLiveCompile(immediate = true)
        }
    }

    fun setExplorerQuery(query: String) {
        val projectId = _workspace.value.activeProject?.id ?: return
        _workspace.update { it.copy(explorerQuery = query) }
        viewModelScope.launch {
            val tree = fileManager.listTree(projectId, query)
            _workspace.update { it.copy(fileTree = tree) }
        }
    }

    fun refreshFileTree() {
        val ws = _workspace.value
        val projectId = ws.activeProject?.id ?: return
        viewModelScope.launch {
            val tree = fileManager.listTree(projectId, ws.explorerQuery)
            _workspace.update { it.copy(fileTree = tree) }
        }
    }

    fun openFile(relativePath: String) {
        val project = _workspace.value.activeProject ?: return
        val existing = _workspace.value.openTabs.firstOrNull { it.relativePath == relativePath }
        if (existing != null) {
            _workspace.update { it.copy(activeFilePath = relativePath, activeTab = WorkspaceTab.EDITOR) }
            return
        }
        viewModelScope.launch {
            val content = fileManager.readFile(project.id, relativePath)
            _workspace.update { state ->
                val tab = EditorTab(relativePath, content)
                state.copy(
                    openTabs = state.openTabs + tab,
                    activeFilePath = relativePath,
                    activeTab = WorkspaceTab.EDITOR
                )
            }
            repo.recordOpenedFile(project.id, relativePath)
        }
    }

    fun selectTab(relativePath: String) {
        _workspace.update { it.copy(activeFilePath = relativePath) }
    }

    fun closeTab(relativePath: String) {
        viewModelScope.launch {
            val tab = _workspace.value.openTabs.firstOrNull { it.relativePath == relativePath }
            if (tab != null && tab.isDirty && settings.value.autoSave) {
                saveTabContent(tab.relativePath, tab.content)
            }
            _workspace.update { state ->
                val remaining = state.openTabs.filterNot { it.relativePath == relativePath }
                val nextActive = if (state.activeFilePath == relativePath) remaining.lastOrNull()?.relativePath else state.activeFilePath
                state.copy(openTabs = remaining, activeFilePath = nextActive)
            }
        }
    }

    fun updateActiveFileContent(newContent: String) {
        val path = _workspace.value.activeFilePath ?: return
        _workspace.update { state ->
            state.copy(
                openTabs = state.openTabs.map { tab ->
                    if (tab.relativePath == path) tab.copy(content = newContent, isDirty = true) else tab
                }
            )
        }
        if (settings.value.autoSave) {
            autoSaveJob?.cancel()
            autoSaveJob = viewModelScope.launch {
                delay(650)
                saveTabContent(path, newContent)
            }
        }
        triggerLiveCompile(immediate = false)
    }

    fun saveActiveFile() {
        val tab = _workspace.value.activeEditorTab ?: return
        viewModelScope.launch {
            saveTabContent(tab.relativePath, tab.content)
            _events.tryEmit(IdeEvent.Toast("Saved ${tab.fileName}"))
        }
    }

    private suspend fun saveTabContent(path: String, content: String) {
        val project = _workspace.value.activeProject ?: return
        fileManager.writeFile(project.id, path, content)
        repo.touchProject(project.id)
        _workspace.update { state ->
            state.copy(
                openTabs = state.openTabs.map { tab ->
                    if (tab.relativePath == path && tab.content == content) tab.copy(isDirty = false) else tab
                }
            )
        }
    }

    fun formatActiveFile() {
        val tab = _workspace.value.activeEditorTab ?: return
        val formatted = JsonFormatter.format(tab.content, settings.value.tabSize)
        if (formatted == null) {
            _events.tryEmit(IdeEvent.Toast("Cannot format: fix JSON syntax errors first."))
        } else {
            updateActiveFileContent(formatted)
            _events.tryEmit(IdeEvent.Toast("Formatted ${tab.fileName}"))
        }
    }

    fun jumpToDiagnostic(file: String, line: Int) {
        val existing = _workspace.value.openTabs.firstOrNull { it.relativePath == file }
        if (existing != null) {
            _workspace.update { it.copy(activeFilePath = file, activeTab = WorkspaceTab.EDITOR, jumpToLine = line) }
        } else {
            val project = _workspace.value.activeProject ?: return
            viewModelScope.launch {
                val content = fileManager.readFile(project.id, file)
                if (content.isNotEmpty()) {
                    _workspace.update { state ->
                        state.copy(
                            openTabs = state.openTabs + EditorTab(file, content),
                            activeFilePath = file,
                            activeTab = WorkspaceTab.EDITOR,
                            jumpToLine = line
                        )
                    }
                }
            }
        }
    }

    fun consumeJumpToLine() {
        _workspace.update { it.copy(jumpToLine = null) }
    }

    private fun triggerLiveCompile(immediate: Boolean) {
        liveCompileJob?.cancel()
        liveCompileJob = viewModelScope.launch {
            _workspace.update { it.copy(isCompilingLive = true) }
            if (!immediate) delay(380)
            val snap = compileCurrentWorkspace()
            _workspace.update { it.copy(compilation = snap, isCompilingLive = false) }
        }
    }

    private suspend fun compileCurrentWorkspace(): CompilationSnapshot {
        val ws = _workspace.value
        val project = ws.activeProject
        val files = if (project != null) {
            fileManager.readAllSourceFiles(project.id).toMutableMap().apply {
                ws.openTabs.forEach { tab -> put(tab.relativePath, tab.content) }
            }
        } else emptyMap()
        return KodraCompilerPipeline.compile(files, optimize = settings.value.optimizerEnabled)
    }

    // ── File Explorer CRUD ──────────────────────────────────────────────
    fun createNewFile(relativePath: String) {
        val project = _workspace.value.activeProject ?: return
        val clean = relativePath.trim().trimStart('/')
        if (clean.isBlank()) return
        val starter = when {
            clean.endsWith(".kod") && (clean.startsWith("src/main/") || clean.startsWith("screens/")) -> {
                val id = clean.substringAfterLast('/').removeSuffix(".kod").replace(Regex("[^a-zA-Z0-9_]"), "_")
                """
                {
                  "id": "$id",
                  "title": "${id.replaceFirstChar { it.uppercase() }}",
                  "components": [
                    { "type": "heading", "value": "${id.replaceFirstChar { it.uppercase() }}" },
                    { "type": "text", "value": "New Kodra (.kod) screen ready." }
                  ]
                }
                """.trimIndent()
            }
            clean.endsWith(".kmod") -> {
                val modName = clean.substringBeforeLast('/', "module").substringAfterLast('/').ifBlank { "module" }
                """
                {
                  "formatVersion": "1.0",
                  "name": "$modName",
                  "version": "1.0.0",
                  "entry": "$modName.kod",
                  "exports": [],
                  "platforms": ["android", "ios"],
                  "dependencies": {}
                }
                """.trimIndent()
            }
            clean.endsWith(".klock") || clean.endsWith("kodra.lock") -> {
                """
                {
                  "lockVersion": "1.0",
                  "packages": {}
                }
                """.trimIndent()
            }
            clean.endsWith(".kodra") && clean.startsWith("screens/") -> {
                val id = clean.substringAfterLast('/').removeSuffix(".kodra").replace(Regex("[^a-zA-Z0-9_]"), "_")
                """
                {
                  "id": "$id",
                  "title": "${id.replaceFirstChar { it.uppercase() }}",
                  "components": [
                    { "type": "heading", "value": "${id.replaceFirstChar { it.uppercase() }}" },
                    { "type": "text", "value": "New Kodra screen ready." }
                  ]
                }
                """.trimIndent()
            }
            clean.endsWith(".kod") -> "// Kodra source file\n"
            clean.endsWith(".kodra") || clean.endsWith(".json") -> "{\n  \n}"
            clean.endsWith(".kt") -> "package ${project.packageName}\n\n"
            else -> ""
        }
        viewModelScope.launch {
            val ok = fileManager.createFile(project.id, clean, starter)
            if (ok) {
                refreshFileTree()
                openFile(clean)
                triggerLiveCompile(immediate = true)
            } else {
                _events.tryEmit(IdeEvent.Toast("Could not create '$clean' (already exists?)"))
            }
        }
    }

    fun createNewFolder(relativePath: String) {
        val project = _workspace.value.activeProject ?: return
        val clean = relativePath.trim().trimStart('/')
        if (clean.isBlank()) return
        viewModelScope.launch {
            val ok = fileManager.createFolder(project.id, clean)
            if (ok) refreshFileTree() else _events.tryEmit(IdeEvent.Toast("Folder already exists."))
        }
    }

    fun renameEntry(relativePath: String, newName: String) {
        val project = _workspace.value.activeProject ?: return
        viewModelScope.launch {
            val updated = fileManager.renameEntry(project.id, relativePath, newName)
            if (updated != null) {
                _workspace.update { state ->
                    state.copy(
                        openTabs = state.openTabs.map { t -> if (t.relativePath == relativePath) t.copy(relativePath = updated) else t },
                        activeFilePath = if (state.activeFilePath == relativePath) updated else state.activeFilePath
                    )
                }
                refreshFileTree()
                triggerLiveCompile(immediate = true)
            } else {
                _events.tryEmit(IdeEvent.Toast("Rename failed."))
            }
        }
    }

    fun deleteEntry(relativePath: String) {
        val project = _workspace.value.activeProject ?: return
        viewModelScope.launch {
            val ok = fileManager.deleteEntry(project.id, relativePath)
            if (ok) {
                _workspace.update { state ->
                    val remaining = state.openTabs.filterNot { it.relativePath == relativePath || it.relativePath.startsWith("$relativePath/") }
                    val active = if (state.activeFilePath in remaining.map { it.relativePath }) state.activeFilePath else remaining.lastOrNull()?.relativePath
                    state.copy(openTabs = remaining, activeFilePath = active)
                }
                refreshFileTree()
                triggerLiveCompile(immediate = true)
            }
        }
    }

    fun copyToClipboard(path: String) {
        _workspace.update { it.copy(clipboard = FileClipboard(path, isCut = false)) }
        _events.tryEmit(IdeEvent.Toast("Copied '${path.substringAfterLast('/')}'"))
    }

    fun cutToClipboard(path: String) {
        _workspace.update { it.copy(clipboard = FileClipboard(path, isCut = true)) }
        _events.tryEmit(IdeEvent.Toast("Ready to move '${path.substringAfterLast('/')}'"))
    }

    fun pasteInto(targetDir: String) {
        val ws = _workspace.value
        val project = ws.activeProject ?: return
        val clip = ws.clipboard ?: return
        viewModelScope.launch {
            val result = if (clip.isCut) {
                fileManager.moveEntry(project.id, clip.sourcePath, targetDir)
            } else {
                fileManager.copyEntry(project.id, clip.sourcePath, targetDir)
            }
            if (result != null) {
                _workspace.update { it.copy(clipboard = if (clip.isCut) null else it.clipboard) }
                refreshFileTree()
                triggerLiveCompile(immediate = true)
                _events.tryEmit(IdeEvent.Toast(if (clip.isCut) "Moved to $result" else "Copied to $result"))
            } else {
                _events.tryEmit(IdeEvent.Toast("Paste failed."))
            }
        }
    }

    // ── SAF Import / Export ─────────────────────────────────────────────
    fun importIntoActiveProject(uri: Uri) {
        val project = _workspace.value.activeProject ?: return
        viewModelScope.launch {
            val (_, msg) = fileManager.importFromUri(project.id, uri)
            refreshFileTree()
            triggerLiveCompile(immediate = true)
            _events.tryEmit(IdeEvent.Toast(msg))
        }
    }

    fun importAsNewProject(uri: Uri) {
        viewModelScope.launch {
            val guessName = (uri.lastPathSegment ?: "ImportedApp")
                .substringAfterLast('/')
                .substringBeforeLast('.')
                .replace(Regex("[^a-zA-Z0-9 ]"), " ")
                .trim()
                .ifBlank { "ImportedApp" }
            val entity = createProjectInternal(
                name = guessName,
                packageName = "com.example.${guessName.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "imported" }}",
                templateId = "blank_app",
                description = "Imported via Storage Access Framework",
                openAfter = false
            )
            val (_, msg) = fileManager.importFromUri(entity.id, uri)
            openProject(entity)
            _events.tryEmit(IdeEvent.Toast(msg))
        }
    }

    fun requestInstallLastApk() {
        val result = _workspace.value.lastBuildResult
        val path = result?.outputPath
        if (path == null || !File(path).exists() || !path.endsWith(".apk", ignoreCase = true)) {
            _events.tryEmit(IdeEvent.Toast("Run a successful APK build first."))
            return
        }
        _events.tryEmit(IdeEvent.InstallApk(File(path)))
    }

    fun requestExportLastBundle() {
        val result = _workspace.value.lastBuildResult
        val path = result?.outputPath
        if (path != null && File(path).exists() && path.endsWith(".zip", ignoreCase = true)) {
            val f = File(path)
            _events.tryEmit(IdeEvent.ExportZipReady(f, f.name))
            return
        }
        exportGradleProjectZip()
    }

    fun exportGradleProjectZip() {
        val ws = _workspace.value
        val project = ws.activeProject ?: return
        if (ws.isBuilding) return
        activeBuildJob = viewModelScope.launch {
            ws.openTabs.filter { it.isDirty }.forEach { tab ->
                fileManager.writeFile(project.id, tab.relativePath, tab.content)
            }
            _workspace.update {
                it.copy(
                    isBuilding = true,
                    liveBuildLogs = listOf("Packaging Compose Kotlin Gradle ZIP for ${project.name}…"),
                    openTabs = it.openTabs.map { t -> t.copy(isDirty = false) }
                )
            }
            val files = fileManager.readAllSourceFiles(project.id)
            val cfg = settings.value
            val req = BuildRequest(
                projectId = project.id,
                projectName = project.name,
                buildType = ws.selectedBuildType,
                files = files,
                releaseKeystoreAlias = cfg.releaseKeystoreAlias,
                optimize = cfg.optimizerEnabled
            )
            val result = buildOrchestrator.exportGradleZip(req) { progress ->
                _workspace.update { cur ->
                    cur.copy(
                        buildProgress = progress,
                        liveBuildLogs = cur.liveBuildLogs + "[${progress.stepIndex}/${progress.totalSteps}] ${progress.stageName}: ${progress.logLine}"
                    )
                }
            }
            _workspace.update { cur ->
                cur.copy(
                    isBuilding = false,
                    liveBuildLogs = result.logs,
                    compilation = result.snapshot ?: cur.compilation
                )
            }
            val path = result.outputPath
            if (result.succeeded && path != null && File(path).exists()) {
                val f = File(path)
                _events.tryEmit(IdeEvent.ExportZipReady(f, f.name))
            } else {
                _events.tryEmit(IdeEvent.Toast(result.summary))
            }
        }
    }

    fun exportFileToUri(sourceFile: File, targetUri: Uri) {
        viewModelScope.launch {
            val ok = fileManager.exportFileToUri(sourceFile, targetUri)
            _events.tryEmit(IdeEvent.Toast(if (ok) "Exported ${sourceFile.name}" else "Export failed."))
        }
    }

    fun requestShareLastBundle() {
        val path = _workspace.value.lastBuildResult?.outputPath
        if (path == null || !File(path).exists()) {
            _events.tryEmit(IdeEvent.Toast("Run a successful build first to share."))
            return
        }
        val f = File(path)
        val mime = if (f.extension.equals("apk", ignoreCase = true)) "application/vnd.android.package-archive" else "application/zip"
        _events.tryEmit(IdeEvent.ShareFile(f, mime))
    }

    // ── Build System ────────────────────────────────────────────────────
    fun setSelectedBuildType(type: BuildType) {
        _workspace.update { it.copy(selectedBuildType = type) }
    }

    fun runBuild(useRemoteIfConfigured: Boolean = true) {
        val ws = _workspace.value
        val project = ws.activeProject ?: return
        if (ws.isBuilding) return

        activeBuildJob = viewModelScope.launch {
            // Flush unsaved edits
            ws.openTabs.filter { it.isDirty }.forEach { tab ->
                fileManager.writeFile(project.id, tab.relativePath, tab.content)
            }
            _workspace.update {
                it.copy(
                    isBuilding = true,
                    liveBuildLogs = listOf("Preparing ${ws.selectedBuildType.label} build for ${project.name}…"),
                    openTabs = it.openTabs.map { t -> t.copy(isDirty = false) }
                )
            }

            val files = fileManager.readAllSourceFiles(project.id)
            val cfg = settings.value
            val req = BuildRequest(
                projectId = project.id,
                projectName = project.name,
                buildType = ws.selectedBuildType,
                files = files,
                remoteServerUrl = cfg.remoteBuildServerUrl,
                releaseKeystoreAlias = cfg.releaseKeystoreAlias,
                optimize = cfg.optimizerEnabled
            )

            val result = buildOrchestrator.runBuild(req, useRemoteIfConfigured) { progress ->
                _workspace.update { cur ->
                    cur.copy(
                        buildProgress = progress,
                        liveBuildLogs = cur.liveBuildLogs + "[${progress.stepIndex}/${progress.totalSteps}] ${progress.stageName}: ${progress.logLine}"
                    )
                }
            }

            repo.recordBuild(
                BuildHistoryEntity(
                    id = "bld_" + UUID.randomUUID().toString().take(8),
                    projectId = project.id,
                    projectName = project.name,
                    buildType = ws.selectedBuildType.name,
                    status = result.status,
                    providerName = result.providerName,
                    startedAt = System.currentTimeMillis(),
                    durationMs = result.durationMs,
                    errorCount = result.snapshot?.errorCount ?: 0,
                    warningCount = result.snapshot?.warningCount ?: 0,
                    outputPath = result.outputPath,
                    outputSha256 = result.outputSha256,
                    logText = result.logs.joinToString("\n"),
                    summaryText = result.summary
                )
            )
            repo.updateBuildStatus(project.id, result.status)

            _toolchainStatus.value = buildOrchestrator.inspectToolchain()
            _workspace.update { cur ->
                cur.copy(
                    isBuilding = false,
                    lastBuildResult = result,
                    liveBuildLogs = result.logs,
                    compilation = result.snapshot ?: cur.compilation
                )
            }
            _events.tryEmit(IdeEvent.Toast(result.summary))
        }
    }

    fun cancelBuild() {
        activeBuildJob?.cancel()
        _workspace.update { it.copy(isBuilding = false) }
        _events.tryEmit(IdeEvent.Toast("Build cancelled."))
    }

    // ── Controlled Terminal ─────────────────────────────────────────────
    fun runTerminalCommand(rawCommand: String) {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty()) return
        if (cmd.equals("clear", ignoreCase = true) || cmd.equals("cls", ignoreCase = true)) {
            clearTerminal()
            return
        }
        val project = _workspace.value.activeProject ?: return
        _workspace.update { state ->
            state.copy(
                terminalLines = state.terminalLines + terminalEngine.makeLine("$ $cmd", TerminalLineKind.COMMAND),
                commandHistory = (listOf(cmd) + state.commandHistory.filterNot { it == cmd }).take(30)
            )
        }
        viewModelScope.launch {
            val output = terminalEngine.execute(
                rawCommand = cmd,
                projectId = project.id,
                projectName = project.name,
                snapshotProvider = { compileCurrentWorkspace() },
                onTriggerBuild = { isRelease ->
                    val buildType = if (isRelease) BuildType.RELEASE else BuildType.DEBUG
                    val files = fileManager.readAllSourceFiles(project.id)
                    val res = buildOrchestrator.runBuild(
                        BuildRequest(
                            projectId = project.id,
                            projectName = project.name,
                            buildType = buildType,
                            files = files,
                            remoteServerUrl = settings.value.remoteBuildServerUrl,
                            releaseKeystoreAlias = settings.value.releaseKeystoreAlias
                        ),
                        useRemoteIfConfigured = false
                    ) {}
                    _workspace.update { it.copy(lastBuildResult = res, liveBuildLogs = res.logs, compilation = res.snapshot ?: it.compilation) }
                    res.summary
                }
            )
            refreshFileTree()
            _workspace.update { state ->
                state.copy(terminalLines = state.terminalLines + output)
            }
        }
    }

    fun clearTerminal() {
        _workspace.update {
            it.copy(terminalLines = listOf(terminalEngine.makeLine("Terminal cleared.", TerminalLineKind.INFO)))
        }
    }

    // ── Auto-Fix, Tests, iOS Export & AI Vibecoding ─────────────────────
    fun applyAutoFix(fix: AutoFixAction) {
        val project = _workspace.value.activeProject ?: return
        viewModelScope.launch {
            val existingTab = _workspace.value.openTabs.firstOrNull { it.relativePath == fix.targetFile }
            val current = existingTab?.content ?: fileManager.readFile(project.id, fix.targetFile)
            val updated = fix.apply(current)
            if (updated == null || updated == current) {
                _events.tryEmit(IdeEvent.Toast("No automatic change available for '${fix.label}'."))
                return@launch
            }
            if (existingTab != null) {
                _workspace.update { state ->
                    state.copy(
                        openTabs = state.openTabs.map { t ->
                            if (t.relativePath == fix.targetFile) t.copy(content = updated, isDirty = true) else t
                        },
                        activeFilePath = fix.targetFile
                    )
                }
            }
            fileManager.writeFile(project.id, fix.targetFile, updated)
            repo.touchProject(project.id)
            triggerLiveCompile(immediate = true)
            _events.tryEmit(IdeEvent.Toast("Applied fix: ${fix.label}"))
        }
    }

    fun applyAllAutoFixes(targetFile: String? = null) {
        val ws = _workspace.value
        val project = ws.activeProject ?: return
        val diags = ws.compilation?.diagnostics.orEmpty()
        viewModelScope.launch {
            val filesToFix = if (targetFile != null) {
                listOf(targetFile)
            } else {
                (diags.map { it.span.file } + listOfNotNull(ws.activeFilePath)).distinct()
            }
            var totalApplied = 0
            for (rel in filesToFix) {
                val tab = _workspace.value.openTabs.firstOrNull { it.relativePath == rel }
                val current = tab?.content ?: fileManager.readFile(project.id, rel)
                if (current.isEmpty()) continue
                val (updated, count) = KodraAutoFixEngine.applyAllForFile(rel, current, diags)
                if (count > 0 && updated != current) {
                    totalApplied += count
                    fileManager.writeFile(project.id, rel, updated)
                    if (tab != null) {
                        _workspace.update { state ->
                            state.copy(
                                openTabs = state.openTabs.map { t ->
                                    if (t.relativePath == rel) t.copy(content = updated, isDirty = false) else t
                                }
                            )
                        }
                    }
                }
            }
            if (totalApplied > 0) {
                repo.touchProject(project.id)
                triggerLiveCompile(immediate = true)
                _events.tryEmit(IdeEvent.Toast("Applied $totalApplied auto-fix(es)."))
            } else {
                _events.tryEmit(IdeEvent.Toast("No automatic fixes matched current diagnostics."))
            }
        }
    }

    fun runProjectTests() {
        val ws = _workspace.value
        val project = ws.activeProject ?: return
        viewModelScope.launch {
            val files = fileManager.readAllSourceFiles(project.id).toMutableMap().apply {
                ws.openTabs.forEach { tab -> put(tab.relativePath, tab.content) }
            }
            val result = KodraTestRunner.runProjectTests(files)
            _workspace.update { it.copy(lastTestResult = result) }
            val summary = if (result.total == 0 && result.parseErrors.isEmpty()) {
                "No tests found (add fn test_*() under tests/*.kod)."
            } else {
                "Tests: ${result.passed}/${result.total} passed (${result.durationMs}ms)"
            }
            _events.tryEmit(IdeEvent.Toast(summary))
        }
    }

    fun exportIosProject() {
        val ws = _workspace.value
        val project = ws.activeProject ?: return
        viewModelScope.launch {
            val snap = compileCurrentWorkspace()
            val ir = snap.optimizedIr ?: snap.rawIr
            if (ir == null) {
                _events.tryEmit(IdeEvent.Toast("Fix compiler errors before exporting iOS project."))
                return@launch
            }
            val files = fileManager.readAllSourceFiles(project.id)
            val extDiag = com.kodra.ide.compiler.diagnostics.DiagnosticBag()
            val iosExts = com.kodra.ide.core.NativeExtensionParser.discoverAndParse(files, extDiag, ir.minSdk)
                .filter { it.platform == com.kodra.ide.core.KodraPlatform.IOS }
            val iosFiles = com.kodra.ide.builder.ios.IosSwiftUiGenerator.generateProject(ir, extensions = iosExts)
            val exportBase = "exports/ios"
            iosFiles.forEach { (rel, content) ->
                fileManager.writeFile(project.id, "$exportBase/$rel", content)
            }
            refreshFileTree()
            val note = "Exported ${iosFiles.size} Swift/SwiftUI file(s) to $exportBase/. Signing .ipa requires macOS + Xcode."
            _workspace.update { it.copy(compilation = snap, lastIosExportSummary = note) }
            _events.tryEmit(IdeEvent.Toast("Exported ${iosFiles.size} iOS SwiftUI file(s)."))
        }
    }

    fun askAiToFix(diag: Diagnostic? = null) {
        val ws = _workspace.value
        val prompt = if (diag != null) {
            "Fix this compiler diagnostic in ${diag.span.file} (line ${diag.span.line}): [${diag.code}] ${diag.message}" +
                (diag.hint?.let { " Hint: $it" } ?: "")
        } else {
            "Inspect and fix all compiler errors and warnings in the active file, returning the complete corrected file."
        }
        _workspace.update { it.copy(activeTab = WorkspaceTab.AI, pendingAiPrompt = prompt) }
    }

    fun consumePendingAiPrompt() {
        _workspace.update { it.copy(pendingAiPrompt = null) }
    }

    fun applyAiCodeToFile(suggestedPath: String?, code: String) {
        val ws = _workspace.value
        val project = ws.activeProject ?: return
        val targetPath = suggestedPath?.trim()?.trimStart('/')?.takeIf { it.isNotBlank() }
            ?: ws.activeFilePath
            ?: "src/main/home.kod"
        viewModelScope.launch {
            fileManager.writeFile(project.id, targetPath, code)
            repo.touchProject(project.id)
            _workspace.update { state ->
                val exists = state.openTabs.any { it.relativePath == targetPath }
                val updatedTabs = if (exists) {
                    state.openTabs.map { t ->
                        if (t.relativePath == targetPath) t.copy(content = code, isDirty = false) else t
                    }
                } else {
                    state.openTabs + EditorTab(targetPath, code, isDirty = false)
                }
                state.copy(
                    openTabs = updatedTabs,
                    activeFilePath = targetPath,
                    activeTab = WorkspaceTab.EDITOR
                )
            }
            refreshFileTree()
            triggerLiveCompile(immediate = true)
            _events.tryEmit(IdeEvent.Toast("Applied AI code to $targetPath"))
        }
    }

    fun createFileFromAi(suggestedPath: String?, code: String) {
        val project = _workspace.value.activeProject ?: return
        val clean = suggestedPath?.trim()?.trimStart('/')?.takeIf { it.isNotBlank() }
            ?: "src/main/ai_component_${System.currentTimeMillis() % 10000}.kod"
        viewModelScope.launch {
            fileManager.writeFile(project.id, clean, code)
            repo.touchProject(project.id)
            refreshFileTree()
            _workspace.update { state ->
                val exists = state.openTabs.any { it.relativePath == clean }
                val tabs = if (exists) {
                    state.openTabs.map { t -> if (t.relativePath == clean) t.copy(content = code, isDirty = false) else t }
                } else {
                    state.openTabs + EditorTab(clean, code, isDirty = false)
                }
                state.copy(openTabs = tabs, activeFilePath = clean, activeTab = WorkspaceTab.EDITOR)
            }
            triggerLiveCompile(immediate = true)
            _events.tryEmit(IdeEvent.Toast("Created $clean from AI"))
        }
    }

    fun insertAiSnippet(code: String) {
        val tab = _workspace.value.activeEditorTab
        if (tab == null) {
            applyAiCodeToFile(null, code)
            return
        }
        val combined = if (tab.content.isBlank()) code else "${tab.content.trimEnd()}\n\n$code\n"
        _workspace.update { state ->
            state.copy(
                openTabs = state.openTabs.map { t ->
                    if (t.relativePath == tab.relativePath) t.copy(content = combined, isDirty = true) else t
                },
                activeTab = WorkspaceTab.EDITOR
            )
        }
        triggerLiveCompile(immediate = true)
        _events.tryEmit(IdeEvent.Toast("Inserted snippet into ${tab.fileName}"))
    }

    // ── Legacy JSON → Native .kod Migration ─────────────────────────────
    fun previewLegacyMigration() {
        val ws = _workspace.value
        val project = ws.activeProject ?: return
        viewModelScope.launch {
            val allFiles = fileManager.readAllSourceFiles(project.id).toMutableMap().apply {
                ws.openTabs.forEach { tab -> put(tab.relativePath, tab.content) }
            }
            val result = KodraJsonToDslMigrator.migrate(allFiles)
            if (result.files.isEmpty()) {
                _events.tryEmit(IdeEvent.Toast(result.warnings.firstOrNull() ?: "Nothing to migrate from kodra.json."))
            } else {
                _workspace.update { it.copy(migrationPreview = result) }
            }
        }
    }

    fun dismissMigrationPreview() {
        _workspace.update { it.copy(migrationPreview = null) }
    }

    fun applyLegacyMigration() {
        val ws = _workspace.value
        val project = ws.activeProject ?: return
        val result = ws.migrationPreview ?: return
        viewModelScope.launch {
            var written = 0
            result.files.forEach { (rel, content) ->
                fileManager.writeFile(project.id, rel, content)
                written++
            }
            val entryPath = if (result.files.containsKey("src/main.kod")) "src/main.kod" else result.files.keys.firstOrNull()
            val entryContent = entryPath?.let { result.files[it] }
            repo.touchProject(project.id)
            refreshFileTree()
            _workspace.update { state ->
                val tabs = if (entryPath != null && entryContent != null) {
                    val exists = state.openTabs.any { it.relativePath == entryPath }
                    if (exists) state.openTabs.map { if (it.relativePath == entryPath) it.copy(content = entryContent, isDirty = false) else it }
                    else state.openTabs + EditorTab(entryPath, entryContent, isDirty = false)
                } else state.openTabs
                state.copy(
                    migrationPreview = null,
                    openTabs = tabs,
                    activeFilePath = entryPath ?: state.activeFilePath,
                    activeTab = WorkspaceTab.EDITOR
                )
            }
            triggerLiveCompile(immediate = true)
            _events.tryEmit(IdeEvent.Toast("Migrated $written file(s) to native .kod + kodra.toml (originals kept)."))
        }
    }

    // ── Settings ────────────────────────────────────────────────────────
    fun updateSettings(transform: (IdeSettings) -> IdeSettings) {
        viewModelScope.launch { settingsStore.update(transform) }
    }

    fun clearBuildHistory() {
        viewModelScope.launch {
            repo.clearBuilds()
            _events.tryEmit(IdeEvent.Toast("Build history cleared."))
        }
    }
}
