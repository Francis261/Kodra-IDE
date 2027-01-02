package com.kodra.ide.editor

import com.kodra.ide.compiler.lexer.KodraSourceFormat
import com.kodra.ide.language.KodraSpec
import com.kodra.ide.stdlib.KodraStdLibCatalog

enum class SuggestionKind(val tag: String) {
    KEYWORD("KW"),
    WIDGET("UI"),
    ACTION("ACT"),
    FUNCTION("FN"),
    STATE("VAR"),
    SCREEN("SCR"),
    STDLIB("STD"),
    PROPERTY("PROP"),
    TYPE("TYPE"),
    OP("OP")
}

data class CodeSuggestion(
    val label: String,
    val insertText: String,
    val kind: SuggestionKind,
    val detail: String,
    val cursorBack: Int = 0
)

/**
 * Context-aware autocomplete engine for all Kodra file formats:
 * - Text `.kod` language (keywords, UI widgets, `std.*` modules, project symbols, snippets)
 * - JSON schema `.kod` / `.kodra` / `.json` (widgets, actions, properties, structured `op` AST nodes, built-ins)
 * - Module/lock manifests `.kmod` / `.klock`
 * - Kotlin `.kt` / `.kts`
 */
object KodraCompletionEngine {

    private val KOD_LANG_SNIPPETS: List<CodeSuggestion> = listOf(
        CodeSuggestion("app", "app MyApp {\n  start Home\n  navigation {\n    screen Home(label = \"Home\", icon = \"home\")\n  }\n}", SuggestionKind.KEYWORD, "Declare app entry & navigation"),
        CodeSuggestion("screen", "screen Home {\n  column(padding = 16, spacing = 12) {\n    heading(value = \"Title\")\n  }\n}", SuggestionKind.KEYWORD, "Declare a native UI screen", cursorBack = 14),
        CodeSuggestion("fun", "fun name() {\n  \n}", SuggestionKind.KEYWORD, "Declare a function", cursorBack = 3),
        CodeSuggestion("fn", "fn name() {\n  \n}", SuggestionKind.KEYWORD, "Declare a function", cursorBack = 3),
        CodeSuggestion("pub fun", "pub fun name(x: Int): Int {\n  return x\n}", SuggestionKind.KEYWORD, "Declare a public typed function"),
        CodeSuggestion("async fun", "async fun fetchData() {\n  \n}", SuggestionKind.KEYWORD, "Declare an async function", cursorBack = 3),
        CodeSuggestion("state", "state count: Int = 0", SuggestionKind.KEYWORD, "Declare reactive app/screen state"),
        CodeSuggestion("computed", "computed total = price * qty", SuggestionKind.KEYWORD, "Declare derived reactive value"),
        CodeSuggestion("let", "let value = ", SuggestionKind.KEYWORD, "Immutable local variable"),
        CodeSuggestion("var", "var value = ", SuggestionKind.KEYWORD, "Mutable local variable"),
        CodeSuggestion("const", "const NAME = ", SuggestionKind.KEYWORD, "Compile-time constant"),
        CodeSuggestion("class", "class User {\n  var name: String\n  init(name: String) {\n    this.name = name\n  }\n}", SuggestionKind.KEYWORD, "Declare a class with init"),
        CodeSuggestion("struct", "struct Model {\n  id: String\n}", SuggestionKind.KEYWORD, "Declare a typed data struct"),
        CodeSuggestion("enum", "enum Status {\n  IDLE,\n  DONE\n}", SuggestionKind.KEYWORD, "Declare a typed enum"),
        CodeSuggestion("interface", "interface Service {\n  fun run()\n}", SuggestionKind.KEYWORD, "Declare an interface contract"),
        CodeSuggestion("import", "import \"./logic\"", SuggestionKind.KEYWORD, "Import a Kodra module or dotted path"),
        CodeSuggestion("export", "export ", SuggestionKind.KEYWORD, "Export a declaration"),
        CodeSuggestion("if", "if cond {\n  \n}", SuggestionKind.KEYWORD, "Conditional branch", cursorBack = 3),
        CodeSuggestion("else", "else {\n  \n}", SuggestionKind.KEYWORD, "Fallback branch", cursorBack = 3),
        CodeSuggestion("when", "when value {\n  else -> {}\n}", SuggestionKind.KEYWORD, "Pattern match expression"),
        CodeSuggestion("match", "match (value) {\n  _ -> {}\n}", SuggestionKind.KEYWORD, "Pattern match expression"),
        CodeSuggestion("for", "for item in items {\n  \n}", SuggestionKind.KEYWORD, "Loop over collection", cursorBack = 3),
        CodeSuggestion("while", "while cond {\n  \n}", SuggestionKind.KEYWORD, "Conditional loop", cursorBack = 3),
        CodeSuggestion("repeat", "repeat (5) {\n  \n}", SuggestionKind.KEYWORD, "Bounded repeat loop", cursorBack = 3),
        CodeSuggestion("try", "try {\n  \n} catch err {\n  \n}", SuggestionKind.KEYWORD, "Structured error handling"),
        CodeSuggestion("return", "return ", SuggestionKind.KEYWORD, "Return value from function"),
        CodeSuggestion("await", "await ", SuggestionKind.KEYWORD, "Await async expression"),
        CodeSuggestion("column", "column(padding = 16, spacing = 12) {\n  \n}", SuggestionKind.WIDGET, "Vertical layout container", cursorBack = 3),
        CodeSuggestion("row", "row(spacing = 10) {\n  \n}", SuggestionKind.WIDGET, "Horizontal layout container", cursorBack = 3),
        CodeSuggestion("card", "card(padding = 16, spacing = 8) {\n  \n}", SuggestionKind.WIDGET, "Elevated M3 card container", cursorBack = 3),
        CodeSuggestion("heading", "heading(value = \"\")", SuggestionKind.WIDGET, "Section title text", cursorBack = 2),
        CodeSuggestion("text", "text(value = \"\")", SuggestionKind.WIDGET, "Body text / interpolation", cursorBack = 2),
        CodeSuggestion("button", "button(\"Action\", variant = \"primary\") {\n  \n}", SuggestionKind.WIDGET, "Interactive button + click block", cursorBack = 3),
        CodeSuggestion("input", "input(placeholder = \"\", binding = value)", SuggestionKind.WIDGET, "Text input field"),
        CodeSuggestion("toggle", "toggle(text = \"\", binding = flag)", SuggestionKind.WIDGET, "Boolean switch control"),
        CodeSuggestion("progress", "progress(value = pct)", SuggestionKind.WIDGET, "Progress bar"),
        CodeSuggestion("slider", "slider(min = 0.0, max = 100.0, binding = value)", SuggestionKind.WIDGET, "Numeric range slider"),
        CodeSuggestion("badge", "badge(value = \"\", variant = \"info\")", SuggestionKind.WIDGET, "Status pill badge"),
        CodeSuggestion("test_fn", "fun test_case() {\n  assertEq(1, 1)\n}", SuggestionKind.FUNCTION, "Unit test for `kodra test`")
    )

