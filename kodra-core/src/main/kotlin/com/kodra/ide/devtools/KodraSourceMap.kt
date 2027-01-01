package com.kodra.ide.devtools

import com.kodra.ide.compiler.CompilationSnapshot
import com.kodra.ide.compiler.ast.KodraProgram
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.lexer.KodraLexer
import com.kodra.ide.compiler.lexer.KodraSourceFormat
import com.kodra.ide.compiler.lang.KodraDecl
import com.kodra.ide.compiler.lang.KodraLangParser
import com.kodra.ide.compiler.parser.JsonNumber
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser

/**
 * Single mapping from a line in generated platform code (Kotlin / Swift)
 * back to the originating Kodra source file, line, column, and symbol.
 */
data class SourceMapEntry(
    val generatedFile: String,
    val generatedLine: Int,
    val sourceFile: String,
    val sourceLine: Int,
    val sourceColumn: Int = 1,
    val symbol: String
)

/**
 * Versioned, serializable source map connecting generated code to Kodra source locations.
 * Enables stack-trace symbolication and IR-level breakpoint resolution without reading generated Kotlin.
 */
data class KodraSourceMap(
    val mapVersion: String = "1.0",
    val entries: List<SourceMapEntry>
) {
    /**
     * Finds the closest mapped Kodra source location at or before [generatedLine] in [generatedFile].
     */
    fun lookupGeneratedLine(generatedFile: String, generatedLine: Int): SourceMapEntry? {
        val norm = generatedFile.replace('\\', '/')
        val fileName = norm.substringAfterLast('/')
        val candidates = entries.filter {
            val eNorm = it.generatedFile.replace('\\', '/')
            eNorm == norm || eNorm.endsWith("/$norm") || eNorm.substringAfterLast('/') == fileName
        }
        return candidates
            .filter { it.generatedLine <= generatedLine }
            .maxByOrNull { it.generatedLine }
            ?: candidates.minByOrNull { kotlin.math.abs(it.generatedLine - generatedLine) }
    }

    /**
     * Returns all mapped generated-code locations corresponding to a Kodra source file.
     */
    fun breakpointsForSource(sourceFile: String): List<SourceMapEntry> {
        val norm = sourceFile.replace('\\', '/')
        return entries.filter { it.sourceFile.replace('\\', '/') == norm }
            .sortedWith(compareBy({ it.sourceLine }, { it.generatedFile }, { it.generatedLine }))
    }

    /**
     * Translates any `File.kt:line` references in a stack trace or compiler message back to Kodra source coordinates.
     */
    fun symbolicateTrace(trace: String): String {
        val refRegex = Regex("""([A-Za-z0-9_./-]+\.(?:kt|swift)):(\d+)""")
        return refRegex.replace(trace) { match ->
            val genFile = match.groupValues[1]
            val genLine = match.groupValues[2].toIntOrNull() ?: return@replace match.value
            val hit = lookupGeneratedLine(genFile, genLine)
            if (hit != null) {
                "${match.value} [kodra: ${hit.sourceFile}:${hit.sourceLine}:${hit.sourceColumn} (${hit.symbol})]"
            } else match.value
        }
    }

    fun toJson(): String = buildString {
        appendLine("{")
        appendLine("  \"mapVersion\": \"${esc(mapVersion)}\",")
        appendLine("  \"mappings\": [")
        entries.forEachIndexed { i, e ->
            val comma = if (i < entries.lastIndex) "," else ""
            appendLine(
                """    {"generatedFile":"${esc(e.generatedFile)}","generatedLine":${e.generatedLine},"sourceFile":"${esc(e.sourceFile)}","sourceLine":${e.sourceLine},"sourceColumn":${e.sourceColumn},"symbol":"${esc(e.symbol)}"}$comma"""
            )
        }
        appendLine("  ]")
        append("}")
    }

    companion object {
        fun fromJson(json: String, diagnostics: DiagnosticBag = DiagnosticBag()): KodraSourceMap? {
            val root = JsonParser("sourcemap.json", json, diagnostics).parse() as? JsonObject ?: return null
            val version = root.string("mapVersion") ?: "1.0"
            val entries = root.arr("mappings")?.elements?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val genFile = o.string("generatedFile") ?: return@mapNotNull null
                val genLine = (o.get("generatedLine") as? JsonNumber)?.value?.toInt() ?: return@mapNotNull null
                val srcFile = o.string("sourceFile") ?: return@mapNotNull null
                val srcLine = (o.get("sourceLine") as? JsonNumber)?.value?.toInt() ?: return@mapNotNull null
                val srcCol = (o.get("sourceColumn") as? JsonNumber)?.value?.toInt() ?: 1
                val sym = o.string("symbol").orEmpty()
                SourceMapEntry(genFile, genLine, srcFile, srcLine, srcCol, sym)
            } ?: emptyList()
            return KodraSourceMap(version, entries)
        }

        private fun esc(s: String): String =
            s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
    }
}

