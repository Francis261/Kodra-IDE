package com.kodra.registry

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.parser.JsonArray
import com.kodra.ide.compiler.parser.JsonNumber
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser
import com.kodra.ide.compiler.parser.JsonString
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Storage abstraction for package archives (`.kpkg`).
 * Replace [LocalArtifactStorage] with S3/GCS/CDN or GitHub Releases in production
 * without modifying the API or CLI.
 */
interface PackageArtifactStorage {
    fun put(artifactKey: String, bytes: ByteArray)
    fun get(artifactKey: String): ByteArray?
    fun exists(artifactKey: String): Boolean
    fun delete(artifactKey: String): Boolean
}

/**
 * Root-confined local filesystem artifact storage with atomic writes.
 */
class LocalArtifactStorage(private val rootDir: File) : PackageArtifactStorage {
    private val canonicalRoot: File = rootDir.canonicalFile

    init {
        canonicalRoot.mkdirs()
    }

    private fun resolveConfined(artifactKey: String): File {
        require(artifactKey.isNotBlank()) { "Artifact key must not be blank." }
        val normalized = artifactKey.replace('\\', '/')
        require(!normalized.startsWith("/") && normalized.split('/').none { it == ".." || it.isBlank() || it == "." }) {
            "Unsafe artifact key rejected."
        }
        val target = File(canonicalRoot, normalized).canonicalFile
        val rootPrefix = canonicalRoot.path.trimEnd(File.separatorChar) + File.separator
        if (!target.path.startsWith(rootPrefix)) {
            throw SecurityException("Artifact path escapes storage root.")
        }
        return target
    }

    override fun put(artifactKey: String, bytes: ByteArray) {
        val target = resolveConfined(artifactKey)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp.${System.nanoTime()}")
        tmp.writeBytes(bytes)
        Files.move(
            tmp.toPath(),
            target.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE
        )
    }

    override fun get(artifactKey: String): ByteArray? {
        val target = resolveConfined(artifactKey)
        return if (target.exists() && target.isFile) target.readBytes() else null
    }

    override fun exists(artifactKey: String): Boolean = resolveConfined(artifactKey).let { it.exists() && it.isFile }

    override fun delete(artifactKey: String): Boolean {
        val target = resolveConfined(artifactKey)
        return if (target.exists()) target.delete() else false
    }
}

/**
 * Metadata repository abstraction.
 * Swappable with PostgreSQL, Cloud SQL, or SQLite in production deployments.
 */
interface RegistryMetadataStore {
    fun getUser(username: String): RegistryUser?
    fun findUserByEmail(email: String): RegistryUser?
    fun putUser(user: RegistryUser)

    fun getTokenByHash(tokenSha256Hex: String): RegistryApiToken?
    fun listTokensForUser(username: String): List<RegistryApiToken>
    fun putToken(token: RegistryApiToken)
    fun revokeToken(username: String, tokenId: String): Boolean

    fun getPackage(name: String): RegistryPackageRecord?
    fun listPackages(): List<RegistryPackageRecord>
    fun putPackage(pkg: RegistryPackageRecord)
    fun incrementDownload(name: String, version: String)

    fun addReport(report: RegistryPackageReport)
    fun listReports(packageName: String? = null): List<RegistryPackageReport>
}

/**
 * Durable, thread-safe, zero-dependency atomic JSON file-backed metadata store.
 */
class FileRegistryMetadataStore(private val stateFile: File) : RegistryMetadataStore {
    private val lock = ReentrantReadWriteLock()
    private val users = linkedMapOf<String, RegistryUser>()
    private val tokensByHash = linkedMapOf<String, RegistryApiToken>()
    private val packages = linkedMapOf<String, RegistryPackageRecord>()
    private val reports = mutableListOf<RegistryPackageReport>()

    init {
        stateFile.parentFile?.mkdirs()
        if (stateFile.exists() && stateFile.length() > 0L) {
            load()
        }
    }

    override fun getUser(username: String): RegistryUser? = lock.read { users[username.lowercase()] }

    override fun findUserByEmail(email: String): RegistryUser? = lock.read {
        val target = email.trim().lowercase()
        users.values.firstOrNull { it.email.lowercase() == target }
    }

    override fun putUser(user: RegistryUser) = lock.write {
        users[user.username.lowercase()] = user
        persist()
    }

    override fun getTokenByHash(tokenSha256Hex: String): RegistryApiToken? = lock.read {
        tokensByHash[tokenSha256Hex]
    }

    override fun listTokensForUser(username: String): List<RegistryApiToken> = lock.read {
        val u = username.lowercase()
        tokensByHash.values.filter { it.username.lowercase() == u }.sortedByDescending { it.createdAtEpochMs }
    }

    override fun putToken(token: RegistryApiToken) = lock.write {
        tokensByHash[token.tokenSha256Hex] = token
        persist()
    }

    override fun revokeToken(username: String, tokenId: String): Boolean = lock.write {
        val u = username.lowercase()
        val entry = tokensByHash.entries.firstOrNull {
            it.value.id == tokenId && it.value.username.lowercase() == u
        } ?: return@write false
        tokensByHash[entry.key] = entry.value.copy(revoked = true)
        persist()
        true
    }

