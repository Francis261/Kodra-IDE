package com.kodra.ide.core

import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser
import com.kodra.ide.compiler.parser.JsonString
import com.kodra.ide.language.KodraSpec

/**
 * Classification of files within a Kodra workspace according to the official file-extension system.
 */
enum class KodraFileKind {
    SOURCE,              // .kod (official primary source extension)
    LEGACY_SOURCE,       // .kodra inside source folders (deprecated source compatibility)
    WORKSPACE,           // .kodra at workspace root
    MODULE_MANIFEST,     // .kmod
    PACKAGE_ARCHIVE,     // .kpkg (binary archive — never parsed as source text)
    LOCKFILE,            // kodra.lock or *.klock
    PROJECT_MANIFEST,    // kodra.json
    LEGACY_BUILD_CONFIG, // build.kodra.json
    SCREEN_JSON,         // screens/*.json (legacy compatibility)
    RESOURCE,            // assets/, resources/, images, etc.
    UNSUPPORTED_SOURCE,  // e.g. .kd (explicitly rejected with migration hint)
    OTHER
}

/**
 * Official Kodra file extensions, filenames, and standardized project directory layout.
 * Single source of truth shared by the compiler, Android IDE, and future CLI.
 */
object KodraFileFormats {
    const val SOURCE_EXT = ".kod"
    const val WORKSPACE_EXT = ".kodra"
    const val MODULE_MANIFEST_EXT = ".kmod"
    const val PACKAGE_ARCHIVE_EXT = ".kpkg"
    const val LOCKFILE_EXT = ".klock"

    const val TOML_MANIFEST_FILE = "kodra.toml"
    const val MANIFEST_FILE = "kodra.json"
    const val LOCKFILE_NAME = "kodra.lock"
    const val MODULE_MANIFEST_FILE = "module.kmod"
    const val LEGACY_BUILD_CONFIG = "build.kodra.json"

    const val CURRENT_FORMAT_VERSION = "1.0"
    val SUPPORTED_LOCK_VERSIONS = setOf("1", "1.0")
    val SUPPORTED_MODULE_VERSIONS = setOf("1", "1.0")

    val UNSUPPORTED_SOURCE_EXTENSIONS: Set<String> = setOf(".kd")
    val STDLIB_MODULES: Set<String> = setOf(
        "kodra:ui",
        "kodra:core",
        "kodra:database",
        "kodra:storage",
        "kodra:network",
        "kodra:http",
        "kodra:auth",
        "kodra:camera",
        "kodra:media",
        "kodra:location",
        "kodra:sensors",
        "kodra:permissions",
        "kodra:notifications",
        "kodra:navigation",
        "kodra:device"
    )

    val STANDARD_DIRECTORIES: List<String> = listOf(
        "src/main",
        "modules",
        "packages",
        "assets",
        "resources",
        "tests",
        "build",
        "exports"
    )

    fun normalizePath(path: String): String =
        path.replace('\\', '/').trimStart('/').replace(Regex("/+"), "/")

    fun isSourceFile(path: String): Boolean {
        val kind = classify(path)
        return kind == KodraFileKind.SOURCE || kind == KodraFileKind.LEGACY_SOURCE || kind == KodraFileKind.SCREEN_JSON
    }

    fun isInSourceDirectory(path: String): Boolean {
        val norm = normalizePath(path)
        return norm.startsWith("src/") ||
            norm.startsWith("modules/") ||
            norm.startsWith("screens/") ||
            norm.startsWith("logic/") ||
            norm.startsWith("tests/")
    }

