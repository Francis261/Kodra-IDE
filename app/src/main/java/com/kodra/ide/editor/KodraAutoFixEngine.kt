package com.kodra.ide.editor

import com.kodra.ide.compiler.diagnostics.Diagnostic
import com.kodra.ide.compiler.lexer.KodraSourceFormat

data class AutoFixAction(
    val id: String,
    val code: String,
    val label: String,
    val description: String,
    val targetFile: String,
    val apply: (currentContent: String) -> String?
)

/**
 * Deterministic, in-place Auto-Fix engine for Kodra diagnostics and common syntax issues.
 * Every fix returns a transformed file string (never silently mutates disk), so callers
 * can route edits through the Undo/Redo stack and live compiler pipeline.
 */
object KodraAutoFixEngine {

    private val TRAILING_COMMA_REGEX = Regex(""",(\s*[\]}])""")
    private val UNQUOTED_JSON_KEY_REGEX = Regex("""(?m)^(\s*)([A-Za-z_][A-Za-z0-9_]*)(\s*:)""")
    private val IDENT_IN_QUOTES_REGEX = Regex("""'([A-Za-z_][A-Za-z0-9_]*)'""")

    fun fixesForDiagnostic(
        diag: Diagnostic,
        fileContent: String
    ): List<AutoFixAction> {
        val file = diag.span.file
        val isJsonLike = file.endsWith(".json", true) ||
            file.endsWith(".kodra", true) ||
            file.endsWith(".kmod", true) ||
            (file.endsWith(".kod", true) && KodraSourceFormat.detect(fileContent) == KodraSourceFormat.JSON_SCHEMA)

        val fixes = mutableListOf<AutoFixAction>()

        when (diag.code) {
            "KDR1001", "KDR1002", "KDR1003", "KDR1004" -> {
                if (isJsonLike && !fileContent.contains("\"kodra\"")) {
                    fixes.add(
                        AutoFixAction(
                            id = "add_kodra_header_${diag.code}",
                            code = diag.code,
                            label = "Add Kodra v1.4 header",
                            description = "Insert \"kodra\": { \"version\": \"1.4\" } at top of manifest",
                            targetFile = file,
                            apply = { src ->
                                val idx = src.indexOf('{')
                                if (idx < 0) null
                                else src.substring(0, idx + 1) + "\n  \"kodra\": { \"version\": \"1.4\" }," + src.substring(idx + 1)
                            }
                        )
                    )
                }
            }

            "KDR2045", "KDR2060", "KDR2051", "KDR2052", "KDR2053" -> {
                val varName = IDENT_IN_QUOTES_REGEX.find(diag.message)?.groupValues?.getOrNull(1)
                if (!varName.isNullOrBlank()) {
                    val inferredType = when {
                        diag.code == "KDR2053" || varName.startsWith("is") || varName.startsWith("show") || varName.startsWith("has") -> "boolean" to "false"
                        varName.contains("count", true) || varName.contains("score", true) || varName.contains("num", true) || varName.contains("index", true) -> "int" to "0"
                        varName.contains("list", true) || varName.contains("items", true) -> "array<string>" to "[]"
                        else -> "string" to "\"\""
                    }
                    fixes.add(
                        AutoFixAction(
                            id = "declare_state_$varName",
                            code = diag.code,
                            label = "Declare state '$varName' (${inferredType.first})",
                            description = "Adds missing state declaration for '$varName'",
                            targetFile = file,
                            apply = { src ->
                                if (isJsonLike) insertJsonStateSlot(src, varName, inferredType.first, inferredType.second)
                                else insertKodStateSlot(src, varName, inferredType.first, inferredType.second)
                            }
                        )
                    )
                }
            }

            "KDR2050" -> {
                val screenId = IDENT_IN_QUOTES_REGEX.find(diag.message)?.groupValues?.getOrNull(1) ?: "newScreen"
                fixes.add(
                    AutoFixAction(
                        id = "add_screen_$screenId",
                        code = diag.code,
                        label = "Create screen '$screenId'",
                        description = "Appends a starter screen definition for '$screenId'",
                        targetFile = file,
                        apply = { src ->
                            if (isJsonLike) insertJsonScreenStub(src, screenId)
                            else {
                                val titleName = screenId.replaceFirstChar { it.uppercase() }
                                "$src\n\nscreen $titleName {\n  Column {\n    Heading(\"$titleName\")\n    Text(\"New screen ready.\")\n  }\n}\n"
                            }
                        }
                    )
                )
            }

            "KDR3002" -> {
                // Non-nullable state slot initialized to null -> append '?'
                val targetLine = diag.span.line
                fixes.add(
                    AutoFixAction(
                        id = "make_nullable_$targetLine",
                        code = diag.code,
                        label = "Make type nullable (?)",
                        description = "Changes type annotation on line $targetLine to allow null",
                        targetFile = file,
                        apply = { src -> makeLineTypeNullable(src, targetLine) }
                    )
                )
            }

            "KDR3012" -> {
                val varName = IDENT_IN_QUOTES_REGEX.find(diag.message)?.groupValues?.getOrNull(1)
                if (!varName.isNullOrBlank() && isJsonLike) {
                    fixes.add(
                        AutoFixAction(
                            id = "fix_bool_binding_$varName",
                            code = diag.code,
                            label = "Declare boolean '$varName'",
                            description = "Sets '$varName' as boolean state for toggle/checkbox",
                            targetFile = file,
                            apply = { src -> insertJsonStateSlot(src, varName, "boolean", "false") }
                        )
                    )
                }
            }

            "KDR3013" -> {
                val varName = IDENT_IN_QUOTES_REGEX.find(diag.message)?.groupValues?.getOrNull(1)
                if (!varName.isNullOrBlank() && isJsonLike) {
                    fixes.add(
                        AutoFixAction(
                            id = "fix_num_binding_$varName",
                            code = diag.code,
                            label = "Declare number '$varName'",
                            description = "Sets '$varName' as numeric state for slider",
                            targetFile = file,
                            apply = { src -> insertJsonStateSlot(src, varName, "number", "50") }
                        )
                    )
                }
            }

            "KDR2070" -> {
                val lineNo = diag.span.line
                fixes.add(
                    AutoFixAction(
                        id = "remove_stray_loop_ctl_$lineNo",
                        code = diag.code,
                        label = "Remove stray break/continue",
                        description = "Removes loop-control statement outside loop at line $lineNo",
                        targetFile = file,
                        apply = { src -> removeLine(src, lineNo) }
                    )
                )
            }

            "KDR3040" -> {
                if (isJsonLike) {
                    val lineNo = diag.span.line
                    fixes.add(
                        AutoFixAction(
                            id = "add_args_array_$lineNo",
                            code = diag.code,
                            label = "Insert empty \"args\": []",
                            description = "Adds an args property near line $lineNo",
                            targetFile = file,
                            apply = { src ->
                                val lines = src.lines().toMutableList()
                                val idx = (lineNo - 1).coerceIn(0, lines.lastIndex)
                                val line = lines[idx]
                                if (!line.contains("\"args\"") && line.contains("\"call\"")) {
                                    lines[idx] = line.replace("\"call\"", "\"call\", \"args\": []")
                                    lines.joinToString("\n")
                                } else null
                            }
                        )
                    )
                }
            }
        }

        // General JSON syntax auto-fixers (trailing comma, unquoted keys, unbalanced braces)
        if (isJsonLike) {
            if (TRAILING_COMMA_REGEX.containsMatchIn(fileContent)) {
                fixes.add(
                    AutoFixAction(
                        id = "strip_trailing_commas_$file",
                        code = diag.code,
                        label = "Remove trailing commas",
                        description = "Removes invalid trailing commas before '}' or ']'",
                        targetFile = file,
                        apply = { src ->
                            val fixed = TRAILING_COMMA_REGEX.replace(src, "$1")
                            if (fixed != src) fixed else null
                        }
                    )
                )
            }
            if (UNQUOTED_JSON_KEY_REGEX.containsMatchIn(fileContent) && diag.code.startsWith("KDR1")) {
                fixes.add(
                    AutoFixAction(
                        id = "quote_json_keys_$file",
                        code = diag.code,
                        label = "Quote bare JSON keys",
                        description = "Wraps unquoted property names in double quotes",
                        targetFile = file,
                        apply = { src ->
                            val fixed = UNQUOTED_JSON_KEY_REGEX.replace(src, """$1"$2"$3""")
                            if (fixed != src) fixed else null
                        }
                    )
                )
            }
            val balance = computeBraceBalance(fileContent)
            if (balance.isNotEmpty() && diag.code.startsWith("KDR1")) {
                fixes.add(
                    AutoFixAction(
                        id = "balance_brackets_$file",
                        code = diag.code,
                        label = "Close missing brackets ($balance)",
                        description = "Appends missing closing delimiters at end of file",
                        targetFile = file,
                        apply = { src -> "$src$balance\n" }
                    )
                )
            }
        }

        return fixes.distinctBy { it.label }
    }

