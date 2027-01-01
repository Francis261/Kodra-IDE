package com.kodra.ide.packages

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import java.io.File

/**
 * Discovers real local Kodra packages inside a project's `packages/` directory
 * (or in-memory project file maps) and computes deterministic SHA-256 integrity hashes.
 */
object LocalPackageDirectoryProvider {

    private val MANIFEST_NAMES = setOf("kodra-package.json", "package.json", "kodra.json")

    fun fromProjectFiles(
        files: Map<String, String>,
        diagnostics: DiagnosticBag = DiagnosticBag()
    ): InMemoryPackageProvider {
        val grouped = linkedMapOf<String, MutableList<Pair<String, String>>>()
        files.forEach { (rawPath, content) ->
            val norm = rawPath.replace('\\', '/').trimStart('/')
            if (!norm.startsWith("packages/")) return@forEach
            val rel = norm.removePrefix("packages/")
            val folder = rel.substringBefore('/', "")
            if (folder.isNotEmpty() && rel.contains('/')) {
                grouped.getOrPut(folder) { mutableListOf() }.add(rel.removePrefix("$folder/") to content)
            }
        }

        val entries = linkedMapOf<String, MutableList<AvailablePackageVersion>>()
        grouped.entries.sortedBy { it.key }.forEach { (folder, pkgFiles) ->
            val manifestEntry = pkgFiles.firstOrNull { (rel, _) ->
                !rel.contains('/') && rel.lowercase() in MANIFEST_NAMES
            } ?: return@forEach

            val manifest = KodraPackageManifestParser.parse(
                path = "packages/$folder/${manifestEntry.first}",
                content = manifestEntry.second,
                diagnostics = diagnostics,
                sourceOverride = PackageSource.Local("./packages/$folder")
            ) ?: return@forEach

            val canonicalBytes = pkgFiles
                .sortedBy { it.first }
                .joinToString("\n--kodra-file--\n") { (rel, body) -> "$rel\n$body" }
                .toByteArray(Charsets.UTF_8)
            val hash = PackageSecurityAuditor.sha256Hex(canonicalBytes)

            entries.getOrPut(manifest.name) { mutableListOf() }.add(
                AvailablePackageVersion(
                    manifest = manifest,
                    integritySha256 = hash,
                    resolvedFrom = "local:./packages/$folder"
                )
            )
        }

        return InMemoryPackageProvider(id = "local-packages", entries = entries)
    }

    fun fromDisk(
        packagesRoot: File,
        diagnostics: DiagnosticBag = DiagnosticBag()
    ): InMemoryPackageProvider {
        if (!packagesRoot.exists() || !packagesRoot.isDirectory) {
            return InMemoryPackageProvider(id = "local-disk", entries = emptyMap())
        }
        val map = linkedMapOf<String, String>()
        packagesRoot.walkTopDown()
            .filter { it.isFile }
            .forEach { file ->
                val rel = file.relativeTo(packagesRoot).path.replace('\\', '/')
                map["packages/$rel"] = runCatching { file.readText() }.getOrDefault("")
            }
        return fromProjectFiles(map, diagnostics)
    }
}
