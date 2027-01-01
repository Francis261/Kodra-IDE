package com.kodra.ide.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kodra.ide.docs.ChangeKind
import com.kodra.ide.docs.ChangelogRelease
import com.kodra.ide.docs.DiagnosticDoc
import com.kodra.ide.docs.DocCategory
import com.kodra.ide.docs.DocSection
import com.kodra.ide.docs.KodraDocsRepository
import com.kodra.ide.language.KodraSpec
import com.kodra.ide.ui.theme.AmberWarning
import com.kodra.ide.ui.theme.EmeraldAccent
import com.kodra.ide.ui.theme.JetBrainsMonoFontFamily
import com.kodra.ide.ui.theme.RoseError

enum class DocsTab(val label: String, val icon: ImageVector) {
    OVERVIEW("Overview", Icons.Default.MenuBook),
    WIDGETS("UI Widgets", Icons.Default.Widgets),
    LOGIC("Logic", Icons.Default.Bolt),
    TYPES("Types & Expr", Icons.Default.DataObject),
    BUILTINS("Built-ins", Icons.Default.Code),
    ERRORS("Errors", Icons.Default.ErrorOutline),
    CHANGELOG("Changelog", Icons.Default.History)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocsScreen(
    initialTab: DocsTab = DocsTab.OVERVIEW,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var searchQuery by remember(activeTab) { mutableStateOf("") }
    val expandedState = remember {
        mutableStateMapOf<String, Boolean>().apply {
            put("quickstart", true)
            put("lifecycle_hooks", true)
            put("functions", true)
            put("types_nullability", true)
            put("widget_text", true)
            put("widget_slider", true)
        }
    }
    val context = LocalContext.current

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("docs_back_button")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = {
                        Column {
                            Text("Kodra Docs", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Spec v${KodraDocsRepository.specVersion} • ${activeTab.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                )
                ScrollableTabRow(
                    selectedTabIndex = activeTab.ordinal,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.primary,
                    edgePadding = 8.dp
                ) {
                    DocsTab.entries.forEach { tab ->
                        Tab(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            icon = { Icon(tab.icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            text = { Text(tab.label, maxLines = 1) },
                            modifier = Modifier.testTag("docs_tab_${tab.name.lowercase()}")
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            when (activeTab) {
                DocsTab.OVERVIEW -> OverviewTabContent(
                    sections = KodraDocsRepository.sections.filter { it.category == DocCategory.OVERVIEW },
                    isExpanded = { id -> expandedState[id] == true },
                    onToggleExpand = { id -> expandedState[id] = !(expandedState[id] ?: false) },
                    onCopyCode = { title, code -> copyToClipboard(context, title, code) },
                    onOpenTab = { activeTab = it }
                )

                DocsTab.WIDGETS -> WidgetsTabContent(
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    isExpanded = { id -> searchQuery.isNotBlank() || expandedState[id] == true },
                    onToggleExpand = { id -> expandedState[id] = !(expandedState[id] ?: false) },
                    onCopyCode = { title, code -> copyToClipboard(context, title, code) }
                )

                DocsTab.LOGIC -> LogicTabContent(
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    sections = KodraDocsRepository.sections.filter { it.category == DocCategory.LOGIC },
                    isExpanded = { id -> searchQuery.isNotBlank() || expandedState[id] == true },
                    onToggleExpand = { id -> expandedState[id] = !(expandedState[id] ?: false) },
                    onCopyCode = { title, code -> copyToClipboard(context, title, code) }
                )

                DocsTab.TYPES -> SectionListTabContent(
                    title = "Types, Nullability & Expressions",
                    subtitle = "Static type checker rules, numeric widening, persist: true, and operator precedence.",
                    searchPlaceholder = "Search types, nullability, operators…",
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    sections = KodraDocsRepository.sections.filter { it.category == DocCategory.TYPES },
                    isExpanded = { id -> searchQuery.isNotBlank() || expandedState[id] == true },
                    onToggleExpand = { id -> expandedState[id] = !(expandedState[id] ?: false) },
                    onCopyCode = { title, code -> copyToClipboard(context, title, code) }
                )

                DocsTab.BUILTINS -> BuiltinsTabContent(
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    onCopyCode = { title, code -> copyToClipboard(context, title, code) }
                )

                DocsTab.ERRORS -> ErrorsTabContent(
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    diagnostics = KodraDocsRepository.diagnosticsRef
                )

                DocsTab.CHANGELOG -> ChangelogTimelineContent(
                    releases = KodraDocsRepository.changelog
                )
            }
        }
    }
}

@Composable
private fun OverviewTabContent(
    sections: List<DocSection>,
    isExpanded: (String) -> Boolean,
    onToggleExpand: (String) -> Unit,
    onCopyCode: (String, String) -> Unit,
    onOpenTab: (DocsTab) -> Unit
) {
    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Kodra Language Specification v${KodraSpec.SPEC_VERSION}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Use the dedicated tabs above to browse UI Widgets only, Logic only, Types & Expressions, Built-in signatures, Diagnostics, or Changelog.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatBadge("${KodraSpec.components.size}", "Widgets", AmberWarning, Modifier.weight(1f).clickable { onOpenTab(DocsTab.WIDGETS) })
                        StatBadge("${KodraSpec.actions.size}", "Actions", MaterialTheme.colorScheme.secondary, Modifier.weight(1f).clickable { onOpenTab(DocsTab.LOGIC) })
                        StatBadge("${KodraSpec.builtinFunctions.size}", "Built-ins", EmeraldAccent, Modifier.weight(1f).clickable { onOpenTab(DocsTab.BUILTINS) })
                        StatBadge("v${KodraSpec.SPEC_VERSION}", "Spec", MaterialTheme.colorScheme.primary, Modifier.weight(1f).clickable { onOpenTab(DocsTab.CHANGELOG) })
                    }
                }
            }
        }

        items(sections, key = { it.id }) { section ->
            DocSectionCard(
                section = section,
                expanded = isExpanded(section.id),
                onToggle = { onToggleExpand(section.id) },
                onCopyCode = onCopyCode
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WidgetsTabContent(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    isExpanded: (String) -> Boolean,
    onToggleExpand: (String) -> Unit,
    onCopyCode: (String, String) -> Unit
) {
    val q = searchQuery.trim().lowercase()
    val widgets = remember(q) {
        KodraSpec.components.filter { c ->
            q.isEmpty() ||
                c.type.lowercase().contains(q) ||
                c.description.lowercase().contains(q) ||
                c.requiredProps.any { it.lowercase().contains(q) } ||
                c.optionalProps.any { it.lowercase().contains(q) }
        }
    }

    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TabIntroHeader(
                title = "UI Widgets Reference (${KodraSpec.components.size})",
                subtitle = "Native Material 3 components compiled to Jetpack Compose and mirrored in the standalone APK runtime.",
                accent = AmberWarning
            )
        }
        item {
            SearchField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = "Search widgets (slider, tabs, list, fab, dropdown…)"
            )
        }
        if (widgets.isEmpty()) {
            item { EmptySearchCard("No matching UI widgets.") }
        }
        items(widgets, key = { it.type }) { comp ->
            val key = "widget_${comp.type}"
            val expanded = isExpanded(key)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleExpand(key) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = comp.type,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = AmberWarning
                                )
                                if (comp.isContainer) {
                                    TagPill("CONTAINER", MaterialTheme.colorScheme.secondary)
                                }
                            }
                            Text(
                                text = comp.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (expanded) "Collapse ${comp.type}" else "Expand ${comp.type}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = expanded) {
                        Column(
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (comp.requiredProps.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Required Props", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        comp.requiredProps.forEach { prop -> TagPill(prop, RoseError) }
                                    }
                                }
                            }
                            if (comp.optionalProps.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Optional Props", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        comp.optionalProps.forEach { prop -> TagPill(prop, MaterialTheme.colorScheme.primary) }
                                    }
                                }
                            }
                            CopyableCodeBox(
                                title = "${comp.type} snippet",
                                code = comp.snippet,
                                onCopyCode = onCopyCode
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogicTabContent(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    sections: List<DocSection>,
    isExpanded: (String) -> Boolean,
    onToggleExpand: (String) -> Unit,
    onCopyCode: (String, String) -> Unit
) {
    val q = searchQuery.trim().lowercase()
    val filteredSections = remember(q, sections) {
        sections.filter { sec ->
            q.isEmpty() ||
                sec.title.lowercase().contains(q) ||
                sec.summary.lowercase().contains(q) ||
                sec.bullets.any { it.lowercase().contains(q) } ||
                (sec.code?.lowercase()?.contains(q) == true)
        }
    }
    val filteredActions = remember(q) {
        KodraSpec.actions.filter { a ->
            q.isEmpty() ||
                a.type.lowercase().contains(q) ||
                a.description.lowercase().contains(q) ||
                a.props.any { it.lowercase().contains(q) }
        }
    }

    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TabIntroHeader(
                title = "Logic, Lifecycle & Actions (${KodraSpec.actions.size})",
                subtitle = "Lifecycle hooks, value-returning functions, control flow, loops, and native Android actions.",
                accent = MaterialTheme.colorScheme.secondary
            )
        }
        item {
            SearchField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = "Search logic (httpGet, share, onChange, return, break…)"
            )
        }
        items(filteredSections, key = { it.id }) { section ->
            DocSectionCard(
                section = section,
                expanded = isExpanded(section.id),
                onToggle = { onToggleExpand(section.id) },
                onCopyCode = onCopyCode
            )
        }
        if (filteredActions.isNotEmpty()) {
            item {
                Text(
                    text = "All Action Specs (${filteredActions.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            items(filteredActions, key = { "action_${it.type}" }) { action ->
                val key = "action_${action.type}"
                val expanded = isExpanded(key)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleExpand(key) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = action.type,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = action.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (expanded) "Collapse ${action.type}" else "Expand ${action.type}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        AnimatedVisibility(visible = expanded) {
                            Column(
                                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (action.props.isNotEmpty()) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        action.props.forEach { prop -> TagPill(prop, MaterialTheme.colorScheme.primary) }
                                    }
                                }
                                CopyableCodeBox(
                                    title = "${action.type} snippet",
                                    code = action.snippet,
                                    onCopyCode = onCopyCode
                                )
                            }
                        }
                    }
                }
            }
        }
        if (filteredSections.isEmpty() && filteredActions.isEmpty()) {
            item { EmptySearchCard("No matching logic docs or actions.") }
        }
    }
}

