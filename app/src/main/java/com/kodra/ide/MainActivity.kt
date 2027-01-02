package com.kodra.ide

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kodra.ide.ai.KodraAiViewModel
import com.kodra.ide.ai.configureAppCheck
import com.kodra.ide.ui.screens.DashboardScreen
import com.kodra.ide.ui.screens.DocsScreen
import com.kodra.ide.ui.screens.DocsTab
import com.kodra.ide.ui.screens.SettingsScreen
import com.kodra.ide.ui.screens.WorkspaceScreen
import com.kodra.ide.ui.theme.KodraIdeTheme
import com.kodra.ide.viewmodel.IdeEvent
import com.kodra.ide.viewmodel.KodraIdeViewModel
import java.io.File

private enum class RootRoute {
    DASHBOARD,
    WORKSPACE,
    SETTINGS,
    DOCS
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            val vm: KodraIdeViewModel = viewModel()
            val aiVm: KodraAiViewModel = viewModel()
            val aiState by aiVm.uiState.collectAsStateWithLifecycle()
            val settings by vm.settings.collectAsStateWithLifecycle()
            val projects by vm.projects.collectAsStateWithLifecycle()
            val buildHistory by vm.buildHistory.collectAsStateWithLifecycle()
            val workspace by vm.workspace.collectAsStateWithLifecycle()
            val toolchainStatus by vm.toolchainStatus.collectAsStateWithLifecycle()

            var route by remember { mutableStateOf(RootRoute.DASHBOARD) }
            var previousRoute by remember { mutableStateOf(RootRoute.DASHBOARD) }
            var docsInitialTab by remember { mutableStateOf(DocsTab.OVERVIEW) }
            var pendingExportFile by remember { mutableStateOf<File?>(null) }

