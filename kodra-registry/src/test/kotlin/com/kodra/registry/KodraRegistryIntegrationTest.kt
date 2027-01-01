package com.kodra.registry

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser
import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.packages.DependencyResolver
import com.kodra.ide.packages.KodraPackageCache
import com.kodra.ide.packages.KodraPackageDependency
import com.kodra.ide.packages.PackageSource
import com.kodra.ide.packages.RegistryHttpClient
import com.kodra.ide.packages.RegistryPublishRequest
import com.kodra.ide.packages.RemoteRegistryPackageProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class KodraRegistryIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildZip(entries: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun parseJson(text: String): JsonObject {
        val diag = DiagnosticBag()
        val obj = JsonParser("test.json", text, diag).parse() as? JsonObject
        assertNotNull("Expected valid JSON object but got: $text", obj)
        return obj!!
    }

    private fun startTestServer(config: RegistryConfig = RegistryConfig(host = "127.0.0.1", port = 0)): Triple<RegistryServer, File, File> {
        val dataDir = tempFolder.newFolder()
        val metaFile = File(dataDir, "metadata.json")
        val artDir = File(dataDir, "artifacts")
        val server = RegistryServer(
            store = FileRegistryMetadataStore(metaFile),
            storage = LocalArtifactStorage(artDir),
            config = config
        )
        server.start()
        return Triple(server, metaFile, artDir)
    }

    @Test
    fun authTokenHashingRecoveryAndRevocationWorkEndToEnd() {
        val (server, metaFile, _) = startTestServer()
        try {
            val client = RegistryHttpClient(server.baseUrl)
            val reg = client.register("alice", "alice@example.com", "StrongPass!123")
            assertEquals(201, reg.statusCode)
            val recoveryCode = parseJson(reg.bodyText).string("recoveryCode")!!

            // Duplicate registration rejected
            val dup = client.register("alice", "alice@example.com", "StrongPass!123")
            assertEquals(409, dup.statusCode)

            // Mint token
            val tokResp = client.createToken("alice", "StrongPass!123", "ci-runner")
            assertEquals(201, tokResp.statusCode)
            val tokObj = parseJson(tokResp.bodyText)
            val tokenId = tokObj.string("id")!!
            val rawToken = tokObj.string("token")!!
            assertTrue(rawToken.startsWith("kdr_"))

            // Raw password, raw recovery code, and raw token must NEVER be persisted in metadata.json
            val persisted = metaFile.readText()
            assertFalse(persisted.contains("StrongPass!123"))
            assertFalse(persisted.contains(recoveryCode))
            assertFalse(persisted.contains(rawToken))

            // Token listing hides raw secret
            val listResp = client.request("GET", "/api/v1/auth/tokens", bearerToken = rawToken)
            assertEquals(200, listResp.statusCode)
            assertFalse(listResp.bodyText.contains(rawToken))

            // Password recovery rotates password and recovery code
            val recResp = client.request(
                "POST",
                "/api/v1/auth/recover",
                bodyJson = """{"username":"alice","recoveryCode":"$recoveryCode","newPassword":"NewStrongPass!456"}"""
            )
            assertEquals(200, recResp.statusCode)
            assertEquals(401, client.createToken("alice", "StrongPass!123", "old").statusCode)
            assertEquals(201, client.createToken("alice", "NewStrongPass!456", "new").statusCode)

            // Revoke token -> subsequent authenticated requests fail with 401
            val revokeResp = client.request("DELETE", "/api/v1/auth/tokens/$tokenId", bearerToken = rawToken)
            assertEquals(200, revokeResp.statusCode)
            assertEquals(401, client.request("GET", "/api/v1/auth/tokens", bearerToken = rawToken).statusCode)
        } finally {
            server.stop()
        }
    }

    @Test
    fun publishResolveDownloadCacheOwnershipAndXssEscapingWorkEndToEnd() {
        val (server, _, _) = startTestServer(RegistryConfig(host = "127.0.0.1", port = 0, maxArchiveBytes = 64 * 1024))
        try {
            val client = RegistryHttpClient(server.baseUrl)
            assertEquals(201, client.register("alice", "alice@example.com", "StrongPass!123").statusCode)
            assertEquals(201, client.register("bob", "bob@example.com", "StrongPass!456").statusCode)
            val aliceToken = parseJson(client.createToken("alice", "StrongPass!123", "alice-cli").bodyText).string("token")!!
            val bobToken = parseJson(client.createToken("bob", "StrongPass!456", "bob-cli").bodyText).string("token")!!

            val descWithScript = "Fast UI kit <script>alert('xss')</script>"
            val manifest = """
                {
                  "name": "acme/ui",
                  "version": "1.2.0",
                  "description": "$descWithScript",
                  "license": "MIT",
                  "kodraEngine": ">=1.0.0",
                  "platforms": ["android", "ios"],
                  "capabilities": ["network"]
                }
            """.trimIndent()
            val archive = buildZip(mapOf("kodra.json" to manifest, "src/main.kod" to "pub fn hello() { }"))

            // Publish succeeds
            val pubResp = client.publish(
                RegistryPublishRequest(manifest, "# acme/ui\nHello world", "ui", archive),
                bearerToken = aliceToken
            )
            assertEquals("Publish failed: ${pubResp.bodyText}", 201, pubResp.statusCode)

            // Re-publishing same version is rejected (409 immutable)
            assertEquals(
                409,
                client.publish(RegistryPublishRequest(manifest, "", "ui", archive), bearerToken = aliceToken).statusCode
            )

            // Non-owner publishing next version is rejected (403)
            val manifestV2 = manifest.replace("1.2.0", "1.3.0")
            assertEquals(
                403,
                client.publish(RegistryPublishRequest(manifestV2, "", "ui", archive), bearerToken = bobToken).statusCode
            )

            // Add bob as co-owner -> now bob can publish 1.3.0
            val addOwner = client.request(
                "POST",
                "/api/v1/packages/${RegistryHttpClient.encodeSegment("acme/ui")}/owners",
                bodyJson = """{"username":"bob"}""",
                bearerToken = aliceToken
            )
            assertEquals(200, addOwner.statusCode)
            assertEquals(
                201,
                client.publish(RegistryPublishRequest(manifestV2, "", "ui", archive), bearerToken = bobToken).statusCode
            )

            // Cannot remove last remaining owner
            assertEquals(
                200,
                client.request("DELETE", "/api/v1/packages/${RegistryHttpClient.encodeSegment("acme/ui")}/owners/alice", bearerToken = bobToken).statusCode
            )
            assertEquals(
                400,
                client.request("DELETE", "/api/v1/packages/${RegistryHttpClient.encodeSegment("acme/ui")}/owners/bob", bearerToken = bobToken).statusCode
            )

            // Search, compatibility, metadata PATCH, and report
            val hits = client.search(query = "ui", category = "ui", platform = "ios")
            assertEquals(1, hits.size)
            assertEquals("acme/ui", hits.first().name)
            assertEquals("1.3.0", hits.first().latestVersion)

            val compatResp = client.request("GET", "/api/v1/packages/${RegistryHttpClient.encodeSegment("acme/ui")}/compatibility?engine=1.4.0&platform=ios")
            assertEquals(200, compatResp.statusCode)
            assertTrue(compatResp.bodyText.contains("1.3.0"))

            val patchResp = client.request(
                "PUT",
                "/api/v1/packages/${RegistryHttpClient.encodeSegment("acme/ui")}",
                bodyJson = """{"deprecatedNotice":"Use acme/ui-v2"}""",
                bearerToken = bobToken
            )
            assertEquals(200, patchResp.statusCode)
            assertEquals(201, client.reportPackage("acme/ui", "spam", "Automated check").statusCode)

            // End-to-end resolution + download + SHA-256 verification + local cache
            val diag = DiagnosticBag()
            val resolution = DependencyResolver.resolve(
                rootDependencies = listOf(KodraPackageDependency("acme/ui", "^1.2.0", PackageSource.Registry("acme/ui", server.baseUrl))),
                providers = listOf(RemoteRegistryPackageProvider(client)),
                diagnostics = diag,
                targetPlatforms = setOf(KodraPlatform.ANDROID, KodraPlatform.IOS)
            )
            assertTrue("Resolution failed: ${diag.errors}", resolution.success)
            val resolved = resolution.resolved["acme/ui"]!!
            assertEquals("1.3.0", resolved.version.toString())

            val downloaded = client.downloadArchive("acme/ui", "1.3.0", resolved.integrity)
            assertArrayEquals(archive, downloaded)

            val cache = KodraPackageCache(tempFolder.newFolder("pkg-cache"))
            cache.put("acme/ui", "1.3.0", downloaded, manifestV2, resolved.integrity)
            assertArrayEquals(archive, cache.getVerified("acme/ui", "1.3.0", resolved.integrity))

            // Verify download counter incremented
            val metaAfter = parseJson(client.getPackageMetadataJson("acme/ui").bodyText)
            assertEquals(1.0, (metaAfter.get("downloads") as com.kodra.ide.compiler.parser.JsonNumber).value, 0.01)

            // Verify web UI escapes HTML/script injection and sets nosniff + CSP headers
            val conn = URI("${server.baseUrl}/").toURL().openConnection() as HttpURLConnection
            val html = conn.inputStream.bufferedReader().readText()
            assertEquals(200, conn.responseCode)
            assertEquals("nosniff", conn.getHeaderField("X-Content-Type-Options"))
            assertNotNull(conn.getHeaderField("Content-Security-Policy"))
            assertFalse(html.contains("<script>alert"))
            assertTrue(html.contains("&lt;script&gt;alert"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun validatorRejectsTraversalOversizedArchiveAndRateLimitReturns429() {
        val (server, _, _) = startTestServer(
            RegistryConfig(host = "127.0.0.1", port = 0, maxArchiveBytes = 1024, rateLimitRequestsPerMinute = 5, writeRateLimitPerMinute = 5)
        )
        try {
            val client = RegistryHttpClient(server.baseUrl)
            assertEquals(201, client.register("carol", "carol@example.com", "StrongPass!789").statusCode)
            val token = parseJson(client.createToken("carol", "StrongPass!789", "tok").bodyText).string("token")!!

            val manifest = """{"name":"carol/bad","version":"0.1.0","platforms":["android"]}"""

            // Traversal ZIP entry rejected
            val badZip = buildZip(mapOf("../escape.txt" to "nope"))
            assertEquals(400, client.publish(RegistryPublishRequest(manifest, "", "other", badZip), token).statusCode)

            // Oversized archive rejected with 413
            val bigContent = "a".repeat(50_000)
            val bigRawB64 = Base64.getEncoder().encodeToString(bigContent.toByteArray())
            val bigReq = client.request(
                "POST",
                "/api/v1/packages",
                bodyJson = """{"manifest":$manifest,"archiveBase64":"$bigRawB64"}""",
                bearerToken = token
            )
            assertEquals(413, bigReq.statusCode)

            // Rate limiter eventually emits 429 on rapid writes
            val saw429 = (1..8).any {
                client.register("u$it", "u$it@example.com", "StrongPass!999").statusCode == 429
            }
            assertTrue("Expected rate limiter to return HTTP 429", saw429)
        } finally {
            server.stop()
        }
    }
}