@Composable
private fun SectionListTabContent(
    title: String,
    subtitle: String,
    searchPlaceholder: String,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    sections: List<DocSection>,
    isExpanded: (String) -> Boolean,
    onToggleExpand: (String) -> Unit,
    onCopyCode: (String, String) -> Unit
) {
    val q = searchQuery.trim().lowercase()
    val filtered = remember(q, sections) {
        sections.filter { sec ->
            q.isEmpty() ||
                sec.title.lowercase().contains(q) ||
                sec.summary.lowercase().contains(q) ||
                sec.bullets.any { it.lowercase().contains(q) } ||
                (sec.code?.lowercase()?.contains(q) == true)
        }
    }
    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { TabIntroHeader(title = title, subtitle = subtitle, accent = MaterialTheme.colorScheme.primary) }
        item { SearchField(value = searchQuery, onValueChange = onSearchChange, placeholder = searchPlaceholder) }
        if (filtered.isEmpty()) item { EmptySearchCard("No matching documentation entries.") }
        items(filtered, key = { it.id }) { section ->
            DocSectionCard(
                section = section,
                expanded = isExpanded(section.id),
                onToggle = { onToggleExpand(section.id) },
                onCopyCode = onCopyCode
            )
        }
    }
}

@Composable
private fun BuiltinsTabContent(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onCopyCode: (String, String) -> Unit
) {
    val q = searchQuery.trim().lowercase()
    val entries = remember(q) {
        KodraSpec.builtinFunctions.entries.filter { (name, desc) ->
            val sig = KodraSpec.builtinSignatures[name].orEmpty()
            q.isEmpty() ||
                name.lowercase().contains(q) ||
                desc.lowercase().contains(q) ||
                sig.lowercase().contains(q)
        }
    }
    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            TabIntroHeader(
                title = "Standard Library Built-ins (${KodraSpec.builtinFunctions.size})",
                subtitle = "Pure functions validated for arity (KDR3042), folded at compile time when given literals, and hinted live in the editor.",
                accent = EmeraldAccent
            )
        }
        item {
            SearchField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = "Search built-ins (clamp, split, join, upper…)"
            )
        }
        if (entries.isEmpty()) item { EmptySearchCard("No matching built-in functions.") }
        items(entries, key = { it.key }) { (name, desc) ->
            val sig = KodraSpec.builtinSignatures[name] ?: "$name()"
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = sig,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldAccent
                        )
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onCopyCode(name, "$name()") }) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy $name()",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorsTabContent(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    diagnostics: List<DiagnosticDoc>
) {
    val q = searchQuery.trim().lowercase()
    val filtered = remember(q, diagnostics) {
        diagnostics.filter { d ->
            q.isEmpty() ||
                d.code.lowercase().contains(q) ||
                d.stage.lowercase().contains(q) ||
                d.description.lowercase().contains(q)
        }
    }
    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TabIntroHeader(
                title = "Compiler Diagnostics (KDR1001–KDR3043)",
                subtitle = "Every parser, semantic, and type-checker error code emitted by the Kodra compiler.",
                accent = RoseError
            )
        }
        item {
            SearchField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = "Search error codes (KDR3013, KDR3043, KDR2070…)"
            )
        }
        if (filtered.isEmpty()) item { EmptySearchCard("No matching diagnostic codes.") }
        else item { DiagnosticsReferenceCard(filtered) }
    }
}