    /**
     * Collects all proactive syntax hygiene fixes for the currently open file even if
     * only parser errors or no semantic fixes exist.
     */
    fun fileHygieneFixes(fileName: String, content: String): List<AutoFixAction> {
        val isJsonLike = fileName.endsWith(".json", true) ||
            fileName.endsWith(".kodra", true) ||
            fileName.endsWith(".kmod", true) ||
            (fileName.endsWith(".kod", true) && KodraSourceFormat.detect(content) == KodraSourceFormat.JSON_SCHEMA)
        if (!isJsonLike) return emptyList()

        val out = mutableListOf<AutoFixAction>()
        if (TRAILING_COMMA_REGEX.containsMatchIn(content)) {
            out.add(
                AutoFixAction(
                    id = "hygiene_commas",
                    code = "SYNTAX",
                    label = "Remove trailing commas",
                    description = "Clean invalid trailing commas before '}' or ']'",
                    targetFile = fileName,
                    apply = { src -> TRAILING_COMMA_REGEX.replace(src, "$1").takeIf { it != src } }
                )
            )
        }
        val balance = computeBraceBalance(content)
        if (balance.isNotEmpty()) {
            out.add(
                AutoFixAction(
                    id = "hygiene_balance",
                    code = "SYNTAX",
                    label = "Auto-close $balance",
                    description = "Append missing closing brackets/braces",
                    targetFile = fileName,
                    apply = { src -> "$src$balance\n" }
                )
            )
        }
        return out
    }

