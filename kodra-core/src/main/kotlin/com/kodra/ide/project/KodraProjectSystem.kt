package com.kodra.ide.project

import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan
import com.kodra.ide.compiler.parser.JsonArray
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser
import com.kodra.ide.compiler.parser.JsonString
import com.kodra.ide.core.IosProjectConfig
import com.kodra.ide.core.KodraFileFormats
import com.kodra.ide.core.KodraFileKind
import com.kodra.ide.core.KodraFormatValidator
import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.core.KodraSourceDiscovery
import com.kodra.ide.core.LockfileInfo
import com.kodra.ide.core.ModuleManifestInfo
import com.kodra.ide.core.PlatformCapability
import java.security.MessageDigest

/**
 * Android-specific target configuration inside a multi-platform `kodra.json`.
 */
data class AndroidProjectConfig(
    val packageName: String,
    val applicationId: String = packageName,
    val minSdk: Int = 24,
    val targetSdk: Int = 35,
    val versionName: String = "1.0.0",
    val versionCode: Int = 1
)

/**
 * Platform-neutral project manifest parsed from `kodra.json`.
 *
 * Supports targeting Android, iOS, Desktop, and future platforms without coupling
 * Kodra's AST, IR, or module graph to any single native SDK.
 */
data class KodraProjectManifest(
    val formatVersion: String,
    val name: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val mainEntry: String?,
    val platforms: Set<KodraPlatform>,
    val android: AndroidProjectConfig?,
    val ios: IosProjectConfig?,
    val modules: List<String>,
    val dependencies: Map<String, String>
)

/**
 * Parses and validates a multi-platform `kodra.json` manifest into [KodraProjectManifest].
 */
object KodraProjectManifestParser {

    private val SECRET_KEY_TOKENS = listOf(
        "password", "passphrase", "secret", "privatekey", "private_key",
        "apikey", "api_key", "token", "certificate", "p12", "keystore"
    )

    private val PLATFORM_BY_ID: Map<String, KodraPlatform> =
        KodraPlatform.entries.associateBy { it.id.lowercase() }

    private val CAPABILITY_BY_ID: Map<String, PlatformCapability> =
        PlatformCapability.entries.associateBy { it.id.lowercase() }

