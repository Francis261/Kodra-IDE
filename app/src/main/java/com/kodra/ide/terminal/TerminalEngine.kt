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
                      kodra stdlib          List all 16 modular std.* libraries
                      kodra capabilities    Show derived capabilities, permissions & stdlib
                      kodra extensions      Validate native extension bindings (.kbind)
                      kodra pkg [cmd]       Manage packages (list|lock|audit|cache|add)
                      kodra doctor ios      Check macOS/Xcode availability for iOS builds
                      kodra export ios      Generate Swift/SwiftUI Xcode project files
                      kodra check [file]    Parse + Semantic + Type check
                      kodra test            Run project unit tests (tests/*.kod)
                      kodra report          Build, profiling & capability report
                      kodra sourcemap       Generate Kodra <-> Kotlin source map
                      kodra migrate [--apply] Preview/copy deprecated .kodra -> .kod
                      kodra migrate-dsl [--apply] Convert legacy JSON -> native .kod + kodra.toml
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
                else if (path == "kodra.json" || path == "kodra.toml") stderr("Refusing to remove root manifest '$path' from terminal.")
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
                    "migrate-dsl" -> {
                        val apply = subArgs.any { it == "--apply" }
                        val allFiles = fileManager.readAllSourceFiles(projectId)
                        val result = com.kodra.ide.compiler.migration.KodraJsonToDslMigrator.migrate(allFiles)
                        if (!result.succeeded) {
                            stderr("JSON-to-.kod migration failed:")
                            result.diagnostics.all.forEach { stderr("  ${it.formatLine()}") }
                        } else if (!apply) {
                            info(result.summary().trimEnd())
                            info("Run 'kodra migrate-dsl --apply' to write generated .kod + kodra.toml files (originals kept).")
                        } else {
                            var written = 0
                            result.files.forEach { (path, content) ->
                                if (fileManager.createFile(projectId, path, content)) {
                                    ok("Created $path")
                                    written++
                                } else {
                                    info("Skipped existing file: $path")
                                }
                            }
                            ok("Wrote $written native DSL file(s). Legacy JSON files were preserved.")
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
                    "capabilities", "caps" -> {
                        val snap = snapshotProvider()
                        val ir = snap.optimizedIr ?: snap.rawIr
                        if (ir == null) {
                            stderr("No compiled IR available. Run 'kodra check' first.")
                        } else {
                            val caps = ir.requiredCapabilities
                            val perms = ir.requiredPermissions
                            val prohibited = com.kodra.ide.core.PlatformCapabilityMapper.findProhibitedCreatorProgramPermissions(perms)
                            val iosMeta = com.kodra.ide.core.PlatformCapabilityMapper.iosMetadataFor(caps)
                            info("Capabilities (${caps.size}): ${caps.joinToString { it.id }.ifEmpty { "(none)" }}")
                            info("Android permissions (${perms.size}): ${perms.joinToString().ifEmpty { "(zero-permission app)" }}")
                            if (prohibited.isNotEmpty()) stderr("Creator Program prohibited: ${prohibited.joinToString()}")
                            else ok("Creator Program permission audit: CLEAN")
                            info("iOS frameworks: ${iosMeta.frameworks.joinToString().ifEmpty { "(none)" }}")
                            info("Available Android stdlib modules (${com.kodra.ide.builder.AndroidStdLibGenerator.CATALOG.size}):")
                            com.kodra.ide.builder.AndroidStdLibGenerator.CATALOG.forEach { m ->
                                stdout("  ${m.id} -> ${m.fileName} (${m.capability.id})")
                            }
                        }
                    }
                    "stdlib", "lib" -> {
                        val mods = com.kodra.ide.stdlib.KodraStdLibCatalog.modules
                        info("Kodra Standard Library (${mods.size} modules):")
                        mods.forEach { m ->
                            val caps = m.requiredCapabilities.joinToString { it.id }.ifEmpty { "pure" }
                            stdout("  ${m.id.padEnd(16)} [$caps] ${m.description}")
                            stdout("      exports: ${m.exports.joinToString()}")
                        }
                    }
                    "extensions", "bindings" -> {
                        val files = fileManager.readAllSourceFiles(projectId)
                        val snap = snapshotProvider()
                        val minSdk = snap.optimizedIr?.minSdk ?: snap.program?.app?.minSdk ?: 24
                        val extDiag = com.kodra.ide.compiler.diagnostics.DiagnosticBag()
                        val exts = com.kodra.ide.core.NativeExtensionParser.discoverAndParse(files, extDiag, minSdk)
                        if (exts.isEmpty() && !extDiag.hasErrors) {
                            info("No native extension manifests (.kbind / extensions/*.json) found.")
                        } else {
                            info("Discovered ${exts.size} native extension(s):")
                            exts.forEach { e ->
                                stdout("  ${e.name}@${e.version} [${e.platform.id}] -> ${e.entryClass} (${e.methods.size} method(s), ${e.dependencies.size} dep(s))")
                            }
                            extDiag.all.forEach { d ->
                                if (d.severity == com.kodra.ide.compiler.diagnostics.DiagnosticSeverity.ERROR) stderr(d.formatLine())
                                else info(d.formatLine())
                            }
                            if (!extDiag.hasErrors) ok("All native extension bindings passed validation.")
                        }
                    }
                    "pkg", "packages" -> {
                        val pkgCmd = subArgs.firstOrNull()?.lowercase() ?: "list"
                        val files = fileManager.readAllSourceFiles(projectId)
                        val diag = com.kodra.ide.compiler.diagnostics.DiagnosticBag()
                        val localProvider = com.kodra.ide.packages.LocalPackageDirectoryProvider.fromProjectFiles(files, diag)
                        val lockRaw = files["kodra.lock"]
                        val existingLock = lockRaw?.let { com.kodra.ide.packages.KodraLockfileCodec.parse(it, diag) }

                        when (pkgCmd) {
                            "list", "ls" -> {
                                val manifestRaw = files["kodra.json"]
                                val manifest = manifestRaw?.let {
                                    com.kodra.ide.packages.KodraPackageManifestParser.parse("kodra.json", it, diag)
                                }
                                val deps = manifest?.dependencies.orEmpty()
                                if (deps.isEmpty()) {
                                    info("No package dependencies declared in kodra.json.")
                                } else {
                                    info("Declared dependencies (${deps.size}):")
                                    deps.forEach { d ->
                                        val lockedVer = existingLock?.packages?.get(d.name)?.version ?: "unlocked"
                                        stdout("  ${d.name} ${d.versionConstraint} [${d.source.formatSpec()}] -> $lockedVer")
                                    }
                                }
                                if (existingLock != null) {
                                    info("Locked packages (${existingLock.packages.size}): ${existingLock.packages.keys.joinToString()}")
                                }
                            }
                            "lock", "install" -> {
                                val manifestRaw = files["kodra.json"]
                                if (manifestRaw == null) {
                                    stderr("No kodra.json found in project.")
                                } else {
                                    val manifest = com.kodra.ide.packages.KodraPackageManifestParser.parse("kodra.json", manifestRaw, diag)
                                    val deps = manifest?.dependencies.orEmpty()
                                    if (deps.isEmpty()) {
                                        info("No dependencies to resolve.")
                                    } else {
                                        val res = com.kodra.ide.packages.DependencyResolver.resolve(
                                            rootDependencies = deps,
                                            providers = listOf(localProvider),
                                            diagnostics = diag,
                                            targetPlatforms = manifest?.platforms ?: setOf(com.kodra.ide.core.KodraPlatform.ANDROID),
                                            existingLockfile = existingLock
                                        )
                                        diag.all.forEach { d ->
                                            if (d.severity == com.kodra.ide.compiler.diagnostics.DiagnosticSeverity.ERROR) stderr(d.formatLine())
                                            else info(d.formatLine())
                                        }
                                        val lock = res.lockfile
                                        if (res.success && lock != null) {
                                            fileManager.writeFile(projectId, "kodra.lock", com.kodra.ide.packages.KodraLockfileCodec.toJson(lock))
                                            ok("Resolved ${res.resolved.size} package(s) and wrote kodra.lock.")
                                        } else {
                                            stderr("Package resolution failed. Configure local packages under packages/ or a :kodra-registry server via KODRA_REGISTRY_URL (hosted packages.kodra.dev pending deployment).")
                                        }
                                    }
                                }
                            }
                            "audit" -> {
                                if (existingLock == null || existingLock.packages.isEmpty()) {
                                    info("No locked packages in kodra.lock to audit.")
                                } else {
                                    val records = existingLock.packages.values.map { rec ->
                                        val caps = rec.capabilities.mapNotNull { id ->
                                            com.kodra.ide.core.PlatformCapability.entries.firstOrNull { it.id == id }
                                        }.toSet()
                                        com.kodra.ide.packages.ResolvedPackage(
                                            name = rec.name,
                                            version = com.kodra.ide.packages.SemVer.parse(rec.version) ?: com.kodra.ide.packages.SemVer(0, 0, 0),
                                            source = rec.source,
                                            integrity = rec.integrity,
                                            resolvedFrom = rec.resolvedFrom,
                                            capabilities = caps,
                                            platforms = setOf(com.kodra.ide.core.KodraPlatform.ANDROID),
                                            dependencies = emptyList(),
                                            deprecatedNotice = null,
                                            publisherVerified = rec.name.startsWith("kodra:")
                                        )
                                    }
                                    com.kodra.ide.packages.PackageSecurityAuditor.audit(records, diag)
                                    diag.all.forEach { d ->
                                        if (d.severity == com.kodra.ide.compiler.diagnostics.DiagnosticSeverity.ERROR) stderr(d.formatLine())
                                        else info(d.formatLine())
                                    }
                                    if (!diag.hasErrors) ok("Package security audit passed for ${records.size} locked package(s).")
                                }
                            }
                            "cache" -> {
                                val cacheDir = java.io.File(fileManager.exportsRoot.parentFile, "kodra_pkg_cache")
                                val cache = com.kodra.ide.packages.KodraPackageCache(cacheDir)
                                val entries = cache.listCached()
                                if (entries.isEmpty()) {
                                    info("Local package cache is empty (${cacheDir.name}).")
                                } else {
                                    info("Cached packages (${entries.size}):")
                                    entries.forEach { (n, v) ->
                                        val st = cache.checkIntegrity(n, v)
                                        stdout("  $n@$v -> ${st.status} (${st.sizeBytes} bytes)")
                                    }
                                }
                            }
                            "add" -> {
                                val spec = subArgs.getOrNull(1)
                                if (spec.isNullOrBlank()) {
                                    stderr("Usage: kodra pkg add <name|github:owner/repo|./local-package>")
                                } else {
                                    val src = com.kodra.ide.packages.PackageSource.parse(spec)
                                    if (src == null) stderr("Invalid or unsafe package source '$spec'.")
                                    else info("Parsed package source: ${src.formatSpec()}. Place local packages under packages/ or set KODRA_REGISTRY_URL to resolve via 'kodra pkg lock'.")
                                }
                            }
                            else -> stderr("Unknown pkg command '$pkgCmd'. Try: list, lock, audit, cache, add.")
                        }
                    }
                    "doctor" -> {
                        val target = subArgs.firstOrNull()?.lowercase() ?: "ios"
                        when (target) {
                            "ios" -> {
                                val status = com.kodra.ide.builder.ios.IosHostToolchainDetector.detect()
                                info("Host OS: ${status.hostOs}")
                                info("Swift/SwiftUI project export: READY")
                                info("Native .app/.ipa compile & signing: ${if (status.canCompileAndSignIpa) "READY (${status.xcodeVersion})" else "UNAVAILABLE"}")
                                if (status.canCompileAndSignIpa) ok(status.summary) else stderr(status.summary)
                            }
                            else -> info("Supported doctor targets: ios")
                        }
                    }
                    "export" -> {
                        val target = subArgs.firstOrNull()?.lowercase().orEmpty()
                        if (target != "ios") {
                            stderr("Usage: kodra export ios")
                        } else {
                            val snap = snapshotProvider()
                            val ir = snap.optimizedIr ?: snap.rawIr
                            if (ir == null) {
                                stderr("No compiled IR available. Run 'kodra check' first.")
                            } else {
                                val files = fileManager.readAllSourceFiles(projectId)
                                val extDiag = com.kodra.ide.compiler.diagnostics.DiagnosticBag()
                                val iosExts = com.kodra.ide.core.NativeExtensionParser.discoverAndParse(files, extDiag, ir.minSdk)
                                    .filter { it.platform == com.kodra.ide.core.KodraPlatform.IOS }
                                val iosFiles = com.kodra.ide.builder.ios.IosSwiftUiGenerator.generateProject(ir, extensions = iosExts)
                                val exportBase = "exports/ios"
                                iosFiles.forEach { (rel, content) ->
                                    fileManager.writeFile(projectId, "$exportBase/$rel", content)
                                }
                                ok("Exported ${iosFiles.size} Swift/SwiftUI file(s) to $exportBase/.")
                                val status = com.kodra.ide.builder.ios.IosHostToolchainDetector.detect(probeXcode = false)
                                if (!status.canCompileAndSignIpa) {
                                    info("Note: Compiling/signing .ipa requires macOS + Xcode (open project.yml with XcodeGen on macOS).")
                                }
                            }
                        }
                    }
                    "test" -> {
                        val files = fileManager.readAllSourceFiles(projectId)
                        val res = com.kodra.ide.devtools.KodraTestRunner.runProjectTests(files)
                        if (res.success) ok(res.formatText()) else stderr(res.formatText())
                    }
                    "report" -> {
                        val files = fileManager.readAllSourceFiles(projectId)
                        val snap = snapshotProvider()
                        val sm = com.kodra.ide.devtools.KodraSourceMapBuilder.build(files, snap)
                        val report = com.kodra.ide.devtools.KodraBuildReport.fromSnapshot(snap, sm)
                        if (report.success) ok(report.formatText()) else stderr(report.formatText())
                    }
                    "sourcemap" -> {
                        val files = fileManager.readAllSourceFiles(projectId)
                        val snap = snapshotProvider()
                        val sm = com.kodra.ide.devtools.KodraSourceMapBuilder.build(files, snap)
                        fileManager.writeFile(projectId, "build/sourcemap.json", sm.toJson())
                        ok("Wrote ${sm.entries.size} source mapping(s) to build/sourcemap.json.")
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