    /**
     * Applies every safe auto-fix for a given file in sequence, returning updated text
     * and the number of applied fixes.
     */
    fun applyAllForFile(
        fileName: String,
        content: String,
        diagnostics: List<Diagnostic>
    ): Pair<String, Int> {
        var current = content
        var appliedCount = 0
        val seenIds = mutableSetOf<String>()

        fileHygieneFixes(fileName, current).forEach { fix ->
            if (seenIds.add(fix.id)) {
                val next = fix.apply(current)
                if (next != null && next != current) {
                    current = next
                    appliedCount++
                }
            }
        }

        diagnostics.filter { it.span.file == fileName }.forEach { diag ->
            val firstFix = fixesForDiagnostic(diag, current).firstOrNull()
            if (firstFix != null && seenIds.add(firstFix.id)) {
                val next = firstFix.apply(current)
                if (next != null && next != current) {
                    current = next
                    appliedCount++
                }
            }
        }
        return current to appliedCount
    }

    private fun insertJsonStateSlot(src: String, name: String, type: String, initial: String): String? {
        if (src.contains("\"$name\"")) return null
        val entry = "\"$name\": { \"type\": \"$type\", \"initial\": $initial }"
        val stateMatch = Regex(""""state"\s*:\s*\{""").find(src)
        return if (stateMatch != null) {
            val pos = stateMatch.range.last + 1
            val after = src.substring(pos).trimStart()
            val sep = if (after.startsWith("}")) "" else ","
            src.substring(0, pos) + "\n    $entry$sep" + src.substring(pos)
        } else {
            val rootBrace = src.indexOf('{')
            if (rootBrace < 0) null
            else src.substring(0, rootBrace + 1) + "\n  \"state\": {\n    $entry\n  }," + src.substring(rootBrace + 1)
        }
    }

