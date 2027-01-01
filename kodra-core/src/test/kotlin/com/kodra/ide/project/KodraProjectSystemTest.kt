package com.kodra.ide.project

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.core.KodraFormatValidator
import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.core.PlatformCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KodraProjectSystemTest {

    @Test
    fun parsesMultiPlatformManifestWithAndroidAndIosConfig() {
        val json = """
            {
              "kodra": { "version": "1.0" },
              "app": { "name": "Demo", "package": "com.example.demo", "versionName": "2.1.0", "versionCode": 12 },
              "main": "src/main/main.kod",
              "platforms": ["android", "ios"],
              "android": { "minSdk": 26, "targetSdk": 35 },
              "ios": {
                "bundleId": "com.example.demo.ios",
                "displayName": "Demo iOS",
                "deploymentTarget": "17.0",
                "deviceFamilies": ["iphone"],
                "capabilities": ["camera", "keychain"],
                "entitlements": { "aps-environment": "development" },
                "signingTeamId": "TEAM123456"
              },
              "modules": ["core", "auth"],
              "dependencies": { "http-kit": "1.2.0" }
            }
        """.trimIndent()

        val diag = DiagnosticBag()
        val manifest = KodraProjectManifestParser.parse("kodra.json", json, diag)

        assertNotNull(manifest)
        assertFalse("Expected no errors, got: ${diag.all}", diag.hasErrors)
        manifest!!
        assertEquals(setOf(KodraPlatform.ANDROID, KodraPlatform.IOS), manifest.platforms)
        assertEquals(26, manifest.android?.minSdk)
        assertEquals("com.example.demo.ios", manifest.ios?.bundleId)
        assertEquals("17.0", manifest.ios?.deploymentTarget)
        assertEquals(setOf(PlatformCapability.CAMERA, PlatformCapability.KEYCHAIN), manifest.ios?.capabilities)
        assertEquals(setOf("iphone"), manifest.ios?.deviceFamilies)
        assertEquals("development", manifest.ios?.entitlements?.get("aps-environment"))
        assertEquals(listOf("core", "auth"), manifest.modules)
        assertEquals("1.2.0", manifest.dependencies["http-kit"])
    }

    @Test
    fun validatesManifestPlatformErrorsMissingBundleIdAndSecretHygiene() {
        val json = """
            {
              "kodra": { "version": "1.0" },
              "app": { "name": "Demo", "package": "com.example.demo" },
              "platforms": ["android", "symbian"],
              "ios": {
                "bundleId": "   ",
                "signingPassword": "do-not-commit-this"
              }
            }
        """.trimIndent()

        val diag = DiagnosticBag()
        KodraProjectManifestParser.parse("kodra.json", json, diag)

        val codes = diag.all.map { it.code }.toSet()
        assertTrue("Expected KDR1301, got $codes", "KDR1301" in codes)
        assertTrue("Expected KDR1302, got $codes", "KDR1302" in codes)
        assertTrue("Expected KDR1303 warning, got $codes", "KDR1303" in codes)
    }

    @Test
    fun defaultsPlatformsToAndroidWhenOmittedForBackwardCompatibility() {
        val json = """
            {
              "kodra": { "version": "1.0" },
              "app": { "name": "Legacy", "package": "com.example.legacy" }
            }
        """.trimIndent()

        val diag = DiagnosticBag()
        val manifest = KodraProjectManifestParser.parse("kodra.json", json, diag)

        assertNotNull(manifest)
        assertFalse(diag.hasErrors)
        assertEquals(setOf(KodraPlatform.ANDROID), manifest?.platforms)
        assertNotNull(manifest?.android)
    }

    @Test
    fun buildsModuleGraphInDeterministicTopologicalOrder() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.0" },
                  "app": { "name": "GraphApp", "package": "com.example.graph" },
                  "platforms": ["android", "ios"],
                  "dependencies": { "ext-logger": "1.0.0" }
                }
            """.trimIndent(),
            "kodra.lock" to """
                {
                  "lockVersion": "1.0",
                  "packages": {
                    "ext-logger": { "version": "1.0.0" }
                  }
                }
            """.trimIndent(),
            "modules/app_ui/module.kmod" to """
                {
                  "name": "app_ui",
                  "version": "1.0.0",
                  "entry": "ui.kod",
                  "platforms": ["android", "ios"],
                  "dependencies": { "auth": "1.0.0", "core": "1.0.0" }
                }
            """.trimIndent(),
            "modules/app_ui/ui.kod" to "screen Home { text \"Hi\" }",
            "modules/auth/module.kmod" to """
                {
                  "name": "auth",
                  "version": "1.0.0",
                  "entry": "auth.kod",
                  "platforms": ["android", "ios"],
                  "dependencies": { "core": "1.0.0", "ext-logger": "1.0.0" }
                }
            """.trimIndent(),
            "modules/auth/auth.kod" to "export fn signIn() { }",
            "modules/core/module.kmod" to """
                {
                  "name": "core",
                  "version": "1.0.0",
                  "entry": "core.kod",
                  "platforms": ["android", "ios"]
                }
            """.trimIndent(),
            "modules/core/core.kod" to "export struct User { name: string }"
        )

        val diag = DiagnosticBag()
        val manifest = KodraProjectManifestParser.parse("kodra.json", files.getValue("kodra.json"), diag)
        val lock = KodraFormatValidator.validateLockfile("kodra.lock", files.getValue("kodra.lock"), diag)
        val graph = KodraModuleGraphBuilder.build(files, manifest, lock, diag)

        assertFalse("Expected no errors, got: ${diag.all}", diag.hasErrors)
        assertFalse(graph.hasCycles)
        assertEquals(listOf("core", "auth", "app_ui"), graph.buildOrder)
        assertEquals(setOf("auth", "app_ui"), graph.transitiveDependentsOf("core"))
        assertEquals(listOf("modules/core/core.kod"), graph.modules.getValue("core").sourceFiles)
    }

    @Test
    fun reportsDuplicateMissingCircularAndPlatformIncompatibleModules() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.0" },
                  "app": { "name": "BadGraph", "package": "com.example.bad" },
                  "platforms": ["android", "ios"]
                }
            """.trimIndent(),
            "modules/a/module.kmod" to """
                {
                  "name": "alpha",
                  "version": "1.0.0",
                  "platforms": ["android"],
                  "dependencies": { "beta": "1.0.0", "ghost": "1.0.0" }
                }
            """.trimIndent(),
            "modules/a_dup/module.kmod" to """
                { "name": "alpha", "version": "1.0.0" }
            """.trimIndent(),
            "modules/b/module.kmod" to """
                {
                  "name": "beta",
                  "version": "1.0.0",
                  "dependencies": { "alpha": "1.0.0" }
                }
            """.trimIndent()
        )

        val diag = DiagnosticBag()
        val manifest = KodraProjectManifestParser.parse("kodra.json", files.getValue("kodra.json"), diag)
        val graph = KodraModuleGraphBuilder.build(files, manifest, null, diag)

        val codes = diag.all.map { it.code }.toSet()
        assertTrue("Expected KDR1310 duplicate, got $codes", "KDR1310" in codes)
        assertTrue("Expected KDR1311 missing dep, got $codes", "KDR1311" in codes)
        assertTrue("Expected KDR1312 cycle, got $codes", "KDR1312" in codes)
        assertTrue("Expected KDR1313 platform incompatibility, got $codes", "KDR1313" in codes)
        assertTrue(graph.hasCycles)
        assertEquals(listOf("alpha", "beta", "alpha"), graph.cycles.first())
    }

    @Test
    fun incrementalCacheHitsUnchangedAndInvalidatesTransitiveDependents() {
        val initialFiles = mapOf(
            "modules/core/module.kmod" to """{ "name": "core", "version": "1.0.0", "entry": "core.kod" }""",
            "modules/core/core.kod" to "export fn version() -> int { return 1 }",
            "modules/auth/module.kmod" to """{ "name": "auth", "version": "1.0.0", "entry": "auth.kod", "dependencies": { "core": "1.0.0" } }""",
            "modules/auth/auth.kod" to "export fn token() -> string { return \"abc\" }",
            "modules/analytics/module.kmod" to """{ "name": "analytics", "version": "1.0.0", "entry": "analytics.kod" }""",
            "modules/analytics/analytics.kod" to "export fn track() { }"
        )

        val graph = KodraModuleGraphBuilder.build(initialFiles)
        assertEquals(listOf("analytics", "core", "auth"), graph.buildOrder)

        // First build: compile all three
        val plan1 = KodraIncrementalCache.planBuild(graph, initialFiles, emptyMap())
        assertTrue(plan1.entries.all { it.status == ModuleBuildStatus.COMPILED })
        assertEquals(listOf("analytics", "core", "auth"), plan1.modulesToCompile)

        // Round-trip index serialization
        val persisted = KodraIncrementalCache.serialize(plan1.snapshots)
        val reloaded = KodraIncrementalCache.deserialize(persisted)
        assertEquals(plan1.snapshots, reloaded)

        // Second build with no edits: all cache hits
        val plan2 = KodraIncrementalCache.planBuild(graph, initialFiles, reloaded)
        assertTrue(plan2.entries.all { it.status == ModuleBuildStatus.CACHE_HIT })
        assertTrue(plan2.modulesToCompile.isEmpty())

        // Third build: modify core.kod -> core INVALIDATED_SELF, auth INVALIDATED_DEP, analytics CACHE_HIT
        val updatedFiles = initialFiles.toMutableMap().apply {
            this["modules/core/core.kod"] = "export fn version() -> int { return 2 }"
        }
        val plan3 = KodraIncrementalCache.planBuild(graph, updatedFiles, reloaded)
        val statusByModule = plan3.entries.associate { it.moduleName to it.status }
        assertEquals(ModuleBuildStatus.INVALIDATED_SELF, statusByModule["core"])
        assertEquals(ModuleBuildStatus.INVALIDATED_DEP, statusByModule["auth"])
        assertEquals(ModuleBuildStatus.CACHE_HIT, statusByModule["analytics"])
        assertEquals(listOf("core", "auth"), plan3.modulesToCompile)
        assertEquals(listOf("analytics"), plan3.cacheHits)
    }
}