    fun parse(
        path: String,
        content: String,
        diagnostics: DiagnosticBag
    ): KodraProjectManifest? {
        val normPath = KodraFileFormats.normalizePath(path)
        val node = JsonParser(normPath, content, diagnostics).parse()
        val obj = node as? JsonObject ?: return null

        KodraFormatValidator.validateProjectManifestExtensions(normPath, obj, diagnostics)

        val formatVersion = obj.obj("kodra")?.string("version")
            ?: obj.string("formatVersion")
            ?: KodraFileFormats.CURRENT_FORMAT_VERSION

        val appObj = obj.obj("app")
        val appName = appObj?.string("name") ?: "Untitled Kodra App"
        val appPackage = appObj?.string("package") ?: "com.example.kodraapp"
        val versionName = appObj?.string("versionName") ?: "1.0.0"
        val versionCode = appObj?.int("versionCode") ?: 1
        val minSdk = appObj?.int("minSdk") ?: 24
        val mainEntry = obj.string("main")

        // Platforms — default to ANDROID for backward compatibility with existing manifests
        val platformsArr = obj.arr("platforms")
        val parsedPlatforms = linkedSetOf<KodraPlatform>()
        if (platformsArr != null) {
            platformsArr.elements.forEach { elem ->
                val raw = (elem as? JsonString)?.value?.trim()?.lowercase()
                val match = raw?.let { PLATFORM_BY_ID[it] }
                if (match != null) {
                    parsedPlatforms.add(match)
                } else {
                    diagnostics.error(
                        code = "KDR1301",
                        stage = CompilerStage.PARSER,
                        message = "Unknown target platform '${raw ?: elem}' in '$normPath'.",
                        span = elem.span,
                        hint = "Supported platforms: ${KodraPlatform.entries.joinToString { it.id }}."
                    )
                }
            }
        }
        if (parsedPlatforms.isEmpty() && platformsArr == null) {
            parsedPlatforms.add(KodraPlatform.ANDROID)
        }

        // Android config block
        val androidObj = obj.obj("android")
        val androidConfig = if (androidObj != null || KodraPlatform.ANDROID in parsedPlatforms) {
            val pkg = androidObj?.string("package") ?: appPackage
            AndroidProjectConfig(
                packageName = pkg,
                applicationId = androidObj?.string("applicationId") ?: pkg,
                minSdk = androidObj?.int("minSdk") ?: minSdk,
                targetSdk = androidObj?.int("targetSdk") ?: 35,
                versionName = androidObj?.string("versionName") ?: versionName,
                versionCode = androidObj?.int("versionCode") ?: versionCode
            )
        } else {
            null
        }

        // iOS config block — reuses platform-neutral IosProjectConfig from PlatformTargets.kt
        val iosObj = obj.obj("ios")
        val iosConfig = if (iosObj != null) {
            warnOnSecretFields(normPath, iosObj, diagnostics)
            val bundleId = iosObj.string("bundleId")?.trim().orEmpty()
            if (bundleId.isEmpty()) {
                diagnostics.error(
                    code = "KDR1302",
                    stage = CompilerStage.PARSER,
                    message = "Missing required non-empty 'ios.bundleId' in '$normPath'.",
                    span = iosObj.span,
                    hint = "Add \"bundleId\": \"com.example.myapp\" under \"ios\"."
                )
            }
            val displayName = iosObj.string("displayName") ?: appName
            val deploymentTarget = iosObj.string("deploymentTarget") ?: "16.0"
            val iosVersion = iosObj.string("version") ?: versionName
            val iosBuildNumber = iosObj.int("buildNumber") ?: versionCode
            val deviceFamilies = iosObj.arr("deviceFamilies")
                ?.elements
                ?.mapNotNull { (it as? JsonString)?.value?.trim()?.lowercase() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?.ifEmpty { setOf("iphone", "ipad") }
                ?: setOf("iphone", "ipad")
            val entitlements = linkedMapOf<String, String>()
            iosObj.obj("entitlements")?.properties?.forEach { prop ->
                val v = (prop.value as? JsonString)?.value ?: prop.value.toString()
                entitlements[prop.key] = v
            }
            val capabilities = linkedSetOf<PlatformCapability>()
            iosObj.arr("capabilities")?.elements?.forEach { elem ->
                val id = (elem as? JsonString)?.value?.trim()?.lowercase()
                val cap = id?.let { CAPABILITY_BY_ID[it] }
                if (cap != null) {
                    capabilities.add(cap)
                } else if (id != null) {
                    diagnostics.warning(
                        code = "KDR1304",
                        stage = CompilerStage.PARSER,
                        message = "Unknown iOS capability '$id' in '$normPath'.",
                        span = elem.span
                    )
                }
            }
            IosProjectConfig(
                bundleId = bundleId,
                displayName = displayName,
                deploymentTarget = deploymentTarget,
                version = iosVersion,
                buildNumber = iosBuildNumber,
                deviceFamilies = deviceFamilies,
                entitlements = entitlements,
                capabilities = capabilities,
                signingTeamId = iosObj.string("signingTeamId"),
                provisioningProfileName = iosObj.string("provisioningProfileName")
            )
        } else {
            null
        }

        val modules = obj.arr("modules")
            ?.elements
            ?.mapNotNull { (it as? JsonString)?.value?.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

        val dependencies = linkedMapOf<String, String>()
        obj.obj("dependencies")?.properties?.forEach { prop ->
            val ver = (prop.value as? JsonString)?.value
            if (ver != null) dependencies[prop.key] = ver
        }

        return KodraProjectManifest(
            formatVersion = formatVersion,
            name = appName,
            packageName = appPackage,
            versionName = versionName,
            versionCode = versionCode,
            mainEntry = mainEntry,
            platforms = parsedPlatforms,
            android = androidConfig,
            ios = iosConfig,
            modules = modules,
            dependencies = dependencies
        )
    }

    private fun warnOnSecretFields(path: String, iosObj: JsonObject, diagnostics: DiagnosticBag) {
        iosObj.properties.forEach { prop ->
            val normalizedKey = prop.key.lowercase()
            if (SECRET_KEY_TOKENS.any { token -> normalizedKey.contains(token) }) {
                diagnostics.warning(
                    code = "KDR1303",
                    stage = CompilerStage.PARSER,
                    message = "Sensitive credential field 'ios.${prop.key}' should not be stored in '$path'.",
                    span = prop.keySpan,
                    hint = "Provide signing credentials via secure OS keychain or CI environment variables."
                )
            }
        }
    }
}

/**
 * Node in a Kodra module dependency graph discovered from a `.kmod` manifest.
 */
data class KodraModuleNode(
    val name: String,
    val manifestPath: String,
    val rootDir: String,
    val version: String,
    val entry: String?,
    val exports: List<String>,
    val platforms: Set<KodraPlatform>,
    val dependencies: Map<String, String>,
    val sourceFiles: List<String>
)

/**
 * Resolved dependency graph across all project `.kmod` modules with deterministic
 * topological build order (dependencies before dependents).
 */
data class KodraModuleGraph(
    val modules: Map<String, KodraModuleNode>,
    val buildOrder: List<String>,
    val edges: Map<String, List<String>>,
    val reverseEdges: Map<String, List<String>>,
    val cycles: List<List<String>>
) {
    val hasCycles: Boolean get() = cycles.isNotEmpty()

    fun transitiveDependentsOf(moduleName: String): Set<String> {
        val visited = linkedSetOf<String>()
        val queue = ArrayDeque<String>()
        reverseEdges[moduleName].orEmpty().forEach { queue.addLast(it) }
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            if (visited.add(next)) {
                reverseEdges[next].orEmpty().forEach { queue.addLast(it) }
            }
        }
        return visited
    }
}

/**
 * Discovers `.kmod` module manifests, validates dependencies, cycles, and target platform
 * compatibility, and computes a deterministic topological build order.
 */
object KodraModuleGraphBuilder {