    private fun insertKodStateSlot(src: String, name: String, type: String, initial: String): String? {
        if (Regex("""\bstate\s+$name\b""").containsMatchIn(src)) return null
        val decl = "state $name: $type = $initial\n"
        return decl + src
    }

    private fun insertJsonScreenStub(src: String, screenId: String): String? {
        if (Regex(""""id"\s*:\s*"${Regex.escape(screenId)}"""").containsMatchIn(src)) return null
        val title = screenId.replaceFirstChar { it.uppercase() }
        val stub = """{ "id": "$screenId", "title": "$title", "components": [{ "type": "heading", "value": "$title" }] }"""
        val screensMatch = Regex(""""screens"\s*:\s*\[""").find(src)
        return if (screensMatch != null) {
            val pos = screensMatch.range.last + 1
            val after = src.substring(pos).trimStart()
            val sep = if (after.startsWith("]")) "" else ","
            src.substring(0, pos) + "\n    $stub$sep" + src.substring(pos)
        } else {
            val rootClose = src.lastIndexOf('}')
            if (rootClose < 0) null
            else {
                val before = src.substring(0, rootClose).trimEnd()
                val comma = if (before.endsWith(",") || before.endsWith("{")) "" else ","
                "$before$comma\n  \"screens\": [\n    $stub\n  ]\n}\n"
            }
        }
    }

    private fun makeLineTypeNullable(src: String, lineNo: Int): String? {
        val lines = src.lines().toMutableList()
        val idx = (lineNo - 1).coerceIn(0, lines.lastIndex)
        val line = lines[idx]
        val typeRegex = Regex(""""type"\s*:\s*"([A-Za-z_][A-Za-z0-9_<>]*)(?<!\?)"""")
        val match = typeRegex.find(line)
        val updated = if (match != null) {
            line.replaceRange(match.range, match.value.dropLast(1) + "?\"")
        } else {
            val kodTypeRegex = Regex("""(:\s*)([A-Za-z_][A-Za-z0-9_<>]*)(?<!\?)(\s*=)""")
            kodTypeRegex.replaceFirst(line, "$1$2?$3")
        }
        return if (updated != line) {
            lines[idx] = updated
            lines.joinToString("\n")
        } else null
    }

    private fun removeLine(src: String, lineNo: Int): String? {
        val lines = src.lines().toMutableList()
        val idx = lineNo - 1
        if (idx !in lines.indices) return null
        lines.removeAt(idx)
        return lines.joinToString("\n")
    }

    private fun computeBraceBalance(src: String): String {
        val stack = ArrayDeque<Char>()
        var inString = false
        var escape = false
        for (c in src) {
            if (escape) { escape = false; continue }
            if (c == '\\' && inString) { escape = true; continue }
            if (c == '"') { inString = !inString; continue }
            if (inString) continue
            when (c) {
                '{' -> stack.addLast('}')
                '[' -> stack.addLast(']')
                '}', ']' -> if (stack.lastOrNull() == c) stack.removeLast()
            }
        }
        val sb = StringBuilder()
        if (inString) sb.append('"')
        while (stack.isNotEmpty()) sb.append(stack.removeLast())
        return sb.toString()
    }
}
