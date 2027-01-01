package com.kodra.ide.packages

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.DiagnosticSeverity
import com.kodra.ide.core.KodraFormatValidator
import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.core.PlatformCapability
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class Phase5PackageManagerTest {

    @Test
    fun semVerOrderingAndRangeConstraintsWorkPerSpec() {
        val v100 = SemVer.parse("1.0.0")!!
        val v100Alpha = SemVer.parse("1.0.0-alpha.1")!!
        val v100Alpha2 = SemVer.parse("1.0.0-alpha.2")!!
        val v120 = SemVer.parse("1.2.0")!!
        val v125 = SemVer.parse("1.2.5")!!
        val v200 = SemVer.parse("2.0.0")!!
        val v012 = SemVer.parse("0.1.2")!!
        val v020 = SemVer.parse("0.2.0")!!

        assertTrue(v100Alpha < v100Alpha2)
        assertTrue(v100Alpha2 < v100)
        assertTrue(v100 < v120)
        assertTrue(v120 < v200)

        assertTrue(SemVerRange.parse("^1.2.0")!!.matches(v125))
        assertFalse(SemVerRange.parse("^1.2.0")!!.matches(v200))
        assertFalse(SemVerRange.parse("^1.2.0")!!.matches(v100Alpha))

        assertTrue(SemVerRange.parse("^0.1.0")!!.matches(v012))
        assertFalse(SemVerRange.parse("^0.1.0")!!.matches(v020))

        assertTrue(SemVerRange.parse("~1.2.0")!!.matches(v125))
        assertFalse(SemVerRange.parse("~1.2.0")!!.matches(SemVer.parse("1.3.0")!!))

        assertTrue(SemVerRange.parse(">=1.0.0 <2.0.0")!!.matches(v120))
        assertTrue(SemVerRange.parse("^1.0.0 || ^2.0.0")!!.matches(v200))
        assertTrue(SemVerRange.parse("1.x")!!.matches(v125))
        assertTrue(SemVerRange.parse("1.0.0-alpha.1")!!.matches(v100Alpha))
    }

    @Test
    fun packageSourceParserSupportsRegistryGitHubLocalAndBlocksTraversal() {
        val reg = PackageSource.parse("kodra:http")
        assertTrue(reg is PackageSource.Registry)
        assertEquals("registry:kodra:http", reg!!.formatSpec())

        val gh = PackageSource.parse("github:kodra-dev/charts@v1.2.0") as PackageSource.GitHub
        assertEquals("kodra-dev", gh.owner)
        assertEquals("charts", gh.repo)
        assertEquals("v1.2.0", gh.ref)

        val loc = PackageSource.parse("./packages/local-ui")
        assertTrue(loc is PackageSource.Local)

        assertNull(PackageSource.parse("local:../../etc/passwd"))
        assertNull(PackageSource.parse("github:bad/owner/extra"))
        assertNull(PackageSource.parse(""))
    }

    @Test
    fun resolvesTransitiveDependenciesAndGeneratesValidLockfile() {
        val diag = DiagnosticBag()
        val coreManifest = KodraPackageManifest(
            name = "kodra:core",
            version = SemVer(1, 2, 0),
            platforms = setOf(KodraPlatform.ANDROID, KodraPlatform.IOS),
            publisherVerified = true
        )
        val httpManifest = KodraPackageManifest(
            name = "kodra:http",
            version = SemVer(2, 1, 0),
            platforms = setOf(KodraPlatform.ANDROID, KodraPlatform.IOS),
            capabilities = setOf(PlatformCapability.NETWORKING),
            dependencies = listOf(KodraPackageDependency("kodra:core", "^1.0.0")),
            publisherVerified = true
        )
        val coreHash = PackageSecurityAuditor.sha256Hex("core-1.2.0".toByteArray())
        val httpHash = PackageSecurityAuditor.sha256Hex("http-2.1.0".toByteArray())
        val provider = InMemoryPackageProvider(
            entries = mapOf(
                "kodra:core" to listOf(
                    AvailablePackageVersion(coreManifest, coreHash, "registry:kodra:core@1.2.0")
                ),
                "kodra:http" to listOf(
                    AvailablePackageVersion(httpManifest, httpHash, "registry:kodra:http@2.1.0")
                )
            )
        )

        val res = DependencyResolver.resolve(
            rootDependencies = listOf(KodraPackageDependency("kodra:http", "^2.0.0")),
            providers = listOf(provider),
            diagnostics = diag,
            targetPlatforms = setOf(KodraPlatform.ANDROID, KodraPlatform.IOS)
        )

        assertTrue("Expected clean resolve: ${diag.all.map { it.formatLine() }}", res.success)
        assertEquals(listOf("kodra:core", "kodra:http"), res.installOrder)
        assertNotNull(res.lockfile)

        val lockJson = KodraLockfileCodec.toJson(res.lockfile!!)
        val lockDiag = DiagnosticBag()
        val validated = KodraFormatValidator.validateLockfile("kodra.lock", lockJson, lockDiag)
        assertNotNull(validated)
        assertFalse("Expected valid lockfile: ${lockDiag.all.map { it.formatLine() }}", lockDiag.hasErrors)
        assertEquals(2, validated!!.packages.size)
    }

    @Test
    fun detectsVersionConflictsPlatformMismatchEngineMismatchDeprecationAndTamperedLock() {
        val depOld = KodraPackageManifest(
            name = "acme/old-sdk",
            version = SemVer(1, 0, 0),
            kodraEngine = ">=2.0.0",
            platforms = setOf(KodraPlatform.ANDROID),
            deprecatedNotice = "Use acme/new-sdk instead",
            publisherVerified = false
        )
        val a = KodraPackageManifest(
            name = "pkg-a",
            version = SemVer(1, 0, 0),
            platforms = setOf(KodraPlatform.ANDROID, KodraPlatform.IOS),
            dependencies = listOf(KodraPackageDependency("acme/old-sdk", "^1.0.0")),
            publisherVerified = true
        )
        val b = KodraPackageManifest(
            name = "pkg-b",
            version = SemVer(1, 0, 0),
            platforms = setOf(KodraPlatform.ANDROID, KodraPlatform.IOS),
            dependencies = listOf(KodraPackageDependency("acme/old-sdk", "^2.0.0")),
            publisherVerified = true
        )
        val provider = InMemoryPackageProvider(
            entries = mapOf(
                "acme/old-sdk" to listOf(AvailablePackageVersion(depOld, PackageSecurityAuditor.sha256Hex("old".toByteArray()), "local")),
                "pkg-a" to listOf(AvailablePackageVersion(a, PackageSecurityAuditor.sha256Hex("a".toByteArray()), "local")),
                "pkg-b" to listOf(AvailablePackageVersion(b, PackageSecurityAuditor.sha256Hex("b".toByteArray()), "local"))
            )
        )

        val diag = DiagnosticBag()
        val res = DependencyResolver.resolve(
            rootDependencies = listOf(
                KodraPackageDependency("pkg-a", "^1.0.0"),
                KodraPackageDependency("pkg-b", "^1.0.0")
            ),
            providers = listOf(provider),
            diagnostics = diag,
            targetPlatforms = setOf(KodraPlatform.ANDROID, KodraPlatform.IOS),
            kodraEngineVersion = SemVer(1, 4, 0)
        )
        assertFalse(res.success)
        val errorCodes = diag.errors.map { it.code }.toSet()
        val warnCodes = diag.warnings.map { it.code }.toSet()
        assertTrue("Expected KDR1610 in $errorCodes", "KDR1610" in errorCodes)
        assertTrue("Expected KDR1611 in $errorCodes", "KDR1611" in errorCodes)
        assertTrue("Expected KDR1612 in $errorCodes", "KDR1612" in errorCodes)
        assertTrue("Expected KDR1613 in $warnCodes", "KDR1613" in warnCodes)
        assertTrue("Expected KDR1614 in $warnCodes", "KDR1614" in warnCodes)

        // Integrity mismatch against lockfile must be rejected loudly (KDR1620)
        val lockDiag = DiagnosticBag()
        val fakeLock = KodraLockfile(
            packages = mapOf(
                "pkg-a" to LockedPackageRecord("pkg-a", "1.0.0", "local", "sha256-${"0".repeat(64)}")
            )
        )
        val tamperRes = DependencyResolver.resolve(
            rootDependencies = listOf(KodraPackageDependency("pkg-a", "1.0.0")),
            providers = listOf(provider),
            diagnostics = lockDiag,
            targetPlatforms = setOf(KodraPlatform.ANDROID),
            existingLockfile = fakeLock
        )
        assertFalse(tamperRes.success)
        assertTrue("Expected KDR1620 in ${lockDiag.errors.map { it.code }}", lockDiag.errors.any { it.code == "KDR1620" })
    }

    @Test
    fun packageCacheVerifiesIntegrityDetectsCorruptionAndPrunesUnusedVersions() {
        val tempDir = Files.createTempDirectory("kodra_pkg_cache_test").toFile()
        try {
            val cache = KodraPackageCache(tempDir)
            val data = "hello-kodra-package".toByteArray()
            val tag = cache.put("kodra:ui", "1.0.0", data, manifestJson = """{"name":"kodra:ui","version":"1.0.0"}""")
            assertArrayEquals(data, cache.getVerified("kodra:ui", "1.0.0", tag))
            assertEquals(CacheIntegrityStatus.VERIFIED, cache.checkIntegrity("kodra:ui", "1.0.0").status)

            // Reject mismatched expected integrity on put
            var rejected = false
            try {
                cache.put("kodra:bad", "1.0.0", data, expectedIntegrity = "sha256-${"f".repeat(64)}")
            } catch (_: SecurityException) {
                rejected = true
            }
            assertTrue("Expected SecurityException on hash mismatch", rejected)

            // Detect on-disk tampering
            cache.put("kodra:other", "0.9.0", "old-pkg".toByteArray())
            cache.payloadFile("kodra:ui", "1.0.0").writeBytes("corrupted!".toByteArray())
            assertNull(cache.getVerified("kodra:ui", "1.0.0", tag))
            assertEquals(CacheIntegrityStatus.CORRUPTED, cache.checkIntegrity("kodra:ui", "1.0.0").status)

            // Prune removes unreferenced version
            val pruned = cache.prune(keepLocked = setOf("kodra:ui" to "1.0.0"))
            assertTrue(pruned.removedCount >= 1)
            assertEquals(listOf("kodra_ui" to "1.0.0"), cache.listCached())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun localPackageDirectoryProviderDiscoversRealPackagesFromProjectFiles() {
        val files = mapOf(
            "packages/mathkit/kodra-package.json" to """
                {
                  "name": "acme/mathkit",
                  "version": "1.1.0",
                  "description": "Vector helpers",
                  "platforms": ["android", "ios"],
                  "exports": ["src/vec.kod"]
                }
            """.trimIndent(),
            "packages/mathkit/src/vec.kod" to "export fn add(a: int, b: int): int -> a + b"
        )
        val diag = DiagnosticBag()
        val provider = LocalPackageDirectoryProvider.fromProjectFiles(files, diag)
        assertFalse(diag.hasErrors)

        val res = DependencyResolver.resolve(
            rootDependencies = listOf(KodraPackageDependency("acme/mathkit", "^1.0.0", PackageSource.Local("./packages/mathkit"))),
            providers = listOf(provider),
            diagnostics = diag,
            targetPlatforms = setOf(KodraPlatform.ANDROID, KodraPlatform.IOS)
        )
        assertTrue(res.success)
        assertTrue(res.resolved.containsKey("acme/mathkit"))
        assertEquals(DiagnosticSeverity.WARNING, diag.warnings.first().severity)
    }
}
