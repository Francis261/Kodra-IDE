package com.kodra.ide.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kodra.ide.language.KodraSpec
import com.kodra.ide.settings.IdeSettings
import com.kodra.ide.ui.theme.AllEditorThemes
import com.kodra.ide.ui.theme.JetBrainsMonoFontFamily
import com.kodra.ide.ui.theme.RoseError

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: IdeSettings,
    onUpdateSettings: ((IdeSettings) -> IdeSettings) -> Unit,
    onClearBuildHistory: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var serverUrlDraft by remember(settings.remoteBuildServerUrl) { mutableStateOf(settings.remoteBuildServerUrl) }
    var aliasDraft by remember(settings.releaseKeystoreAlias) { mutableStateOf(settings.releaseKeystoreAlias) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("IDE Settings") }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item { SettingsSectionTitle("Editor Appearance") }
                item {
                    SettingsCard {
                        Text("Syntax Theme", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AllEditorThemes.forEach { t ->
                                val selected = settings.editorThemeId == t.id
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onUpdateSettings { it.copy(editorThemeId = t.id) } }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Box(Modifier.size(8.dp).background(t.key, CircleShape))
                                            Box(Modifier.size(8.dp).background(t.string, CircleShape))
                                            Box(Modifier.size(8.dp).background(t.keyword, CircleShape))
                                        }
                                        Text(
                                            text = t.displayName.substringBefore(' '),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Font Size", style = MaterialTheme.typography.bodyMedium)
                            Text("${settings.editorFontSizeSp} sp", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = settings.editorFontSizeSp.toFloat(),
                            onValueChange = { v -> onUpdateSettings { it.copy(editorFontSizeSp = v.toInt()) } },
                            valueRange = 10f..22f,
                            steps = 11
                        )

                        Text("Tab Size (spaces)", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2, 4, 8).forEach { sz ->
                                FilterChip(
                                    selected = settings.tabSize == sz,
                                    onClick = { onUpdateSettings { it.copy(tabSize = sz) } },
                                    label = { Text("$sz spaces") }
                                )
                            }
                        }
                    }
                }

                item { SettingsSectionTitle("Editor Behavior") }
                item {
                    SettingsCard {
                        SettingsSwitchRow("Auto-Save", "Persist changes to disk automatically", settings.autoSave) {
                            onUpdateSettings { s -> s.copy(autoSave = it) }
                        }
                        SettingsSwitchRow("Auto-Indent", "Match indentation & expand brackets on Enter", settings.autoIndent) {
                            onUpdateSettings { s -> s.copy(autoIndent = it) }
                        }
                        SettingsSwitchRow("Word Wrap", "Wrap long code lines instead of scrolling", settings.wordWrap) {
                            onUpdateSettings { s -> s.copy(wordWrap = it) }
                        }
                        SettingsSwitchRow("Line Numbers", "Show gutter line numbers & diagnostics", settings.showLineNumbers) {
                            onUpdateSettings { s -> s.copy(showLineNumbers = it) }
                        }
                        SettingsSwitchRow("Minimap (Wide Screens)", "Show code overview strip on tablets", settings.showMinimap) {
                            onUpdateSettings { s -> s.copy(showMinimap = it) }
                        }
                        SettingsSwitchRow("Syntax Highlighting", "Colorize Kodra, JSON, Kotlin & XML tokens", settings.syntaxHighlighting) {
                            onUpdateSettings { s -> s.copy(syntaxHighlighting = it) }
                        }
                        SettingsSwitchRow("Smart Auto-Complete", "Live suggestions for .kod, JSON, std.*, widgets & ops", settings.autoComplete) {
                            onUpdateSettings { s -> s.copy(autoComplete = it) }
                        }
                        SettingsSwitchRow("Inline Auto-Fix Hints", "Show one-tap Fix & Fix All bar for diagnostics", settings.autoFixHints) {
                            onUpdateSettings { s -> s.copy(autoFixHints = it) }
                        }
                    }
                }

                item { SettingsSectionTitle("Compiler & Build Pipeline") }
                item {
                    SettingsCard {
                        SettingsSwitchRow("IR Optimizer Passes", "Constant folding, propagation, DCE, inlining & CSE", settings.optimizerEnabled) {
                            onUpdateSettings { s -> s.copy(optimizerEnabled = it) }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = serverUrlDraft,
                            onValueChange = {
                                serverUrlDraft = it
                                onUpdateSettings { s -> s.copy(remoteBuildServerUrl = it) }
                            },
                            label = { Text("Remote Gradle Build Server URL (optional)") },
                            placeholder = { Text("https://builder.example.com") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Leave empty to compile locally into an exportable Android Studio Gradle ZIP.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = aliasDraft,
                            onValueChange = {
                                aliasDraft = it
                                onUpdateSettings { s -> s.copy(releaseKeystoreAlias = it) }
                            },
                            label = { Text("Release Keystore Alias (metadata only)") },
                            placeholder = { Text("upload") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Kodra never stores private signing passwords or embeds developer keys.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                item { SettingsSectionTitle("Workspace & Spec Info") }
                item {
                    SettingsCard {
                        Text("Kodra Language Spec: v${KodraSpec.SPEC_VERSION}", style = MaterialTheme.typography.bodyMedium)
                        Text("Supported Files: ${KodraSpec.SUPPORTED_EXTENSIONS.joinToString { ".$it" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Storage: App-scoped sandbox + Storage Access Framework", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(onClick = onClearBuildHistory) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = RoseError, modifier = Modifier.size(18.dp))
                            Text("  Clear Build History", color = RoseError)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
