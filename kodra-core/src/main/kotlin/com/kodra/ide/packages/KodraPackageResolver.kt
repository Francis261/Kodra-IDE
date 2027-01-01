package com.kodra.ide.packages

import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser
import com.kodra.ide.compiler.parser.JsonString
import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.core.PlatformCapability
import com.kodra.ide.core.PlatformCapabilityMapper
import java.security.MessageDigest

/**
 * Available version record exposed by any pluggable package source (registry, GitHub, local).
 */
data class AvailablePackageVersion(
    val manifest: KodraPackageManifest,
    val integritySha256: String,
    val resolvedFrom: String
) {
    val integrityTag: String get() =
        if (integritySha256.startsWith("sha256-")) integritySha256 else "sha256-$integritySha256"
}

/**
 * Pluggable package index interface so the official registry, GitHub Releases,
 * and local directories/archives all work without hard-coupling to GitHub.
 */
interface PackageIndexProvider {
    val id: String
    fun supports(source: PackageSource): Boolean
    fun listVersions(name: String, source: PackageSource): List<AvailablePackageVersion>
}

/**
 * In-memory or local-catalog provider used for local `packages/` directories,
 * offline caches, and deterministic unit testing.
 */
class InMemoryPackageProvider(
    override val id: String = "local",
    private val entries: Map<String, List<AvailablePackageVersion>>
) : PackageIndexProvider {
    override fun supports(source: PackageSource): Boolean = true
    override fun listVersions(name: String, source: PackageSource): List<AvailablePackageVersion> =
        entries[name].orEmpty()
}

data class ResolvedPackage(
    val name: String,
    val version: SemVer,
    val source: String,
    val integrity: String,
    val resolvedFrom: String,
    val capabilities: Set<PlatformCapability>,
    val platforms: Set<KodraPlatform>,
    val dependencies: List<KodraPackageDependency>,
    val deprecatedNotice: String?,
    val publisherVerified: Boolean
)

data class KodraLockfile(
    val lockVersion: String = "1.0",
    val packages: Map<String, LockedPackageRecord>
)

data class LockedPackageRecord(
    val name: String,
    val version: String,
    val source: String,
    val integrity: String,
    val resolvedFrom: String = "",
    val capabilities: List<String> = emptyList()
)

data class ResolutionResult(
    val success: Boolean,
    val resolved: Map<String, ResolvedPackage>,
    val lockfile: KodraLockfile?,
    val installOrder: List<String>
)

/**
 * Deterministic dependency resolver with:
 * - transitive resolution
 * - SemVer constraint intersection & conflict detection (KDR1612)
 * - engine compatibility check (KDR1611)
 * - target platform compatibility check (KDR1610)
 * - deprecation notices (KDR1613) & security/capability audit (KDR1614)
 * - strict lockfile integrity mismatch rejection (KDR1620)
 */
object DependencyResolver {