    private val PLATFORM_BY_ID: Map<String, KodraPlatform> =
        KodraPlatform.entries.associateBy { it.id.lowercase() }

    fun build(
        files: Map<String, String>,
        manifest: KodraProjectManifest? = null,
        lockfile: LockfileInfo? = null,
        diagnostics: DiagnosticBag = DiagnosticBag()
    ): KodraModuleGraph {
        val normalizedFiles = linkedMapOf<String, String>()
        files.forEach { (k, v) -> normalizedFiles[KodraFileFormats.normalizePath(k)] = v }

        val discovered = KodraSourceDiscovery.discover(normalizedFiles)
        val parsedManifests = mutableListOf<ModuleManifestInfo>()
        discovered.moduleManifests.forEach { modPath ->
            val info = KodraFormatValidator.validateModuleManifest(
                path = modPath,
                content = normalizedFiles[modPath].orEmpty(),
                diagnostics = diagnostics,
                projectFiles = normalizedFiles.keys
            )
            if (info != null && info.name.isNotBlank()) {
                parsedManifests.add(info)
            }
        }

        val modules = linkedMapOf<String, KodraModuleNode>()
        parsedManifests.forEach { info ->
            if (modules.containsKey(info.name)) {
                diagnostics.error(
                    code = "KDR1310",
                    stage = CompilerStage.SEMANTIC,
                    message = "Duplicate module name '${info.name}' declared in '${info.path}' (already declared in '${modules[info.name]?.manifestPath}').",
                    span = SourceSpan.unknown(info.path),
                    hint = "Rename one of the modules so every '.kmod' name is unique within the workspace."
                )
                return@forEach
            }
            val rootDir = info.path.substringBeforeLast('/', "")
            val prefix = if (rootDir.isEmpty()) "" else "$rootDir/"
            val sourceFiles = normalizedFiles.keys
                .filter { path ->
                    path.startsWith(prefix) &&
                        KodraFileFormats.classify(path) == KodraFileKind.SOURCE
                }
                .sorted()

            val declaredPlatforms = info.platforms
                .mapNotNull { PLATFORM_BY_ID[it.trim().lowercase()] }
                .toSet()

            modules[info.name] = KodraModuleNode(
                name = info.name,
                manifestPath = info.path,
                rootDir = rootDir,
                version = info.version,
                entry = info.entry,
                exports = info.exports,
                platforms = declaredPlatforms,
                dependencies = info.dependencies,
                sourceFiles = sourceFiles
            )
        }

        val knownPackages = buildSet {
            lockfile?.packages?.forEach { add(it.name) }
            manifest?.dependencies?.keys?.forEach { add(it) }
        }

        // Validate dependencies & platform compatibility
        val edges = linkedMapOf<String, MutableList<String>>()
        val reverseEdges = linkedMapOf<String, MutableList<String>>()
        modules.keys.forEach {
            edges[it] = mutableListOf()
            reverseEdges[it] = mutableListOf()
        }

        val targetPlatforms = manifest?.platforms.orEmpty()
        modules.values.forEach { mod ->
            // Cross-platform compatibility: only flag modules that explicitly declare platforms
            if (targetPlatforms.isNotEmpty() && mod.platforms.isNotEmpty()) {
                val unsupported = targetPlatforms.filter { it !in mod.platforms }.sortedBy { it.id }
                if (unsupported.isNotEmpty()) {
                    diagnostics.error(
                        code = "KDR1313",
                        stage = CompilerStage.SEMANTIC,
                        message = "Module '${mod.name}' does not support project target platform(s): ${unsupported.joinToString { it.id }}.",
                        span = SourceSpan.unknown(mod.manifestPath),
                        hint = "Module '${mod.name}' declares platforms [${mod.platforms.joinToString { it.id }}]. Add support or restrict target platforms."
                    )
                }
            }

            mod.dependencies.keys.sorted().forEach { depName ->
                val depNode = modules[depName]
                if (depNode != null) {
                    edges.getOrPut(mod.name) { mutableListOf() }.add(depName)
                    reverseEdges.getOrPut(depName) { mutableListOf() }.add(mod.name)
                } else if (depName !in knownPackages && !depName.startsWith("kodra:")) {
                    diagnostics.error(
                        code = "KDR1311",
                        stage = CompilerStage.SEMANTIC,
                        message = "Module '${mod.name}' depends on missing module or package '$depName'.",
                        span = SourceSpan.unknown(mod.manifestPath),
                        hint = "Create a 'modules/$depName/module.kmod' manifest or declare '$depName' in kodra.json/kodra.lock."
                    )
                }
            }
        }

        // Detect circular module dependencies with exact cycle path
        val cycles = detectCycles(edges, diagnostics)

        // Deterministic topological sort (Kahn's algorithm: dependencies before dependents)
        val inDegree = mutableMapOf<String, Int>()
        modules.keys.forEach { name ->
            inDegree[name] = edges[name].orEmpty().size
        }
        val ready = sortedSetOf<String>()
        inDegree.forEach { (name, deg) ->
            if (deg == 0) ready.add(name)
        }
        val buildOrder = mutableListOf<String>()
        while (ready.isNotEmpty()) {
            val current = ready.first()
            ready.remove(current)
            buildOrder.add(current)
            reverseEdges[current].orEmpty().forEach { dependent ->
                val nextDeg = (inDegree[dependent] ?: 0) - 1
                inDegree[dependent] = nextDeg
                if (nextDeg == 0) ready.add(dependent)
            }
        }

        return KodraModuleGraph(
            modules = modules,
            buildOrder = buildOrder,
            edges = edges.mapValues { it.value.toList() },
            reverseEdges = reverseEdges.mapValues { it.value.toList() },
            cycles = cycles
        )
    }

