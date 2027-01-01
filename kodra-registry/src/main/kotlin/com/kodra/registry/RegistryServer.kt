package com.kodra.registry

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser
import com.kodra.ide.packages.SemVer
import com.kodra.ide.packages.SemVerRange
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.Executors

/**
 * Pure-JVM HTTP server implementing the Official Kodra Package Registry API v1
 * and built-in escaped search website, built on JDK `com.sun.net.httpserver.HttpServer`.
 *
 * Zero third-party dependencies. Designed around swappable [RegistryMetadataStore]
 * and [PackageArtifactStorage] interfaces.
 */
class RegistryServer(
    private val store: RegistryMetadataStore,
    private val storage: PackageArtifactStorage,
    val config: RegistryConfig = RegistryConfig()
) {
    private var httpServer: HttpServer? = null
    private val readLimiter = RegistryRateLimiter(config.rateLimitRequestsPerMinute)
    private val writeLimiter = RegistryRateLimiter(config.writeRateLimitPerMinute)

    val boundPort: Int
        get() = httpServer?.address?.port ?: -1

    val baseUrl: String
        get() = "http://${config.host}:$boundPort"

    fun start(): Int {
        val server = HttpServer.create(InetSocketAddress(config.host, config.port), 0)
        server.executor = Executors.newFixedThreadPool(8)
        server.createContext("/") { ex -> handleSafely(ex) }
        server.start()
        httpServer = server
        return server.address.port
    }

    fun stop(delaySeconds: Int = 0) {
        httpServer?.stop(delaySeconds)
        httpServer = null
    }

    private fun handleSafely(ex: HttpExchange) {
        try {
            addSecurityHeaders(ex)
            val ip = ex.remoteAddress?.address?.hostAddress ?: "unknown"
            val method = ex.requestMethod.uppercase()
            val isWrite = method in setOf("POST", "PUT", "PATCH", "DELETE")
            val limiter = if (isWrite) writeLimiter else readLimiter
            if (!limiter.allow(ip)) {
                sendJson(ex, 429, """{"error":"Rate limit exceeded. Please retry shortly."}""")
                return
            }

            val rawPath = ex.requestURI.rawPath ?: "/"
            val path = rawPath.ifBlank { "/" }
            val query = parseQuery(ex.requestURI.rawQuery.orEmpty())

            when {
                path == "/" && method == "GET" -> handleWebHome(ex, query)
                path == "/docs/api" && method == "GET" -> sendHtml(ex, 200, RegistryWebUi.renderApiDocs(config.registryPublicUrl))
                path.startsWith("/packages/") && method == "GET" -> {
                    val pkgName = decode(path.removePrefix("/packages/"))
                    handleWebPackage(ex, pkgName)
                }
                path == "/api/v1/health" && method == "GET" -> {
                    sendJson(ex, 200, """{"status":"ok","apiVersion":"v1","packages":${store.listPackages().size}}""")
                }
                path == "/api/v1/categories" && method == "GET" -> {
                    sendJson(ex, 200, """{"categories":${RegistryJsonHelper.strList(RegistryCategories.ALLOWED.sorted())}}""")
                }
                path == "/api/v1/auth/register" && method == "POST" -> handleRegister(ex)
                path == "/api/v1/auth/recover" && method == "POST" -> handleRecover(ex)
                path == "/api/v1/auth/tokens" && method == "POST" -> handleCreateToken(ex)
                path == "/api/v1/auth/tokens" && method == "GET" -> handleListTokens(ex)
                path.startsWith("/api/v1/auth/tokens/") && method == "DELETE" -> {
                    handleRevokeToken(ex, decode(path.removePrefix("/api/v1/auth/tokens/")))
                }
                path.startsWith("/api/v1/publishers/") && method == "GET" -> {
                    handlePublisherProfile(ex, decode(path.removePrefix("/api/v1/publishers/")))
                }
                path == "/api/v1/packages" && method == "GET" -> handleSearchPackages(ex, query)
                path == "/api/v1/packages" && method == "POST" -> handlePublish(ex)
                path.startsWith("/api/v1/packages/") -> handlePackageSubroute(ex, method, path.removePrefix("/api/v1/packages/"), query, ip)
                else -> sendJson(ex, 404, """{"error":"Not found."}""")
            }
        } catch (e: PayloadTooLargeException) {
            sendJson(ex, 413, """{"error":${RegistryJsonHelper.str(e.message ?: "Payload too large.")}}""")
        } catch (e: SecurityException) {
            sendJson(ex, 403, """{"error":${RegistryJsonHelper.str(e.message ?: "Forbidden.")}}""")
        } catch (e: Exception) {
            sendJson(ex, 500, """{"error":"Internal server error."}""")
        } finally {
            ex.close()
        }
    }

    private fun handlePackageSubroute(
        ex: HttpExchange,
        method: String,
        sub: String,
        query: Map<String, String>,
        ip: String
    ) {
        val parts = sub.split('/').filter { it.isNotEmpty() }.map { decode(it) }
        if (parts.isEmpty()) {
            sendJson(ex, 404, """{"error":"Package name required."}""")
            return
        }
        val pkgName = parts[0]
        when {
            parts.size == 1 && method == "GET" -> handleGetPackage(ex, pkgName)
            parts.size == 1 && (method == "PATCH" || method == "PUT") -> handleUpdateMetadata(ex, pkgName)
            parts.size == 2 && parts[1] == "compatibility" && method == "GET" -> handleCompatibility(ex, pkgName, query)
            parts.size == 2 && parts[1] == "report" && method == "POST" -> handleReport(ex, pkgName, ip)
            parts.size == 2 && parts[1] == "owners" && method == "POST" -> handleAddOwner(ex, pkgName)
            parts.size == 3 && parts[1] == "owners" && method == "DELETE" -> handleRemoveOwner(ex, pkgName, parts[2])
            parts.size == 4 && parts[1] == "versions" && parts[3] == "download" && method == "GET" ->
                handleDownload(ex, pkgName, parts[2])
            else -> sendJson(ex, 404, """{"error":"Unknown package endpoint."}""")
        }
    }

    private fun handleWebHome(ex: HttpExchange, query: Map<String, String>) {
        val q = query["q"].orEmpty()
        val cat = query["category"].orEmpty().lowercase()
        val plat = query["platform"].orEmpty().lowercase()
        val filtered = filterPackages(q, cat, plat)
        sendHtml(ex, 200, RegistryWebUi.renderHome(q, cat, plat, filtered, config.registryPublicUrl))
    }

    private fun handleWebPackage(ex: HttpExchange, name: String) {
        val pkg = store.getPackage(name)
        if (pkg == null) {
            sendHtml(ex, 404, RegistryWebUi.renderNotFound("Package '$name' does not exist.", config.registryPublicUrl))
            return
        }
        sendHtml(ex, 200, RegistryWebUi.renderPackageDetail(pkg, config.registryPublicUrl))
    }

    private fun handleRegister(ex: HttpExchange) {
        val obj = readJsonBody(ex) ?: return
        val username = obj.string("username")?.trim()?.lowercase().orEmpty()
        val email = obj.string("email")?.trim()?.lowercase().orEmpty()
        val password = obj.string("password").orEmpty()
        val displayName = obj.string("displayName")?.trim().orEmpty().ifBlank { username }

        if (!RegistryPackageValidator.isValidUsername(username)) {
            sendJson(ex, 400, """{"error":"Username must be 3-32 lowercase letters, digits, underscores, or hyphens."}""")
            return
        }
        if (!RegistryPackageValidator.isValidEmail(email)) {
            sendJson(ex, 400, """{"error":"Valid email address is required."}""")
            return
        }
        if (!RegistryPackageValidator.isValidPassword(password)) {
            sendJson(ex, 400, """{"error":"Password must be between 8 and 128 characters."}""")
            return
        }
        if (store.getUser(username) != null || store.findUserByEmail(email) != null) {
            sendJson(ex, 409, """{"error":"Username or email is already registered."}""")
            return
        }

        val (hash, salt) = RegistryCrypto.hashPassword(password)
        val recoveryCode = RegistryCrypto.generateRecoveryCode()
        val user = RegistryUser(
            username = username,
            email = email,
            displayName = displayName.take(64),
            passwordHash = hash,
            passwordSaltHex = salt,
            verified = false,
            createdAtEpochMs = System.currentTimeMillis(),
            recoveryCodeHash = RegistryCrypto.sha256Hex(recoveryCode)
        )
        store.putUser(user)
        val j = RegistryJsonHelper
        sendJson(
            ex,
            201,
            """{"username":${j.str(user.username)},"displayName":${j.str(user.displayName)},"verified":${user.verified},"recoveryCode":${j.str(recoveryCode)},"note":"Save recoveryCode securely; it is never shown again."}"""
        )
    }

    private fun handleRecover(ex: HttpExchange) {
        val obj = readJsonBody(ex) ?: return
        val username = obj.string("username")?.trim()?.lowercase().orEmpty()
        val recoveryCode = obj.string("recoveryCode")?.trim().orEmpty()
        val newPassword = obj.string("newPassword").orEmpty()
        val user = store.getUser(username)
        if (user == null || user.recoveryCodeHash.isNullOrBlank()) {
            sendJson(ex, 401, """{"error":"Invalid username or recovery code."}""")
            return
        }
        if (!RegistryPackageValidator.isValidPassword(newPassword)) {
            sendJson(ex, 400, """{"error":"New password must be between 8 and 128 characters."}""")
            return
        }
        val candidateHash = RegistryCrypto.sha256Hex(recoveryCode)
        if (!RegistryCrypto.constantTimeEqualsHex(candidateHash, user.recoveryCodeHash)) {
            sendJson(ex, 401, """{"error":"Invalid username or recovery code."}""")
            return
        }
        val (newHash, newSalt) = RegistryCrypto.hashPassword(newPassword)
        val nextRecovery = RegistryCrypto.generateRecoveryCode()
        store.putUser(
            user.copy(
                passwordHash = newHash,
                passwordSaltHex = newSalt,
                recoveryCodeHash = RegistryCrypto.sha256Hex(nextRecovery)
            )
        )
        sendJson(ex, 200, """{"status":"password_updated","recoveryCode":${RegistryJsonHelper.str(nextRecovery)}}""")
    }

    private fun handleCreateToken(ex: HttpExchange) {
        val obj = readJsonBody(ex) ?: return
        val username = obj.string("username")?.trim()?.lowercase().orEmpty()
        val password = obj.string("password").orEmpty()
        val label = obj.string("label")?.trim().orEmpty().ifBlank { "cli" }.take(48)
        val user = store.getUser(username)
        if (user == null || !RegistryCrypto.verifyPassword(password, user.passwordHash, user.passwordSaltHex)) {
            sendJson(ex, 401, """{"error":"Invalid credentials."}""")
            return
        }
        val rawToken = RegistryCrypto.generateApiToken()
        val token = RegistryApiToken(
            id = RegistryCrypto.generateId("tok"),
            username = user.username,
            label = label,
            tokenSha256Hex = RegistryCrypto.sha256Hex(rawToken),
            scopes = setOf("read", "publish"),
            createdAtEpochMs = System.currentTimeMillis(),
            revoked = false
        )
        store.putToken(token)
        val j = RegistryJsonHelper
        sendJson(
            ex,
            201,
            """{"id":${j.str(token.id)},"label":${j.str(token.label)},"token":${j.str(rawToken)},"scopes":${j.strList(token.scopes.sorted())},"note":"Store this token securely; it is never shown again."}"""
        )
    }

    private fun handleListTokens(ex: HttpExchange) {
        val user = requireAuth(ex) ?: return
        val j = RegistryJsonHelper
        val tokensJson = store.listTokensForUser(user.username).joinToString(",", "[", "]") { t ->
            """{"id":${j.str(t.id)},"label":${j.str(t.label)},"scopes":${j.strList(t.scopes.sorted())},"createdAtEpochMs":${t.createdAtEpochMs},"revoked":${t.revoked}}"""
        }
        sendJson(ex, 200, """{"tokens":$tokensJson}""")
    }

    private fun handleRevokeToken(ex: HttpExchange, tokenId: String) {
        val user = requireAuth(ex) ?: return
        val revoked = store.revokeToken(user.username, tokenId)
        if (!revoked) {
            sendJson(ex, 404, """{"error":"Token not found."}""")
            return
        }
        sendJson(ex, 200, """{"id":${RegistryJsonHelper.str(tokenId)},"revoked":true}""")
    }

    private fun handlePublisherProfile(ex: HttpExchange, username: String) {
        val user = store.getUser(username)
        if (user == null) {
            sendJson(ex, 404, """{"error":"Publisher not found."}""")
            return
        }
        val pkgs = store.listPackages().filter { user.username in it.owners }.map { it.name }
        val j = RegistryJsonHelper
        sendJson(
            ex,
            200,
            """{"username":${j.str(user.username)},"displayName":${j.str(user.displayName)},"verified":${user.verified},"packages":${j.strList(pkgs)}}"""
        )
    }

    private fun handleSearchPackages(ex: HttpExchange, query: Map<String, String>) {
        val q = query["q"].orEmpty()
        val category = query["category"].orEmpty().lowercase()
        val platform = query["platform"].orEmpty().lowercase()
        val limit = (query["limit"]?.toIntOrNull() ?: 25).coerceIn(1, 100)
        val offset = (query["offset"]?.toIntOrNull() ?: 0).coerceAtLeast(0)

        val matches = filterPackages(q, category, platform)
        val page = matches.drop(offset).take(limit)
        val j = RegistryJsonHelper
        val items = page.joinToString(",", "[", "]") { p ->
            val latest = p.versions.keys.maxByOrNull { SemVer.parse(it) ?: SemVer(0, 0, 0) }.orEmpty()
            val platforms = p.versions[latest]?.platforms.orEmpty()
            """{"name":${j.str(p.name)},"latestVersion":${j.str(latest)},"description":${j.str(p.description)},"publisher":${j.str(p.owners.firstOrNull().orEmpty())},"publisherVerified":${p.publisherVerified},"category":${j.str(p.category)},"platforms":${j.strList(platforms)},"downloads":${p.totalDownloads},"deprecatedNotice":${j.optStr(p.deprecatedNotice)}}"""
        }
        sendJson(ex, 200, """{"total":${matches.size},"limit":$limit,"offset":$offset,"packages":$items}""")
    }

    private fun handleGetPackage(ex: HttpExchange, name: String) {
        val pkg = store.getPackage(name)
        if (pkg == null) {
            sendJson(ex, 404, """{"error":"Package not found."}""")
            return
        }
        val j = RegistryJsonHelper
        val sortedVers = pkg.versions.values.sortedByDescending { SemVer.parse(it.version) ?: SemVer(0, 0, 0) }
        val versJson = sortedVers.joinToString(",", "[", "]") { v ->
            """{"version":${j.str(v.version)},"license":${j.str(v.license)},"kodraEngine":${j.str(v.kodraEngine)},"entryPoint":${j.str(v.entryPoint)},"platforms":${j.strList(v.platforms)},"capabilities":${j.strList(v.capabilities)},"dependencies":${j.strMap(v.dependencies)},"integritySha256":${j.str(v.integritySha256)},"sizeBytes":${v.sizeBytes},"publishedBy":${j.str(v.publishedBy)},"publishedAtEpochMs":${v.publishedAtEpochMs},"deprecatedNotice":${j.optStr(v.deprecatedNotice)},"downloads":${v.downloads}}"""
        }
        sendJson(
            ex,
            200,
            """{"name":${j.str(pkg.name)},"description":${j.str(pkg.description)},"category":${j.str(pkg.category)},"publisher":${j.str(pkg.owners.firstOrNull().orEmpty())},"owners":${j.strList(pkg.owners)},"publisherVerified":${pkg.publisherVerified},"readmeMarkdown":${j.str(pkg.readmeMarkdown)},"deprecatedNotice":${j.optStr(pkg.deprecatedNotice)},"securityNotice":${j.optStr(pkg.securityNotice)},"downloads":${pkg.totalDownloads},"versions":$versJson}"""
        )
    }

    private fun handleCompatibility(ex: HttpExchange, name: String, query: Map<String, String>) {
        val pkg = store.getPackage(name)
        if (pkg == null) {
            sendJson(ex, 404, """{"error":"Package not found."}""")
            return
        }
        val engineRaw = query["engine"] ?: "1.4.0"
        val engineVer = SemVer.parse(engineRaw)
        if (engineVer == null) {
            sendJson(ex, 400, """{"error":"Invalid engine semver."}""")
            return
        }
        val platform = query["platform"]?.trim()?.lowercase().orEmpty()
        val compatible = pkg.versions.values.filter { v ->
            val engineOk = SemVerRange.parse(v.kodraEngine)?.matches(engineVer) ?: true
            val platOk = platform.isBlank() || platform in v.platforms.map { it.lowercase() }
            engineOk && platOk
        }.map { it.version }.sortedByDescending { SemVer.parse(it) ?: SemVer(0, 0, 0) }
        val j = RegistryJsonHelper
        sendJson(ex, 200, """{"name":${j.str(name)},"engine":${j.str(engineRaw)},"platform":${j.str(platform)},"compatibleVersions":${j.strList(compatible)}}""")
    }

    private fun handlePublish(ex: HttpExchange) {
        val user = requireAuth(ex) ?: return
        val obj = readJsonBody(ex) ?: return
        val manifestObj = obj.obj("manifest")
        if (manifestObj == null) {
            sendJson(ex, 400, """{"error":"Missing 'manifest' object."}""")
            return
        }
        val rawArchiveB64 = obj.string("archiveBase64").orEmpty()
        if (rawArchiveB64.isBlank()) {
            sendJson(ex, 400, """{"error":"Missing 'archiveBase64' package archive."}""")
            return
        }
        val archiveBytes = try {
            Base64.getDecoder().decode(rawArchiveB64)
        } catch (_: IllegalArgumentException) {
            sendJson(ex, 400, """{"error":"Invalid base64 encoding for archiveBase64."}""")
            return
        }

        val manifestJson = serializeJsonObject(manifestObj)
        val validation = RegistryPackageValidator.validateUpload(manifestJson, archiveBytes, config)
        if (validation is PackageValidationResult.Invalid) {
            val j = RegistryJsonHelper
            sendJson(ex, validation.statusCode, """{"error":${j.str(validation.message)},"details":${j.strList(validation.errors)}}""")
            return
        }
        val valid = validation as PackageValidationResult.Valid
        val manifest = valid.manifest
        val versionStr = manifest.version.toString()

        val existing = store.getPackage(manifest.name)
        if (existing != null) {
            if (user.username !in existing.owners) {
                sendJson(ex, 403, """{"error":"You are not an owner of package '${RegistryJsonHelper.escape(manifest.name)}'."}""")
                return
            }
            if (existing.versions.containsKey(versionStr)) {
                sendJson(ex, 409, """{"error":"Version '$versionStr' is already published and immutable."}""")
                return
            }
        }

        val category = obj.string("category")?.trim()?.lowercase().orEmpty()
            .let { if (it in RegistryCategories.ALLOWED) it else "other" }
        val readme = obj.string("readme").orEmpty().take(65_536)
        val now = System.currentTimeMillis()

        storage.put(valid.artifactKey, archiveBytes)

        val verEntry = RegistryVersionEntry(
            version = versionStr,
            license = manifest.license.take(64),
            kodraEngine = manifest.kodraEngine.take(64),
            entryPoint = manifest.entryPoint.take(128),
            platforms = manifest.platforms.map { it.id }.sorted(),
            capabilities = manifest.capabilities.map { it.id }.sorted(),
            dependencies = manifest.dependencies.associate { it.name to it.versionConstraint },
            integritySha256 = valid.integritySha256,
            artifactKey = valid.artifactKey,
            sizeBytes = archiveBytes.size.toLong(),
            publishedBy = user.username,
            publishedAtEpochMs = now,
            deprecatedNotice = manifest.deprecatedNotice?.take(500)
        )

        val updatedPkg = if (existing == null) {
            RegistryPackageRecord(
                name = manifest.name,
                description = manifest.description.take(500),
                category = category,
                owners = listOf(user.username),
                publisherVerified = user.verified,
                readmeMarkdown = readme,
                deprecatedNotice = manifest.deprecatedNotice?.take(500),
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                versions = mapOf(versionStr to verEntry)
            )
        } else {
            val newVers = LinkedHashMap(existing.versions)
            newVers[versionStr] = verEntry
            existing.copy(
                description = manifest.description.ifBlank { existing.description }.take(500),
                category = if (obj.string("category").isNullOrBlank()) existing.category else category,
                readmeMarkdown = if (readme.isNotBlank()) readme else existing.readmeMarkdown,
                updatedAtEpochMs = now,
                versions = newVers
            )
        }
        store.putPackage(updatedPkg)

        val j = RegistryJsonHelper
        sendJson(
            ex,
            201,
            """{"name":${j.str(manifest.name)},"version":${j.str(versionStr)},"integritySha256":${j.str(valid.integritySha256)},"sizeBytes":${archiveBytes.size},"entries":${valid.entryCount}}"""
        )
    }

    private fun handleDownload(ex: HttpExchange, name: String, version: String) {
        val pkg = store.getPackage(name)
        val entry = pkg?.versions?.get(version)
        if (pkg == null || entry == null) {
            sendJson(ex, 404, """{"error":"Package version not found."}""")
            return
        }
        val bytes = storage.get(entry.artifactKey)
        if (bytes == null) {
            sendJson(ex, 404, """{"error":"Package archive missing in storage."}""")
            return
        }
        store.incrementDownload(name, version)
        ex.responseHeaders.set("Content-Type", "application/octet-stream")
        ex.responseHeaders.set("X-Kodra-Integrity-Sha256", "sha256-${entry.integritySha256}")
        ex.sendResponseHeaders(200, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }

    private fun handleUpdateMetadata(ex: HttpExchange, name: String) {
        val user = requireAuth(ex) ?: return
        val pkg = store.getPackage(name)
        if (pkg == null) {
            sendJson(ex, 404, """{"error":"Package not found."}""")
            return
        }
        if (user.username !in pkg.owners) {
            sendJson(ex, 403, """{"error":"Only package owners can update metadata."}""")
            return
        }
        val obj = readJsonBody(ex) ?: return
        val newDesc = obj.string("description")?.take(500) ?: pkg.description
        val newCat = obj.string("category")?.trim()?.lowercase()
            ?.takeIf { it in RegistryCategories.ALLOWED } ?: pkg.category
        val newDeprecated = if (obj.properties.any { it.key == "deprecatedNotice" }) {
            obj.string("deprecatedNotice")?.trim()?.ifBlank { null }?.take(500)
        } else pkg.deprecatedNotice
        val newReadme = obj.string("readmeMarkdown")?.take(65_536) ?: pkg.readmeMarkdown

        store.putPackage(
            pkg.copy(
                description = newDesc,
                category = newCat,
                deprecatedNotice = newDeprecated,
                readmeMarkdown = newReadme,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
        sendJson(ex, 200, """{"status":"updated","name":${RegistryJsonHelper.str(name)}}""")
    }

    private fun handleAddOwner(ex: HttpExchange, name: String) {
        val user = requireAuth(ex) ?: return
        val pkg = store.getPackage(name)
        if (pkg == null) {
            sendJson(ex, 404, """{"error":"Package not found."}""")
            return
        }
        if (user.username !in pkg.owners) {
            sendJson(ex, 403, """{"error":"Only package owners can manage ownership."}""")
            return
        }
        val obj = readJsonBody(ex) ?: return
        val targetUsername = obj.string("username")?.trim()?.lowercase().orEmpty()
        if (store.getUser(targetUsername) == null) {
            sendJson(ex, 404, """{"error":"Target user not found."}""")
            return
        }
        val updatedOwners = (pkg.owners + targetUsername).distinct()
        store.putPackage(pkg.copy(owners = updatedOwners, updatedAtEpochMs = System.currentTimeMillis()))
        sendJson(ex, 200, """{"name":${RegistryJsonHelper.str(name)},"owners":${RegistryJsonHelper.strList(updatedOwners)}}""")
    }

    private fun handleRemoveOwner(ex: HttpExchange, name: String, target: String) {
        val user = requireAuth(ex) ?: return
        val pkg = store.getPackage(name)
        if (pkg == null) {
            sendJson(ex, 404, """{"error":"Package not found."}""")
            return
        }
        if (user.username !in pkg.owners) {
            sendJson(ex, 403, """{"error":"Only package owners can manage ownership."}""")
            return
        }
        val updated = pkg.owners.filterNot { it.equals(target, ignoreCase = true) }
        if (updated.isEmpty()) {
            sendJson(ex, 400, """{"error":"Package must retain at least one owner."}""")
            return
        }
        store.putPackage(pkg.copy(owners = updated, updatedAtEpochMs = System.currentTimeMillis()))
        sendJson(ex, 200, """{"name":${RegistryJsonHelper.str(name)},"owners":${RegistryJsonHelper.strList(updated)}}""")
    }

    private fun handleReport(ex: HttpExchange, name: String, ip: String) {
        if (store.getPackage(name) == null) {
            sendJson(ex, 404, """{"error":"Package not found."}""")
            return
        }
        val obj = readJsonBody(ex) ?: return
        val reason = obj.string("reason")?.trim().orEmpty().take(120)
        val details = obj.string("details")?.trim().orEmpty().take(2000)
        if (reason.isBlank()) {
            sendJson(ex, 400, """{"error":"Report reason is required."}""")
            return
        }
        val report = RegistryPackageReport(
            id = RegistryCrypto.generateId("rep"),
            packageName = name,
            reason = reason,
            details = details,
            reportedAtEpochMs = System.currentTimeMillis(),
            reporterIpHash = RegistryCrypto.sha256Hex(ip)
        )
        store.addReport(report)
        sendJson(ex, 201, """{"id":${RegistryJsonHelper.str(report.id)},"status":"received"}""")
    }

    private fun requireAuth(ex: HttpExchange): RegistryUser? {
        val header = ex.requestHeaders.getFirst("Authorization").orEmpty()
        if (!header.startsWith("Bearer ", ignoreCase = true)) {
            sendJson(ex, 401, """{"error":"Bearer API token required."}""")
            return null
        }
        val rawToken = header.substring(7).trim()
        if (!rawToken.startsWith("kdr_")) {
            sendJson(ex, 401, """{"error":"Invalid API token format."}""")
            return null
        }
        val hash = RegistryCrypto.sha256Hex(rawToken)
        val token = store.getTokenByHash(hash)
        if (token == null || token.revoked || !RegistryCrypto.constantTimeEqualsHex(hash, token.tokenSha256Hex)) {
            sendJson(ex, 401, """{"error":"Invalid or revoked API token."}""")
            return null
        }
        val user = store.getUser(token.username)
        if (user == null) {
            sendJson(ex, 401, """{"error":"Token owner not found."}""")
            return null
        }
        return user
    }

    private fun filterPackages(q: String, category: String, platform: String): List<RegistryPackageRecord> {
        val needle = q.trim().lowercase()
        return store.listPackages().filter { p ->
            val qOk = needle.isBlank() ||
                p.name.lowercase().contains(needle) ||
                p.description.lowercase().contains(needle) ||
                p.owners.any { it.lowercase().contains(needle) }
            val cOk = category.isBlank() || p.category.lowercase() == category
            val plOk = platform.isBlank() || p.versions.values.any { v -> platform in v.platforms.map { it.lowercase() } }
            qOk && cOk && plOk
        }
    }

    private fun readJsonBody(ex: HttpExchange): JsonObject? {
        val text = readBounded(ex.requestBody, config.maxRequestBytes).toString(StandardCharsets.UTF_8)
        val diag = DiagnosticBag()
        val parsed = JsonParser("request.json", text, diag).parse() as? JsonObject
        if (parsed == null || diag.hasErrors) {
            sendJson(ex, 400, """{"error":"Invalid JSON request body."}""")
            return null
        }
        return parsed
    }

    private fun readBounded(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) throw PayloadTooLargeException("Request body exceeds maximum size ($maxBytes bytes).")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun serializeJsonObject(node: com.kodra.ide.compiler.parser.JsonNode): String = when (node) {
        is JsonObject -> node.properties.joinToString(",", "{", "}") { p ->
            "${RegistryJsonHelper.str(p.key)}:${serializeJsonObject(p.value)}"
        }
        is com.kodra.ide.compiler.parser.JsonArray -> node.elements.joinToString(",", "[", "]") { serializeJsonObject(it) }
        is com.kodra.ide.compiler.parser.JsonString -> RegistryJsonHelper.str(node.value)
        is com.kodra.ide.compiler.parser.JsonNumber -> node.raw
        is com.kodra.ide.compiler.parser.JsonBoolean -> node.value.toString()
        is com.kodra.ide.compiler.parser.JsonNull -> "null"
    }

    private fun addSecurityHeaders(ex: HttpExchange) {
        ex.responseHeaders.set("X-Content-Type-Options", "nosniff")
        ex.responseHeaders.set("Referrer-Policy", "no-referrer")
        ex.responseHeaders.set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'self'")
    }

    private fun sendJson(ex: HttpExchange, status: Int, json: String) {
        val bytes = json.toByteArray(StandardCharsets.UTF_8)
        ex.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
        ex.sendResponseHeaders(status, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }

    private fun sendHtml(ex: HttpExchange, status: Int, html: String) {
        val bytes = html.toByteArray(StandardCharsets.UTF_8)
        ex.responseHeaders.set("Content-Type", "text/html; charset=utf-8")
        ex.sendResponseHeaders(status, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }

    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val map = linkedMapOf<String, String>()
        raw.split('&').forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                map[decode(pair.substring(0, idx))] = decode(pair.substring(idx + 1))
            }
        }
        return map
    }

    private fun decode(s: String): String =
        URLDecoder.decode(s, StandardCharsets.UTF_8.name())

    private class PayloadTooLargeException(message: String) : RuntimeException(message)
}
