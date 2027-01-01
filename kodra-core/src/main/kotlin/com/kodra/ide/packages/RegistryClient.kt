package com.kodra.ide.packages

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.parser.JsonArray
import com.kodra.ide.compiler.parser.JsonNumber
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser
import com.kodra.ide.compiler.parser.JsonString
import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.core.PlatformCapability
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

data class RegistrySearchHit(
    val name: String,
    val latestVersion: String,
    val description: String,
    val publisher: String,
    val publisherVerified: Boolean,
    val category: String,
    val platforms: List<String>,
    val downloads: Long,
    val deprecatedNotice: String?
)

data class RegistryHttpResponse(
    val statusCode: Int,
    val bodyText: String
)

data class RegistryPublishRequest(
    val manifestJson: String,
    val readmeMarkdown: String,
    val category: String,
    val archiveBytes: ByteArray
)

/**
 * Pure-JVM HTTP client for any Kodra Package Registry implementing the `/api/v1` contract.
 * Defaults to `https://packages.kodra.dev` (overridable via `KODRA_REGISTRY_URL`).
 *
 * Security:
 * - Restricts URL schemes strictly to `http` / `https`.
 * - Reads auth tokens from caller/env (`KODRA_TOKEN`), never hardcoded or logged.
 * - Caps response sizes to prevent unbounded memory consumption.
 */