    private val KOD_UI_WIDGETS: List<CodeSuggestion> = listOf(
        CodeSuggestion("Column", "Column {\n  \n}", SuggestionKind.WIDGET, "Vertical layout container", cursorBack = 3),
        CodeSuggestion("Row", "Row {\n  \n}", SuggestionKind.WIDGET, "Horizontal layout container", cursorBack = 3),
        CodeSuggestion("Card", "Card {\n  \n}", SuggestionKind.WIDGET, "Elevated M3 card container", cursorBack = 3),
        CodeSuggestion("Grid", "Grid {\n  \n}", SuggestionKind.WIDGET, "Multi-column adaptive grid", cursorBack = 3),
        CodeSuggestion("Heading", "Heading(\"\")", SuggestionKind.WIDGET, "Section title text", cursorBack = 2),
        CodeSuggestion("Text", "Text(\"\")", SuggestionKind.WIDGET, "Body text / interpolation", cursorBack = 2),
        CodeSuggestion("Button", "Button(\"\") {\n  \n}", SuggestionKind.WIDGET, "Interactive button + click block", cursorBack = 10),
        CodeSuggestion("Input", "Input(\"\")", SuggestionKind.WIDGET, "Text input field", cursorBack = 2),
        CodeSuggestion("Toggle", "Toggle(\"\")", SuggestionKind.WIDGET, "Boolean switch control", cursorBack = 2),
        CodeSuggestion("Checkbox", "Checkbox(\"\")", SuggestionKind.WIDGET, "Boolean checkbox", cursorBack = 2),
        CodeSuggestion("Slider", "Slider(0, 100)", SuggestionKind.WIDGET, "Numeric range slider"),
        CodeSuggestion("Dropdown", "Dropdown(\"\")", SuggestionKind.WIDGET, "Option dropdown menu", cursorBack = 2),
        CodeSuggestion("List", "List {\n  \n}", SuggestionKind.WIDGET, "Scrollable list", cursorBack = 3),
        CodeSuggestion("Chip", "Chip(\"\")", SuggestionKind.WIDGET, "M3 filter/assist chip", cursorBack = 2),
        CodeSuggestion("Badge", "Badge(\"\")", SuggestionKind.WIDGET, "Compact status pill", cursorBack = 2),
        CodeSuggestion("Progress", "Progress(50)", SuggestionKind.WIDGET, "Linear progress indicator"),
        CodeSuggestion("Snackbar", "Snackbar(\"\")", SuggestionKind.WIDGET, "Feedback banner", cursorBack = 2),
        CodeSuggestion("Modal", "Modal {\n  \n}", SuggestionKind.WIDGET, "Overlay modal dialog", cursorBack = 3),
        CodeSuggestion("BottomSheet", "BottomSheet {\n  \n}", SuggestionKind.WIDGET, "Bottom sheet container", cursorBack = 3),
        CodeSuggestion("FAB", "FAB(\"\") {\n  \n}", SuggestionKind.WIDGET, "Floating action button", cursorBack = 10),
        CodeSuggestion("Image", "Image(\"\")", SuggestionKind.WIDGET, "Remote or asset image", cursorBack = 2),
        CodeSuggestion("Divider", "Divider()", SuggestionKind.WIDGET, "Horizontal separator"),
        CodeSuggestion("Spacer", "Spacer(16)", SuggestionKind.WIDGET, "Vertical spacing (dp)")
    )