    fun classify(rawPath: String): KodraFileKind {
        val norm = normalizePath(rawPath)
        val lower = norm.lowercase()
        val fileName = lower.substringAfterLast('/')
        return when {
            fileName == TOML_MANIFEST_FILE || fileName == MANIFEST_FILE -> KodraFileKind.PROJECT_MANIFEST
            fileName == LOCKFILE_NAME || lower.endsWith(LOCKFILE_EXT) -> KodraFileKind.LOCKFILE
            fileName == LEGACY_BUILD_CONFIG -> KodraFileKind.LEGACY_BUILD_CONFIG
            lower.endsWith(MODULE_MANIFEST_EXT) -> KodraFileKind.MODULE_MANIFEST
            lower.endsWith(PACKAGE_ARCHIVE_EXT) -> KodraFileKind.PACKAGE_ARCHIVE
            lower.endsWith(SOURCE_EXT) -> KodraFileKind.SOURCE
            lower.endsWith(WORKSPACE_EXT) ->
                if (isInSourceDirectory(norm)) KodraFileKind.LEGACY_SOURCE else KodraFileKind.WORKSPACE
            UNSUPPORTED_SOURCE_EXTENSIONS.any { lower.endsWith(it) } -> KodraFileKind.UNSUPPORTED_SOURCE
            lower.startsWith("screens/") && lower.endsWith(".json") -> KodraFileKind.SCREEN_JSON
            lower.startsWith("assets/") || lower.startsWith("resources/") -> KodraFileKind.RESOURCE
            else -> KodraFileKind.OTHER
        }
    }

    fun suggestSourcePath(rawPath: String): String {
        val norm = normalizePath(rawPath).trim()
        if (norm.isEmpty()) return "src/main/new_file$SOURCE_EXT"
        val lower = norm.lowercase()
        return when {
            lower.endsWith(SOURCE_EXT) ||
                lower.endsWith(WORKSPACE_EXT) ||
                lower.endsWith(MODULE_MANIFEST_EXT) ||
                lower.endsWith(LOCKFILE_EXT) ||
                lower.endsWith(".toml") ||
                lower.endsWith(".json") ||
                lower.endsWith(".kt") ||
                lower.endsWith(".xml") ||
                lower.endsWith(".md") -> norm
            else -> "$norm$SOURCE_EXT"
        }
    }
}

data class ModuleManifestInfo(
    val path: String,
    val name: String,
    val version: String,
    val formatVersion: String,
    val entry: String?,
    val exports: List<String>,
    val dependencies: Map<String, String>,
    val platforms: List<String>
)

data class LockfilePackageEntry(
    val name: String,
    val version: String,
    val source: String?,
    val integrity: String?
)

data class LockfileInfo(
    val path: String,
    val lockVersion: String,
    val packages: List<LockfilePackageEntry>
)

data class DiscoveredProjectFiles(
    val manifestPath: String?,
    val sourceFiles: List<String>,
    val legacySourceFiles: List<String>,
    val moduleManifests: List<String>,
    val packageArchives: List<String>,
    val lockfiles: List<String>,
    val unsupportedSourceFiles: List<String>,
    val workspaceFiles: List<String>
)

data class ResolvedImport(
    val specifier: String,
    val fromFile: String,
    val targetPath: String?,
    val kind: ImportKind
)

enum class ImportKind {
    STDLIB,
    RELATIVE,
    PROJECT,
    MODULE,
    PACKAGE,
    UNRESOLVED
}

data class MigrationItem(
    val sourcePath: String,
    val targetPath: String,
    val reason: String
)

data class MigrationPlan(
    val items: List<MigrationItem>,
    val updatedManifestRefs: Map<String, String> = emptyMap()
) {
    val isEmpty: Boolean get() = items.isEmpty()
}

/**
 * Real schema and format-version validators for kodra.json, .kmod, .klock/kodra.lock, and .kpkg metadata.
 */
object KodraFormatValidator {

