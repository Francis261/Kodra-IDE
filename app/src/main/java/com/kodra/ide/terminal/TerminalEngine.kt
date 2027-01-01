package com.kodra.ide.terminal

import com.kodra.ide.compiler.CompilationSnapshot
import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.parser.JsonFormatter
import com.kodra.ide.language.KodraSpec
import com.kodra.ide.project.ProjectFileManager

enum class TerminalLineKind {
    COMMAND,
    STDOUT,
    STDERR,
    SUCCESS,
    INFO
}

data class TerminalLine(
    val id: Long,
    val text: String,
    val kind: TerminalLineKind
)

/**
 * Controlled, sandboxed terminal command processor for Kodra projects.
 * Executes strictly against the active project directory and in-process Kodra compiler.
 */
class TerminalEngine(
    private val fileManager: ProjectFileManager
) {
    private var nextId = 1L

    fun makeLine(text: String, kind: TerminalLineKind): TerminalLine =
        TerminalLine(nextId++, text, kind)

    suspend fun execute(
        rawCommand: String,
        projectId: String,
        projectName: String,
        snapshotProvider: suspend () -> CompilationSnapshot,
        onTriggerBuild: suspend (release: Boolean) -> String
    ): List<TerminalLine> {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty()) return emptyList()
        val parts = cmd.split(Regex("\\s+"))
        val head = parts[0].lowercase()
        val args = parts.drop(1)
        val out = mutableListOf<TerminalLine>()

        fun stdout(t: String) = t.lines().forEach { out.add(makeLine(it, TerminalLineKind.STDOUT)) }
        fun stderr(t: String) = t.lines().forEach { out.add(makeLine(it, TerminalLineKind.STDERR)) }
        fun ok(t: String) = t.lines().forEach { out.add(makeLine(it, TerminalLineKind.SUCCESS)) }
        fun info(t: String) = t.lines().forEach { out.add(makeLine(it, TerminalLineKind.INFO)) }

        when (head) {
            "help", "?" -> {
                info("Kodra IDE Controlled Shell (project sandbox only)")
                stdout(
                    """
                    Files:
                      pwd                   Print active project path
                      ls [filter]           List files and folders
                      tree                  Show project directory tree
                      cat <file>            Print file contents
                      touch <file>          Create empty file
                      mkdir <dir>           Create folder
                      rm <path>             Delete file or folder
                      find <query>          Search file paths
                    Kodra Compiler:
                      kodra version         Show Kodra compiler spec version
                      kodra info            Show project summary
                      kodra files           Discover .kod/.kmod/.kpkg/.klock files
                      kodra modules         Show target platforms & module build graph
                      kodra check [file]    Parse + Semantic + Type check
                      kodra migrate [--apply] Preview/copy deprecated .kodra -> .kod
                      kodra ast             Dump formal AST tree
                      kodra ir              Dump typed IR (raw)
                      kodra optimize        Show optimized IR & metrics
                      kodra codegen         List generated Kotlin files
                      kodra symbols         List state, screens & functions
                      kodra format <file>   Pretty-print JSON/.kod/.kmod file
                      kodra build [--release] Compile & package Gradle ZIP
                    Shell:
                      clear                 Clear terminal output
                    """.trimIndent()
                )
            }
            "pwd" -> stdout("/sandbox/kodra_projects/$projectId ($projectName)")
            "ls", "dir" -> {
                val filter = args.joinToString(" ")
                val entries = fileManager.listTree(projectId, filter)
                if (entries.isEmpty()) stdout("(no matching entries)")
                else entries.forEach { e ->
                    val prefix = if (e.isDirectory) "d " else "f "
                    stdout("$prefix${e.relativePath}")
                }
            }
            "tree" -> {
                val entries = fileManager.listTree(projectId)
                stdout(fileManager.formatTreeText(entries).trimEnd())
            }
            "cat" -> {
                val path = args.firstOrNull()
                if (path == null) stderr("usage: cat <relative-path>")
                else {
                    val content = runCatching { fileManager.readFile(projectId, path) }.getOrElse {
                        stderr(it.message ?: "Cannot read $path")
                        return out
                    }
                    if (content.isEmpty()) info("(empty or missing file: $path)")
                    else stdout(content)
                }
            }
            "touch" -> {
                val path = args.firstOrNull()
                if (path == null) stderr("usage: touch <relative-path>")
                else {
                    val created = runCatching { fileManager.createFile(projectId, path, "") }.getOrDefault(false)
                    if (created) ok("Created file: $path") else stderr("File already exists or invalid path: $path")
                }
            }
            "mkdir" -> {
                val path = args.firstOrNull()
                if (path == null) stderr("usage: mkdir <relative-dir>")
                else {
                    val created = runCatching { fileManager.createFolder(projectId, path) }.getOrDefault(false)
                    if (created) ok("Created folder: $path") else stderr("Folder already exists or invalid path: $path")
                }
            }
            "rm" -> {
                val path = args.firstOrNull()
                if (path == null) stderr("usage: rm <relative-path>")
                else if (path == "kodra.json") stderr("Refusing to remove root manifest kodra.json from terminal.")
                else {
                    val removed = runCatching { fileManager.deleteEntry(projectId, path) }.getOrDefault(false)
                    if (removed) ok("Deleted: $path") else stderr("Not found: $path")
                }
            }
            "find" -> {
                val q = args.joinToString(" ")
                if (q.isBlank()) stderr("usage: find <query>")
                else {
                    val entries = fileManager.listTree(projectId, q)
                    if (entries.isEmpty()) info("No files matching '$q'")
                    else entries.forEach { stdout(it.relativePath) }
                }
            }
            "kodra" -> {
                val sub = args.firstOrNull()?.lowercase() ?: "help"
                val subArgs = args.drop(1)
                when (sub) {
                    "version", "-v", "--version" -> ok("Kodra Compiler v${KodraSpec.SPEC_VERSION} (Kotlin-Native Pipeline)")
                    "files", "discover" -> {
                        val allFiles = fileManager.readAllSourceFiles(projectId)
                        val diag = com.kodra.ide.compiler.diagnostics.DiagnosticBag()
                        val discovered = com.kodra.ide.core.KodraSourceDiscovery.discover(allFiles, diag)
                        info("Official Kodra file discovery (${allFiles.size} file(s)):")
                        stdout("  manifest:    ${discovered.manifestPath ?: "(none)"}")
                        stdout("  .kod source: ${discovered.sourceFiles.size} -> ${discovered.sourceFiles.joinToString().ifEmpty { "(none)" }}")
                        stdout("  .kmod mods:  ${discovered.moduleManifests.size} -> ${discovered.moduleManifests.joinToString().ifEmpty { "(none)" }}")
                        stdout("  .kpkg pkgs:  ${discovered.packageArchives.size} -> ${discovered.packageArchives.joinToString().ifEmpty { "(none)" }}")
                        stdout("  lockfiles:   ${discovered.lockfiles.size} -> ${discovered.lockfiles.joinToString().ifEmpty { "(none)" }}")
                        if (discovered.legacySourceFiles.isNotEmpty()) {
                            info("  deprecated .kodra: ${discovered.legacySourceFiles.joinToString()} (run 'kodra migrate')")
                        }
                        if (discovered.unsupportedSourceFiles.isNotEmpty()) {
                            stderr("  unsupported: ${discovered.unsupportedSourceFiles.joinToString()}")
                        }
                    }
                    "modules", "graph" -> {
                        val allFiles = fileManager.readAllSourceFiles(projectId)
                        val diag = com.kodra.ide.compiler.diagnostics.DiagnosticBag()
                        val manifestContent = allFiles[com.kodra.ide.core.KodraFileFormats.MANIFEST_FILE]
                        val manifest = if (manifestContent != null) {
                            com.kodra.ide.project.KodraProjectManifestParser.parse(
                                com.kodra.ide.core.KodraFileFormats.MANIFEST_FILE,
                                manifestContent,
                                diag
                            )
                        } else {
                            null
                        }
                        val lockContent = allFiles[com.kodra.ide.core.KodraFileFormats.LOCKFILE_NAME]
                        val lockfile = if (lockContent != null) {
                            com.kodra.ide.core.KodraFormatValidator.validateLockfile(
                                com.kodra.ide.core.KodraFileFormats.LOCKFILE_NAME,
                                lockContent,
                                diag
                            )
                        } else {
                            null
                        }
                        val graph = com.kodra.ide.project.KodraModuleGraphBuilder.build(
                            files = allFiles,
                            manifest = manifest,
                            lockfile = lockfile,
                            diagnostics = diag
                        )
                        val targetLabel = manifest?.platforms?.joinToString { it.id } ?: "android (default)"
                        info("Target platforms: $targetLabel")
                        manifest?.ios?.let { iosCfg ->
                            stdout("  iOS bundleId: ${iosCfg.bundleId} (deploymentTarget ${iosCfg.deploymentTarget})")
                        }
                        if (graph.modules.isEmpty()) {
                            info("No '.kmod' module manifests found in this project.")
                        } else {
                            info("Module build order (${graph.buildOrder.size}/${graph.modules.size}):")
                            graph.buildOrder.forEachIndexed { idx, modName ->
                                val mod = graph.modules.getValue(modName)
                                val deps = graph.edges[modName].orEmpty().joinToString().ifEmpty { "(none)" }
                                val plats = if (mod.platforms.isEmpty()) "all" else mod.platforms.joinToString { it.id }
                                stdout("  ${idx + 1}. $modName v${mod.version} [platforms: $plats] -> deps: $deps (${mod.sourceFiles.size} .kod file(s))")
                            }
                        }
                        diag.all.forEach { d ->
                            if (d.severity == com.kodra.ide.compiler.diagnostics.DiagnosticSeverity.ERROR) stderr(d.formatLine())
                            else info(d.formatLine())
                        }
                    }
                    "migrate" -> {
                        val apply = subArgs.any { it == "--apply" }
                        val allFiles = fileManager.readAllSourceFiles(projectId)
                        val plan = com.kodra.ide.core.KodraProjectMigrator.planMigration(allFiles)
                        if (plan.isEmpty) {
                            ok("No deprecated '.kodra' source files need migration.")
                        } else if (!apply) {
                            info("Migration preview (non-destructive; originals are kept):")
                            plan.items.forEach { item ->
                                stdout("  ${item.sourcePath}  ->  ${item.targetPath}")
                            }
                            info("Run 'kodra migrate --apply' to copy these files to '.kod'.")
                        } else {
                            var copied = 0
                            plan.items.forEach { item ->
                                val content = allFiles[item.sourcePath] ?: return@forEach
                                if (fileManager.createFile(projectId, item.targetPath, content)) {
                                    ok("Copied ${item.sourcePath} -> ${item.targetPath}")
                                    copied++
                                }
                            }
                            info("Migrated $copied file(s). Legacy originals were preserved so nothing is lost.")
                        }
                    }
                    "check", "validate", "parse" -> {
                        val explicit = subArgs.firstOrNull()
                        val snap = if (explicit != null) {
                            val content = fileManager.readFile(projectId, explicit)
                            if (content.isEmpty()) {
                                stderr("File not found or empty: $explicit")
                                return out
                            }
                            val all = fileManager.readAllSourceFiles(projectId).toMutableMap()
                            all[explicit] = content
                            KodraCompilerPipeline.compile(all)
                        } else {
                            snapshotProvider()
                        }
                        if (snap.success) {
                            ok("CHECK PASSED in ${snap.totalDurationMs} ms (${snap.warningCount} warning(s))")
                        } else {
                            stderr("CHECK FAILED: ${snap.errorCount} error(s), ${snap.warningCount} warning(s)")
                        }
                        snap.diagnostics.forEach { d ->
                            if (d.severity == com.kodra.ide.compiler.diagnostics.DiagnosticSeverity.ERROR) stderr(d.formatLine())
                            else info(d.formatLine())
                        }
                    }
                    "ast" -> stdout(snapshotProvider().astDump.trimEnd())
                    "ir" -> stdout(snapshotProvider().irDump.trimEnd())
                    "optimize", "opt" -> {
                        val snap = snapshotProvider()
                        info("Stats: ${snap.optimizationStats?.summary() ?: "none"}")
                        stdout(snap.optimizedIrDump.trimEnd())
                    }
                    "codegen", "kotlin" -> {
                        val snap = snapshotProvider()
                        if (snap.generatedKotlinFiles.isEmpty()) stderr("No Kotlin files generated (check errors).")
                        else {
                            ok("Generated ${snap.generatedKotlinFiles.size} Kotlin file(s):")
                            snap.generatedKotlinFiles.forEach { (p, c) ->
                                stdout("  $p (${c.lines().size} lines)")
                            }
                        }
                    }
                    "symbols" -> {
                        val snap = snapshotProvider()
                        val sym = snap.symbols
                        if (sym == null) stderr("No symbol table available.")
                        else {
                            info("Screens (${sym.screenIds.size}): ${sym.screenIds.joinToString()}")
                            info("Functions (${sym.functionNames.size}): ${sym.functionNames.joinToString().ifEmpty { "(none)" }}")
                            info("State Variables (${sym.stateTypes.size}):")
                            sym.stateTypes.forEach { (k, v) -> stdout("  $k : ${v.displayName}") }
                        }
                    }
                    "info", "status" -> {
                        val files = fileManager.readAllSourceFiles(projectId)
                        val snap = KodraCompilerPipeline.compile(files)
                        info("Project: $projectName")
                        stdout("Files: ${files.size}")
                        stdout("App: ${snap.program?.app?.name ?: "?"} (${snap.program?.app?.packageName ?: "?"})")
                        stdout("Status: ${if (snap.success) "CLEAN" else "${snap.errorCount} ERROR(S)"}")
                        stdout("Compile Time: ${snap.totalDurationMs} ms")
                    }
                    "format" -> {
                        val target = subArgs.firstOrNull()
                        if (target == null) stderr("usage: kodra format <file>")
                        else {
                            val raw = fileManager.readFile(projectId, target)
                            val formatted = JsonFormatter.format(raw, 2)
                            if (formatted == null) stderr("Cannot format '$target': invalid JSON syntax.")
                            else {
                                fileManager.writeFile(projectId, target, formatted)
                                ok("Formatted $target")
                            }
                        }
                    }
                    "build" -> {
                        val isRelease = subArgs.any { it == "--release" || it == "release" }
                        info("Starting ${if (isRelease) "RELEASE" else "DEBUG"} build pipeline...")
                        val summary = onTriggerBuild(isRelease)
                        if (summary.startsWith("Failed", ignoreCase = true)) stderr(summary) else ok(summary)
                    }
                    else -> stderr("Unknown kodra command '$sub'. Try 'help'.")
                }
            }
            else -> stderr("Unknown command '$head'. Restricted sandbox allows file & kodra commands only. Type 'help'.")
        }
        return out
    }
}