class RegistryHttpClient(
    baseUrl: String = System.getenv("KODRA_REGISTRY_URL")?.takeIf { it.isNotBlank() } ?: PackageSource.DEFAULT_REGISTRY_URL,
    private val connectTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 10_000,
    private val maxResponseBytes: Int = 16 * 1024 * 1024
) {
    val baseUrl: String = normalizeBaseUrl(baseUrl)

    companion object {
        private const val API_PREFIX = "/api/v1"

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase()
            require(scheme == "http" || scheme == "https") {
                "Registry URL must use http or https scheme (got '$scheme')."
            }
            require(!uri.host.isNullOrBlank()) {
                "Registry URL must include a valid host."
            }
            return trimmed
        }

        fun encodeSegment(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

        fun jsonEscape(s: String): String = buildString(s.length + 4) {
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
    }

    fun search(
        query: String = "",
        category: String = "",
        platform: String = "",
        limit: Int = 25,
        offset: Int = 0
    ): List<RegistrySearchHit> {
        val params = mutableListOf<String>()
        if (query.isNotBlank()) params.add("q=${encodeSegment(query)}")
        if (category.isNotBlank()) params.add("category=${encodeSegment(category)}")
        if (platform.isNotBlank()) params.add("platform=${encodeSegment(platform)}")
        params.add("limit=${limit.coerceIn(1, 100)}")
        params.add("offset=${offset.coerceAtLeast(0)}")
        val resp = request("GET", "$API_PREFIX/packages?${params.joinToString("&")}")
        if (resp.statusCode !in 200..299) {
            throw IllegalStateException("Registry search failed (HTTP ${resp.statusCode}): ${extractError(resp.bodyText)}")
        }
        val diag = DiagnosticBag()
        val root = JsonParser("registry-search.json", resp.bodyText, diag).parse() as? JsonObject ?: return emptyList()
        val arr = root.arr("packages") ?: return emptyList()
        return arr.elements.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val platforms = obj.arr("platforms")?.elements?.mapNotNull { (it as? JsonString)?.value } ?: emptyList()
            RegistrySearchHit(
                name = obj.string("name").orEmpty(),
                latestVersion = obj.string("latestVersion").orEmpty(),
                description = obj.string("description").orEmpty(),
                publisher = obj.string("publisher").orEmpty(),
                publisherVerified = obj.boolean("publisherVerified") ?: false,
                category = obj.string("category").orEmpty(),
                platforms = platforms,
                downloads = (obj.get("downloads") as? JsonNumber)?.value?.toLong() ?: 0L,
                deprecatedNotice = obj.string("deprecatedNotice")?.ifBlank { null }
            )
        }
    }

    fun getPackageMetadataJson(name: String): RegistryHttpResponse =
        request("GET", "$API_PREFIX/packages/${encodeSegment(name)}")

    fun listVersions(name: String): List<AvailablePackageVersion> {
        val resp = getPackageMetadataJson(name)
        if (resp.statusCode == 404) return emptyList()
        if (resp.statusCode !in 200..299) return emptyList()
        val diag = DiagnosticBag()
        val root = JsonParser("registry-pkg.json", resp.bodyText, diag).parse() as? JsonObject ?: return emptyList()
        val versions = root.arr("versions") ?: return emptyList()
        val publisherVerified = root.boolean("publisherVerified") ?: false
        val deprecatedNotice = root.string("deprecatedNotice")?.ifBlank { null }
        val publisher = root.string("publisher").orEmpty()
        val platformById = KodraPlatform.entries.associateBy { it.id.lowercase() }
        val capById = PlatformCapability.entries.associateBy { it.id.lowercase() }

        return versions.elements.mapNotNull { el ->
            val vObj = el as? JsonObject ?: return@mapNotNull null
            val ver = SemVer.parse(vObj.string("version").orEmpty()) ?: return@mapNotNull null
            val integrity = vObj.string("integritySha256").orEmpty()
            val platforms = vObj.arr("platforms")?.elements
                ?.mapNotNull { (it as? JsonString)?.value?.lowercase()?.let { id -> platformById[id] } }
                ?.toSet()?.ifEmpty { setOf(KodraPlatform.ANDROID) } ?: setOf(KodraPlatform.ANDROID)
            val caps = vObj.arr("capabilities")?.elements
                ?.mapNotNull { (it as? JsonString)?.value?.lowercase()?.let { id -> capById[id] } }
                ?.toSet() ?: emptySet()
            val deps = (vObj.get("dependencies") as? JsonObject)?.properties?.mapNotNull { prop ->
                val range = (prop.value as? JsonString)?.value ?: return@mapNotNull null
                KodraPackageDependency(prop.key, range, PackageSource.Registry(prop.key, baseUrl))
            } ?: emptyList()
            val manifest = KodraPackageManifest(
                name = name,
                version = ver,
                description = root.string("description").orEmpty(),
                author = publisher,
                license = vObj.string("license")?.ifBlank { "UNLICENSED" } ?: "UNLICENSED",
                kodraEngine = vObj.string("kodraEngine")?.ifBlank { ">=1.0.0" } ?: ">=1.0.0",
                platforms = platforms,
                capabilities = caps,
                dependencies = deps,
                source = PackageSource.Registry(name, baseUrl),
                deprecatedNotice = vObj.string("deprecatedNotice")?.ifBlank { null } ?: deprecatedNotice,
                publisherVerified = publisherVerified
            )
            AvailablePackageVersion(
                manifest = manifest,
                integritySha256 = integrity,
                resolvedFrom = "$baseUrl$API_PREFIX/packages/${encodeSegment(name)}/versions/${encodeSegment(ver.toString())}/download"
            )
        }
    }

    fun downloadArchive(name: String, version: String, expectedIntegrity: String? = null): ByteArray {
        val path = "$API_PREFIX/packages/${encodeSegment(name)}/versions/${encodeSegment(version)}/download"
        val conn = openConnection("GET", path, null)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readBounded(conn.errorStream ?: conn.inputStream)
                throw IllegalStateException("Download failed (HTTP $code): ${extractError(errBody.toString(StandardCharsets.UTF_8))}")
            }
            val bytes = readBounded(conn.inputStream)
            if (!expectedIntegrity.isNullOrBlank() && !PackageSecurityAuditor.verifyIntegrity(bytes, expectedIntegrity)) {
                throw SecurityException("Downloaded package '$name@$version' failed SHA-256 verification against $expectedIntegrity.")
            }
            return bytes
        } finally {
            conn.disconnect()
        }
    }

    fun publish(req: RegistryPublishRequest, bearerToken: String): RegistryHttpResponse {
        require(bearerToken.isNotBlank()) { "Publishing token is required (set KODRA_TOKEN)." }
        val encodedArchive = Base64.getEncoder().encodeToString(req.archiveBytes)
        val payload = buildString {
            append("{")
            append("\"manifest\":${req.manifestJson.trim()},")
            append("\"readme\":\"${jsonEscape(req.readmeMarkdown)}\",")
            append("\"category\":\"${jsonEscape(req.category)}\",")
            append("\"archiveBase64\":\"$encodedArchive\"")
            append("}")
        }
        return request("POST", "$API_PREFIX/packages", bodyJson = payload, bearerToken = bearerToken)
    }

    fun register(username: String, email: String, password: String): RegistryHttpResponse {
        val payload = """{"username":"${jsonEscape(username)}","email":"${jsonEscape(email)}","password":"${jsonEscape(password)}"}"""
        return request("POST", "$API_PREFIX/auth/register", bodyJson = payload)
    }

    fun createToken(username: String, password: String, label: String): RegistryHttpResponse {
        val payload = """{"username":"${jsonEscape(username)}","password":"${jsonEscape(password)}","label":"${jsonEscape(label)}"}"""
        return request("POST", "$API_PREFIX/auth/tokens", bodyJson = payload)
    }

    fun reportPackage(name: String, reason: String, details: String): RegistryHttpResponse {
        val payload = """{"reason":"${jsonEscape(reason)}","details":"${jsonEscape(details)}"}"""
        return request("POST", "$API_PREFIX/packages/${encodeSegment(name)}/report", bodyJson = payload)
    }

    fun request(
        method: String,
        pathAndQuery: String,
        bodyJson: String? = null,
        bearerToken: String? = null
    ): RegistryHttpResponse {
        val conn = openConnection(method, pathAndQuery, bearerToken)
        try {
            if (bodyJson != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(bodyJson.toByteArray(StandardCharsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream?.let { readBounded(it).toString(StandardCharsets.UTF_8) }.orEmpty()
            return RegistryHttpResponse(code, text)
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(method: String, pathAndQuery: String, bearerToken: String?): HttpURLConnection {
        val target = URI("$baseUrl$pathAndQuery").toURL()
        val conn = target.openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.instanceFollowRedirects = false
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", "KodraCLI/1.0")
        if (!bearerToken.isNullOrBlank()) {
            conn.setRequestProperty("Authorization", "Bearer $bearerToken")
        }
        return conn
    }

    private fun readBounded(stream: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxResponseBytes) {
                throw SecurityException("Registry response exceeded max size limit ($maxResponseBytes bytes).")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun extractError(body: String): String {
        if (body.isBlank()) return "empty response"
        val diag = DiagnosticBag()
        val obj = JsonParser("err.json", body, diag).parse() as? JsonObject
        return obj?.string("error") ?: body.take(200)
    }
}

/**
 * Pluggable [PackageIndexProvider] backed by any remote Kodra Package Registry
 * over the `/api/v1` contract. Keeps CLI and IDE decoupled from any storage provider.
 */
class RemoteRegistryPackageProvider(
    private val client: RegistryHttpClient = RegistryHttpClient()
) : PackageIndexProvider {
    override val id: String = "registry:${client.baseUrl}"

    override fun supports(source: PackageSource): Boolean = source is PackageSource.Registry

    override fun listVersions(name: String, source: PackageSource): List<AvailablePackageVersion> =
        client.listVersions(name)
}
