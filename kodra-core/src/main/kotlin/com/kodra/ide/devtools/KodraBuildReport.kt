package com.kodra.ide.devtools

import com.kodra.ide.compiler.CompilationSnapshot
import com.kodra.ide.compiler.StageTiming
import com.kodra.ide.compiler.diagnostics.DiagnosticSeverity
import com.kodra.ide.compiler.ir.IrWidget
import com.kodra.ide.core.PlatformCapabilityMapper

data class GeneratedFileMetric(
    val path: String,
    val bytes: Int,
    val lines: Int
)

/**
 * Structured build, performance-profiling, and capability report derived directly
 * from a real [CompilationSnapshot] and [KodraSourceMap].
 */
data class KodraBuildReport(
    val success: Boolean,
    val timestampEpochMs: Long,
    val totalDurationMs: Long,
    val timings: List<StageTiming>,
    val errorCount: Int,
    val warningCount: Int,
    val infoCount: Int,
    val stateSlotCount: Int,
    val screenCount: Int,
    val functionCount: Int,
    val modelCount: Int,
    val enumCount: Int,
    val widgetCount: Int,
    val optimizationSummary: String,
    val generatedFileCount: Int,
    val generatedTotalBytes: Int,
    val largestFiles: List<GeneratedFileMetric>,
    val sourceMapEntries: Int,
    val capabilities: List<String>,
    val androidPermissions: List<String>,
    val iosFrameworks: List<String>,
    val prohibitedPermissions: List<String>
) {
    fun formatText(): String = buildString {
        appendLine("Kodra Build & Profile Report (${if (success) "SUCCESS" else "FAILED"})")
        appendLine("Total time: ${totalDurationMs}ms | Diagnostics: $errorCount error(s), $warningCount warning(s), $infoCount info")
        appendLine("Stage timings:")
        val denom = totalDurationMs.coerceAtLeast(1L).toDouble()
        timings.forEach { t ->
            val pct = (t.durationMs / denom * 100.0).toInt().coerceIn(0, 100)
            appendLine("  - ${t.stage.label.padEnd(10)} ${"${t.durationMs}ms".padStart(6)} (${pct.toString().padStart(3)}%)  ${t.detail}")
        }
        appendLine("IR metrics: $screenCount screen(s), $stateSlotCount state slot(s), $functionCount fn(s), $modelCount model(s), $enumCount enum(s), $widgetCount widget(s)")
        appendLine("Optimizer: $optimizationSummary")
        appendLine("Codegen: $generatedFileCount file(s), $generatedTotalBytes bytes | Source map: $sourceMapEntries mapping(s)")
        if (largestFiles.isNotEmpty()) {
            appendLine("Largest generated files:")
            largestFiles.forEach { f -> appendLine("  - ${f.path} (${f.bytes} bytes, ${f.lines} lines)") }
        }
        appendLine("Capabilities: ${capabilities.joinToString().ifEmpty { "(none)" }}")
        appendLine("Android permissions: ${androidPermissions.joinToString().ifEmpty { "(zero-permission)" }}")
        appendLine("iOS frameworks: ${iosFrameworks.joinToString().ifEmpty { "(none)" }}")
        if (prohibitedPermissions.isNotEmpty()) {
            appendLine("Creator Program blockers: ${prohibitedPermissions.joinToString()}")
        }
    }.trimEnd()

    fun toJson(): String = buildString {
        appendLine("{")
        appendLine("  \"success\": $success,")
        appendLine("  \"timestampEpochMs\": $timestampEpochMs,")
        appendLine("  \"totalDurationMs\": $totalDurationMs,")
        appendLine("  \"diagnostics\": {\"errors\": $errorCount, \"warnings\": $warningCount, \"info\": $infoCount},")
        append("  \"timings\": [")
        append(timings.joinToString(",") { t ->
            """{"stage":"${esc(t.stage.label)}","durationMs":${t.durationMs},"succeeded":${t.succeeded},"detail":"${esc(t.detail)}"}"""
        })
        appendLine("],")
        appendLine("  \"ir\": {\"screens\": $screenCount, \"stateSlots\": $stateSlotCount, \"functions\": $functionCount, \"models\": $modelCount, \"enums\": $enumCount, \"widgets\": $widgetCount},")
        appendLine("  \"optimizationSummary\": \"${esc(optimizationSummary)}\",")
        appendLine("  \"codegen\": {\"fileCount\": $generatedFileCount, \"totalBytes\": $generatedTotalBytes, \"sourceMapEntries\": $sourceMapEntries},")
        appendLine("  \"capabilities\": [${capabilities.joinToString(",") { "\"${esc(it)}\"" }}],")
        appendLine("  \"androidPermissions\": [${androidPermissions.joinToString(",") { "\"${esc(it)}\"" }}],")
        appendLine("  \"iosFrameworks\": [${iosFrameworks.joinToString(",") { "\"${esc(it)}\"" }}],")
        appendLine("  \"prohibitedPermissions\": [${prohibitedPermissions.joinToString(",") { "\"${esc(it)}\"" }}]")
        append("}")
    }

    companion object {
        fun fromSnapshot(
            snapshot: CompilationSnapshot,
            sourceMap: KodraSourceMap? = null
        ): KodraBuildReport {
            val ir = snapshot.optimizedIr ?: snapshot.rawIr
            val widgets = ir?.screens?.sumOf { countWidgets(it.widgets) } ?: 0
            val caps = ir?.requiredCapabilities.orEmpty()
            val perms = ir?.requiredPermissions.orEmpty()
            val prohibited = PlatformCapabilityMapper.findProhibitedCreatorProgramPermissions(perms)
            val iosMeta = PlatformCapabilityMapper.iosMetadataFor(caps)
            val fileMetrics = snapshot.generatedKotlinFiles.entries
                .map { (path, content) ->
                    GeneratedFileMetric(
                        path = path,
                        bytes = content.toByteArray(Charsets.UTF_8).size,
                        lines = content.lines().size
                    )
                }
                .sortedByDescending { it.bytes }
            val infoCount = snapshot.diagnostics.count { it.severity == DiagnosticSeverity.INFO }

            return KodraBuildReport(
                success = snapshot.success && prohibited.isEmpty(),
                timestampEpochMs = System.currentTimeMillis(),
                totalDurationMs = snapshot.totalDurationMs,
                timings = snapshot.timings,
                errorCount = snapshot.errorCount,
                warningCount = snapshot.warningCount,
                infoCount = infoCount,
                stateSlotCount = ir?.stateSlots?.size ?: 0,
                screenCount = ir?.screens?.size ?: 0,
                functionCount = ir?.functions?.size ?: 0,
                modelCount = ir?.models?.size ?: 0,
                enumCount = ir?.enums?.size ?: 0,
                widgetCount = widgets,
                optimizationSummary = snapshot.optimizationStats?.summary() ?: "Disabled or skipped",
                generatedFileCount = fileMetrics.size,
                generatedTotalBytes = fileMetrics.sumOf { it.bytes },
                largestFiles = fileMetrics.take(5),
                sourceMapEntries = sourceMap?.entries?.size ?: 0,
                capabilities = caps.map { it.id }.sorted(),
                androidPermissions = perms.sorted(),
                iosFrameworks = iosMeta.frameworks.sorted(),
                prohibitedPermissions = prohibited.sorted()
            )
        }

        private fun countWidgets(widgets: List<IrWidget>): Int =
            widgets.sumOf { 1 + countWidgets(it.children) }

        private fun esc(s: String): String =
            s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
    }
}