    fun resolve(
        rootDependencies: List<KodraPackageDependency>,
        providers: List<PackageIndexProvider>,
        diagnostics: DiagnosticBag,
        targetPlatforms: Set<KodraPlatform> = setOf(KodraPlatform.ANDROID),
        kodraEngineVersion: SemVer = SemVer(1, 4, 0),
        existingLockfile: KodraLockfile? = null
    ): ResolutionResult {
        val constraintsByPkg = linkedMapOf<String, MutableList<Pair<String, SemVerRange>>>()
        val sourceByPkg = linkedMapOf<String, PackageSource>()
        val selected = linkedMapOf<String, AvailablePackageVersion>()
        val queue = ArrayDeque<KodraPackageDependency>()

        rootDependencies.forEach { queue.add(it) }

        while (queue.isNotEmpty()) {
            val dep = queue.removeFirst()
            val span = SourceSpan.unknown("kodra.json")
            val range = SemVerRange.parse(dep.versionConstraint)
            if (range == null) {
                diagnostics.error("KDR1607", CompilerStage.SEMANTIC, "Invalid version range '${dep.versionConstraint}' for '${dep.name}'.", span)
                continue
            }

            constraintsByPkg.getOrPut(dep.name) { mutableListOf() }.add(dep.versionConstraint to range)
            sourceByPkg.putIfAbsent(dep.name, dep.source)

            val prev = selected[dep.name]
            if (prev != null) {
                // Verify previously selected version satisfies the newly discovered constraint.
                if (!range.matches(prev.manifest.version)) {
                    val allMatching = pickBestVersion(dep.name, sourceByPkg.getValue(dep.name), providers, constraintsByPkg.getValue(dep.name), existingLockfile)
                    if (allMatching == null) {
                        val reqs = constraintsByPkg.getValue(dep.name).joinToString(", ") { it.first }
                        diagnostics.error(
                            code = "KDR1612",
                            stage = CompilerStage.SEMANTIC,
                            message = "Version conflict for package '${dep.name}': cannot satisfy constraints [$reqs].",
                            span = span,
                            hint = "Align version ranges or override the incompatible dependency."
                        )
                    } else {
                        selected[dep.name] = allMatching
                    }
                }
                continue
            }

            val pkgSource = sourceByPkg.getValue(dep.name)
            val candidate = pickBestVersion(dep.name, pkgSource, providers, constraintsByPkg.getValue(dep.name), existingLockfile)
            if (candidate == null) {
                val reqs = constraintsByPkg.getValue(dep.name).joinToString(", ") { it.first }
                diagnostics.error(
                    code = "KDR1612",
                    stage = CompilerStage.SEMANTIC,
                    message = "No matching version found for package '${dep.name}' satisfying [$reqs] from '${pkgSource.formatSpec()}'.",
                    span = span
                )
                continue
            }

            // Lockfile integrity immutability guard (never silently replace a locked package).
            val locked = existingLockfile?.packages?.get(dep.name)
            if (locked != null && locked.version == candidate.manifest.version.toString() &&
                locked.integrity.isNotBlank() && locked.integrity != candidate.integrityTag
            ) {
                diagnostics.error(
                    code = "KDR1620",
                    stage = CompilerStage.BUILD,
                    message = "Integrity mismatch for locked package '${dep.name}@${locked.version}': expected ${locked.integrity}, got ${candidate.integrityTag}.",
                    span = SourceSpan.unknown("kodra.lock"),
                    hint = "Refusing to install unverified replacement. Inspect the package source or clear the tampered cache entry."
                )
                continue
            }

            // Engine compatibility check
            val engineRange = SemVerRange.parse(candidate.manifest.kodraEngine)
            if (engineRange != null && !engineRange.matches(kodraEngineVersion)) {
                diagnostics.error(
                    code = "KDR1611",
                    stage = CompilerStage.SEMANTIC,
                    message = "Package '${dep.name}@${candidate.manifest.version}' requires Kodra engine '${candidate.manifest.kodraEngine}', current is $kodraEngineVersion.",
                    span = span
                )
            }

            // Platform compatibility check
            val unsupportedTargets = targetPlatforms.filter { it !in candidate.manifest.platforms }
            if (unsupportedTargets.isNotEmpty()) {
                diagnostics.error(
                    code = "KDR1610",
                    stage = CompilerStage.SEMANTIC,
                    message = "Package '${dep.name}@${candidate.manifest.version}' does not support target platform(s): ${unsupportedTargets.joinToString { it.id }}.",
                    span = span
                )
            }

            selected[dep.name] = candidate
            candidate.manifest.dependencies.forEach { child -> queue.add(child) }
        }

        val resolvedMap = linkedMapOf<String, ResolvedPackage>()
        selected.entries.sortedBy { it.key }.forEach { (name, chosen) ->
            val m = chosen.manifest
            resolvedMap[name] = ResolvedPackage(
                name = name,
                version = m.version,
                source = m.source.formatSpec(),
                integrity = chosen.integrityTag,
                resolvedFrom = chosen.resolvedFrom,
                capabilities = m.capabilities,
                platforms = m.platforms,
                dependencies = m.dependencies,
                deprecatedNotice = m.deprecatedNotice,
                publisherVerified = m.publisherVerified
            )
        }

        // Security & deprecation audit
        PackageSecurityAuditor.audit(resolvedMap.values, diagnostics)

        // Topological install order (dependencies before dependents)
        val order = computeInstallOrder(resolvedMap, diagnostics)
        val lockfile = if (!diagnostics.hasErrors) {
            KodraLockfile(
                lockVersion = "1.0",
                packages = resolvedMap.mapValues { (_, r) ->
                    LockedPackageRecord(
                        name = r.name,
                        version = r.version.toString(),
                        source = r.source,
                        integrity = r.integrity,
                        resolvedFrom = r.resolvedFrom,
                        capabilities = r.capabilities.map { it.id }.sorted()
                    )
                }
            )
        } else null

        return ResolutionResult(
            success = !diagnostics.hasErrors,
            resolved = resolvedMap,
            lockfile = lockfile,
            installOrder = order
        )
    }

    private fun pickBestVersion(
        name: String,
        source: PackageSource,
        providers: List<PackageIndexProvider>,
        constraints: List<Pair<String, SemVerRange>>,
        lockfile: KodraLockfile?
    ): AvailablePackageVersion? {
        val candidates = providers
            .filter { it.supports(source) }
            .flatMap { it.listVersions(name, source) }
            .filter { cand -> constraints.all { (_, r) -> r.matches(cand.manifest.version) } }
        if (candidates.isEmpty()) return null

        // Prefer already locked version if it still satisfies all constraints.
        val lockedVer = lockfile?.packages?.get(name)?.version
        if (lockedVer != null) {
            candidates.firstOrNull { it.manifest.version.toString() == lockedVer }?.let { return it }
        }
        return candidates.maxByOrNull { it.manifest.version }
    }