    private fun detectCycles(
        edges: Map<String, List<String>>,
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
                val start = stack.indexOf(node)
                if (start >= 0) {
                    val cycle = stack.subList(start, stack.size) + node
                    val key = cycle.joinToString(" -> ")
                    if (reported.add(key)) {
                        cycles.add(cycle)
                        diagnostics.error(
                            code = "KDR1312",
                            stage = CompilerStage.SEMANTIC,
                            message = "Circular module dependency detected: $key",
                            span = SourceSpan.unknown(node),
                            hint = "Break the cycle by extracting shared code into a lower-level module."
                        )
                    }
                }
                return
            }
            visiting.add(node)
            stack.add(node)
            edges[node].orEmpty().sorted().forEach { dfs(it) }
            stack.removeAt(stack.lastIndex)
            visiting.remove(node)
            visited.add(node)
        }

        edges.keys.sorted().forEach { dfs(it) }
        return cycles
    }
}

enum class ModuleBuildStatus {
    COMPILED,
    CACHE_HIT,
    INVALIDATED_SELF,
    INVALIDATED_DEP
}

data class ModuleCacheSnapshot(
    val selfHash: String,
    val combinedHash: String
)

data class ModuleCacheEntry(
    val moduleName: String,
    val selfHash: String,
    val combinedHash: String,
    val status: ModuleBuildStatus
)