    fun validateModuleManifest(
        path: String,
        content: String,
        diagnostics: DiagnosticBag,
        projectFiles: Set<String> = emptySet()
    ): ModuleManifestInfo? {
        val node = JsonParser(path, content, diagnostics).parse()
        val obj = node as? JsonObject
        if (obj == null) {
            if (node != null) {
                diagnostics.error(
                    code = "KDR1060",
                    stage = CompilerStage.PARSER,
                    message = "Module manifest '$path' must contain a root JSON object.",
                    span = node.span
                )
            }
            return null
        }

        val formatVersion = obj.string("formatVersion") ?: obj.string("kodraFormatVersion") ?: KodraFileFormats.CURRENT_FORMAT_VERSION
        if (formatVersion !in KodraFileFormats.SUPPORTED_MODULE_VERSIONS) {
            diagnostics.warning(
                code = "KDR1061",
                stage = CompilerStage.PARSER,
                message = "Module manifest '$path' uses unsupported formatVersion '$formatVersion'.",
                span = obj.span
            )
        }

        val name = obj.string("name")
        if (name.isNullOrBlank()) {
            diagnostics.error(
                code = "KDR1062",
                stage = CompilerStage.PARSER,
                message = "Module manifest '$path' is missing required field 'name'.",
                span = obj.span,
                hint = "Add \"name\": \"core\" to '$path'."
            )
        }

        val version = obj.string("version")
        if (version.isNullOrBlank()) {
            diagnostics.error(
                code = "KDR1063",
                stage = CompilerStage.PARSER,
                message = "Module manifest '$path' is missing required field 'version'.",
                span = obj.span,
                hint = "Add \"version\": \"1.0.0\" to '$path'."
            )
        }

        val entry = obj.string("entry")
        if (entry != null) {
            if (!entry.lowercase().endsWith(KodraFileFormats.SOURCE_EXT)) {
                diagnostics.error(
                    code = "KDR1064",
                    stage = CompilerStage.PARSER,
                    message = "Module entry '$entry' in '$path' must use the official '${KodraFileFormats.SOURCE_EXT}' extension.",
                    span = obj.span
                )
            } else if (projectFiles.isNotEmpty()) {
                val baseDir = path.substringBeforeLast('/', "")
                val resolved = KodraSourceDiscovery.joinAndNormalize(baseDir, entry)
                if (resolved !in projectFiles && KodraFileFormats.normalizePath(entry) !in projectFiles) {
                    diagnostics.error(
                        code = "KDR1065",
                        stage = CompilerStage.PARSER,
                        message = "Module entry '$entry' declared in '$path' does not exist.",
                        span = obj.span
                    )
                }
            }
        }

        val exports = obj.arr("exports")?.elements?.mapNotNull { (it as? JsonString)?.value } ?: emptyList()
        val platforms = obj.arr("platforms")?.elements?.mapNotNull { (it as? JsonString)?.value } ?: emptyList()
        val deps = linkedMapOf<String, String>()
        obj.obj("dependencies")?.properties?.forEach { prop ->
            val str = (prop.value as? JsonString)?.value
            if (str != null) deps[prop.key] = str
        }

        return ModuleManifestInfo(
            path = KodraFileFormats.normalizePath(path),
            name = name ?: "",
            version = version ?: "",
            formatVersion = formatVersion,
            entry = entry,
            exports = exports,
            dependencies = deps,
            platforms = platforms
        )
    }

