package com.kodra.ide.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kodra.ide.compiler.CompilationSnapshot
import com.kodra.ide.builder.BuildProgress
import com.kodra.ide.builder.BuildResult
import com.kodra.ide.builder.BuildType
import com.kodra.ide.builder.ToolchainStatus
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.platform.LocalContext
import com.kodra.ide.compiler.diagnostics.Diagnostic
import com.kodra.ide.compiler.diagnostics.DiagnosticSeverity
import com.kodra.ide.core.PlatformCapabilityMapper
import com.kodra.ide.data.db.BuildHistoryEntity
import com.kodra.ide.devtools.KodraBuildReport
import com.kodra.ide.devtools.KodraSourceMapBuilder
import com.kodra.ide.devtools.KodraTestSuiteResult
import com.kodra.ide.editor.AutoFixAction
import com.kodra.ide.editor.KodraAutoFixEngine
import com.kodra.ide.language.KodraSpec
import com.kodra.ide.preview.KodraLivePreviewCanvas
import com.kodra.ide.preview.PreviewLogEntry
import com.kodra.ide.preview.currentPreviewTimeText
import com.kodra.ide.stdlib.KodraStdLibCatalog
import com.kodra.ide.terminal.TerminalLine
import com.kodra.ide.terminal.TerminalLineKind
import com.kodra.ide.ui.theme.AmberWarning
import com.kodra.ide.ui.theme.EmeraldAccent
import com.kodra.ide.ui.theme.JetBrainsMonoFontFamily
import com.kodra.ide.ui.theme.RoseError

private data class QuickFixSuggestion(val label: String, val snippet: String)

private fun quickFixFor(diag: Diagnostic): QuickFixSuggestion? = when (diag.code) {
    "KDR2045" -> QuickFixSuggestion(
        label = "Declare string state slot",
        snippet = "\"newState\": { \"type\": \"string\", \"initial\": \"\" }"
    )
    "KDR2050" -> QuickFixSuggestion(
        label = "Add screen stub",
        snippet = "{ \"id\": \"newScreen\", \"title\": \"New Screen\", \"components\": [] }"
    )
    "KDR2060" -> QuickFixSuggestion(
        label = "Add state variable",
        snippet = "\"valueName\": { \"type\": \"string\", \"initial\": \"\" }"
    )
    "KDR2070" -> QuickFixSuggestion(
        label = "Wrap in repeat loop",
        snippet = "{ \"type\": \"repeat\", \"count\": 5, \"indexVar\": \"i\", \"body\": [{ \"type\": \"break\" }] }"
    )
    "KDR3002" -> QuickFixSuggestion(
        label = "Mark type nullable (?)",
        snippet = "\"type\": \"string?\", \"initial\": null"
    )
    "KDR3012" -> QuickFixSuggestion(
        label = "Declare boolean binding",
        snippet = "\"flag\": { \"type\": \"boolean\", \"initial\": false }"
    )
    "KDR3013" -> QuickFixSuggestion(
        label = "Declare numeric binding",
        snippet = "\"sliderValue\": { \"type\": \"number\", \"initial\": 50 }"
    )
    "KDR3040" -> QuickFixSuggestion(
        label = "Pass args array",
        snippet = "\"args\": []"
    )
    "KDR3043" -> QuickFixSuggestion(
        label = "Add matching return value",
        snippet = "{ \"type\": \"return\", \"value\": 0 }"
    )
    else -> null
}

