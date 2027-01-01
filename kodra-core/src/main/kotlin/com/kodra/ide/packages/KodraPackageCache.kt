package com.kodra.ide.packages

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

enum class CacheIntegrityStatus {
    VERIFIED,
    CORRUPTED,
    MISSING
}

data class CacheEntryStatus(
    val packageName: String,
    val version: String,
    val status: CacheIntegrityStatus,
    val expectedIntegrity: String?,
    val actualIntegrity: String?,
    val sizeBytes: Long
)

data class CachePruneResult(
    val removedCount: Int,
    val freedBytes: Long
)

/**
 * Pure-JVM local package cache with:
 * - atomic temp-file write + move (safe against interrupted downloads)
 * - SHA-256 verification on write and read
 * - offline cache lookup
 * - integrity auditing & corruption detection
 * - cache pruning for unused versions
 */
class KodraPackageCache(private val rootDir: File) {

    init {
        rootDir.mkdirs()
    }

    private fun packageDir(name: String, version: String): File {
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val safeVer = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")
        return File(rootDir, "$safeName/$safeVer")
    }

    fun payloadFile(name: String, version: String): File = File(packageDir(name, version), "package.kpkg")
    private fun hashFile(name: String, version: String): File = File(packageDir(name, version), "integrity.sha256")
    private fun manifestFile(name: String, version: String): File = File(packageDir(name, version), "manifest.json")

    /**
     * Atomically stores [bytes] after verifying optional [expectedIntegrity].
     * Returns the verified `sha256-<hex>` tag.
     */
    fun put(
        name: String,
        version: String,
        bytes: ByteArray,
        manifestJson: String? = null,
        expectedIntegrity: String? = null
    ): String {
        val actualHash = PackageSecurityAuditor.sha256Hex(bytes)
        val actualTag = "sha256-$actualHash"
        if (!expectedIntegrity.isNullOrBlank() &&
            !PackageSecurityAuditor.verifyIntegrity(bytes, expectedIntegrity)
        ) {
            throw SecurityException(
                "Refusing to cache '$name@$version': SHA-256 mismatch (expected $expectedIntegrity, got $actualTag)."
            )
        }

        val dir = packageDir(name, version).apply { mkdirs() }
        val tmpPayload = File(dir, "package.kpkg.tmp.${System.nanoTime()}")
        tmpPayload.writeBytes(bytes)
        Files.move(
            tmpPayload.toPath(),
            payloadFile(name, version).toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE
        )
        hashFile(name, version).writeText(actualTag)
        if (!manifestJson.isNullOrBlank()) {
            val tmpManifest = File(dir, "manifest.json.tmp.${System.nanoTime()}")
            tmpManifest.writeText(manifestJson)
            Files.move(
                tmpManifest.toPath(),
                manifestFile(name, version).toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
        return actualTag
    }

    /**
     * Verifies and returns cached package bytes, or null if missing or corrupted.
     */
    fun getVerified(name: String, version: String, expectedIntegrity: String? = null): ByteArray? {
        val file = payloadFile(name, version)
        if (!file.exists()) return null
        val bytes = file.readBytes()
        val storedTag = hashFile(name, version).takeIf { it.exists() }?.readText()?.trim()
        val expected = expectedIntegrity?.takeIf { it.isNotBlank() } ?: storedTag ?: return null
        return if (PackageSecurityAuditor.verifyIntegrity(bytes, expected)) bytes else null
    }

    fun checkIntegrity(name: String, version: String, expectedIntegrity: String? = null): CacheEntryStatus {
        val file = payloadFile(name, version)
        if (!file.exists()) {
            return CacheEntryStatus(name, version, CacheIntegrityStatus.MISSING, expectedIntegrity, null, 0L)
        }
        val bytes = file.readBytes()
        val actualTag = "sha256-${PackageSecurityAuditor.sha256Hex(bytes)}"
        val storedTag = hashFile(name, version).takeIf { it.exists() }?.readText()?.trim()
        val target = expectedIntegrity?.takeIf { it.isNotBlank() } ?: storedTag
        val status = if (target != null && PackageSecurityAuditor.verifyIntegrity(bytes, target)) {
            CacheIntegrityStatus.VERIFIED
        } else {
            CacheIntegrityStatus.CORRUPTED
        }
        return CacheEntryStatus(name, version, status, target, actualTag, bytes.size.toLong())
    }

    /**
     * Removes any cached package versions not referenced by [keepLocked], plus stale `.tmp.*` files.
     */
    fun prune(keepLocked: Set<Pair<String, String>> = emptySet()): CachePruneResult {
        val keepDirs = keepLocked.map { (n, v) -> packageDir(n, v).canonicalPath }.toSet()
        var removed = 0
        var freed = 0L

        rootDir.walkBottomUp().forEach { f ->
            if (f == rootDir) return@forEach
            if (f.isFile && f.name.contains(".tmp.")) {
                freed += f.length()
                if (f.delete()) removed++
            }
        }

        rootDir.listFiles()?.filter { it.isDirectory }?.forEach { pkgFolder ->
            pkgFolder.listFiles()?.filter { it.isDirectory }?.forEach { verFolder ->
                if (verFolder.canonicalPath !in keepDirs) {
                    val bytes = verFolder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                    if (verFolder.deleteRecursively()) {
                        removed++
                        freed += bytes
                    }
                }
            }
            if (pkgFolder.listFiles().isNullOrEmpty()) pkgFolder.delete()
        }

        return CachePruneResult(removed, freed)
    }

    fun listCached(): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        rootDir.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { pkgFolder ->
            pkgFolder.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { verFolder ->
                if (File(verFolder, "package.kpkg").exists()) {
                    out.add(pkgFolder.name to verFolder.name)
                }
            }
        }
        return out
    }
}