    override fun getPackage(name: String): RegistryPackageRecord? = lock.read { packages[name] }

    override fun listPackages(): List<RegistryPackageRecord> = lock.read {
        packages.values.sortedByDescending { it.totalDownloads }
    }

    override fun putPackage(pkg: RegistryPackageRecord) = lock.write {
        packages[pkg.name] = pkg
        persist()
    }

    override fun incrementDownload(name: String, version: String) = lock.write {
        val pkg = packages[name] ?: return@write
        val ver = pkg.versions[version] ?: return@write
        val updatedVers = LinkedHashMap(pkg.versions)
        updatedVers[version] = ver.copy(downloads = ver.downloads + 1L)
        packages[name] = pkg.copy(totalDownloads = pkg.totalDownloads + 1L, versions = updatedVers)
        persist()
    }

    override fun addReport(report: RegistryPackageReport) = lock.write {
        reports.add(report)
        persist()
    }

    override fun listReports(packageName: String?): List<RegistryPackageReport> = lock.read {
        if (packageName == null) reports.toList()
        else reports.filter { it.packageName == packageName }
    }

    private fun persist() {
        val json = serialize()
        val tmp = File(stateFile.parentFile, "${stateFile.name}.tmp.${System.nanoTime()}")
        tmp.writeText(json)
        Files.move(
            tmp.toPath(),
            stateFile.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE
        )
    }

    private fun serialize(): String = buildString {
        val j = RegistryJsonHelper
        append("{\"users\":[")
        users.values.forEachIndexed { i, u ->
            if (i > 0) append(",")
            append("{")
            append("\"username\":${j.str(u.username)},")
            append("\"email\":${j.str(u.email)},")
            append("\"displayName\":${j.str(u.displayName)},")
            append("\"passwordHash\":${j.str(u.passwordHash)},")
            append("\"passwordSaltHex\":${j.str(u.passwordSaltHex)},")
            append("\"verified\":${u.verified},")
            append("\"createdAtEpochMs\":${u.createdAtEpochMs},")
            append("\"recoveryCodeHash\":${j.optStr(u.recoveryCodeHash)}")
            append("}")
        }
        append("],\"tokens\":[")
        tokensByHash.values.forEachIndexed { i, t ->
            if (i > 0) append(",")
            append("{")
            append("\"id\":${j.str(t.id)},")
            append("\"username\":${j.str(t.username)},")
            append("\"label\":${j.str(t.label)},")
            append("\"tokenSha256Hex\":${j.str(t.tokenSha256Hex)},")
            append("\"scopes\":${j.strList(t.scopes.sorted())},")
            append("\"createdAtEpochMs\":${t.createdAtEpochMs},")
            append("\"revoked\":${t.revoked}")
            append("}")
        }
        append("],\"packages\":[")
        packages.values.forEachIndexed { i, p ->
            if (i > 0) append(",")
            append("{")
            append("\"name\":${j.str(p.name)},")
            append("\"description\":${j.str(p.description)},")
            append("\"category\":${j.str(p.category)},")
            append("\"owners\":${j.strList(p.owners)},")
            append("\"publisherVerified\":${p.publisherVerified},")
            append("\"readmeMarkdown\":${j.str(p.readmeMarkdown)},")
            append("\"deprecatedNotice\":${j.optStr(p.deprecatedNotice)},")
            append("\"securityNotice\":${j.optStr(p.securityNotice)},")
            append("\"totalDownloads\":${p.totalDownloads},")
            append("\"createdAtEpochMs\":${p.createdAtEpochMs},")
            append("\"updatedAtEpochMs\":${p.updatedAtEpochMs},")
            append("\"versions\":[")
            p.versions.values.forEachIndexed { vi, v ->
                if (vi > 0) append(",")
                append("{")
                append("\"version\":${j.str(v.version)},")
                append("\"license\":${j.str(v.license)},")
                append("\"kodraEngine\":${j.str(v.kodraEngine)},")
                append("\"entryPoint\":${j.str(v.entryPoint)},")
                append("\"platforms\":${j.strList(v.platforms)},")
                append("\"capabilities\":${j.strList(v.capabilities)},")
                append("\"dependencies\":${j.strMap(v.dependencies)},")
                append("\"integritySha256\":${j.str(v.integritySha256)},")
                append("\"artifactKey\":${j.str(v.artifactKey)},")
                append("\"sizeBytes\":${v.sizeBytes},")
                append("\"publishedBy\":${j.str(v.publishedBy)},")
                append("\"publishedAtEpochMs\":${v.publishedAtEpochMs},")
                append("\"deprecatedNotice\":${j.optStr(v.deprecatedNotice)},")
                append("\"downloads\":${v.downloads}")
                append("}")
            }
            append("]}")
        }
        append("],\"reports\":[")
        reports.forEachIndexed { i, r ->
            if (i > 0) append(",")
            append("{")
            append("\"id\":${j.str(r.id)},")
            append("\"packageName\":${j.str(r.packageName)},")
            append("\"reason\":${j.str(r.reason)},")
            append("\"details\":${j.str(r.details)},")
            append("\"reportedAtEpochMs\":${r.reportedAtEpochMs},")
            append("\"reporterIpHash\":${j.str(r.reporterIpHash)}")
            append("}")
        }
        append("]}")
    }