    fun validateLockfile(
        path: String,
        content: String,
        diagnostics: DiagnosticBag
    ): LockfileInfo? {
        val node = JsonParser(path, content, diagnostics).parse()
        val obj = node as? JsonObject
        if (obj == null) {
            if (node != null) {
                diagnostics.error(
                    code = "KDR1070",
                    stage = CompilerStage.PARSER,
                    message = "Lockfile '$path' must contain a root JSON object.",
                    span = node.span
                )
            }
            return null
        }

        val lockVersion = obj.string("lockVersion") ?: obj.int("lockVersion")?.toString()
        if (lockVersion.isNullOrBlank()) {
            diagnostics.error(
                code = "KDR1071",
                stage = CompilerStage.PARSER,
                message = "Lockfile '$path' is missing required field 'lockVersion'.",
                span = obj.span,
                hint = "Add \"lockVersion\": \"1.0\" to '$path'."
            )
        } else if (lockVersion !in KodraFileFormats.SUPPORTED_LOCK_VERSIONS) {
            diagnostics.warning(
                code = "KDR1072",
                stage = CompilerStage.PARSER,
                message = "Lockfile '$path' uses unsupported lockVersion '$lockVersion'.",
                span = obj.span
            )
        }

        val packagesObj = obj.obj("packages")
        if (packagesObj == null) {
            diagnostics.error(
                code = "KDR1073",
                stage = CompilerStage.PARSER,
                message = "Lockfile '$path' is missing required object field 'packages'.",
                span = obj.span,
                hint = "Add \"packages\": {} to '$path'."
            )
        }

        val entries = mutableListOf<LockfilePackageEntry>()
        packagesObj?.properties?.forEach { prop ->
            val pkgName = prop.key
            val pObj = prop.value as? JsonObject
            if (pObj == null) {
                diagnostics.error(
                    code = "KDR1074",
                    stage = CompilerStage.PARSER,
                    message = "Lockfile entry for package '$pkgName' must be an object.",
                    span = prop.value.span
                )
            } else {
                val ver = pObj.string("version")
                if (ver.isNullOrBlank()) {
                    diagnostics.error(
                        code = "KDR1075",
                        stage = CompilerStage.PARSER,
                        message = "Lockfile entry for package '$pkgName' is missing required 'version'.",
                        span = pObj.span
                    )
                }
                entries.add(
                    LockfilePackageEntry(
                        name = pkgName,
                        version = ver ?: "",
                        source = pObj.string("source"),
                        integrity = pObj.string("integrity")
                    )
                )
            }
        }

        return LockfileInfo(
            path = KodraFileFormats.normalizePath(path),
            lockVersion = lockVersion ?: "",
            packages = entries
        )
    }

    /**
     * Ensures package archives (.kpkg) are never confused with editable/compilable source files.
     */
    fun validateNotArchiveAsSource(path: String, diagnostics: DiagnosticBag): Boolean {
        if (KodraFileFormats.classify(path) == KodraFileKind.PACKAGE_ARCHIVE) {
            diagnostics.error(
                code = "KDR1080",
                stage = CompilerStage.PARSER,
                message = "Package archive '$path' (${KodraFileFormats.PACKAGE_ARCHIVE_EXT}) cannot be compiled directly as a Kodra source file.",
                span = SourceSpan.unknown(path),
                hint = "Place package archives in 'packages/' and import their exported module instead."
            )
            return false
        }
        return true
    }

    /**
     * Validates optional top-level extension fields in kodra.json (modules, dependencies, platforms).
     */
    fun validateProjectManifestExtensions(path: String, obj: JsonObject, diagnostics: DiagnosticBag) {
        val specVersion = obj.obj("kodra")?.string("version")
        if (specVersion != null && specVersion !in KodraSpec.SUPPORTED_VERSIONS) {
            diagnostics.warning(
                code = "KDR1004",
                stage = CompilerStage.PARSER,
                message = "Kodra spec version '$specVersion' may not match compiler v${KodraSpec.SPEC_VERSION}.",
                span = obj.span
            )
        }
        obj.obj("app")?.let { appObj ->
            if (appObj.string("name").isNullOrBlank()) {
                diagnostics.error("KDR1006", CompilerStage.PARSER, "Missing required 'app.name' in '$path'.", appObj.span)
            }
            if (appObj.string("package").isNullOrBlank()) {
                diagnostics.error("KDR1007", CompilerStage.PARSER, "Missing required 'app.package' in '$path'.", appObj.span)
            }
        }
        obj.string("main")?.let { mainFile ->
            if (!mainFile.lowercase().endsWith(KodraFileFormats.SOURCE_EXT) &&
                !mainFile.lowercase().endsWith(KodraFileFormats.WORKSPACE_EXT)
            ) {
                diagnostics.error(
                    code = "KDR1008",
                    stage = CompilerStage.PARSER,
                    message = "Entry point 'main' ('$mainFile') in '$path' must use '${KodraFileFormats.SOURCE_EXT}'.",
                    span = obj.span
                )
            }
        }
    }
}