            val importNewProjectLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    vm.importAsNewProject(uri)
                    route = RootRoute.WORKSPACE
                }
            }

            val importIntoProjectLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) vm.importIntoActiveProject(uri)
            }

            val exportZipLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/zip")
            ) { uri ->
                val src = pendingExportFile
                if (uri != null && src != null) {
                    vm.exportFileToUri(src, uri)
                }
                pendingExportFile = null
            }

            LaunchedEffect(Unit) {
                val viewUri = if (intent?.action == Intent.ACTION_VIEW) intent.data else null
                if (viewUri != null) {
                    vm.importAsNewProject(viewUri)
                    route = RootRoute.WORKSPACE
                }
                vm.events.collect { event ->
                    when (event) {
                        is IdeEvent.Toast -> {
                            Toast.makeText(this@MainActivity, event.message, Toast.LENGTH_SHORT).show()
                        }
                        is IdeEvent.ExportZipReady -> {
                            pendingExportFile = event.file
                            exportZipLauncher.launch(event.suggestedName)
                        }
                        is IdeEvent.ShareFile -> {
                            val uri = FileProvider.getUriForFile(
                                this@MainActivity,
                                "${packageName}.fileprovider",
                                event.file
                            )
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = event.mimeType
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            startActivity(Intent.createChooser(intent, "Share Kodra Bundle"))
                        }
                        is IdeEvent.InstallApk -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                !packageManager.canRequestPackageInstalls()
                            ) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Allow Kodra IDE to install unknown apps, then tap Install APK again.",
                                    Toast.LENGTH_LONG
                                ).show()
                                val permIntent = Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:$packageName")
                                )
                                runCatching { startActivity(permIntent) }
                            } else {
                                val uri = FileProvider.getUriForFile(
                                    this@MainActivity,
                                    "${packageName}.fileprovider",
                                    event.file
                                )
                                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "application/vnd.android.package-archive")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { startActivity(installIntent) }.onFailure { err ->
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Could not launch installer: ${err.message}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    }
                }
            }

            KodraIdeTheme(editorThemeId = settings.editorThemeId) {
                when (route) {
                    RootRoute.DASHBOARD -> DashboardScreen(
                        projects = projects,
                        buildHistory = buildHistory,
                        onOpenProject = { proj ->
                            vm.openProject(proj)
                            route = RootRoute.WORKSPACE
                        },
                        onCreateProject = { name, pkg, tplId ->
                            vm.createProject(name, pkg, tplId) {
                                route = RootRoute.WORKSPACE
                            }
                        },
                        onDeleteProject = vm::deleteProject,
                        onTogglePin = vm::togglePinProject,
                        onImportProject = {
                            importNewProjectLauncher.launch(arrayOf("application/zip", "application/json", "*/*"))
                        },
                        onOpenSettings = {
                            previousRoute = RootRoute.DASHBOARD
                            route = RootRoute.SETTINGS
                        },
                        onOpenDocs = { tab ->
                            previousRoute = RootRoute.DASHBOARD
                            docsInitialTab = tab
                            route = RootRoute.DOCS
                        }
                    )

                    RootRoute.WORKSPACE -> WorkspaceScreen(
                        state = workspace,
                        settings = settings,
                        buildHistory = buildHistory,
                        toolchainStatus = toolchainStatus,
                        onBackToDashboard = { route = RootRoute.DASHBOARD },
                        onOpenSettings = {
                            previousRoute = RootRoute.WORKSPACE
                            route = RootRoute.SETTINGS
                        },
                        onOpenDocs = {
                            previousRoute = RootRoute.WORKSPACE
                            docsInitialTab = DocsTab.OVERVIEW
                            route = RootRoute.DOCS
                        },
                        onTabSelected = vm::setWorkspaceTab,
                        onExplorerSearchChange = vm::setExplorerQuery,
                        onOpenFile = vm::openFile,
                        onSelectEditorTab = vm::selectTab,
                        onCloseEditorTab = vm::closeTab,
                        onContentChange = vm::updateActiveFileContent,
                        onSaveActive = vm::saveActiveFile,
                        onFormatActive = vm::formatActiveFile,
                        onJumpConsumed = vm::consumeJumpToLine,
                        onJumpToDiagnostic = vm::jumpToDiagnostic,
                        onCreateFile = vm::createNewFile,
                        onCreateFolder = vm::createNewFolder,
                        onRenameEntry = vm::renameEntry,
                        onDeleteEntry = vm::deleteEntry,
                        onCopyEntry = vm::copyToClipboard,
                        onCutEntry = vm::cutToClipboard,
                        onPasteInto = vm::pasteInto,
                        onImportFileIntoProject = {
                            importIntoProjectLauncher.launch(arrayOf("application/zip", "application/json", "text/*", "*/*"))
                        },
                        onSelectBuildType = vm::setSelectedBuildType,
                        onStartBuild = { vm.runBuild(useRemoteIfConfigured = true) },
                        onCancelBuild = vm::cancelBuild,
                        onInstallApk = vm::requestInstallLastApk,
                        onExportZip = vm::exportGradleProjectZip,
                        onShareBundle = vm::requestShareLastBundle,
                        onExecuteTerminal = vm::runTerminalCommand,
                        onClearTerminal = vm::clearTerminal,
                        aiState = aiState,
                        onApplyAutoFix = vm::applyAutoFix,
                        onApplyAllAutoFixes = vm::applyAllAutoFixes,
                        onAskAiToFix = vm::askAiToFix,
                        onRunTests = vm::runProjectTests,
                        onExportIos = vm::exportIosProject,
                        onSendAiPrompt = { prompt ->
                            val diagSummary = workspace.compilation?.diagnostics
                                ?.take(12)
                                ?.joinToString("\n") { it.formatLine() }
                            aiVm.sendPrompt(
                                userMessage = prompt,
                                projectName = workspace.activeProject?.name ?: "KodraProject",
                                activeFilePath = workspace.activeFilePath,
                                activeFileContent = workspace.activeEditorTab?.content,
                                diagnosticsSummary = diagSummary,
                                projectFileList = workspace.fileTree.filter { !it.isDirectory }.map { it.relativePath }
                            )
                        },
                        onCancelAi = aiVm::cancelGeneration,
                        onClearAiChat = aiVm::clearChat,
                        onDismissAiError = aiVm::dismissError,
                        onConsumePendingAiPrompt = vm::consumePendingAiPrompt,
                        onApplyAiCode = vm::applyAiCodeToFile,
                        onCreateAiFile = vm::createFileFromAi,
                        onInsertAiSnippet = vm::insertAiSnippet,
                        onPreviewMigration = vm::previewLegacyMigration,
                        onApplyMigration = vm::applyLegacyMigration,
                        onDismissMigration = vm::dismissMigrationPreview
                    )

                    RootRoute.SETTINGS -> SettingsScreen(
                        settings = settings,
                        onUpdateSettings = vm::updateSettings,
                        onClearBuildHistory = vm::clearBuildHistory,
                        onBack = { route = previousRoute }
                    )

                    RootRoute.DOCS -> DocsScreen(
                        initialTab = docsInitialTab,
                        onBack = { route = previousRoute }
                    )
                }
            }
        }
    }
}