    private fun load() {
        val diag = DiagnosticBag()
        val root = JsonParser(stateFile.name, stateFile.readText(), diag).parse() as? JsonObject ?: return

        root.arr("users")?.elements?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val u = RegistryUser(
                username = o.string("username").orEmpty(),
                email = o.string("email").orEmpty(),
                displayName = o.string("displayName").orEmpty(),
                passwordHash = o.string("passwordHash").orEmpty(),
                passwordSaltHex = o.string("passwordSaltHex").orEmpty(),
                verified = o.boolean("verified") ?: false,
                createdAtEpochMs = (o.get("createdAtEpochMs") as? JsonNumber)?.value?.toLong() ?: 0L,
                recoveryCodeHash = o.string("recoveryCodeHash")
            )
            if (u.username.isNotBlank()) users[u.username.lowercase()] = u
        }

        root.arr("tokens")?.elements?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val t = RegistryApiToken(
                id = o.string("id").orEmpty(),
                username = o.string("username").orEmpty(),
                label = o.string("label").orEmpty(),
                tokenSha256Hex = o.string("tokenSha256Hex").orEmpty(),
                scopes = o.arr("scopes")?.elements?.mapNotNull { (it as? JsonString)?.value }?.toSet() ?: setOf("read", "publish"),
                createdAtEpochMs = (o.get("createdAtEpochMs") as? JsonNumber)?.value?.toLong() ?: 0L,
                revoked = o.boolean("revoked") ?: false
            )
            if (t.tokenSha256Hex.isNotBlank()) tokensByHash[t.tokenSha256Hex] = t
        }

        root.arr("packages")?.elements?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val vers = linkedMapOf<String, RegistryVersionEntry>()
            o.arr("versions")?.elements?.forEach { ve ->
                val vo = ve as? JsonObject ?: return@forEach
                val deps = (vo.get("dependencies") as? JsonObject)?.properties
                    ?.mapNotNull { p -> (p.value as? JsonString)?.value?.let { p.key to it } }
                    ?.toMap() ?: emptyMap()
                val entry = RegistryVersionEntry(
                    version = vo.string("version").orEmpty(),
                    license = vo.string("license").orEmpty(),
                    kodraEngine = vo.string("kodraEngine").orEmpty(),
                    entryPoint = vo.string("entryPoint").orEmpty(),
                    platforms = vo.arr("platforms")?.elements?.mapNotNull { (it as? JsonString)?.value } ?: emptyList(),
                    capabilities = vo.arr("capabilities")?.elements?.mapNotNull { (it as? JsonString)?.value } ?: emptyList(),
                    dependencies = deps,
                    integritySha256 = vo.string("integritySha256").orEmpty(),
                    artifactKey = vo.string("artifactKey").orEmpty(),
                    sizeBytes = (vo.get("sizeBytes") as? JsonNumber)?.value?.toLong() ?: 0L,
                    publishedBy = vo.string("publishedBy").orEmpty(),
                    publishedAtEpochMs = (vo.get("publishedAtEpochMs") as? JsonNumber)?.value?.toLong() ?: 0L,
                    deprecatedNotice = vo.string("deprecatedNotice"),
                    downloads = (vo.get("downloads") as? JsonNumber)?.value?.toLong() ?: 0L
                )
                if (entry.version.isNotBlank()) vers[entry.version] = entry
            }
            val pkg = RegistryPackageRecord(
                name = o.string("name").orEmpty(),
                description = o.string("description").orEmpty(),
                category = o.string("category").orEmpty(),
                owners = o.arr("owners")?.elements?.mapNotNull { (it as? JsonString)?.value } ?: emptyList(),
                publisherVerified = o.boolean("publisherVerified") ?: false,
                readmeMarkdown = o.string("readmeMarkdown").orEmpty(),
                deprecatedNotice = o.string("deprecatedNotice"),
                securityNotice = o.string("securityNotice"),
                totalDownloads = (o.get("totalDownloads") as? JsonNumber)?.value?.toLong() ?: 0L,
                createdAtEpochMs = (o.get("createdAtEpochMs") as? JsonNumber)?.value?.toLong() ?: 0L,
                updatedAtEpochMs = (o.get("updatedAtEpochMs") as? JsonNumber)?.value?.toLong() ?: 0L,
                versions = vers
            )
            if (pkg.name.isNotBlank()) packages[pkg.name] = pkg
        }

        root.arr("reports")?.elements?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            reports.add(
                RegistryPackageReport(
                    id = o.string("id").orEmpty(),
                    packageName = o.string("packageName").orEmpty(),
                    reason = o.string("reason").orEmpty(),
                    details = o.string("details").orEmpty(),
                    reportedAtEpochMs = (o.get("reportedAtEpochMs") as? JsonNumber)?.value?.toLong() ?: 0L,
                    reporterIpHash = o.string("reporterIpHash").orEmpty()
                )
            )
        }
    }
}
