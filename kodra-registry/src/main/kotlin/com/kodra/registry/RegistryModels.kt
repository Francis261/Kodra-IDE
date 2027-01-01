package com.kodra.registry

import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.core.PlatformCapability

/**
 * Core domain models persisted by [RegistryMetadataStore].
 * Credentials, API tokens, and recovery codes are stored EXCLUSIVELY as cryptographic hashes.
 */
data class RegistryUser(
    val username: String,
    val email: String,
    val displayName: String,
    val passwordHash: String,
    val passwordSaltHex: String,
    val verified: Boolean = false,
    val createdAtEpochMs: Long,
    val recoveryCodeHash: String? = null
)

data class RegistryApiToken(
    val id: String,
    val username: String,
    val label: String,
    val tokenSha256Hex: String,
    val scopes: Set<String> = setOf("publish", "read"),
    val createdAtEpochMs: Long,
    val revoked: Boolean = false
)

data class RegistryVersionEntry(
    val version: String,
    val license: String,
    val kodraEngine: String,
    val entryPoint: String,
    val platforms: List<String>,
    val capabilities: List<String>,
    val dependencies: Map<String, String>,
    val integritySha256: String,
    val artifactKey: String,
    val sizeBytes: Long,
    val publishedBy: String,
    val publishedAtEpochMs: Long,
    val deprecatedNotice: String? = null,
    val downloads: Long = 0L
)

data class RegistryPackageRecord(
    val name: String,
    val description: String,
    val category: String,
    val owners: List<String>,
    val publisherVerified: Boolean,
    val readmeMarkdown: String,
    val deprecatedNotice: String? = null,
    val securityNotice: String? = null,
    val totalDownloads: Long = 0L,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val versions: Map<String, RegistryVersionEntry> = emptyMap()
)

data class RegistryPackageReport(
    val id: String,
    val packageName: String,
    val reason: String,
    val details: String,
    val reportedAtEpochMs: Long,
    val reporterIpHash: String
)

object RegistryCategories {
    val ALLOWED = setOf(
        "ui",
        "networking",
        "storage",
        "media",
        "security",
        "navigation",
        "charts",
        "sensors",
        "utilities",
        "testing",
        "platform",
        "other"
    )
}

data class RegistryConfig(
    val host: String = "127.0.0.1",
    val port: Int = 8080,
    val maxArchiveBytes: Int = 10 * 1024 * 1024,
    val maxRequestBytes: Int = 16 * 1024 * 1024,
    val maxZipEntries: Int = 1024,
    val maxUncompressedBytes: Long = 32L * 1024 * 1024,
    val rateLimitRequestsPerMinute: Int = 120,
    val writeRateLimitPerMinute: Int = 30,
    val registryPublicUrl: String = System.getenv("KODRA_REGISTRY_PUBLIC_URL")
        ?.takeIf { it.isNotBlank() } ?: "https://packages.kodra.dev"
)

object RegistryJsonHelper {
    fun escape(s: String): String = buildString(s.length + 4) {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
    }

    fun str(s: String): String = "\"${escape(s)}\""
    fun optStr(s: String?): String = if (s == null) "null" else str(s)
    fun strList(items: List<String>): String = items.joinToString(",", "[", "]") { str(it) }
    fun strMap(map: Map<String, String>): String =
        map.entries.sortedBy { it.key }.joinToString(",", "{", "}") { (k, v) -> "${str(k)}:${str(v)}" }

    fun knownPlatformIds(): Set<String> = KodraPlatform.entries.map { it.id.lowercase() }.toSet()
    fun knownCapabilityIds(): Set<String> = PlatformCapability.entries.map { it.id.lowercase() }.toSet()
}
