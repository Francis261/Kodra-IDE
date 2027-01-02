package com.kodra.ide.editor

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import com.kodra.ide.compiler.diagnostics.Diagnostic
import com.kodra.ide.compiler.diagnostics.DiagnosticSeverity
import com.kodra.ide.compiler.lexer.KodraLexer
import com.kodra.ide.compiler.lexer.KodraSourceFormat
import com.kodra.ide.compiler.lexer.KodraTokenKind
import com.kodra.ide.ui.theme.EditorSyntaxTheme

data class EditorSymbol(
    val name: String,
    val kind: String,
    val line: Int
)

data class FoldRegion(
    val startLine: Int, // 0-based
    val endLine: Int
)

data class BracketMatch(
    val openOffset: Int,
    val closeOffset: Int
)

data class SearchMatch(
    val start: Int,
    val end: Int
)

class UndoRedoStack(private val maxHistory: Int = 80) {
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun push(previous: String, next: String) {
        if (previous == next) return
        if (undoStack.lastOrNull() != previous) {
            undoStack.addLast(previous)
            while (undoStack.size > maxHistory) undoStack.removeFirst()
        }
        redoStack.clear()
    }

    fun undo(current: String): String? {
        if (undoStack.isEmpty()) return null
        val prev = undoStack.removeLast()
        redoStack.addLast(current)
        return prev
    }

    fun redo(current: String): String? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        undoStack.addLast(current)
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}

object BracketMatcher {
    private val OPEN_TO_CLOSE = mapOf('{' to '}', '[' to ']', '(' to ')')
    private val CLOSE_TO_OPEN = mapOf('}' to '{', ']' to '[', ')' to '(')

    fun findMatch(text: String, cursor: Int): BracketMatch? {
        if (text.isEmpty()) return null
        val indices = listOf(cursor - 1, cursor).filter { it in text.indices }
        for (idx in indices) {
            val ch = text[idx]
            val closeTarget = OPEN_TO_CLOSE[ch]
            if (closeTarget != null) {
                var depth = 0
                for (i in idx until text.length) {
                    if (text[i] == ch) depth++
                    else if (text[i] == closeTarget) {
                        depth--
                        if (depth == 0) return BracketMatch(idx, i)
                    }
                }
            }
            val openTarget = CLOSE_TO_OPEN[ch]
            if (openTarget != null) {
                var depth = 0
                for (i in idx downTo 0) {
                    if (text[i] == ch) depth++
                    else if (text[i] == openTarget) {
                        depth--
                        if (depth == 0) return BracketMatch(i, idx)
                    }
                }
            }
        }
        return null
    }
}

object CodeFoldingEngine {
    fun detectRegions(text: String): List<FoldRegion> {
        val lines = text.split('\n')
        val stack = ArrayDeque<Int>()
        val regions = mutableListOf<FoldRegion>()
        lines.forEachIndexed { idx, line ->
            var inString = false
            var prev = '\u0000'
            line.forEach { ch ->
                if (ch == '"' && prev != '\\') inString = !inString
                if (!inString) {
                    if (ch == '{' || ch == '[') stack.addLast(idx)
                    else if ((ch == '}' || ch == ']') && stack.isNotEmpty()) {
                        val start = stack.removeLast()
                        if (idx > start) {
                            regions.add(FoldRegion(start, idx))
                        }
                    }
                }
                prev = ch
            }
        }
        return regions.sortedBy { it.startLine }
    }

    /**
     * Produces a compact preview string with folded line regions collapsed.
     */
    fun buildFoldedPreview(text: String, foldedStartLines: Set<Int>): Pair<String, List<Int>> {
        val lines = text.split('\n')
        val regions = detectRegions(text).associateBy { it.startLine }
        val outLines = mutableListOf<String>()
        val lineMap = mutableListOf<Int>() // displayed -> original 1-based line
        var i = 0
        while (i < lines.size) {
            val region = regions[i]
            if (region != null && i in foldedStartLines) {
                val count = region.endLine - region.startLine
                outLines.add("${lines[i]}  … ($count lines folded)")
                lineMap.add(i + 1)
                i = region.endLine + 1
            } else {
                outLines.add(lines[i])
                lineMap.add(i + 1)
                i++
            }
        }
        return outLines.joinToString("\n") to lineMap
    }
}