    private fun computeInstallOrder(
        resolved: Map<String, ResolvedPackage>,
        diagnostics: DiagnosticBag
    ): List<String> {
        val visiting = mutableSetOf<String>()
        val visited = mutableSetOf<String>()
        val order = mutableListOf<String>()

        fun dfs(name: String) {
            if (name in visited) return
            if (!visiting.add(name)) {
                diagnostics.error(
                    code = "KDR1615",
                    stage = CompilerStage.SEMANTIC,
                    message = "Circular package dependency detected involving '$name'.",
                    span = SourceSpan.unknown("kodra.json")
                )
                return
            }
            resolved[name]?.dependencies?.forEach { dep ->
                if (dep.name in resolved) dfs(dep.name)
            }
            visiting.remove(name)
            visited.add(name)
            order.add(name)
        }
        resolved.keys.forEach { dfs(it) }
        return order
    }
}

/**
 * Security, deprecation, publisher verification, and Creator Program capability audit for resolved packages.
 */
object PackageSecurityAuditor {
    fun audit(packages: Collection<ResolvedPackage>, diagnostics: DiagnosticBag) {
        packages.forEach { pkg ->
            val span = SourceSpan.unknown("packages/${pkg.name}")
            if (!pkg.deprecatedNotice.isNullOrBlank()) {
                diagnostics.warning(
                    code = "KDR1613",
                    stage = CompilerStage.SEMANTIC,
                    message = "Package '${pkg.name}@${pkg.version}' is deprecated: ${pkg.deprecatedNotice}",
                    span = span
                )
            }
            if (!pkg.publisherVerified && !pkg.name.startsWith("kodra:")) {
                diagnostics.warning(
                    code = "KDR1614",
                    stage = CompilerStage.SEMANTIC,
                    message = "Package '${pkg.name}@${pkg.version}' is from an unverified publisher.",
                    span = span,
                    hint = "Review its manifest, capabilities (${pkg.capabilities.joinToString { it.id }.ifEmpty { "none" }}), and integrity hash before trusting."
                )
            }
            val perms = PlatformCapabilityMapper.androidPermissionsFor(pkg.capabilities)
            val prohibited = PlatformCapabilityMapper.findProhibitedCreatorProgramPermissions(perms)
            if (prohibited.isNotEmpty()) {
                diagnostics.error(
                    code = "KDR1616",
                    stage = CompilerStage.SEMANTIC,
                    message = "Package '${pkg.name}@${pkg.version}' requests prohibited Creator Program permission(s): ${prohibited.joinToString()}.",
                    span = span
                )
            }
        }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun verifyIntegrity(bytes: ByteArray, expectedIntegrityTag: String): Boolean {
        val cleanExpected = expectedIntegrityTag.removePrefix("sha256-").trim().lowercase()
        if (cleanExpected.length != 64) return false
        return sha256Hex(bytes) == cleanExpected
    }
}

/**
 * Deterministic serializer and parser for `kodra.lock` compatible with
 * [com.kodra.ide.core.KodraFormatValidator.validateLockfile].
 */
object KodraLockfileCodec {

    fun toJson(lockfile: KodraLockfile): String = buildString {
        appendLine("{")
        appendLine("  \"lockVersion\": \"${escapeJson(lockfile.lockVersion)}\",")
        appendLine("  \"packages\": {")
        val sorted = lockfile.packages.entries.sortedBy { it.key }
        sorted.forEachIndexed { idx, (_, rec) ->
            val comma = if (idx < sorted.lastIndex) "," else ""
            appendLine("    \"${escapeJson(rec.name)}\": {")
            appendLine("      \"version\": \"${escapeJson(rec.version)}\",")
            appendLine("      \"source\": \"${escapeJson(rec.source)}\",")
            appendLine("      \"integrity\": \"${escapeJson(rec.integrity)}\",")
            appendLine("      \"resolvedFrom\": \"${escapeJson(rec.resolvedFrom)}\",")
            val capsJson = rec.capabilities.joinToString(", ") { "\"${escapeJson(it)}\"" }
            appendLine("      \"capabilities\": [$capsJson]")
            appendLine("    }$comma")
        }
        appendLine("  }")
        append("}")
    }

    fun parse(content: String, diagnostics: DiagnosticBag, path: String = "kodra.lock"): KodraLockfile? {
        val root = JsonParser(path, content, diagnostics).parse() as? JsonObject ?: return null
        val lockVersion = root.string("lockVersion")?.trim().orEmpty().ifEmpty { "1.0" }
        val pkgs = linkedMapOf<String, LockedPackageRecord>()
        root.obj("packages")?.properties?.forEach { prop ->
            val pObj = prop.value as? JsonObject ?: return@forEach
            val name = prop.key
            val ver = pObj.string("version")?.trim().orEmpty()
            val src = pObj.string("source")?.trim().orEmpty()
            val integrity = pObj.string("integrity")?.trim().orEmpty()
            val resolvedFrom = pObj.string("resolvedFrom")?.trim().orEmpty()
            val caps = pObj.arr("capabilities")?.elements?.mapNotNull { (it as? JsonString)?.value } ?: emptyList()
            pkgs[name] = LockedPackageRecord(name, ver, src, integrity, resolvedFrom, caps)
        }
        return KodraLockfile(lockVersion, pkgs)
    }

    private fun escapeJson(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
}