/**
 * Builds [KodraSourceMap] instances from a project's original sources and generated Kotlin/Swift files.
 */
object KodraSourceMapBuilder {

    private data class SourceSymbol(
        val name: String,
        val file: String,
        val line: Int,
        val column: Int
    )

    fun build(
        sourceFiles: Map<String, String>,
        snapshot: CompilationSnapshot
    ): KodraSourceMap {
        val symbols = collectSourceSymbols(sourceFiles, snapshot.program)
        val entries = mutableListOf<SourceMapEntry>()
        val declRegex = Regex("""\b(?:fun|class|data class|enum class|object|val|var)\s+([A-Za-z_][A-Za-z0-9_]*)""")

        snapshot.generatedKotlinFiles.entries.sortedBy { it.key }.forEach { (genPath, content) ->
            val lines = content.lines()
            lines.forEachIndexed { idx, lineText ->
                val lineNo = idx + 1
                val match = declRegex.find(lineText) ?: return@forEachIndexed
                val rawName = match.groupValues[1]
                val normalized = rawName.removeSuffix("Screen").lowercase()
                val hit = symbols.firstOrNull { it.name.equals(rawName, ignoreCase = true) }
                    ?: symbols.firstOrNull { it.name.lowercase() == normalized }
                if (hit != null) {
                    entries.add(
                        SourceMapEntry(
                            generatedFile = genPath,
                            generatedLine = lineNo,
                            sourceFile = hit.file,
                            sourceLine = hit.line,
                            sourceColumn = hit.column,
                            symbol = hit.name
                        )
                    )
                }
            }
        }
        return KodraSourceMap(entries = entries)
    }

    private fun collectSourceSymbols(files: Map<String, String>, program: KodraProgram?): List<SourceSymbol> {
        val out = mutableListOf<SourceSymbol>()
        val diag = DiagnosticBag()
        files.entries.sortedBy { it.key }.forEach { (path, content) ->
            if (path.endsWith(".kod") && KodraSourceFormat.detect(content) == KodraSourceFormat.KODRA_LANG) {
                val tokens = KodraLexer(path, content, diag).tokenize()
                val ast = KodraLangParser(path, tokens, diag).parseFile()
                ast.declarations.forEach { d ->
                    when (d) {
                        is KodraDecl.ScreenDecl -> out.add(SourceSymbol(d.name, path, d.span.line, d.span.column))
                        is KodraDecl.FnDecl -> out.add(SourceSymbol(d.name, path, d.span.line, d.span.column))
                        is KodraDecl.StateDecl -> out.add(SourceSymbol(d.name, path, d.span.line, d.span.column))
                        is KodraDecl.VarDecl -> out.add(SourceSymbol(d.name, path, d.span.line, d.span.column))
                        is KodraDecl.StructDecl -> out.add(SourceSymbol(d.name, path, d.span.line, d.span.column))
                        is KodraDecl.ClassDecl -> out.add(SourceSymbol(d.name, path, d.span.line, d.span.column))
                        is KodraDecl.EnumDecl -> out.add(SourceSymbol(d.name, path, d.span.line, d.span.column))
                        is KodraDecl.ComponentDecl -> out.add(SourceSymbol(d.name, path, d.span.line, d.span.column))
                        else -> Unit
                    }
                }
            }
        }
        // Fallback spans from parsed AST if project uses JSON-schema `.kodra` / `kodra.json`.
        program?.screens?.forEach { s ->
            if (out.none { it.name.equals(s.id, ignoreCase = true) }) {
                out.add(SourceSymbol(s.id, s.span.file, s.span.line, s.span.column))
            }
        }
        program?.state?.forEach { st ->
            if (out.none { it.name.equals(st.name, ignoreCase = true) }) {
                out.add(SourceSymbol(st.name, st.span.file, st.span.line, st.span.column))
            }
        }
        program?.functions?.forEach { fn ->
            if (out.none { it.name.equals(fn.name, ignoreCase = true) }) {
                out.add(SourceSymbol(fn.name, fn.span.file, fn.span.line, fn.span.column))
            }
        }
        return out
    }
}