/**
 * Discovers official Kodra source files, enforces extension rules, resolves imports
 * (stdlib, relative, project-level, module, package), and detects circular dependencies.
 */
object KodraSourceDiscovery {

    fun discover(files: Map<String, String>, diagnostics: DiagnosticBag? = null): DiscoveredProjectFiles {
        var manifestPath: String? = null
        val sources = mutableListOf<String>()
        val legacySources = mutableListOf<String>()
        val moduleManifests = mutableListOf<String>()
        val packageArchives = mutableListOf<String>()
        val lockfiles = mutableListOf<String>()
        val unsupported = mutableListOf<String>()
        val workspaces = mutableListOf<String>()

        files.keys.sorted().forEach { raw ->
            val norm = KodraFileFormats.normalizePath(raw)
            when (KodraFileFormats.classify(norm)) {
                KodraFileKind.PROJECT_MANIFEST -> {
                    val isToml = norm.lowercase().endsWith(KodraFileFormats.TOML_MANIFEST_FILE)
                    val curIsToml = manifestPath?.lowercase()?.endsWith(KodraFileFormats.TOML_MANIFEST_FILE) == true
                    if (manifestPath == null || (isToml && !curIsToml)) {
                        manifestPath = norm
                    }
                }
                KodraFileKind.SOURCE -> sources.add(norm)
                KodraFileKind.LEGACY_SOURCE -> {
                    legacySources.add(norm)
                    diagnostics?.warning(
                        code = "KDR1090",
                        stage = CompilerStage.PARSER,
                        message = "File '$norm' uses deprecated source extension '.kodra'. Use '${KodraFileFormats.SOURCE_EXT}' for Kodra source files.",
                        span = SourceSpan.unknown(norm),
                        hint = "Run 'kodra migrate' to preview a safe migration to '${KodraProjectMigrator.suggestTargetPath(norm)}'."
                    )
                }
                KodraFileKind.WORKSPACE -> {
                    workspaces.add(norm)
                }
                KodraFileKind.MODULE_MANIFEST -> moduleManifests.add(norm)
                KodraFileKind.PACKAGE_ARCHIVE -> packageArchives.add(norm)
                KodraFileKind.LOCKFILE -> lockfiles.add(norm)
                KodraFileKind.UNSUPPORTED_SOURCE -> {
                    unsupported.add(norm)
                    diagnostics?.error(
                        code = "KDR1091",
                        stage = CompilerStage.PARSER,
                        message = "Unsupported source file extension on '$norm'. Kodra source files must use '${KodraFileFormats.SOURCE_EXT}'.",
                        span = SourceSpan.unknown(norm),
                        hint = "Rename '$norm' to end with '${KodraFileFormats.SOURCE_EXT}'."
                    )
                }
                KodraFileKind.SCREEN_JSON -> legacySources.add(norm)
                KodraFileKind.LEGACY_BUILD_CONFIG,
                KodraFileKind.RESOURCE,
                KodraFileKind.OTHER -> Unit
            }
        }

        return DiscoveredProjectFiles(
            manifestPath = manifestPath,
            sourceFiles = sources,
            legacySourceFiles = legacySources,
            moduleManifests = moduleManifests,
            packageArchives = packageArchives,
            lockfiles = lockfiles,
            unsupportedSourceFiles = unsupported,
            workspaceFiles = workspaces
        )
    }

