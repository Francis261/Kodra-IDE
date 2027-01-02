package com.kodra.ide.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kodra.ide.compiler.diagnostics.Diagnostic
import com.kodra.ide.compiler.diagnostics.DiagnosticSeverity
import com.kodra.ide.language.KodraSpec
import com.kodra.ide.settings.IdeSettings
import com.kodra.ide.ui.theme.JetBrainsMonoFontFamily
import com.kodra.ide.ui.theme.LocalEditorSyntaxTheme

private class SyntaxVisualTransformation(
    private val highlighted: AnnotatedString
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val safe = if (highlighted.length == text.length) highlighted else text
        return TransformedText(safe, OffsetMapping.Identity)
    }
}

@Composable
fun KodraCodeEditorPane(
    fileName: String,
    content: String,
    diagnostics: List<Diagnostic>,
    settings: IdeSettings,
    screenIds: List<String>,
    stateNames: List<String>,
    functionNames: List<String>,
    jumpToLine: Int?,
    onJumpConsumed: () -> Unit,
    onContentChange: (String) -> Unit,
    onFormatRequest: () -> Unit,
    onApplyAllAutoFixes: () -> Unit = {},
    onAskAiToFix: (Diagnostic?) -> Unit = {},
    onOpenAiPanel: () -> Unit = {},
    searchVisible: Boolean,
    onCloseSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val syntaxTheme = LocalEditorSyntaxTheme.current
    val undoStack = remember(fileName) { UndoRedoStack() }

    var tfv by remember(fileName) { mutableStateOf(TextFieldValue(content)) }
    // Keep external updates (e.g., format or reload) synced
    LaunchedEffect(content) {
        if (content != tfv.text) {
            tfv = tfv.copy(text = content, selection = TextRange(tfv.selection.start.coerceIn(0, content.length)))
        }
    }

    var foldedMode by remember(fileName) { mutableStateOf(false) }
    var foldedLines by remember(fileName) { mutableStateOf<Set<Int>>(emptySet()) }
    var searchQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    var activeSearchIdx by remember { mutableIntStateOf(0) }
    var showGoToLineDialog by remember { mutableStateOf(false) }
    var showSymbolsDialog by remember { mutableStateOf(false) }
    var showSuggestionsManual by remember(fileName) { mutableStateOf(false) }
    var showFixBarExpanded by remember(fileName) { mutableStateOf(false) }

    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()

    val searchMatches = remember(tfv.text, searchQuery, matchCase, searchVisible) {
        if (searchVisible && searchQuery.isNotEmpty()) {
            SearchReplaceEngine.findAll(tfv.text, searchQuery, matchCase)
        } else emptyList()
    }
    val safeSearchIdx = if (searchMatches.isEmpty()) 0 else activeSearchIdx.coerceIn(0, searchMatches.lastIndex)

    val (cursorLine, cursorCol) = remember(tfv.text, tfv.selection) {
        SmartEditProcessor.lineAndColumn(tfv.text, tfv.selection.start)
    }

    LaunchedEffect(jumpToLine) {
        if (jumpToLine != null && jumpToLine > 0) {
            val offset = SmartEditProcessor.offsetForLine(tfv.text, jumpToLine)
            tfv = tfv.copy(selection = TextRange(offset))
            val approxPx = ((jumpToLine - 1) * settings.editorFontSizeSp * 3).coerceAtLeast(0)
            verticalScroll.animateScrollTo(approxPx)
            onJumpConsumed()
        }
    }

    val bracketMatch = remember(tfv.text, tfv.selection) {
        BracketMatcher.findMatch(tfv.text, tfv.selection.start)
    }

    val highlighted = remember(
        tfv.text, fileName, syntaxTheme, settings.syntaxHighlighting, diagnostics, bracketMatch, searchMatches, safeSearchIdx
    ) {
        KodraSyntaxHighlighter.highlight(
            text = tfv.text,
            fileName = fileName,
            theme = syntaxTheme,
            enabled = settings.syntaxHighlighting,
            diagnostics = diagnostics,
            bracketMatch = bracketMatch,
            searchMatches = searchMatches,
            activeSearchIndex = safeSearchIdx
        )
    }

    val lineCount = remember(tfv.text) { tfv.text.count { it == '\n' } + 1 }
    val lineDiags = remember(diagnostics) {
        diagnostics.groupBy { it.span.line }
    }
    val foldRegions = remember(tfv.text) {
        CodeFoldingEngine.detectRegions(tfv.text).associateBy { it.startLine }
    }

    val wordPrefix = remember(tfv.text, tfv.selection) {
        KodraCompletionEngine.completionPrefixAtCursor(tfv.text, tfv.selection.start)
    }
    val completions = remember(
        tfv.text, tfv.selection.start, wordPrefix, screenIds, stateNames, functionNames, fileName,
        settings.autoComplete, showSuggestionsManual
    ) {
        if (!settings.autoComplete && !showSuggestionsManual) emptyList()
        else KodraCompletionEngine.suggest(
            fileName = fileName,
            text = tfv.text,
            cursor = tfv.selection.start,
            prefix = wordPrefix,
            screenIds = screenIds,
            stateNames = stateNames,
            functionNames = functionNames,
            forceAll = showSuggestionsManual
        )
    }
    val availableFixes = remember(fileName, tfv.text, diagnostics) {
        buildList {
            addAll(KodraAutoFixEngine.fileHygieneFixes(fileName, tfv.text))
            diagnostics.forEach { d ->
                addAll(KodraAutoFixEngine.fixesForDiagnostic(d, tfv.text))
            }
        }.distinctBy { it.label }
    }

    fun applyTextUpdate(newValue: TextFieldValue, pushUndo: Boolean = true) {
        if (pushUndo && newValue.text != tfv.text) {
            undoStack.push(tfv.text, newValue.text)
        }
        tfv = newValue
        onContentChange(newValue.text)
    }

    fun insertToken(token: String, cursorBack: Int = 0) {
        val t = tfv.text
        val start = tfv.selection.min.coerceIn(0, t.length)
        val end = tfv.selection.max.coerceIn(0, t.length)
        val updated = t.replaceRange(start, end, token)
        val caret = (start + token.length - cursorBack).coerceIn(0, updated.length)
        applyTextUpdate(TextFieldValue(updated, TextRange(caret)))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(syntaxTheme.background)
    ) {
        // Collapsible Search & Replace bar
        AnimatedVisibility(visible = searchVisible) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it; activeSearchIdx = 0 },
                            placeholder = { Text("Find…", style = MaterialTheme.typography.bodySmall) },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp),
                            modifier = Modifier.weight(1f).testTag("editor_search_input")
                        )
                        Text(
                            text = if (searchMatches.isEmpty()) "0/0" else "${safeSearchIdx + 1}/${searchMatches.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        IconButton(
                            onClick = {
                                if (searchMatches.isNotEmpty()) {
                                    activeSearchIdx = (safeSearchIdx - 1 + searchMatches.size) % searchMatches.size
                                    tfv = tfv.copy(selection = TextRange(searchMatches[activeSearchIdx].start, searchMatches[activeSearchIdx].end))
                                }
                            }
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous match", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                if (searchMatches.isNotEmpty()) {
                                    activeSearchIdx = (safeSearchIdx + 1) % searchMatches.size
                                    tfv = tfv.copy(selection = TextRange(searchMatches[activeSearchIdx].start, searchMatches[activeSearchIdx].end))
                                }
                            }
                        ) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next match", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onCloseSearch) {
                            Icon(Icons.Default.Close, contentDescription = "Close search", modifier = Modifier.size(18.dp))
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = replaceQuery,
                            onValueChange = { replaceQuery = it },
                            placeholder = { Text("Replace with…", style = MaterialTheme.typography.bodySmall) },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { matchCase = !matchCase }
                        ) {
                            Text(
                                text = "Aa",
                                color = if (matchCase) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (matchCase) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                        TextButton(
                            onClick = {
                                val target = searchMatches.getOrNull(safeSearchIdx) ?: return@TextButton
                                val updated = SearchReplaceEngine.replaceOne(tfv.text, target, replaceQuery)
                                applyTextUpdate(TextFieldValue(updated, TextRange(target.start + replaceQuery.length)))
                            }
                        ) { Text("Rep") }
                        TextButton(
                            onClick = {
                                val (updated, _) = SearchReplaceEngine.replaceAll(tfv.text, searchQuery, replaceQuery, matchCase)
                                applyTextUpdate(TextFieldValue(updated, TextRange(tfv.selection.start.coerceIn(0, updated.length))))
                            }
                        ) { Text("All") }
                    }
                }
            }
        }

        // Main code surface + optional minimap on wide screens
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val showMinimapNow = settings.showMinimap && maxWidth >= 560.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (foldedMode) {
                    val (previewText, lineMap) = remember(tfv.text, foldedLines) {
                        CodeFoldingEngine.buildFoldedPreview(tfv.text, foldedLines)
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(verticalScroll)
                            .padding(vertical = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .background(syntaxTheme.gutterBg)
                                .padding(horizontal = 8.dp)
                        ) {
                            lineMap.forEach { origLine ->
                                val isFoldStart = foldRegions.containsKey(origLine - 1)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .height((settings.editorFontSizeSp * 1.5f).dp)
                                        .then(
                                            if (isFoldStart) Modifier.clickable {
                                                val key = origLine - 1
                                                foldedLines = if (key in foldedLines) foldedLines - key else foldedLines + key
                                            } else Modifier
                                        )
                                ) {
                                    Text(
                                        text = origLine.toString().padStart(3, ' '),
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = (settings.editorFontSizeSp - 1).coerceAtLeast(9).sp,
                                        color = syntaxTheme.lineNumber
                                    )
                                    Text(
                                        text = if (isFoldStart) (if ((origLine - 1) in foldedLines) "▸" else "▾") else " ",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(horizontalScroll)
                                .padding(horizontal = 10.dp)
                        ) {
                            previewText.lines().forEachIndexed { idx, line ->
                                val origLine = lineMap.getOrElse(idx) { idx + 1 }
                                val isFoldStart = foldRegions.containsKey(origLine - 1)
                                Text(
                                    text = line.ifEmpty { " " },
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = settings.editorFontSizeSp.sp,
                                    lineHeight = (settings.editorFontSizeSp * 1.5f).sp,
                                    color = if (line.contains("lines folded)")) MaterialTheme.colorScheme.primary else syntaxTheme.textDefault,
                                    modifier = Modifier.then(
                                        if (isFoldStart) Modifier.clickable {
                                            val key = origLine - 1
                                            foldedLines = if (key in foldedLines) foldedLines - key else foldedLines + key
                                        } else Modifier
                                    )
                                )
                            }
                        }
                    }
                } else {
                    // Active editable syntax-highlighted code editor
                    val codeLineHeight = (settings.editorFontSizeSp * 1.55f).sp
                    val scrollRowMod = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(verticalScroll)
                    Row(modifier = scrollRowMod) {
                        if (settings.showLineNumbers) {
                            Column(
                                modifier = Modifier
                                    .background(syntaxTheme.gutterBg)
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                for (ln in 1..lineCount) {
                                    val diagsAtLine = lineDiags[ln].orEmpty()
                                    val hasErr = diagsAtLine.any { it.severity == DiagnosticSeverity.ERROR }
                                    val hasWarn = diagsAtLine.any { it.severity == DiagnosticSeverity.WARNING }
                                    val isCurrent = ln == cursorLine
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.height(codeLineHeight.value.dp)
                                    ) {
                                        if (hasErr || hasWarn) {
                                            Box(
                                                modifier = Modifier
                                                    .size(5.dp)
                                                    .background(
                                                        if (hasErr) syntaxTheme.errorUnderline else syntaxTheme.warningUnderline,
                                                        RoundedCornerShape(99.dp)
                                                    )
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                        }
                                        Text(
                                            text = ln.toString(),
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = (settings.editorFontSizeSp - 1).coerceAtLeast(9).sp,
                                            lineHeight = codeLineHeight,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                            color = when {
                                                hasErr -> syntaxTheme.errorUnderline
                                                hasWarn -> syntaxTheme.warningUnderline
                                                isCurrent -> syntaxTheme.lineNumberActive
                                                else -> syntaxTheme.lineNumber
                                            }
                                        )
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.outlineVariant)
                            )
                        }

                        val editorBoxMod = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                            .then(if (!settings.wordWrap) Modifier.horizontalScroll(horizontalScroll) else Modifier)

                        Box(modifier = editorBoxMod) {
                            BasicTextField(
                                value = tfv,
                                onValueChange = { incoming ->
                                    val processed = SmartEditProcessor.processChange(
                                        old = tfv,
                                        new = incoming,
                                        autoIndent = settings.autoIndent,
                                        tabSize = settings.tabSize
                                    )
                                    applyTextUpdate(processed)
                                },
                                textStyle = TextStyle(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = settings.editorFontSizeSp.sp,
                                    lineHeight = codeLineHeight,
                                    color = syntaxTheme.textDefault
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                visualTransformation = SyntaxVisualTransformation(highlighted),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 360.dp)
                                    .testTag("kodra_code_editor_field")
                            )
                        }
                    }
                }

                // Minimap sidebar on wide screens (tablets & landscape)
                if (showMinimapNow) {
                    Box(
                        modifier = Modifier
                            .width(68.dp)
                            .fillMaxHeight()
                            .background(syntaxTheme.gutterBg)
                            .border(width = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                            .padding(4.dp)
                    ) {
                        val lines = remember(tfv.text) { tfv.text.lines() }
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val total = lines.size.coerceAtLeast(1)
                            val rowH = (size.height / total.coerceAtLeast(40)).coerceIn(2f, 5f)
                            lines.forEachIndexed { idx, line ->
                                val y = idx * rowH
                                if (y > size.height) return@forEachIndexed
                                val trimmed = line.trim()
                                if (trimmed.isNotEmpty()) {
                                    val lead = (line.length - trimmed.length).coerceAtMost(12) * 2.5f
                                    val w = (trimmed.length * 1.4f).coerceAtMost(size.width - lead)
                                    val color = when {
                                        lineDiags.containsKey(idx + 1) -> syntaxTheme.errorUnderline.copy(alpha = 0.85f)
                                        trimmed.startsWith("\"id\"") || trimmed.startsWith("\"type\"") -> syntaxTheme.key.copy(alpha = 0.65f)
                                        trimmed.startsWith("{") || trimmed.startsWith("}") -> syntaxTheme.keyword.copy(alpha = 0.45f)
                                        else -> syntaxTheme.textDefault.copy(alpha = 0.28f)
                                    }
                                    drawRect(
                                        color = color,
                                        topLeft = Offset(lead, y),
                                        size = Size(w.coerceAtLeast(4f), (rowH * 0.7f).coerceAtLeast(1.5f))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Live parameter signature hint for built-in calls (e.g. clamp(x, min, max))
        val activeSignatureHint = remember(tfv.text, tfv.selection.start) {
            findActiveBuiltinSignature(tfv.text, tfv.selection.start)
        }
        if (!foldedMode && activeSignatureHint != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "SIG",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = activeSignatureHint,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Expandable inline Auto-Fix bar
        AnimatedVisibility(visible = !foldedMode && settings.autoFixHints && showFixBarExpanded && (availableFixes.isNotEmpty() || diagnostics.isNotEmpty())) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (availableFixes.size > 1) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable {
                                        onApplyAllAutoFixes()
                                        showFixBarExpanded = false
                                    }
                                    .testTag("editor_fix_all_button")
                            ) {
                                Text(
                                    text = "Fix All (${availableFixes.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    items(availableFixes) { fix ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    val updated = fix.apply(tfv.text)
                                    if (updated != null && updated != tfv.text) {
                                        applyTextUpdate(
                                            TextFieldValue(
                                                updated,
                                                TextRange(tfv.selection.start.coerceIn(0, updated.length))
                                            )
                                        )
                                    }
                                }
                                .testTag("editor_autofix_item")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(13.dp))
                                Text(
                                    text = fix.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    onAskAiToFix(diagnostics.firstOrNull())
                                    showFixBarExpanded = false
                                }
                                .testTag("editor_ai_fix_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(13.dp))
                                Text("AI Fix", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Autocomplete suggestions strip
        if (!foldedMode && completions.isNotEmpty() && (wordPrefix.isNotEmpty() || showSuggestionsManual)) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(completions) { item ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable {
                                val replaceLen = if (wordPrefix.isNotEmpty() && tfv.selection.start >= wordPrefix.length) {
                                    wordPrefix.length
                                } else 0
                                val start = (tfv.selection.start - replaceLen).coerceIn(0, tfv.text.length)
                                val end = tfv.selection.start.coerceIn(start, tfv.text.length)
                                val updated = tfv.text.replaceRange(start, end, item.insertText)
                                val caret = (start + item.insertText.length - item.cursorBack).coerceIn(0, updated.length)
                                applyTextUpdate(TextFieldValue(updated, TextRange(caret)))
                                showSuggestionsManual = false
                            }
                            .testTag("editor_completion_item")
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = item.kind.tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = item.label,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (item.detail.isNotBlank()) {
                                Text(
                                    text = item.detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 9.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Developer quick-keys toolbar
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item {
                IconButton(
                    onClick = { undoStack.undo(tfv.text)?.let { applyTextUpdate(TextFieldValue(it, TextRange(it.length)), pushUndo = false) } },
                    enabled = undoStack.canUndo
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", modifier = Modifier.size(18.dp))
                }
            }
            item {
                IconButton(
                    onClick = { undoStack.redo(tfv.text)?.let { applyTextUpdate(TextFieldValue(it, TextRange(it.length)), pushUndo = false) } },
                    enabled = undoStack.canRedo
                ) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo", modifier = Modifier.size(18.dp))
                }
            }
            item {
                IconButton(
                    onClick = {
                        foldedMode = !foldedMode
                        if (foldedMode && foldedLines.isEmpty()) {
                            foldedLines = foldRegions.keys.drop(1).take(6).toSet()
                        }
                    }
                ) {
                    Icon(
                        if (foldedMode) Icons.Default.UnfoldMore else Icons.Default.UnfoldLess,
                        contentDescription = "Toggle code folding",
                        tint = if (foldedMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            val quickTokens = listOf("{" to "{}", "}" to "}", "[" to "[]", "]" to "]", "\"" to "\"\"", ":" to ": ", "," to ",", "TAB" to " ".repeat(settings.tabSize))
            items(quickTokens) { (label, insert) ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable {
                            val back = if (insert == "{}" || insert == "[]" || insert == "\"\"") 1 else 0
                            insertToken(insert, cursorBack = back)
                        }
                ) {
                    Text(
                        text = label,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            item {
                IconButton(
                    onClick = { showSuggestionsManual = !showSuggestionsManual },
                    modifier = Modifier.testTag("editor_suggest_toggle")
                ) {
                    Icon(
                        Icons.Default.Lightbulb,
                        contentDescription = "Toggle code suggestions",
                        tint = if (showSuggestionsManual) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (settings.autoFixHints && (availableFixes.isNotEmpty() || diagnostics.isNotEmpty())) {
                item {
                    Surface(
                        color = if (showFixBarExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { showFixBarExpanded = !showFixBarExpanded }
                            .testTag("editor_fix_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.AutoFixHigh,
                                contentDescription = "Show auto-fixes",
                                tint = if (showFixBarExpanded) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Fix (${availableFixes.size})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (showFixBarExpanded) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
            item {
                IconButton(
                    onClick = onOpenAiPanel,
                    modifier = Modifier.testTag("editor_open_ai_button")
                ) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = "Open AI Vibecode",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            item {
                TextButton(onClick = onFormatRequest) {
                    Text("Fmt", style = MaterialTheme.typography.labelMedium)
                }
            }
            item {
                TextButton(onClick = { showSymbolsDialog = true }) {
                    Text("Sym", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // Compact editor status bar (Ln/Col, File Type, Fold, Diagnostics)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(syntaxTheme.gutterBg)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Ln $cursorLine, Col $cursorCol",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { showGoToLineDialog = true }
                )
                Text(
                    text = fileName.substringAfterLast('.', "txt").uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (foldedMode) "FOLD VIEW" else "TAB:${settings.tabSize}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val errs = diagnostics.count { it.severity == DiagnosticSeverity.ERROR }
            val warns = diagnostics.count { it.severity == DiagnosticSeverity.WARNING }
            Text(
                text = "E:$errs  W:$warns",
                style = MaterialTheme.typography.labelSmall,
                color = if (errs > 0) syntaxTheme.errorUnderline else if (warns > 0) syntaxTheme.warningUnderline else MaterialTheme.colorScheme.tertiary
            )
        }
    }

    if (showGoToLineDialog) {
        var lineInput by remember { mutableStateOf(cursorLine.toString()) }
        AlertDialog(
            onDismissRequest = { showGoToLineDialog = false },
            title = { Text("Go to Line") },
            text = {
                OutlinedTextField(
                    value = lineInput,
                    onValueChange = { lineInput = it.filter { c -> c.isDigit() } },
                    label = { Text("Line number (1 - $lineCount)") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = lineInput.toIntOrNull()?.coerceIn(1, lineCount) ?: 1
                    val off = SmartEditProcessor.offsetForLine(tfv.text, target)
                    tfv = tfv.copy(selection = TextRange(off))
                    showGoToLineDialog = false
                }) { Text("Jump") }
            },
            dismissButton = {
                TextButton(onClick = { showGoToLineDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showSymbolsDialog) {
        val symbols = remember(fileName, tfv.text) { SymbolFinder.findSymbols(fileName, tfv.text) }
        AlertDialog(
            onDismissRequest = { showSymbolsDialog = false },
            title = { Text("Symbols in $fileName") },
            text = {
                if (symbols.isEmpty()) {
                    Text("No symbols indexed in this file.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                        items(symbols) { sym ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val off = SmartEditProcessor.offsetForLine(tfv.text, sym.line)
                                        tfv = tfv.copy(selection = TextRange(off))
                                        showSymbolsDialog = false
                                    }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Text(sym.kind, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    Text(sym.name, fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text(":${sym.line}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSymbolsDialog = false }) { Text("Close") }
            }
        )
    }
}

private fun findActiveBuiltinSignature(text: String, cursor: Int): String? {
    val safeCursor = cursor.coerceIn(0, text.length)
    val startBound = (safeCursor - 80).coerceAtLeast(0)
    var depth = 0
    for (i in safeCursor - 1 downTo startBound) {
        when (text[i]) {
            ')' -> depth++
            '(' -> {
                if (depth > 0) {
                    depth--
                } else {
                    var end = i
                    while (end > 0 && text[end - 1].isWhitespace()) end--
                    var start = end
                    while (start > 0 && (text[start - 1].isLetterOrDigit() || text[start - 1] == '_')) start--
                    if (start < end) {
                        val fnName = text.substring(start, end)
                        return KodraSpec.builtinSignatures[fnName]
                    }
                    return null
                }
            }
            '\n', ';', '{', '}' -> if (depth == 0) return null
        }
    }
    return null
}

