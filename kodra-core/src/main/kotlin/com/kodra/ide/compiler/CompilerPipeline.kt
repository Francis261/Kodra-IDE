package com.kodra.ide.compiler

import com.kodra.ide.compiler.ast.KodraProgram
import com.kodra.ide.compiler.codegen.kotlin.KotlinCodeGenerator
import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.Diagnostic
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.compiler.ir.IrBuilder
import com.kodra.ide.compiler.ir.IrPrinter
import com.kodra.ide.compiler.optimizer.IrOptimizer
import com.kodra.ide.compiler.optimizer.OptimizationStats
import com.kodra.ide.compiler.parser.KodraParser
import com.kodra.ide.compiler.semantic.SemanticAnalyzer
import com.kodra.ide.compiler.semantic.SymbolTable

data class StageTiming(
    val stage: CompilerStage,
    val durationMs: Long,
    val succeeded: Boolean,
    val detail: String
)

data class CompilationSnapshot(
    val success: Boolean,
    val program: KodraProgram?,
    val symbols: SymbolTable?,
    val rawIr: IrApp?,
    val optimizedIr: IrApp?,
    val optimizationStats: OptimizationStats?,
    val astDump: String,
    val irDump: String,
    val optimizedIrDump: String,
    val generatedKotlinFiles: Map<String, String>,
    val combinedKotlin: String,
    val diagnostics: List<Diagnostic>,
    val timings: List<StageTiming>,
    val totalDurationMs: Long
) {
    val errorCount: Int get() = diagnostics.count { it.severity == com.kodra.ide.compiler.diagnostics.DiagnosticSeverity.ERROR }
    val warningCount: Int get() = diagnostics.count { it.severity == com.kodra.ide.compiler.diagnostics.DiagnosticSeverity.WARNING }
}

/**
 * Full Kodra compilation pipeline:
 * Source Files -> Lexer/Parser -> AST -> Semantic/TypeCheck -> IR -> Optimizer -> Kotlin Codegen.
 */
object KodraCompilerPipeline {

    fun compile(files: Map<String, String>, optimize: Boolean = true): CompilationSnapshot {
        val bag = DiagnosticBag()
        val timings = mutableListOf<StageTiming>()
        val startAll = System.nanoTime()

        // Stage 1: Parse -> AST (exclude unit test files under tests/ or *_test.kod)
        val appFiles = files.filterKeys { !com.kodra.ide.devtools.KodraTestRunner.isTestFile(it) }
        val tParse = System.nanoTime()
        val program = KodraParser.parseProject(appFiles, bag)
        val parseMs = (System.nanoTime() - tParse) / 1_000_000L
        timings.add(
            StageTiming(
                stage = CompilerStage.PARSER,
                durationMs = parseMs,
                succeeded = program != null && !bag.hasErrors,
                detail = if (program != null) "${program.screens.size} screen(s), ${program.state.size} state var(s)" else "Parse failed"
            )
        )

        val astDump = program?.dumpTree() ?: "// AST unavailable due to parse errors."

        if (program == null) {
            return CompilationSnapshot(
                success = false,
                program = null,
                symbols = null,
                rawIr = null,
                optimizedIr = null,
                optimizationStats = null,
                astDump = astDump,
                irDump = "; IR skipped (parse errors)",
                optimizedIrDump = "; Optimization skipped",
                generatedKotlinFiles = emptyMap(),
                combinedKotlin = "// Codegen skipped due to parse errors.",
                diagnostics = bag.all,
                timings = timings,
                totalDurationMs = (System.nanoTime() - startAll) / 1_000_000L
            )
        }

        // Stage 2: Semantic & Type Check (+ native extension discovery/validation)
        val tSem = System.nanoTime()
        val errorsBeforeSem = bag.errors.size
        val nativeExtensions = com.kodra.ide.core.NativeExtensionParser.discoverAndParse(
            files = files,
            diagnostics = bag,
            projectMinSdk = program.app.minSdk
        )
        val symbols = SemanticAnalyzer.analyze(program, bag, nativeExtensions)
        val semMs = (System.nanoTime() - tSem) / 1_000_000L
        val semErrors = bag.errors.size - errorsBeforeSem
        timings.add(
            StageTiming(
                stage = CompilerStage.SEMANTIC,
                durationMs = semMs,
                succeeded = semErrors == 0,
                detail = "$semErrors error(s), ${bag.warnings.size} warning(s)"
            )
        )

        // Stage 3: IR Lowering
        val tIr = System.nanoTime()
        val rawIr = IrBuilder.build(program)
        val irDump = IrPrinter.print(rawIr)
        val irMs = (System.nanoTime() - tIr) / 1_000_000L
        timings.add(
            StageTiming(
                stage = CompilerStage.IR,
                durationMs = irMs,
                succeeded = true,
                detail = "${rawIr.stateSlots.size} slots, ${rawIr.screens.size} screens"
            )
        )

        // Stage 4: Optimization
        val tOpt = System.nanoTime()
        val optResult = if (optimize) IrOptimizer.optimize(rawIr) else null
        val targetIr = optResult?.ir ?: rawIr
        val optDump = if (optimize) IrPrinter.print(targetIr) else "; Optimizer disabled in Settings\n$irDump"
        val optMs = (System.nanoTime() - tOpt) / 1_000_000L
        timings.add(
            StageTiming(
                stage = CompilerStage.OPTIMIZER,
                durationMs = optMs,
                succeeded = true,
                detail = optResult?.stats?.summary() ?: "Skipped (disabled)"
            )
        )

        // Stage 5: Kotlin Code Generation
        val tCode = System.nanoTime()
        val generatedFiles = KotlinCodeGenerator.generateFiles(targetIr)
        val combinedKotlin = KotlinCodeGenerator.generateCombinedPreview(targetIr)
        val codeMs = (System.nanoTime() - tCode) / 1_000_000L
        timings.add(
            StageTiming(
                stage = CompilerStage.CODEGEN,
                durationMs = codeMs,
                succeeded = true,
                detail = "${generatedFiles.size} Kotlin file(s) emitted"
            )
        )

        return CompilationSnapshot(
            success = !bag.hasErrors,
            program = program,
            symbols = symbols,
            rawIr = rawIr,
            optimizedIr = targetIr,
            optimizationStats = optResult?.stats,
            astDump = astDump,
            irDump = irDump,
            optimizedIrDump = optDump,
            generatedKotlinFiles = generatedFiles,
            combinedKotlin = combinedKotlin,
            diagnostics = bag.all,
            timings = timings,
            totalDurationMs = (System.nanoTime() - startAll) / 1_000_000L
        )
    }
}