    private val STRUCTURED_OPS: List<CodeSuggestion> = listOf(
        "const", "var", "add", "sub", "mul", "div", "mod",
        "eq", "neq", "gt", "gte", "lt", "lte", "and", "or",
        "not", "neg", "if", "call", "member", "index", "object"
    ).map { op ->
        val insert = when (op) {
            "const" -> """{ "op": "const", "value": 0 }"""
            "var" -> """{ "op": "var", "name": "" }"""
            "if" -> """{ "op": "if", "condition": {}, "then": {}, "else": {} }"""
            "call" -> """{ "op": "call", "name": "", "args": [] }"""
            "not", "neg" -> """{ "op": "$op", "operand": {} }"""
            "member" -> """{ "op": "member", "target": {}, "field": "" }"""
            "index" -> """{ "op": "index", "target": {}, "index": 0 }"""
            "object" -> """{ "op": "object", "entries": {} }"""
            else -> """{ "op": "$op", "left": {}, "right": {} }"""
        }
        CodeSuggestion("op:$op", insert, SuggestionKind.OP, "Structured JSON expression node ($op)")
    }

    private val KMOD_PROPS = listOf(
        "formatVersion", "name", "version", "entry", "exports", "platforms", "dependencies"
    ).map { CodeSuggestion(it, "\"$it\": ", SuggestionKind.PROPERTY, "Module manifest property") }

    private val KT_KEYWORDS = listOf(
        "fun", "val", "var", "class", "data class", "object", "interface", "enum class",
        "sealed interface", "when", "if", "else", "return", "suspend", "override", "private", "remember"
    ).map { CodeSuggestion(it, "$it ", SuggestionKind.KEYWORD, "Kotlin keyword") }