    fun resolveImport(
        specifier: String,
        fromFile: String,
        projectFiles: Set<String>,
        modules: Map<String, ModuleManifestInfo> = emptyMap(),
        lockfile: LockfileInfo? = null
    ): ResolvedImport {
        val normFrom = KodraFileFormats.normalizePath(fromFile)
        val normFiles = projectFiles.map { KodraFileFormats.normalizePath(it) }.toSet()
        val spec = specifier.trim()

        if (spec.startsWith("kodra:")) {
            return if (spec in KodraFileFormats.STDLIB_MODULES) {
                ResolvedImport(spec, normFrom, null, ImportKind.STDLIB)
            } else {
                ResolvedImport(spec, normFrom, null, ImportKind.UNRESOLVED)
            }
        }

        // Relative import: ./foo or ../modules/auth/auth
        if (spec.startsWith("./") || spec.startsWith("../")) {
            val baseDir = normFrom.substringBeforeLast('/', "")
            val candidateBase = joinAndNormalize(baseDir, spec)
            val resolved = matchSourceCandidate(candidateBase, normFiles)
            return if (resolved != null) {
                ResolvedImport(spec, normFrom, resolved, ImportKind.RELATIVE)
            } else {
                ResolvedImport(spec, normFrom, null, ImportKind.UNRESOLVED)
            }
        }

        // Module import matching declared .kmod name
        modules[spec]?.let { mod ->
            val modDir = mod.path.substringBeforeLast('/', "")
            val entry = mod.entry ?: "${mod.name}${KodraFileFormats.SOURCE_EXT}"
            val resolved = matchSourceCandidate(joinAndNormalize(modDir, entry), normFiles)
                ?: normFiles.firstOrNull { it.startsWith("$modDir/") && it.endsWith(KodraFileFormats.SOURCE_EXT) }
            return if (resolved != null) {
                ResolvedImport(spec, normFrom, resolved, ImportKind.MODULE)
            } else {
                ResolvedImport(spec, normFrom, null, ImportKind.UNRESOLVED)
            }
        }

        // Package import from lockfile or packages/ directory
        val pkgName = spec.substringBefore('/')
        if (lockfile?.packages?.any { it.name == pkgName } == true) {
            return ResolvedImport(spec, normFrom, "packages/$pkgName", ImportKind.PACKAGE)
        }
        val pkgArchive = normFiles.firstOrNull {
            val lower = it.lowercase()
            lower.startsWith("packages/$pkgName".lowercase()) && lower.endsWith(KodraFileFormats.PACKAGE_ARCHIVE_EXT)
        }
        if (pkgArchive != null) {
            return ResolvedImport(spec, normFrom, pkgArchive, ImportKind.PACKAGE)
        }

        // Project-level import (e.g. "src/main/utils" or "modules/core/core")
        val projResolved = matchSourceCandidate(KodraFileFormats.normalizePath(spec), normFiles)
        if (projResolved != null) {
            return ResolvedImport(spec, normFrom, projResolved, ImportKind.PROJECT)
        }

        // Dotted native import (e.g. "app.models.User" or "app.screens.*" or "models.Transaction")
        if ('.' in spec && !spec.contains('/')) {
            val cleanSpec = spec.removeSuffix(".*")
            val segments = cleanSpec.split('.').filter { it.isNotBlank() }
            val candidates = buildList {
                if (segments.isNotEmpty()) {
                    add("src/${segments.joinToString("/")}")
                    add(segments.joinToString("/"))
                }
                if (segments.size >= 2) {
                    val droppedFirst = segments.drop(1)
                    add("src/${droppedFirst.joinToString("/")}")
                    add(droppedFirst.joinToString("/"))
                    // Also allow importing a symbol from a parent module file (e.g. app.models.User -> src/models.kod)
                    add("src/${droppedFirst.dropLast(1).joinToString("/")}")
                    add(droppedFirst.dropLast(1).joinToString("/"))
                }
                if (segments.size >= 3) {
                    val parent = segments.dropLast(1).joinToString("/")
                    add("src/$parent")
                    add(parent)
                }
            }.filter { it.isNotBlank() && it != "src/" }
            for (cand in candidates) {
                val match = matchSourceCandidate(KodraFileFormats.normalizePath(cand), normFiles)
                    ?: normFiles.firstOrNull {
                        val lower = it.lowercase()
                        lower == "$cand.kod".lowercase() || lower.startsWith("$cand/".lowercase()) && lower.endsWith(".kod")
                    }
                if (match != null) {
                    return ResolvedImport(spec, normFrom, match, ImportKind.PROJECT)
                }
            }
        }

        return ResolvedImport(spec, normFrom, null, ImportKind.UNRESOLVED)
    }