@Composable
private fun TabIntroHeader(title: String, subtitle: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = accent)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Default.Close, contentDescription = "Clear docs search")
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("docs_search_input")
    )
}

@Composable
private fun EmptySearchCard(message: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Default.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TagPill(label: String, color: Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = color.copy(alpha = 0.14f)) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun StatBadge(value: String, label: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.30f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = accent, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun CopyableCodeBox(title: String, code: String, onCopyCode: (String, String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = { onCopyCode(title, code) }) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(
                    text = code,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}

@Composable
private fun DocSectionCard(
    section: DocSection,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCopyCode: (String, String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    TagPill(section.category.label.uppercase(), MaterialTheme.colorScheme.primary)
                    Text(section.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse section" else "Expand section",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = section.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (section.bullets.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            section.bullets.forEach { bullet ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 7.dp)
                                            .size(5.dp)
                                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                                    )
                                    Text(
                                        text = bullet,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                    if (section.code != null) {
                        CopyableCodeBox(
                            title = section.codeTitle ?: "Example",
                            code = section.code,
                            onCopyCode = onCopyCode
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsReferenceCard(items: List<DiagnosticDoc>) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.forEachIndexed { idx, doc ->
                val stageColor = when (doc.stage) {
                    "Parser" -> AmberWarning
                    "Semantic" -> MaterialTheme.colorScheme.primary
                    else -> RoseError
                }
                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = doc.code,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        TagPill(doc.stage, stageColor)
                    }
                    Text(
                        text = doc.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ChangelogTimelineContent(releases: List<ChangelogRelease>) {
    val totalUpdates = remember(releases) { releases.sumOf { it.highlights.size } }
    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Release Changelog", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Every new language feature, optimizer pass, and IDE fix is recorded here and in CHANGELOG.md.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    StatBadge("${releases.size}", "$totalUpdates updates", EmeraldAccent)
                }
            }
        }

        items(releases.size, key = { releases[it].version }) { idx ->
            ReleaseTimelineItem(release = releases[idx], isLast = idx == releases.lastIndex)
        }
    }
}

@Composable
private fun ReleaseTimelineItem(release: ChangelogRelease, isLast: Boolean) {
    val dotColor = if (release.isLatest) EmeraldAccent else MaterialTheme.colorScheme.primary
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(
            modifier = Modifier.width(28.dp).fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(14.dp))
            Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(dotColor))
            if (!isLast) {
                Box(modifier = Modifier.width(2.dp).weight(1f).background(MaterialTheme.colorScheme.outlineVariant))
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, if (release.isLatest) dotColor.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.weight(1f).padding(bottom = 14.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "v${release.version}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = dotColor
                    )
                    if (release.isLatest) {
                        TagPill("LATEST", EmeraldAccent)
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = release.date,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(release.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    release.highlights.forEach { entry ->
                        val badgeColor = when (entry.kind) {
                            ChangeKind.ADDED -> EmeraldAccent
                            ChangeKind.IMPROVED -> MaterialTheme.colorScheme.primary
                            ChangeKind.FIXED -> AmberWarning
                            ChangeKind.CHANGED -> MaterialTheme.colorScheme.secondary
                        }
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TagPill(entry.kind.label, badgeColor)
                            Text(
                                text = entry.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
}
