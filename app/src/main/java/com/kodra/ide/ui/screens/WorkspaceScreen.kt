package com.kodra.ide.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Troubleshoot
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kodra.ide.ai.AiVibecodeUiState
import com.kodra.ide.compiler.diagnostics.Diagnostic
import com.kodra.ide.data.db.BuildHistoryEntity
import com.kodra.ide.editor.AutoFixAction
import com.kodra.ide.editor.KodraCodeEditorPane
import com.kodra.ide.settings.IdeSettings
import com.kodra.ide.ui.theme.AmberWarning
import com.kodra.ide.ui.theme.EmeraldAccent
import com.kodra.ide.ui.theme.JetBrainsMonoFontFamily
import com.kodra.ide.ui.theme.RoseError
import com.kodra.ide.viewmodel.WorkspaceTab
import com.kodra.ide.viewmodel.WorkspaceUiState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    state: WorkspaceUiState,
    settings: IdeSettings,
    buildHistory: List<BuildHistoryEntity>,
    toolchainStatus: com.kodra.ide.builder.ToolchainStatus,
    onBackToDashboard: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDocs: () -> Unit = {},
    onTabSelected: (WorkspaceTab) -> Unit,
    onExplorerSearchChange: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onSelectEditorTab: (String) -> Unit,
    onCloseEditorTab: (String) -> Unit,
    onContentChange: (String) -> Unit,
    onSaveActive: () -> Unit,
    onFormatActive: () -> Unit,
    onJumpConsumed: () -> Unit,
    onJumpToDiagnostic: (String, Int) -> Unit,
    onCreateFile: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameEntry: (String, String) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onCopyEntry: (String) -> Unit,
    onCutEntry: (String) -> Unit,
    onPasteInto: (String) -> Unit,
    onImportFileIntoProject: () -> Unit,
    onSelectBuildType: (com.kodra.ide.builder.BuildType) -> Unit,
    onStartBuild: () -> Unit,
    onCancelBuild: () -> Unit,
    onInstallApk: () -> Unit,
    onExportZip: () -> Unit,
    onShareBundle: () -> Unit,
    onExecuteTerminal: (String) -> Unit,
    onClearTerminal: () -> Unit,
    aiState: AiVibecodeUiState = AiVibecodeUiState(),
    onApplyAutoFix: (AutoFixAction) -> Unit = {},
    onApplyAllAutoFixes: (String?) -> Unit = {},
    onAskAiToFix: (Diagnostic?) -> Unit = {},
    onRunTests: () -> Unit = {},
    onExportIos: () -> Unit = {},
    onSendAiPrompt: (String) -> Unit = {},
    onCancelAi: () -> Unit = {},
    onClearAiChat: () -> Unit = {},
    onDismissAiError: () -> Unit = {},
    onConsumePendingAiPrompt: () -> Unit = {},
    onApplyAiCode: (String?, String) -> Unit = { _, _ -> },
    onCreateAiFile: (String?, String) -> Unit = { _, _ -> },
    onInsertAiSnippet: (String) -> Unit = {},
    onPreviewMigration: () -> Unit = {},
    onApplyMigration: () -> Unit = {},
    onDismissMigration: () -> Unit = {}
) {
    BackHandler { onBackToDashboard() }

    val project = state.activeProject ?: return
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var searchVisible by remember { mutableStateOf(false) }
    var splitPreview by remember { mutableStateOf(false) }

    val projectBuilds = remember(buildHistory, project.id) {
        buildHistory.filter { it.projectId == project.id }
    }

    val explorerContent: @Composable () -> Unit = {
        ProjectExplorerPanel(
            projectName = project.name,
            entries = state.fileTree,
            activeFilePath = state.activeFilePath,
            searchQuery = state.explorerQuery,
            clipboard = state.clipboard,
            onSearchChange = onExplorerSearchChange,
            onOpenFile = { path ->
                onOpenFile(path)
                scope.launch { drawerState.close() }
            },
            onCreateFile = onCreateFile,
            onCreateFolder = onCreateFolder,
            onRename = onRenameEntry,
            onDelete = onDeleteEntry,
            onCopy = onCopyEntry,
            onCut = onCutEntry,
            onPasteInto = onPasteInto,
            onImportFile = onImportFileIntoProject
        )
    }

    val workspaceBody: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxSize()) {
            // Multi-file editor tab bar when on Editor tab
            if (state.activeTab == WorkspaceTab.EDITOR && state.openTabs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    state.openTabs.forEach { tab ->
                        val active = tab.relativePath == state.activeFilePath
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .background(
                                    if (active) MaterialTheme.colorScheme.background else Color.Transparent,
                                    RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
                                )
                                .clickable { onSelectEditorTab(tab.relativePath) }
                                .padding(start = 12.dp, end = 2.dp)
                        ) {
                            if (tab.isDirty) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .background(AmberWarning, RoundedCornerShape(99.dp))
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = tab.fileName,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(onClick = { onCloseEditorTab(tab.relativePath) }) {
                                Icon(Icons.Default.Close, contentDescription = "Close ${tab.fileName}", modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            when (state.activeTab) {
                WorkspaceTab.EDITOR -> {
                    val activeTab = state.activeEditorTab
                    if (activeTab == null) {
                        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                                Text("No file open", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Tap the Explorer icon to select or create a .kod source file.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        val fileDiags = remember(state.compilation, activeTab.relativePath) {
                            state.compilation?.diagnostics?.filter { it.span.file == activeTab.relativePath }.orEmpty()
                        }
                        val screenIds = remember(state.compilation) {
                            state.compilation?.symbols?.screenIds?.toList().orEmpty()
                        }
                        val stateNames = remember(state.compilation) {
                            state.compilation?.symbols?.stateTypes?.keys?.toList().orEmpty()
                        }
                        val fnNames = remember(state.compilation) {
                            state.compilation?.symbols?.functionNames?.toList().orEmpty()
                        }
                        KodraCodeEditorPane(
                            fileName = activeTab.fileName,
                            content = activeTab.content,
                            diagnostics = fileDiags,
                            settings = settings,
                            screenIds = screenIds,
                            stateNames = stateNames,
                            functionNames = fnNames,
                            jumpToLine = state.jumpToLine,
                            onJumpConsumed = onJumpConsumed,
                            onContentChange = onContentChange,
                            onFormatRequest = onFormatActive,
                            onApplyAllAutoFixes = { onApplyAllAutoFixes(activeTab.relativePath) },
                            onAskAiToFix = onAskAiToFix,
                            onOpenAiPanel = { onTabSelected(WorkspaceTab.AI) },
                            searchVisible = searchVisible,
                            onCloseSearch = { searchVisible = false }
                        )
                    }
                }
                WorkspaceTab.INSPECTOR -> {
                    val fileContentsMap = remember(state.openTabs) {
                        state.openTabs.associate { it.relativePath to it.content }
                    }
                    InspectorPanel(
                        snapshot = state.compilation,
                        projectFiles = fileContentsMap,
                        testResult = state.lastTestResult,
                        hasLegacyJson = state.hasLegacyJsonManifest,
                        migrationPreview = state.migrationPreview,
                        onJumpToDiagnostic = onJumpToDiagnostic,
                        onApplyAutoFix = onApplyAutoFix,
                        onApplyAllAutoFixes = { onApplyAllAutoFixes(null) },
                        onAskAiToFix = onAskAiToFix,
                        onRunTests = onRunTests,
                        onPreviewMigration = onPreviewMigration,
                        onApplyMigration = onApplyMigration,
                        onDismissMigration = onDismissMigration
                    )
                }
                WorkspaceTab.AI -> AiVibecodePanel(
                    aiState = aiState,
                    activeFilePath = state.activeFilePath,
                    errorCount = state.compilation?.errorCount ?: 0,
                    pendingPrompt = state.pendingAiPrompt,
                    onConsumePendingPrompt = onConsumePendingAiPrompt,
                    onSendPrompt = onSendAiPrompt,
                    onCancel = onCancelAi,
                    onClearChat = onClearAiChat,
                    onDismissError = onDismissAiError,
                    onApplyCodeToFile = onApplyAiCode,
                    onCreateFileFromCode = onCreateAiFile,
                    onInsertSnippet = onInsertAiSnippet
                )
                WorkspaceTab.BUILD -> BuildPanel(
                    selectedBuildType = state.selectedBuildType,
                    isBuilding = state.isBuilding,
                    progress = state.buildProgress,
                    lastResult = state.lastBuildResult,
                    logs = state.liveBuildLogs,
                    projectHistory = projectBuilds,
                    remoteServerUrl = settings.remoteBuildServerUrl,
                    toolchainStatus = toolchainStatus,
                    onSelectBuildType = onSelectBuildType,
                    onStartBuild = onStartBuild,
                    onCancelBuild = onCancelBuild,
                    onInstallApk = onInstallApk,
                    onExportZip = onExportZip,
                    onShareBundle = onShareBundle,
                    onExportIos = onExportIos,
                    onRunTests = onRunTests,
                    iosExportSummary = state.lastIosExportSummary,
                    snapshot = state.compilation
                )
                WorkspaceTab.TERMINAL -> TerminalPanel(
                    lines = state.terminalLines,
                    history = state.commandHistory,
                    onExecute = onExecuteTerminal,
                    onClear = onClearTerminal
                )
                WorkspaceTab.PREVIEW -> PreviewPanel(snapshot = state.compilation)
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 700.dp
        val canSplitPreview = maxWidth >= 840.dp

        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = !isExpanded,
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier.width(300.dp),
                    drawerContainerColor = MaterialTheme.colorScheme.surface
                ) {
                    explorerContent()
                }
            }
        ) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            titleContentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        navigationIcon = {
                            IconButton(onClick = onBackToDashboard) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to projects")
                            }
                        },
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f, fill = false)) {
                                    Text(
                                        text = project.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val errCount = state.compilation?.errorCount ?: 0
                                    Text(
                                        text = if (errCount == 0) "Clean • ${state.compilation?.totalDurationMs ?: 0}ms" else "$errCount error(s)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (errCount == 0) EmeraldAccent else RoseError,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clickable { onTabSelected(WorkspaceTab.INSPECTOR) }
                                    )
                                }
                            }
                        },
                        actions = {
                            if (!isExpanded) {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("toggle_explorer_button")
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = "Toggle file explorer")
                                }
                            }
                            if (state.activeTab == WorkspaceTab.EDITOR) {
                                IconButton(onClick = { searchVisible = !searchVisible }) {
                                    Icon(Icons.Default.Search, contentDescription = "Search in file")
                                }
                                IconButton(onClick = onSaveActive) {
                                    Icon(Icons.Default.Save, contentDescription = "Save file")
                                }
                            }
                            if (canSplitPreview && state.activeTab == WorkspaceTab.EDITOR) {
                                IconButton(
                                    onClick = { splitPreview = !splitPreview },
                                    modifier = Modifier.testTag("topbar_split_preview_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VerticalSplit,
                                        contentDescription = if (splitPreview) "Close split preview" else "Open split preview",
                                        tint = if (splitPreview) EmeraldAccent else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onTabSelected(WorkspaceTab.AI) },
                                modifier = Modifier.testTag("topbar_ai_button")
                            ) {
                                Icon(
                                    Icons.Default.AutoAwesome,
                                    contentDescription = "Open AI Vibecode",
                                    tint = if (state.activeTab == WorkspaceTab.AI) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(
                                onClick = { onTabSelected(WorkspaceTab.PREVIEW) },
                                modifier = Modifier.testTag("topbar_preview_button")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Run live preview", tint = EmeraldAccent)
                            }
                            IconButton(
                                onClick = onOpenDocs,
                                modifier = Modifier.testTag("topbar_docs_button")
                            ) {
                                Icon(Icons.Default.MenuBook, contentDescription = "Open Kodra docs")
                            }
                            IconButton(onClick = onOpenSettings) {
                                Icon(Icons.Default.Settings, contentDescription = "Settings")
                            }
                        }
                    )
                },
                bottomBar = {
                    if (!isExpanded) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            WorkspaceTab.entries.forEach { tab ->
                                val icon = workspaceTabIcon(tab)
                                NavigationBarItem(
                                    selected = state.activeTab == tab,
                                    onClick = { onTabSelected(tab) },
                                    icon = { Icon(icon, contentDescription = tab.label, modifier = Modifier.size(20.dp)) },
                                    label = { Text(tab.label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (isExpanded) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                        ) {
                            WorkspaceTab.entries.forEach { tab ->
                                NavigationRailItem(
                                    selected = state.activeTab == tab,
                                    onClick = { onTabSelected(tab) },
                                    icon = { Icon(workspaceTabIcon(tab), contentDescription = tab.label) },
                                    label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.width(240.dp).fillMaxHeight()
                        ) {
                            explorerContent()
                        }
                        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                    }
                    if (canSplitPreview && splitPreview && state.activeTab == WorkspaceTab.EDITOR) {
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            workspaceBody()
                        }
                        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                        Box(modifier = Modifier.weight(0.9f).fillMaxHeight()) {
                            PreviewPanel(snapshot = state.compilation)
                        }
                    } else {
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            workspaceBody()
                        }
                    }
                }
            }
        }
    }
}

private fun workspaceTabIcon(tab: WorkspaceTab) = when (tab) {
    WorkspaceTab.EDITOR -> Icons.Default.Code
    WorkspaceTab.INSPECTOR -> Icons.Default.Troubleshoot
    WorkspaceTab.AI -> Icons.Default.AutoAwesome
    WorkspaceTab.BUILD -> Icons.Default.Build
    WorkspaceTab.TERMINAL -> Icons.Default.Terminal
    WorkspaceTab.PREVIEW -> Icons.Default.PlayArrow
}