    /**
     * Detects circular imports using DFS and emits KDR1095 with the exact cycle path.
     */
    fun detectCircularImports(
        dependencyGraph: Map<String, List<String>>,
        diagnostics: DiagnosticBag
    ): List<List<String>> {
        val visiting = mutableSetOf<String>()
        val visited = mutableSetOf<String>()
        val stack = mutableListOf<String>()
        val cycles = mutableListOf<List<String>>()
        val reported = mutableSetOf<String>()

        fun dfs(node: String) {
            if (node in visited) return
            if (node in visiting) {
                val startIdx = stack.indexOf(node)
                if (startIdx >= 0) {
                    val cycle = stack.subList(startIdx, stack.size) + node
                    val key = cycle.joinToString(" -> ")
                    if (reported.add(key)) {
                        cycles.add(cycle)
                        diagnostics.error(
                            code = "KDR1095",
                            stage = CompilerStage.SEMANTIC,
                            message = "Circular import detected: $key",
                            span = SourceSpan.unknown(node),
                            hint = "Break the cycle by extracting shared types or logic into a separate '.kod' module."
                        )
                    }
                }
                return
            }
            visiting.add(node)
            stack.add(node)
            dependencyGraph[node].orEmpty().forEach { dep ->
                dfs(dep)
            }
            stack.removeAt(stack.lastIndex)
            visiting.remove(node)
            visited.add(node)
        }

        dependencyGraph.keys.sorted().forEach { dfs(it) }
        return cycles
    }

    internal fun joinAndNormalize(baseDir: String, relative: String): String {
        val combined = if (baseDir.isBlank()) relative else "$baseDir/$relative"
        val parts = ArrayDeque<String>()
        combined.replace('\\', '/').split('/').forEach { seg ->
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(seg)
            }
        }
        return parts.joinToString("/")
    }

    private fun matchSourceCandidate(base: String, files: Set<String>): String? {
        if (base in files && KodraFileFormats.classify(base) != KodraFileKind.PACKAGE_ARCHIVE) return base
        val withKod = "$base${KodraFileFormats.SOURCE_EXT}"
        if (withKod in files) return withKod
        val withLegacy = "$base${KodraFileFormats.WORKSPACE_EXT}"
        if (withLegacy in files) return withLegacy
        val dirIndex = "$base/main${KodraFileFormats.SOURCE_EXT}"
        if (dirIndex in files) return dirIndex
        return null
    }
}

/**
 * Computes safe, non-destructive migration plans for legacy `.kodra` source files to `.kod`.
 * Never deletes or overwrites user files automatically.
 */
object KodraProjectMigrator {

    fun suggestTargetPath(legacyPath: String): String {
        val norm = KodraFileFormats.normalizePath(legacyPath)
        val withoutExt = norm.removeSuffix(KodraFileFormats.WORKSPACE_EXT)
        return when {
            withoutExt.startsWith("screens/") -> "src/main/${withoutExt.removePrefix("screens/")}${KodraFileFormats.SOURCE_EXT}"
            withoutExt.startsWith("logic/") -> "src/main/${withoutExt.removePrefix("logic/")}${KodraFileFormats.SOURCE_EXT}"
            else -> "$withoutExt${KodraFileFormats.SOURCE_EXT}"
        }
    }

    fun planMigration(files: Map<String, String>): MigrationPlan {
        val items = mutableListOf<MigrationItem>()
        files.keys.sorted().forEach { raw ->
            val norm = KodraFileFormats.normalizePath(raw)
            if (KodraFileFormats.classify(norm) == KodraFileKind.LEGACY_SOURCE) {
                val target = suggestTargetPath(norm)
                if (!files.containsKey(target)) {
                    items.add(
                        MigrationItem(
                            sourcePath = norm,
                            targetPath = target,
                            reason = "Deprecated '.kodra' source extension → official '.kod' extension."
                        )
                    )
                }
            }
        }
        return MigrationPlan(items = items)
    }
}