// ═══════════════════════════════════════════════════════════════════════
// 1. Compiler Pipeline Inspector & Diagnostics Panel
// ═══════════════════════════════════════════════════════════════════════
@Composable
fun InspectorPanel(
    snapshot: CompilationSnapshot?,
    projectFiles: Map<String, String> = emptyMap(),
    testResult: KodraTestSuiteResult? = null,
    hasLegacyJson: Boolean = false,
    migrationPreview: com.kodra.ide.compiler.migration.DslMigrationResult? = null,
    onJumpToDiagnostic: (file: String, line: Int) -> Unit,
    onApplyAutoFix: (AutoFixAction) -> Unit = {},
    onApplyAllAutoFixes: () -> Unit = {},
    onAskAiToFix: (Diagnostic?) -> Unit = {},
    onRunTests: () -> Unit = {},
    onPreviewMigration: () -> Unit = {},
    onApplyMigration: () -> Unit = {},
    onDismissMigration: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabLabels = listOf("Problems", "AST", "Raw IR", "Opt IR", "Kotlin", "Caps", "Tests", "Report")

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (hasLegacyJson) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Legacy kodra.json detected",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "Convert non-destructively to native .kod + kodra.toml",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        )
                    }
                    Button(
                        onClick = onPreviewMigration,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("inspector_migrate_dsl_button")
                    ) {
                        Text("Migrate to .kod", maxLines = 1)
                    }
                }
            }
        }
        if (migrationPreview != null) {
            var previewFile by remember(migrationPreview) {
                mutableStateOf(
                    if (migrationPreview.files.containsKey("src/main.kod")) "src/main.kod"
                    else migrationPreview.files.keys.firstOrNull().orEmpty()
                )
            }
            AlertDialog(
                onDismissRequest = onDismissMigration,
                title = { Text("Migrate to Native .kod") },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${migrationPreview.files.size} files • ${migrationPreview.convertedScreens} screens • ${migrationPreview.convertedFunctions} functions • ${migrationPreview.convertedStateVars} state vars",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (migrationPreview.warnings.isNotEmpty()) {
                            Text(
                                text = "Warnings (${migrationPreview.warnings.size}): ${migrationPreview.warnings.first()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberWarning
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(migrationPreview.files.keys.sorted()) { path ->
                                FilterChip(
                                    selected = previewFile == path,
                                    onClick = { previewFile = path },
                                    label = { Text(path, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = migrationPreview.files[previewFile].orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                modifier = Modifier
                                    .verticalScroll(rememberScrollState())
                                    .horizontalScroll(rememberScrollState())
                                    .padding(10.dp)
                            )
                        }
                        Text(
                            text = "Non-destructive: original kodra.json files stay untouched.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = onApplyMigration,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("migration_apply_button")
                    ) {
                        Text("Apply")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismissMigration,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }
        // Stage timing strip
        if (snapshot != null) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(snapshot.timings) { t ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (t.succeeded) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.errorContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = t.stage.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (t.succeeded) EmeraldAccent else RoseError
                            )
                            Text(
                                text = "${t.durationMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        ScrollableTabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.surface,
            edgePadding = 8.dp
        ) {
            tabLabels.forEachIndexed { idx, label ->
                val countSuffix = if (idx == 0 && snapshot != null) " (${snapshot.diagnostics.size})" else ""
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text("$label$countSuffix", style = MaterialTheme.typography.labelLarge) }
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (snapshot == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Open a project to inspect compiler stages.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }

        when (selectedTab) {
            0 -> {
                if (snapshot.diagnostics.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = EmeraldAccent, modifier = Modifier.size(36.dp))
                            Text("Zero compiler diagnostics", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "AST, semantic checks, type checker, IR, and Kotlin codegen passed cleanly in ${snapshot.totalDurationMs} ms.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    val context = LocalContext.current
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onApplyAllAutoFixes,
                                    modifier = Modifier.weight(1f).testTag("inspector_fix_all_button")
                                ) {
                                    Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Fix All Safe", style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = { onAskAiToFix(snapshot.diagnostics.firstOrNull()) },
                                    modifier = Modifier.weight(1f).testTag("inspector_ai_fix_all_button")
                                ) {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("AI Fix", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        items(snapshot.diagnostics) { diag ->
                            val (icon, color) = when (diag.severity) {
                                DiagnosticSeverity.ERROR -> Icons.Default.Error to RoseError
                                DiagnosticSeverity.WARNING -> Icons.Default.Warning to AmberWarning
                                DiagnosticSeverity.INFO -> Icons.Default.Info to MaterialTheme.colorScheme.primary
                            }
                            val fileText = projectFiles[diag.span.file].orEmpty()
                            val realFix = remember(diag, fileText) {
                                KodraAutoFixEngine.fixesForDiagnostic(diag, fileText).firstOrNull()
                            }
                            val copyFix = remember(diag.code, diag.message) { quickFixFor(diag) }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpToDiagnostic(diag.span.file, diag.span.line) }
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(icon, contentDescription = diag.severity.name, tint = color, modifier = Modifier.size(18.dp))
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text(diag.code, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold)
                                                Text(diag.span.format(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Text(diag.message, style = MaterialTheme.typography.bodyMedium)
                                            diag.hint?.let {
                                                Text("Hint: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (realFix != null) {
                                            Button(
                                                onClick = { onApplyAutoFix(realFix) },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.testTag("apply_fix_${diag.code.lowercase()}")
                                            ) {
                                                Icon(Icons.Default.AutoFixHigh, contentDescription = "Apply auto-fix", modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(realFix.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = { onAskAiToFix(diag) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.testTag("ai_fix_${diag.code.lowercase()}")
                                        ) {
                                            Icon(Icons.Default.AutoAwesome, contentDescription = "Ask AI to fix", modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Ask AI", style = MaterialTheme.typography.labelSmall)
                                        }
                                        if (copyFix != null) {
                                            TextButton(
                                                onClick = {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    cm?.setPrimaryClip(ClipData.newPlainText(copyFix.label, copyFix.snippet))
                                                    Toast.makeText(context, "Copied fix: ${copyFix.label}", Toast.LENGTH_SHORT).show()
                                                },
                                                modifier = Modifier.testTag("quick_fix_${diag.code.lowercase()}")
                                            ) {
                                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy quick fix", modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Copy", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            1 -> CodeReadOnlyViewer(snapshot.astDump)
            2 -> CodeReadOnlyViewer(snapshot.irDump)
            3 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    snapshot.optimizationStats?.let { stats ->
                        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Optimizer passes: ${stats.summary()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldAccent,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                    CodeReadOnlyViewer(snapshot.optimizedIrDump, modifier = Modifier.weight(1f))
                }
            }
            4 -> CodeReadOnlyViewer(snapshot.combinedKotlin)
            5 -> {
                val ir = snapshot.optimizedIr ?: snapshot.rawIr
                val capsText = remember(ir) {
                    if (ir == null) "Compile without errors to inspect capabilities & permissions."
                    else buildString {
                        val caps = ir.requiredCapabilities
                        val perms = ir.requiredPermissions
                        val prohibited = PlatformCapabilityMapper.findProhibitedCreatorProgramPermissions(perms)
                        val iosMeta = PlatformCapabilityMapper.iosMetadataFor(caps)
                        appendLine("Capabilities (${caps.size}): ${caps.joinToString { it.id }.ifEmpty { "(none)" }}")
                        appendLine("Android Permissions (${perms.size}): ${perms.joinToString().ifEmpty { "(zero-permission app)" }}")
                        appendLine("Creator Program Audit: ${if (prohibited.isEmpty()) "CLEAN" else "BLOCKED (${prohibited.joinToString()})"}")
                        appendLine("iOS Frameworks: ${iosMeta.frameworks.joinToString().ifEmpty { "(none)" }}")
                        appendLine()
                        appendLine("Standard Library Catalog (${KodraStdLibCatalog.modules.size} modules):")
                        KodraStdLibCatalog.modules.forEach { m ->
                            val req = m.requiredCapabilities.joinToString { it.id }.ifEmpty { "pure" }
                            appendLine("  • ${m.id} [$req] — ${m.description}")
                        }
                    }
                }
                CodeReadOnlyViewer(capsText)
            }
            6 -> {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onRunTests,
                        modifier = Modifier.fillMaxWidth().testTag("inspector_run_tests_button")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run Kodra Unit Tests (tests/*.kod)")
                    }
                    val body = testResult?.formatText()
                        ?: "No test run yet. Tap Run Kodra Unit Tests to execute all fn test_*() cases."
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        CodeReadOnlyViewer(body)
                    }
                }
            }
            7 -> {
                val reportText = remember(snapshot, projectFiles) {
                    val sm = KodraSourceMapBuilder.build(projectFiles, snapshot)
                    KodraBuildReport.fromSnapshot(snapshot, sm).formatText()
                }
                CodeReadOnlyViewer(reportText)
            }
        }
    }
}

@Composable
private fun CodeReadOnlyViewer(text: String, modifier: Modifier = Modifier) {
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(vScroll)
            .horizontalScroll(hScroll)
            .padding(12.dp)
    ) {
        Text(
            text = text,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════
// 2. Build System Panel
// ═══════════════════════════════════════════════════════════════════════
@Composable
fun BuildPanel(
    selectedBuildType: BuildType,
    isBuilding: Boolean,
    progress: BuildProgress?,
    lastResult: BuildResult?,
    logs: List<String>,
    projectHistory: List<BuildHistoryEntity>,
    remoteServerUrl: String,
    toolchainStatus: ToolchainStatus,
    onSelectBuildType: (BuildType) -> Unit,
    onStartBuild: () -> Unit,
    onCancelBuild: () -> Unit,
    onInstallApk: () -> Unit,
    onExportZip: () -> Unit,
    onShareBundle: () -> Unit,
    onExportIos: () -> Unit = {},
    onRunTests: () -> Unit = {},
    iosExportSummary: String? = null,
    snapshot: CompilationSnapshot? = null,
    modifier: Modifier = Modifier
) {
    var logFilter by remember { mutableStateOf("ALL") }
    val filteredLogs = remember(logs, logFilter) {
        when (logFilter) {
            "ERRORS" -> logs.filter { it.contains("error", true) || it.contains("fail", true) }
            "OPTIMIZER" -> logs.filter { it.contains("optim", true) || it.contains("fold", true) }
            else -> logs
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Build Pipeline", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (remoteServerUrl.isNotBlank()) "Provider: Remote Gradle Server" else "Provider: On-Device APK Toolchain (${toolchainStatus.abi})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BuildType.entries.forEach { bt ->
                            FilterChip(
                                selected = selectedBuildType == bt,
                                onClick = { onSelectBuildType(bt) },
                                label = { Text(bt.label) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isBuilding) {
                            Button(
                                onClick = onCancelBuild,
                                colors = ButtonDefaults.buttonColors(containerColor = RoseError),
                                modifier = Modifier.weight(1f).testTag("cancel_build_button")
                            ) {
                                Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cancel Build")
                            }
                        } else {
                            Button(
                                onClick = onStartBuild,
                                modifier = Modifier.weight(1f).testTag("start_build_button")
                            ) {
                                Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Build ${selectedBuildType.label} APK")
                            }
                        }
                    }

                    if (isBuilding && progress != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(
                                progress = { progress.stepIndex.toFloat() / progress.totalSteps.coerceAtLeast(1) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "${progress.stageName}: ${progress.logLine}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // On-device toolchain readiness badges
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "ON-DEVICE TOOLCHAIN • ABI ${toolchainStatus.abi}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val checks = listOf(
                                    "aapt2" to toolchainStatus.aapt2Available,
                                    "android.jar" to toolchainStatus.androidJarReady,
                                    "ECJ" to toolchainStatus.ecjAvailable,
                                    "D8/R8" to toolchainStatus.d8R8Available,
                                    "apksig" to toolchainStatus.apkSignerAvailable
                                )
                                items(checks) { (label, ok) ->
                                    val c = if (ok) EmeraldAccent else RoseError
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = c.copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, c.copy(alpha = 0.45f))
                                    ) {
                                        Text(
                                            text = if (ok) "✓ $label" else "✕ $label",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 11.sp,
                                            color = c,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "Builds signed standalone APKs directly on-device via aapt2, ECJ, D8/R8 & apksig (4-byte aligned, v1/v2/v3 signed). Full Compose Kotlin sources export as a Gradle ZIP.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onExportZip,
                        enabled = !isBuilding,
                        modifier = Modifier.fillMaxWidth().testTag("export_gradle_zip_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export Compose Gradle ZIP")
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onExportIos,
                            enabled = !isBuilding,
                            modifier = Modifier.weight(1f).testTag("export_ios_button")
                        ) {
                            Text("Export iOS", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = onRunTests,
                            enabled = !isBuilding,
                            modifier = Modifier.weight(1f).testTag("build_run_tests_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Run Tests", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    val irSnap = snapshot?.optimizedIr ?: snapshot?.rawIr
                    if (irSnap != null || !iosExportSummary.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                irSnap?.let { ir ->
                                    val perms = ir.requiredPermissions.joinToString().ifEmpty { "zero-permission" }
                                    val caps = ir.requiredCapabilities.joinToString { it.id }.ifEmpty { "none" }
                                    Text("Capabilities: $caps", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    Text("Android Permissions: $perms", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                iosExportSummary?.let { note ->
                                    Text(note, style = MaterialTheme.typography.labelSmall, color = EmeraldAccent)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (lastResult != null) {
            item {
                val color = if (lastResult.succeeded) EmeraldAccent else if (lastResult.cancelled) AmberWarning else RoseError
                val isApk = lastResult.outputKind == "ON_DEVICE_APK" || lastResult.outputKind == "REMOTE_APK"
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, color.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                if (lastResult.succeeded) Icons.Default.CheckCircle else Icons.Default.Error,
                                contentDescription = lastResult.status,
                                tint = color
                            )
                            Text(lastResult.status, style = MaterialTheme.typography.titleSmall, color = color)
                            Spacer(modifier = Modifier.weight(1f))
                            Text("${lastResult.durationMs}ms", style = MaterialTheme.typography.labelSmall)
                        }
                        Text(lastResult.summary, style = MaterialTheme.typography.bodyMedium)
                        lastResult.outputSha256?.let { sha ->
                            Text(
                                "SHA-256: ${sha.take(24)}…",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (lastResult.outputPath != null) {
                            if (isApk) {
                                Button(
                                    onClick = onInstallApk,
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent),
                                    modifier = Modifier.fillMaxWidth().testTag("install_apk_button")
                                ) {
                                    Icon(Icons.Default.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Install APK")
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = onExportZip, modifier = Modifier.weight(1f).testTag("export_zip_button")) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Gradle ZIP")
                                }
                                OutlinedButton(onClick = onShareBundle, modifier = Modifier.weight(1f).testTag("share_bundle_button")) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isApk) "Share APK" else "Share")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Build Logs
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Build Output", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ALL", "ERRORS", "OPTIMIZER").forEach { tag ->
                        FilterChip(
                            selected = logFilter == tag,
                            onClick = { logFilter = tag },
                            label = { Text(tag, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        }
        item {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (filteredLogs.isEmpty()) {
                        Text(
                            "No build log lines yet.",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        filteredLogs.forEach { line ->
                            val tint = when {
                                line.contains("error", true) || line.contains("FAIL") -> RoseError
                                line.contains("Complete") || line.contains("READY") -> EmeraldAccent
                                line.contains("NOTE:") -> AmberWarning
                                else -> MaterialTheme.colorScheme.onBackground
                            }
                            Text(line, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, lineHeight = 16.sp, color = tint)
                        }
                    }
                }
            }
        }

        if (projectHistory.isNotEmpty()) {
            item { Text("History", style = MaterialTheme.typography.titleSmall) }
            items(projectHistory, key = { it.id }) { BuildHistoryRow(it) }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════
// 3. Controlled Terminal Panel
// ═══════════════════════════════════════════════════════════════════════
@Composable
fun TerminalPanel(
    lines: List<TerminalLine>,
    history: List<String>,
    onExecute: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    var input by remember { mutableStateOf("") }
    var histIdx by remember { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.animateScrollToItem(lines.lastIndex)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "kodra-shell (sandboxed)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            IconButton(onClick = onClear) {
                Icon(Icons.Default.DeleteSweep, contentDescription = "Clear terminal", modifier = Modifier.size(18.dp))
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(lines, key = { it.id }) { line ->
                val color = when (line.kind) {
                    TerminalLineKind.COMMAND -> MaterialTheme.colorScheme.primary
                    TerminalLineKind.STDERR -> RoseError
                    TerminalLineKind.SUCCESS -> EmeraldAccent
                    TerminalLineKind.INFO -> AmberWarning
                    TerminalLineKind.STDOUT -> MaterialTheme.colorScheme.onBackground
                }
                Text(
                    text = line.text,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = color,
                    fontWeight = if (line.kind == TerminalLineKind.COMMAND) FontWeight.Bold else FontWeight.Normal
                )
            }
        }

        // Quick command chips
        val quickCmds = listOf(
            "help", "kodra check", "kodra test", "kodra report", "kodra stdlib",
            "kodra caps", "kodra modules", "kodra sourcemap", "kodra export ios",
            "kodra doctor ios", "kodra pkg list", "kodra build"
        )
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(quickCmds) { cmd ->
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.minimumInteractiveComponentSize().clickable { onExecute(cmd) }
                ) {
                    Text(
                        text = cmd,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = {
                    if (history.isNotEmpty()) {
                        histIdx = (histIdx + 1).coerceAtMost(history.lastIndex)
                        input = history[histIdx]
                    }
                }
            ) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous command", modifier = Modifier.size(18.dp))
            }
            IconButton(
                onClick = {
                    if (histIdx > 0) {
                        histIdx--
                        input = history[histIdx]
                    } else {
                        histIdx = -1
                        input = ""
                    }
                }
            ) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next command", modifier = Modifier.size(18.dp))
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Enter kodra or file command…", fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                modifier = Modifier.weight(1f).testTag("terminal_command_input")
            )
            IconButton(
                onClick = {
                    if (input.isNotBlank()) {
                        onExecute(input)
                        input = ""
                        histIdx = -1
                    }
                },
                modifier = Modifier.testTag("terminal_send_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Execute command", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════
// 4. Live Native IR Preview Panel
// ═══════════════════════════════════════════════════════════════════════
@Composable
fun PreviewPanel(
    snapshot: CompilationSnapshot?,
    modifier: Modifier = Modifier
) {
    var resetToken by remember { mutableIntStateOf(0) }
    var tabletFrame by remember { mutableStateOf(false) }
    var liveState by remember { mutableStateOf<Map<String, Any?>>(emptyMap()) }
    var activeScreenId by remember { mutableStateOf("") }
    var logFilter by remember { mutableStateOf("ALL") }
    var nextLogId by remember { mutableStateOf(1L) }
    val logEntries = remember(resetToken) { mutableStateListOf<PreviewLogEntry>() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Native Preview Runtime", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Executes compiled Kodra Typed IR v${KodraSpec.SPEC_VERSION} live",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row {
                IconButton(onClick = { tabletFrame = !tabletFrame }) {
                    Icon(
                        if (tabletFrame) Icons.Default.PhoneAndroid else Icons.Default.TabletAndroid,
                        contentDescription = "Toggle frame size"
                    )
                }
                IconButton(onClick = { resetToken++ }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reset preview state")
                }
            }
        }

        val ir = snapshot?.optimizedIr
        if (ir == null || !snapshot.success) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Fix ${snapshot?.errorCount ?: 0} compiler error(s) in Inspector to launch the live preview.",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            KodraLivePreviewCanvas(
                ir = ir,
                resetToken = resetToken,
                tabletFrame = tabletFrame,
                onStateSnapshot = { st, scr ->
                    liveState = st
                    activeScreenId = scr
                },
                onLog = { level, msg ->
                    val entry = PreviewLogEntry(
                        id = nextLogId++,
                        level = level.uppercase(),
                        message = msg,
                        timeText = currentPreviewTimeText()
                    )
                    logEntries.add(entry)
                    if (logEntries.size > 200) logEntries.removeAt(0)
                }
            )

            // Live State Inspector
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "LIVE STATE INSPECTOR • /${activeScreenId.ifEmpty { ir.startScreen }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.Bold
                    )
                    if (liveState.isEmpty() && ir.stateSlots.isEmpty()) {
                        Text("No state variables declared.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        val merged = if (liveState.isEmpty()) ir.stateSlots.associate { it.name to "(initial)" } else liveState
                        merged.forEach { (k, v) ->
                            Text(
                                text = "$k = $v",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // In-App Log Console
            val filteredLogs = remember(logEntries.size, logFilter) {
                if (logFilter == "ALL") logEntries.toList()
                else logEntries.filter { it.level == logFilter }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Text(
                                "LOG CONSOLE (${filteredLogs.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        IconButton(
                            onClick = { logEntries.clear() },
                            modifier = Modifier.testTag("preview_log_clear_button")
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "Clear preview logs", modifier = Modifier.size(18.dp))
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf("ALL", "INFO", "DEBUG", "WARN", "ERROR")) { lvl ->
                            FilterChip(
                                selected = logFilter == lvl,
                                onClick = { logFilter = lvl },
                                label = { Text(lvl, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    if (filteredLogs.isEmpty()) {
                        Text(
                            text = "No log entries yet. Trigger a 'log', lifecycle hook, or HTTP action in Preview.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            filteredLogs.takeLast(40).forEach { entry ->
                                val lvlColor = when (entry.level) {
                                    "ERROR" -> RoseError
                                    "WARN" -> AmberWarning
                                    "DEBUG" -> MaterialTheme.colorScheme.secondary
                                    else -> EmeraldAccent
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = entry.timeText,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = entry.level,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = lvlColor
                                    )
                                    Text(
                                        text = entry.message,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
