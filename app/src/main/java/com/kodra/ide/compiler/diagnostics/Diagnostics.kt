package com.kodra.ide.compiler.diagnostics

/**
 * Exact source span within a Kodra or JSON file (1-based lines and columns).
 * Pure Kotlin — safe for JVM/desktop compiler reuse.
 */
data class SourceSpan(
    val file: String,
    val line: Int,
    val column: Int,
    val endLine: Int = line,
    val endColumn: Int = column,
    val offset: Int = 0,
    val length: Int = 1
) {
    fun format(): String = "$file:$line:$column"

    companion object {
        fun unknown(file: String = "<project>"): SourceSpan =
            SourceSpan(file = file, line = 1, column = 1)
    }
}

enum class DiagnosticSeverity {
    ERROR,
    WARNING,
    INFO
}

enum class CompilerStage(val label: String) {
    LEXER("Lexer"),
    PARSER("Parser"),
    AST("AST"),
    SEMANTIC("Semantic"),
    TYPE_CHECK("TypeCheck"),
    IR("IR"),
    OPTIMIZER("Optimizer"),
    CODEGEN("Codegen"),
    BUILD("Build")
}

data class Diagnostic(
    val code: String,
    val severity: DiagnosticSeverity,
    val stage: CompilerStage,
    val message: String,
    val span: SourceSpan,
    val hint: String? = null
) {
    fun formatLine(): String {
        val sev = severity.name.lowercase()
        val base = "[${stage.label}] $sev $code at ${span.format()}: $message"
        return if (hint != null) "$base (hint: $hint)" else base
    }
}

class DiagnosticBag {
    private val items = mutableListOf<Diagnostic>()

    val all: List<Diagnostic> get() = items.toList()
    val errors: List<Diagnostic> get() = items.filter { it.severity == DiagnosticSeverity.ERROR }
    val warnings: List<Diagnostic> get() = items.filter { it.severity == DiagnosticSeverity.WARNING }
    val hasErrors: Boolean get() = items.any { it.severity == DiagnosticSeverity.ERROR }

    fun error(
        code: String,
        stage: CompilerStage,
        message: String,
        span: SourceSpan,
        hint: String? = null
    ) {
        items.add(Diagnostic(code, DiagnosticSeverity.ERROR, stage, message, span, hint))
    }

    fun warning(
        code: String,
        stage: CompilerStage,
        message: String,
        span: SourceSpan,
        hint: String? = null
    ) {
        items.add(Diagnostic(code, DiagnosticSeverity.WARNING, stage, message, span, hint))
    }

    fun info(
        code: String,
        stage: CompilerStage,
        message: String,
        span: SourceSpan,
        hint: String? = null
    ) {
        items.add(Diagnostic(code, DiagnosticSeverity.INFO, stage, message, span, hint))
    }

    fun addAll(other: Collection<Diagnostic>) {
        items.addAll(other)
    }

    fun forFile(file: String): List<Diagnostic> = items.filter { it.span.file == file }
}
