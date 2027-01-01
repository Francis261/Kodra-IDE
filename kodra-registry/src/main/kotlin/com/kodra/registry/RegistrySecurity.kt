package com.kodra.registry

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.core.PlatformCapabilityMapper
import com.kodra.ide.packages.KodraPackageManifest
import com.kodra.ide.packages.KodraPackageManifestParser
import com.kodra.ide.packages.PackageSecurityAuditor
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Cryptographic helpers for publisher authentication and API token management.
 * Zero external dependencies — uses JDK `PBKDF2WithHmacSHA256`, `SHA-256`, `SecureRandom`,
 * and constant-time equality (`MessageDigest.isEqual`).
 */
object RegistryCrypto {
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private val rng = SecureRandom()

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also { rng.nextBytes(it) }

    fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun fromHex(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "Invalid hex length." }
        return ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun sha256Hex(value: String): String =
        PackageSecurityAuditor.sha256Hex(value.toByteArray(Charsets.UTF_8))

    fun sha256Hex(bytes: ByteArray): String = PackageSecurityAuditor.sha256Hex(bytes)

    fun hashPassword(password: String, salt: ByteArray = randomBytes(16)): Pair<String, String> {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        val derived = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return toHex(derived) to toHex(salt)
    }

    fun verifyPassword(password: String, expectedHashHex: String, saltHex: String): Boolean {
        return try {
            val (actualHex, _) = hashPassword(password, fromHex(saltHex))
            MessageDigest.isEqual(fromHex(actualHex), fromHex(expectedHashHex))
        } catch (_: Exception) {
            false
        }
    }

    fun constantTimeEqualsHex(a: String, b: String): Boolean {
        return try {
            MessageDigest.isEqual(fromHex(a), fromHex(b))
        } catch (_: Exception) {
            false
        }
    }

    fun generateApiToken(): String {
        val raw = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(32))
        return "kdr_$raw"
    }

    fun generateId(prefix: String): String = "${prefix}_${toHex(randomBytes(8))}"

    fun generateRecoveryCode(): String {
        val raw = toHex(randomBytes(12)).uppercase()
        return "REC-${raw.chunked(4).joinToString("-")}"
    }
}

/**
 * In-memory sliding-window rate limiter keyed by client IP / action bucket.
 */
class RegistryRateLimiter(
    private val maxRequestsPerWindow: Int,
    private val windowMs: Long = 60_000L
) {
    private val buckets = ConcurrentHashMap<String, ArrayDeque<Long>>()

    fun allow(key: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val q = buckets.computeIfAbsent(key) { ArrayDeque() }
        synchronized(q) {
            val cutoff = nowMs - windowMs
            while (q.isNotEmpty() && q.first() < cutoff) {
                q.removeFirst()
            }
            if (q.size >= maxRequestsPerWindow) {
                return false
            }
            q.addLast(nowMs)
            return true
        }
    }
}

sealed class PackageValidationResult {
    data class Valid(
        val manifest: KodraPackageManifest,
        val integritySha256: String,
        val artifactKey: String,
        val entryCount: Int
    ) : PackageValidationResult()

    data class Invalid(
        val statusCode: Int,
        val message: String,
        val errors: List<String> = emptyList()
    ) : PackageValidationResult()
}

/**
 * Validates uploaded `.kpkg` ZIP archives and manifests before persistence:
 * - enforces archive size cap
 * - blocks path traversal (`..`, absolute paths, backslashes)
 * - guards against zip-bombs (entry count & total uncompressed size caps)
 * - verifies manifest schema with [KodraPackageManifestParser]
 * - enforces prohibited Creator Program permissions check
 */
object RegistryPackageValidator {
    private val USERNAME_REGEX = Regex("^[a-z][a-z0-9_-]{2,31}$")
    private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

    fun isValidUsername(u: String): Boolean = USERNAME_REGEX.matches(u.trim().lowercase())
    fun isValidEmail(e: String): Boolean = e.length <= 254 && EMAIL_REGEX.matches(e.trim())
    fun isValidPassword(p: String): Boolean = p.length in 8..128

    fun sanitizeArtifactKey(name: String, version: String): String {
        val safeName = name.replace(Regex("[^a-z0-9._-]"), "_")
        val safeVer = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")
        return "packages/$safeName/$safeVer/$safeName-$safeVer.kpkg"
    }

    fun validateUpload(
        manifestJson: String,
        archiveBytes: ByteArray,
        config: RegistryConfig
    ): PackageValidationResult {
        if (archiveBytes.isEmpty()) {
            return PackageValidationResult.Invalid(400, "Uploaded package archive is empty.")
        }
        if (archiveBytes.size > config.maxArchiveBytes) {
            return PackageValidationResult.Invalid(
                413,
                "Package archive exceeds maximum size limit (${config.maxArchiveBytes} bytes)."
            )
        }

        val diag = DiagnosticBag()
        val manifest = KodraPackageManifestParser.parse("kodra.json", manifestJson, diag)
        if (manifest == null || diag.hasErrors) {
            return PackageValidationResult.Invalid(
                400,
                "Package manifest failed validation.",
                diag.errors.map { "${it.code}: ${it.message}" }
            )
        }

        val androidPerms = PlatformCapabilityMapper.androidPermissionsFor(manifest.capabilities)
        val prohibited = PlatformCapabilityMapper.findProhibitedCreatorProgramPermissions(androidPerms)
        if (prohibited.isNotEmpty()) {
            return PackageValidationResult.Invalid(
                400,
                "Package requests prohibited permission(s): ${prohibited.joinToString()}."
            )
        }

        // Validate ZIP structure safely without writing extracted files to disk.
        var entryCount = 0
        var totalUncompressed = 0L
        var sawZipEntry = false
        val buffer = ByteArray(8192)
        try {
            ZipInputStream(ByteArrayInputStream(archiveBytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    sawZipEntry = true
                    entryCount++
                    if (entryCount > config.maxZipEntries) {
                        return PackageValidationResult.Invalid(400, "Archive exceeds maximum entry count (${config.maxZipEntries}).")
                    }
                    val normalized = entry.name.replace('\\', '/')
                    if (normalized.startsWith("/") || normalized.contains(":") || normalized.split('/').any { it == ".." }) {
                        return PackageValidationResult.Invalid(400, "Archive contains unsafe path entry '${entry.name}'.")
                    }
                    while (true) {
                        val n = zis.read(buffer)
                        if (n <= 0) break
                        totalUncompressed += n
                        if (totalUncompressed > config.maxUncompressedBytes) {
                            return PackageValidationResult.Invalid(400, "Archive exceeds maximum uncompressed size limit.")
                        }
                    }
                    zis.closeEntry()
                }
            }
        } catch (e: Exception) {
            return PackageValidationResult.Invalid(400, "Invalid .kpkg ZIP archive: ${e.message}")
        }

        if (!sawZipEntry) {
            return PackageValidationResult.Invalid(400, "Archive is not a valid ZIP/.kpkg file or contains no entries.")
        }

        val integrity = RegistryCrypto.sha256Hex(archiveBytes)
        val key = sanitizeArtifactKey(manifest.name, manifest.version.toString())
        return PackageValidationResult.Valid(
            manifest = manifest,
            integritySha256 = integrity,
            artifactKey = key,
            entryCount = entryCount
        )
    }
}