    fun suggest(
        fileName: String,
        text: String,
        cursor: Int,
        prefix: String,
        screenIds: List<String>,
        stateNames: List<String>,
        functionNames: List<String>,
        forceAll: Boolean = false
    ): List<CodeSuggestion> {
        val q = prefix.trim().lowercase()
        if (!forceAll && q.isEmpty()) return emptyList()

        val lowerName = fileName.lowercase()
        val isJsonKod = lowerName.endsWith(".kod") &&
            KodraSourceFormat.detect(text) == KodraSourceFormat.JSON_SCHEMA
        val isTextKod = lowerName.endsWith(".kod") && !isJsonKod
        val isJson = lowerName.endsWith(".json") || lowerName.endsWith(".kodra") || isJsonKod
        val isKmod = lowerName.endsWith(".kmod") || lowerName.endsWith(".klock") || lowerName.endsWith("kodra.lock")
        val isKt = lowerName.endsWith(".kt") || lowerName.endsWith(".kts")

        val localSymbols = rememberLocalSymbols(fileName, text)
        val stdLibSuggestions = buildStdLibSuggestions(text, cursor, prefix)

        val candidates: List<CodeSuggestion> = when {
            isTextKod -> buildList {
                addAll(stdLibSuggestions)
                addAll(KOD_LANG_SNIPPETS)
                addAll(KOD_UI_WIDGETS)
                KodraSpec.builtinFunctions.forEach { (fn, desc) ->
                    val sig = KodraSpec.builtinSignatures[fn] ?: "$fn()"
                    add(CodeSuggestion("$fn()", "$fn()", SuggestionKind.FUNCTION, "$sig — $desc", cursorBack = 1))
                }
                listOf("assertEq", "assertTrue", "assertFalse", "assertNull", "assertNotNull", "fail").forEach { a ->
                    add(CodeSuggestion("$a()", "$a()", SuggestionKind.FUNCTION, "std.testing assertion", cursorBack = 1))
                }
                KodraSpec.validTypes.forEach { t ->
                    add(CodeSuggestion(t, t, SuggestionKind.TYPE, "Kodra static type"))
                }
                stateNames.forEach { s ->
                    add(CodeSuggestion(s, s, SuggestionKind.STATE, "Project state variable"))
                }
                screenIds.forEach { s ->
                    add(CodeSuggestion(s, s, SuggestionKind.SCREEN, "Project screen"))
                }
                functionNames.forEach { f ->
                    add(CodeSuggestion("$f()", "$f()", SuggestionKind.FUNCTION, "Project function", cursorBack = 1))
                }
                localSymbols.forEach { sym ->
                    add(CodeSuggestion(sym.name, sym.name, SuggestionKind.STATE, "${sym.kind} in $fileName:${sym.line}"))
                }
            }
            isJson -> buildList {
                KodraSpec.buildCompletions(
                    prefix = "",
                    screenIds = screenIds,
                    stateNames = stateNames,
                    functionNames = functionNames
                ).forEach { item ->
                    val kind = when (item.kind) {
                        KodraSpec.CompletionKind.COMPONENT -> SuggestionKind.WIDGET
                        KodraSpec.CompletionKind.PROPERTY -> SuggestionKind.PROPERTY
                        KodraSpec.CompletionKind.ACTION -> SuggestionKind.ACTION
                        KodraSpec.CompletionKind.TYPE -> SuggestionKind.TYPE
                        KodraSpec.CompletionKind.SCREEN -> SuggestionKind.SCREEN
                        KodraSpec.CompletionKind.STATE -> SuggestionKind.STATE
                        KodraSpec.CompletionKind.FUNCTION -> SuggestionKind.FUNCTION
                        KodraSpec.CompletionKind.KEYWORD -> SuggestionKind.KEYWORD
                    }
                    add(CodeSuggestion(item.label, item.insertText, kind, item.detail))
                }
                addAll(STRUCTURED_OPS)
                KodraStdLibCatalog.modules.forEach { m ->
                    add(CodeSuggestion(m.id, "\"${m.id}\"", SuggestionKind.STDLIB, m.description))
                }
            }
            isKmod -> KMOD_PROPS + KodraStdLibCatalog.modules.map { m ->
                CodeSuggestion(m.id, "\"${m.id}\"", SuggestionKind.STDLIB, m.description)
            }
            isKt -> KT_KEYWORDS + localSymbols.map { sym ->
                CodeSuggestion(sym.name, sym.name, SuggestionKind.FUNCTION, "${sym.kind} line ${sym.line}")
            }
            else -> emptyList()
        }

        val deduped = candidates.distinctBy { "${it.kind}:${it.label}" }
        if (q.isEmpty()) return deduped.take(24)

        return deduped
            .filter {
                it.label.lowercase().contains(q) ||
                    (q.startsWith("std") && it.kind == SuggestionKind.STDLIB) ||
                    (q.startsWith("op") && it.kind == SuggestionKind.OP)
            }
            .sortedBy { s ->
                val l = s.label.lowercase()
                when {
                    l == q -> 0
                    l.startsWith(q) -> 1
                    else -> 2
                }
            }
            .take(24)
    }

    private fun buildStdLibSuggestions(text: String, cursor: Int, prefix: String): List<CodeSuggestion> {
        val safeCursor = cursor.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', (safeCursor - 1).coerceAtLeast(0)) + 1
        val lineBefore = text.substring(lineStart, safeCursor)
        val out = mutableListOf<CodeSuggestion>()

        // If typing `std.<module>.` show exported functions for that module
        val memberMatch = Regex("""(std\.[a-z]+)\.\w*$""").find(lineBefore)
        if (memberMatch != null) {
            val modId = memberMatch.groupValues[1]
            val mod = KodraStdLibCatalog.find(modId)
            mod?.exports?.forEach { exp ->
                out.add(CodeSuggestion(exp, "$exp()", SuggestionKind.STDLIB, "$modId.$exp", cursorBack = 1))
            }
            return out
        }

        if (lineBefore.contains("import") || prefix.startsWith("std", ignoreCase = true) || lineBefore.endsWith("std.")) {
            KodraStdLibCatalog.modules.forEach { m ->
                out.add(CodeSuggestion(m.id, m.id, SuggestionKind.STDLIB, m.description))
            }
        }
        return out
    }

    private fun rememberLocalSymbols(fileName: String, text: String): List<EditorSymbol> =
        if (text.length <= 40_000) SymbolFinder.findSymbols(fileName, text) else emptyList()

    /**
     * Also checks dotted tokens (like `std.cry` or `std.crypto.sha`) before cursor.
     */
    fun completionPrefixAtCursor(text: String, cursor: Int): String {
        if (text.isEmpty() || cursor <= 0) return ""
        val end = cursor.coerceAtMost(text.length)
        var start = end
        while (start > 0) {
            val c = text[start - 1]
            if (c.isLetterOrDigit() || c == '_' || c == '$' || c == ':') {
                start--
            } else {
                break
            }
        }
        return text.substring(start, end)
    }
}