object SymbolFinder {
    private val ID_REGEX = Regex(""""(id|name)"\s*:\s*"([^"]+)"""")
    private val TYPE_REGEX = Regex(""""type"\s*:\s*"([^"]+)"""")
    private val KT_DECL_REGEX = Regex("""\b(fun|class|object|interface|data class)\s+([A-Za-z_][A-Za-z0-9_]*)""")
    private val KOD_DECL_REGEX = Regex("""\b(fn|class|struct|interface|enum|screen|component|module|type)\s+([A-Za-z_][A-Za-z0-9_]*)""")
    private val KEY_REGEX = Regex("""^\s*"([^"]+)"\s*:\s*[\{\[]""")

    fun findSymbols(fileName: String, text: String): List<EditorSymbol> {
        val symbols = mutableListOf<EditorSymbol>()
        val lower = fileName.lowercase()
        val isKt = lower.endsWith(".kt") || lower.endsWith(".kts")
        val isTextKod = lower.endsWith(".kod") && KodraSourceFormat.detect(text) == KodraSourceFormat.KODRA_LANG
        text.lines().forEachIndexed { idx, line ->
            val ln = idx + 1
            when {
                isKt -> {
                    KT_DECL_REGEX.find(line)?.let { m ->
                        symbols.add(EditorSymbol(m.groupValues[2], m.groupValues[1].uppercase(), ln))
                    }
                }
                isTextKod -> {
                    KOD_DECL_REGEX.find(line)?.let { m ->
                        symbols.add(EditorSymbol(m.groupValues[2], m.groupValues[1].uppercase(), ln))
                    }
                }
                else -> {
                    ID_REGEX.find(line)?.let { m ->
                        symbols.add(EditorSymbol(m.groupValues[2], m.groupValues[1].uppercase(), ln))
                    }
                    KEY_REGEX.find(line)?.let { m ->
                        val k = m.groupValues[1]
                        if (symbols.none { it.line == ln && it.name == k }) {
                            symbols.add(EditorSymbol(k, "BLOCK", ln))
                        }
                    }
                    TYPE_REGEX.find(line)?.let { m ->
                        symbols.add(EditorSymbol(m.groupValues[1], "COMP", ln))
                    }
                }
            }
        }
        return symbols
    }
}

object SearchReplaceEngine {
    fun findAll(text: String, query: String, matchCase: Boolean): List<SearchMatch> {
        if (query.isEmpty()) return emptyList()
        val hay = if (matchCase) text else text.lowercase()
        val needle = if (matchCase) query else query.lowercase()
        val out = mutableListOf<SearchMatch>()
        var idx = 0
        while (idx <= hay.length - needle.length) {
            val found = hay.indexOf(needle, idx)
            if (found < 0) break
            out.add(SearchMatch(found, found + needle.length))
            idx = found + needle.length.coerceAtLeast(1)
        }
        return out
    }

    fun replaceOne(text: String, match: SearchMatch, replacement: String): String {
        if (match.start !in 0..text.length || match.end !in match.start..text.length) return text
        return text.replaceRange(match.start, match.end, replacement)
    }

    fun replaceAll(text: String, query: String, replacement: String, matchCase: Boolean): Pair<String, Int> {
        val matches = findAll(text, query, matchCase)
        if (matches.isEmpty()) return text to 0
        var result = text
        matches.asReversed().forEach { m ->
            result = result.replaceRange(m.start, m.end, replacement)
        }
        return result to matches.size
    }
}

object SmartEditProcessor {
    /**
     * Applies auto-indent on newline and auto-closing brackets/quotes when typing single characters.
     */
    fun processChange(
        old: TextFieldValue,
        new: TextFieldValue,
        autoIndent: Boolean,
        tabSize: Int
    ): TextFieldValue {
        val oldText = old.text
        val newText = new.text
        if (newText.length != oldText.length + 1) return new
        val insertPos = new.selection.start - 1
        if (insertPos !in newText.indices) return new
        val ch = newText[insertPos]

        // Auto-indent on Enter
        if (autoIndent && ch == '\n') {
            val lineStart = newText.lastIndexOf('\n', insertPos - 1) + 1
            val prevLine = newText.substring(lineStart, insertPos)
            val baseIndent = prevLine.takeWhile { it == ' ' || it == '\t' }
            val trimmed = prevLine.trimEnd()
            val extra = if (trimmed.endsWith("{") || trimmed.endsWith("[") || trimmed.endsWith("(")) {
                " ".repeat(tabSize)
            } else ""
            val indentStr = baseIndent + extra
            if (indentStr.isEmpty()) return new

            // If cursor sits right before closing bracket, expand into block
            val nextChar = newText.getOrNull(insertPos + 1)
            return if (extra.isNotEmpty() && (nextChar == '}' || nextChar == ']' || nextChar == ')')) {
                val block = "$indentStr\n$baseIndent"
                val updated = newText.substring(0, insertPos + 1) + block + newText.substring(insertPos + 1)
                new.copy(
                    text = updated,
                    selection = androidx.compose.ui.text.TextRange(insertPos + 1 + indentStr.length)
                )
            } else {
                val updated = newText.substring(0, insertPos + 1) + indentStr + newText.substring(insertPos + 1)
                new.copy(
                    text = updated,
                    selection = androidx.compose.ui.text.TextRange(insertPos + 1 + indentStr.length)
                )
            }
        }

        // Auto-close brackets & quotes
        val closing = when (ch) {
            '{' -> '}'
            '[' -> ']'
            '(' -> ')'
            '"' -> '"'
            else -> null
        }
        if (closing != null) {
            val nextChar = newText.getOrNull(insertPos + 1)
            // Skip auto-closing quote inside existing pair
            if (ch == '"' && nextChar == '"') {
                return new
            }
            if (nextChar == null || nextChar == '\n' || nextChar == ' ' || nextChar == ',' || nextChar == '}' || nextChar == ']' || nextChar == ')') {
                val updated = newText.substring(0, insertPos + 1) + closing + newText.substring(insertPos + 1)
                return new.copy(
                    text = updated,
                    selection = androidx.compose.ui.text.TextRange(insertPos + 1)
                )
            }
        }
        return new
    }

    fun wordBeforeCursor(text: String, cursor: Int): String {
        if (text.isEmpty() || cursor <= 0) return ""
        val end = cursor.coerceAtMost(text.length)
        var start = end
        while (start > 0 && (text[start - 1].isLetterOrDigit() || text[start - 1] == '_' || text[start - 1] == '$')) {
            start--
        }
        return text.substring(start, end)
    }

    fun lineAndColumn(text: String, cursor: Int): Pair<Int, Int> {
        val safe = cursor.coerceIn(0, text.length)
        val before = text.substring(0, safe)
        val line = before.count { it == '\n' } + 1
        val lastNl = before.lastIndexOf('\n')
        val col = if (lastNl < 0) safe + 1 else safe - lastNl
        return line to col
    }

    fun offsetForLine(text: String, targetLine: Int): Int {
        if (targetLine <= 1) return 0
        var line = 1
        text.forEachIndexed { idx, c ->
            if (c == '\n') {
                line++
                if (line == targetLine) return idx + 1
            }
        }
        return text.length
    }
}

object KodraSyntaxHighlighter {
    private val KT_KEYWORDS = setOf(
        "package", "import", "fun", "val", "var", "class", "data", "object", "interface",
        "enum", "sealed", "when", "if", "else", "return", "for", "while", "true", "false",
        "null", "private", "public", "override", "suspend", "is", "in", "as", "by", "this"
    )
    private val JSON_STRING_REGEX = Regex(""""(\\.|[^"\\])*"""")
    private val JSON_NUMBER_REGEX = Regex("""-?\b\d+(\.\d+)?([eE][+-]?\d+)?\b""")
    private val JSON_BOOL_REGEX = Regex("""\b(true|false|null)\b""")
    private val XML_TAG_REGEX = Regex("""</?[A-Za-z0-9_.:-]+|/?\s*>""")
    private val XML_ATTR_REGEX = Regex("""\b[A-Za-z0-9_.:-]+=""")
    private val WORD_REGEX = Regex("""\b[A-Za-z_][A-Za-z0-9_]*\b""")

    fun highlight(
        text: String,
        fileName: String,
        theme: EditorSyntaxTheme,
        enabled: Boolean,
        diagnostics: List<Diagnostic>,
        bracketMatch: BracketMatch?,
        searchMatches: List<SearchMatch>,
        activeSearchIndex: Int
    ): AnnotatedString = buildAnnotatedString {
        append(text)
        if (text.isEmpty()) return@buildAnnotatedString

        if (enabled) {
            val lower = fileName.lowercase()
            when {
                lower.endsWith(".kod") -> {
                    if (KodraSourceFormat.detect(text) == KodraSourceFormat.JSON_SCHEMA) {
                        highlightJson(text, theme)
                    } else {
                        highlightKodraLang(fileName, text, theme)
                    }
                }
                lower.endsWith(".kodra") || lower.endsWith(".kmod") || lower.endsWith(".klock") ||
                    lower.endsWith("kodra.lock") || lower.endsWith(".json") -> highlightJson(text, theme)
                lower.endsWith(".toml") -> highlightToml(text, theme)
                lower.endsWith(".kt") || lower.endsWith(".kts") -> highlightKotlin(text, theme)
                lower.endsWith(".xml") -> highlightXml(text, theme)
                lower.endsWith(".properties") -> highlightProperties(text, theme)
                else -> highlightJson(text, theme)
            }
        }

        // Diagnostic underlines & line tints
        if (diagnostics.isNotEmpty()) {
            val lineStarts = computeLineStarts(text)
            diagnostics.forEach { d ->
                val lineIdx = (d.span.line - 1).coerceIn(0, lineStarts.lastIndex)
                val start = lineStarts[lineIdx]
                val end = if (lineIdx + 1 < lineStarts.size) (lineStarts[lineIdx + 1] - 1).coerceAtLeast(start) else text.length
                if (end > start) {
                    val isErr = d.severity == DiagnosticSeverity.ERROR
                    addStyle(
                        SpanStyle(
                            background = if (isErr) theme.errorBg else theme.warningBg,
                            textDecoration = TextDecoration.Underline
                        ),
                        start,
                        end
                    )
                }
            }
        }

        // Search highlights
        searchMatches.forEachIndexed { idx, m ->
            if (m.start >= 0 && m.end <= text.length && m.end > m.start) {
                addStyle(
                    SpanStyle(
                        background = if (idx == activeSearchIndex) theme.bracketMatchBg else theme.searchMatchBg,
                        fontWeight = if (idx == activeSearchIndex) FontWeight.Bold else null
                    ),
                    m.start,
                    m.end
                )
            }
        }

        // Bracket pair match highlight
        bracketMatch?.let { bm ->
            if (bm.openOffset in text.indices) {
                addStyle(SpanStyle(background = theme.bracketMatchBg, fontWeight = FontWeight.Bold), bm.openOffset, bm.openOffset + 1)
            }
            if (bm.closeOffset in text.indices) {
                addStyle(SpanStyle(background = theme.bracketMatchBg, fontWeight = FontWeight.Bold), bm.closeOffset, bm.closeOffset + 1)
            }
        }
    }

    private fun AnnotatedString.Builder.highlightJson(text: String, theme: EditorSyntaxTheme) {
        JSON_NUMBER_REGEX.findAll(text).forEach {
            addStyle(SpanStyle(color = theme.number), it.range.first, it.range.last + 1)
        }
        JSON_BOOL_REGEX.findAll(text).forEach {
            addStyle(SpanStyle(color = theme.booleanNull, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
        }
        JSON_STRING_REGEX.findAll(text).forEach { match ->
            var look = match.range.last + 1
            while (look < text.length && (text[look] == ' ' || text[look] == '\t')) look++
            val isKey = look < text.length && text[look] == ':'
            addStyle(
                SpanStyle(color = if (isKey) theme.key else theme.string),
                match.range.first,
                match.range.last + 1
            )
        }
        // Highlight template expressions ${var}
        val interpRegex = Regex("""\$\{[^}]+\}""")
        interpRegex.findAll(text).forEach {
            addStyle(SpanStyle(color = theme.keyword, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
        }
    }

    private fun AnnotatedString.Builder.highlightKodraLang(fileName: String, text: String, theme: EditorSyntaxTheme) {
        // Comments first so keywords inside comments stay muted
        Regex("""//.*""").findAll(text).forEach {
            addStyle(SpanStyle(color = theme.comment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
        }
        Regex("""/\*[\s\S]*?\*/""").findAll(text).forEach {
            addStyle(SpanStyle(color = theme.comment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
        }
        val tokens = KodraLexer(fileName, text).tokenizeAll()
        tokens.forEach { tok ->
            val start = tok.span.offset
            val end = (start + tok.span.length).coerceAtMost(text.length)
            if (start < 0 || start >= text.length || end <= start) return@forEach
            val style = when (tok.kind) {
                KodraTokenKind.INT_LIT, KodraTokenKind.FLOAT_LIT -> SpanStyle(color = theme.number)
                KodraTokenKind.STRING_LIT, KodraTokenKind.STRING_START, KodraTokenKind.STRING_PART,
                KodraTokenKind.STRING_END, KodraTokenKind.CHAR_LIT -> SpanStyle(color = theme.string)
                KodraTokenKind.INTERP_START, KodraTokenKind.INTERP_END -> SpanStyle(color = theme.keyword, fontWeight = FontWeight.Bold)
                KodraTokenKind.TRUE, KodraTokenKind.FALSE, KodraTokenKind.NULL ->
                    SpanStyle(color = theme.booleanNull, fontWeight = FontWeight.Medium)
                KodraTokenKind.IDENT -> {
                    if (tok.lexeme.firstOrNull()?.isUpperCase() == true) SpanStyle(color = theme.typeName) else null
                }
                KodraTokenKind.LET, KodraTokenKind.CONST, KodraTokenKind.VAR, KodraTokenKind.FN,
                KodraTokenKind.CLASS, KodraTokenKind.STRUCT, KodraTokenKind.INTERFACE, KodraTokenKind.ENUM,
                KodraTokenKind.TYPE, KodraTokenKind.IMPORT, KodraTokenKind.EXPORT, KodraTokenKind.FROM,
                KodraTokenKind.AS, KodraTokenKind.MODULE, KodraTokenKind.PUB, KodraTokenKind.PRIVATE,
                KodraTokenKind.INTERNAL, KodraTokenKind.OVERRIDE, KodraTokenKind.EXTENDS, KodraTokenKind.IMPLEMENTS,
                KodraTokenKind.PLATFORM, KodraTokenKind.SCREEN, KodraTokenKind.STATE, KodraTokenKind.COMPONENT,
                KodraTokenKind.APP, KodraTokenKind.NAVIGATION, KodraTokenKind.START, KodraTokenKind.COMPUTED,
                KodraTokenKind.IF, KodraTokenKind.ELSE, KodraTokenKind.MATCH, KodraTokenKind.SWITCH,
                KodraTokenKind.CASE, KodraTokenKind.DEFAULT, KodraTokenKind.FOR, KodraTokenKind.IN,
                KodraTokenKind.WHILE, KodraTokenKind.REPEAT, KodraTokenKind.BREAK, KodraTokenKind.CONTINUE,
                KodraTokenKind.RETURN, KodraTokenKind.TRY, KodraTokenKind.CATCH, KodraTokenKind.FINALLY,
                KodraTokenKind.THROW, KodraTokenKind.ASYNC, KodraTokenKind.AWAIT, KodraTokenKind.THIS,
                KodraTokenKind.SUPER -> SpanStyle(color = theme.keyword, fontWeight = FontWeight.Medium)
                else -> null
            }
            if (style != null) addStyle(style, start, end)
        }
    }

    private fun AnnotatedString.Builder.highlightToml(text: String, theme: EditorSyntaxTheme) {
        Regex("""^\s*\[\[?[A-Za-z0-9_.-]+\]?\]""", RegexOption.MULTILINE).findAll(text).forEach {
            addStyle(SpanStyle(color = theme.typeName, fontWeight = FontWeight.Bold), it.range.first, it.range.last + 1)
        }
        Regex("""^\s*[A-Za-z0-9_.-]+(?=\s*=)""", RegexOption.MULTILINE).findAll(text).forEach {
            addStyle(SpanStyle(color = theme.key), it.range.first, it.range.last + 1)
        }
        JSON_NUMBER_REGEX.findAll(text).forEach {
            addStyle(SpanStyle(color = theme.number), it.range.first, it.range.last + 1)
        }
        Regex("""\b(true|false)\b""").findAll(text).forEach {
            addStyle(SpanStyle(color = theme.booleanNull, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
        }
        JSON_STRING_REGEX.findAll(text).forEach {
            addStyle(SpanStyle(color = theme.string), it.range.first, it.range.last + 1)
        }
        Regex("""#.*""").findAll(text).forEach {
            addStyle(SpanStyle(color = theme.comment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
        }
    }

    private fun AnnotatedString.Builder.highlightKotlin(text: String, theme: EditorSyntaxTheme) {
        WORD_REGEX.findAll(text).forEach { m ->
            val w = m.value
            when {
                w in KT_KEYWORDS -> addStyle(SpanStyle(color = theme.keyword, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
                w.first().isUpperCase() -> addStyle(SpanStyle(color = theme.typeName), m.range.first, m.range.last + 1)
            }
        }
        JSON_NUMBER_REGEX.findAll(text).forEach {
            addStyle(SpanStyle(color = theme.number), it.range.first, it.range.last + 1)
        }
        JSON_STRING_REGEX.findAll(text).forEach {
            addStyle(SpanStyle(color = theme.string), it.range.first, it.range.last + 1)
        }
        // Annotations
        Regex("""@[A-Za-z_][A-Za-z0-9_]*""").findAll(text).forEach {
            addStyle(SpanStyle(color = theme.number), it.range.first, it.range.last + 1)
        }
        // Line comments
        Regex("""//.*""").findAll(text).forEach {
            addStyle(SpanStyle(color = theme.comment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
        }
    }

    private fun AnnotatedString.Builder.highlightXml(text: String, theme: EditorSyntaxTheme) {
        XML_TAG_REGEX.findAll(text).forEach {
            addStyle(SpanStyle(color = theme.keyword), it.range.first, it.range.last + 1)
        }
        XML_ATTR_REGEX.findAll(text).forEach {
            addStyle(SpanStyle(color = theme.key), it.range.first, it.range.last)
        }
        JSON_STRING_REGEX.findAll(text).forEach {
            addStyle(SpanStyle(color = theme.string), it.range.first, it.range.last + 1)
        }
        Regex("""<!--[\s\S]*?-->""").findAll(text).forEach {
            addStyle(SpanStyle(color = theme.comment, fontStyle = FontStyle.Italic), it.range.first, it.range.last + 1)
        }
    }

    private fun AnnotatedString.Builder.highlightProperties(text: String, theme: EditorSyntaxTheme) {
        text.lines().fold(0) { offset, line ->
            val trimmed = line.trimStart()
            if (trimmed.startsWith("#")) {
                addStyle(SpanStyle(color = theme.comment, fontStyle = FontStyle.Italic), offset, offset + line.length)
            } else {
                val eq = line.indexOf('=')
                if (eq > 0) {
                    addStyle(SpanStyle(color = theme.key), offset, offset + eq)
                    addStyle(SpanStyle(color = theme.string), offset + eq + 1, offset + line.length)
                }
            }
            offset + line.length + 1
        }
    }

    private fun computeLineStarts(text: String): IntArray {
        val starts = mutableListOf(0)
        text.forEachIndexed { idx, c -> if (c == '\n') starts.add(idx + 1) }
        return starts.toIntArray()
    }
}