data class IncrementalBuildPlan(
    val entries: List<ModuleCacheEntry>,
    val snapshots: Map<String, ModuleCacheSnapshot>
) {
    val modulesToCompile: List<String>
        get() = entries.filter { it.status != ModuleBuildStatus.CACHE_HIT }.map { it.moduleName }

    val cacheHits: List<String>
        get() = entries.filter { it.status == ModuleBuildStatus.CACHE_HIT }.map { it.moduleName }
}

/**
 * Pure-JVM SHA-256 incremental module build cache (`build/module-cache.index`).
 *
 * Hashes each module's `.kmod` manifest, sorted `.kod` source files, and transitive
 * dependency hashes so unchanged modules are skipped while dependents of modified
 * modules are invalidated in topological order.
 */
object KodraIncrementalCache {

    const val CACHE_INDEX_PATH = "build/module-cache.index"

    fun computeModuleSelfHash(
        module: KodraModuleNode,
        files: Map<String, String>
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun feed(label: String, content: String) {
            digest.update(label.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
            digest.update(content.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
        }
        val manifestContent = findNormalized(files, module.manifestPath).orEmpty()
        feed("MANIFEST:${module.manifestPath}", manifestContent)
        module.sourceFiles.sorted().forEach { srcPath ->
            feed("SRC:$srcPath", findNormalized(files, srcPath).orEmpty())
        }
        return digest.digest().toHex()
    }

    fun planBuild(
        graph: KodraModuleGraph,
        files: Map<String, String>,
        previous: Map<String, ModuleCacheSnapshot>
    ): IncrementalBuildPlan {
        val entries = mutableListOf<ModuleCacheEntry>()
        val current = linkedMapOf<String, ModuleCacheSnapshot>()

        val order = if (graph.buildOrder.isNotEmpty()) graph.buildOrder else graph.modules.keys.sorted()
        order.forEach { moduleName ->
            val module = graph.modules[moduleName] ?: return@forEach
            val selfHash = computeModuleSelfHash(module, files)
            val depHashes = graph.edges[moduleName].orEmpty().sorted().map { dep ->
                "$dep=${current[dep]?.combinedHash ?: "MISSING"}"
            }
            val combinedHash = sha256(
                "SELF=$selfHash\n" + depHashes.joinToString("\n")
            )
            current[moduleName] = ModuleCacheSnapshot(selfHash, combinedHash)

            val prev = previous[moduleName]
            val status = when {
                prev == null -> ModuleBuildStatus.COMPILED
                prev.combinedHash == combinedHash -> ModuleBuildStatus.CACHE_HIT
                prev.selfHash != selfHash -> ModuleBuildStatus.INVALIDATED_SELF
                else -> ModuleBuildStatus.INVALIDATED_DEP
            }
            entries.add(
                ModuleCacheEntry(
                    moduleName = moduleName,
                    selfHash = selfHash,
                    combinedHash = combinedHash,
                    status = status
                )
            )
        }

        return IncrementalBuildPlan(entries = entries, snapshots = current)
    }

    fun serialize(snapshots: Map<String, ModuleCacheSnapshot>): String =
        snapshots.keys.sorted().joinToString("\n") { key ->
            val snap = snapshots.getValue(key)
            "$key=${snap.selfHash}:${snap.combinedHash}"
        }

    fun deserialize(text: String): Map<String, ModuleCacheSnapshot> {
        val map = linkedMapOf<String, ModuleCacheSnapshot>()
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
            .forEach { line ->
                val name = line.substringBefore('=').trim()
                val value = line.substringAfter('=').trim()
                if (name.isEmpty() || value.isEmpty()) return@forEach
                if (':' in value) {
                    val self = value.substringBefore(':').trim()
                    val combined = value.substringAfter(':').trim()
                    map[name] = ModuleCacheSnapshot(self, combined)
                } else {
                    map[name] = ModuleCacheSnapshot(value, value)
                }
            }
        return map
    }

    private fun findNormalized(files: Map<String, String>, target: String): String? {
        files[target]?.let { return it }
        val norm = KodraFileFormats.normalizePath(target)
        return files.entries.firstOrNull { KodraFileFormats.normalizePath(it.key) == norm }?.value
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.toHex()
    }

    private fun ByteArray.toHex(): String = buildString(size * 2) {
        for (b in this@toHex) {
            val v = b.toInt() and 0xFF
            append("0123456789abcdef"[v ushr 4])
            append("0123456789abcdef"[v and 0x0F])
        }
    }
}
