package com.kodra.ide.core

import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KodraFileFormatsTest {

    @Test
    fun `classifies official Kodra extensions accurately`() {
        assertEquals(KodraFileKind.SOURCE, KodraFileFormats.classify("src/main/main.kod"))
        assertEquals(KodraFileKind.SOURCE, KodraFileFormats.classify("modules/auth/auth.kod"))
        assertEquals(KodraFileKind.LEGACY_SOURCE, KodraFileFormats.classify("screens/home.kodra"))
        assertEquals(KodraFileKind.LEGACY_SOURCE, KodraFileFormats.classify("logic/app.kodra"))
        assertEquals(KodraFileKind.WORKSPACE, KodraFileFormats.classify("my_app.kodra"))
        assertEquals(KodraFileKind.MODULE_MANIFEST, KodraFileFormats.classify("modules/core/module.kmod"))
        assertEquals(KodraFileKind.PACKAGE_ARCHIVE, KodraFileFormats.classify("packages/http_client.kpkg"))
        assertEquals(KodraFileKind.LOCKFILE, KodraFileFormats.classify("kodra.lock"))
        assertEquals(KodraFileKind.LOCKFILE, KodraFileFormats.classify("deps.klock"))
        assertEquals(KodraFileKind.PROJECT_MANIFEST, KodraFileFormats.classify("kodra.json"))
        assertEquals(KodraFileKind.UNSUPPORTED_SOURCE, KodraFileFormats.classify("src/main/old.kd"))

        assertEquals("src/main/settings.kod", KodraFileFormats.suggestSourcePath("src/main/settings"))
        assertEquals("src/main/settings.kod", KodraFileFormats.suggestSourcePath("src/main/settings.kod"))
        assertFalse(KodraFileFormats.isSourceFile("packages/ui.kpkg"))
        assertTrue(KodraFileFormats.isSourceFile("src/main/home.kod"))
    }

    @Test
    fun `compiles multi-file demo project using kod, kmod, and kodra lock`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "Demo Multi Kod", "package": "com.example.demokod", "startScreen": "home" },
                  "state": { "greeting": { "type": "string", "initial": "Hello Kodra" } }
                }
            """.trimIndent(),
            "kodra.lock" to """
                {
                  "lockVersion": "1.0",
                  "packages": {
                    "kodra-http": { "version": "1.2.0", "source": "registry", "integrity": "sha256:abc" }
                  }
                }
            """.trimIndent(),
            "modules/core/module.kmod" to """
                {
                  "formatVersion": "1.0",
                  "name": "core",
                  "version": "1.0.0",
                  "entry": "core.kod",
                  "exports": ["formatTitle"],
                  "platforms": ["android", "ios"],
                  "dependencies": {}
                }
            """.trimIndent(),
            "modules/core/core.kod" to """
                {
                  "functions": [
                    {
                      "name": "formatTitle",
                      "returns": "void",
                      "actions": [
                        { "type": "toast", "message": "${'$'}{greeting}" }
                      ]
                    }
                  ]
                }
            """.trimIndent(),
            "src/main/home.kod" to """
                {
                  "id": "home",
                  "title": "Home",
                  "imports": ["kodra:ui", "core", "./settings", "kodra-http"],
                  "components": [
                    { "type": "heading", "value": "${'$'}{greeting}" },
                    { "type": "button", "text": "Settings", "action": { "type": "navigate", "screen": "settings" } }
                  ]
                }
            """.trimIndent(),
            "src/main/settings.kod" to """
                {
                  "id": "settings",
                  "title": "Settings",
                  "components": [
                    { "type": "text", "value": "Settings Screen" },
                    { "type": "button", "text": "Back", "action": { "type": "back" } }
                  ]
                }
            """.trimIndent()
        )

        val snap = KodraCompilerPipeline.compile(files)
        assertTrue("Expected clean compile, got diagnostics: ${snap.diagnostics}", snap.success)
        assertEquals(2, snap.program?.screens?.size)
        assertEquals(1, snap.program?.functions?.size)
        assertTrue(snap.generatedKotlinFiles.isNotEmpty())
        assertFalse(snap.diagnostics.any { it.code == "KDR1090" })
    }

    @Test
    fun `resolves stdlib relative project module and package imports`() {
        val projectFiles = setOf(
            "kodra.json",
            "src/main/main.kod",
            "src/main/home.kod",
            "modules/auth/module.kmod",
            "modules/auth/auth.kod",
            "packages/analytics.kpkg"
        )
        val modules = mapOf(
            "auth" to ModuleManifestInfo(
                path = "modules/auth/module.kmod",
                name = "auth",
                version = "1.0.0",
                formatVersion = "1.0",
                entry = "auth.kod",
                exports = listOf("AuthService"),
                dependencies = emptyMap(),
                platforms = listOf("android", "ios")
            )
        )
        val lock = LockfileInfo(
            path = "kodra.lock",
            lockVersion = "1.0",
            packages = listOf(LockfilePackageEntry("http", "2.0.0", "registry", "sha256:def"))
        )

        assertEquals(ImportKind.STDLIB, KodraSourceDiscovery.resolveImport("kodra:ui", "src/main/main.kod", projectFiles, modules, lock).kind)
        assertEquals(ImportKind.STDLIB, KodraSourceDiscovery.resolveImport("kodra:database", "src/main/main.kod", projectFiles, modules, lock).kind)
        val rel = KodraSourceDiscovery.resolveImport("../auth/auth", "src/main/main.kod", projectFiles, modules, lock)
        assertEquals(ImportKind.UNRESOLVED, rel.kind)
        val relOk = KodraSourceDiscovery.resolveImport("./home", "src/main/main.kod", projectFiles, modules, lock)
        assertEquals(ImportKind.RELATIVE, relOk.kind)
        assertEquals("src/main/home.kod", relOk.targetPath)
        val relMod = KodraSourceDiscovery.resolveImport("../../modules/auth/auth", "src/main/main.kod", projectFiles, modules, lock)
        assertEquals(ImportKind.RELATIVE, relMod.kind)
        assertEquals("modules/auth/auth.kod", relMod.targetPath)
        val mod = KodraSourceDiscovery.resolveImport("auth", "src/main/main.kod", projectFiles, modules, lock)
        assertEquals(ImportKind.MODULE, mod.kind)
        assertEquals("modules/auth/auth.kod", mod.targetPath)
        val pkgLock = KodraSourceDiscovery.resolveImport("http", "src/main/main.kod", projectFiles, modules, lock)
        assertEquals(ImportKind.PACKAGE, pkgLock.kind)
        val pkgArchive = KodraSourceDiscovery.resolveImport("analytics", "src/main/main.kod", projectFiles, modules, lock)
        assertEquals(ImportKind.PACKAGE, pkgArchive.kind)
        assertEquals("packages/analytics.kpkg", pkgArchive.targetPath)
    }

    @Test
    fun `detects circular imports with cycle path`() {
        val bag = DiagnosticBag()
        val cycles = KodraSourceDiscovery.detectCircularImports(
            mapOf(
                "src/main/a.kod" to listOf("src/main/b.kod"),
                "src/main/b.kod" to listOf("src/main/a.kod")
            ),
            bag
        )
        assertEquals(1, cycles.size)
        assertTrue(bag.errors.any { it.code == "KDR1095" && it.message.contains("src/main/a.kod -> src/main/b.kod -> src/main/a.kod") })
    }

    @Test
    fun `validates kmod klock and prevents kpkg as source`() {
        val bag = DiagnosticBag()
        val mod = KodraFormatValidator.validateModuleManifest(
            "modules/bad/module.kmod",
            """{ "formatVersion": "1.0", "entry": "bad.kd" }""",
            bag,
            emptySet()
        )
        assertNotNull(mod)
        val modCodes = bag.errors.map { it.code }.toSet()
        assertTrue("KDR1062" in modCodes)
        assertTrue("KDR1063" in modCodes)
        assertTrue("KDR1064" in modCodes)

        val lockBag = DiagnosticBag()
        KodraFormatValidator.validateLockfile("kodra.lock", """{ "packages": { "foo": {} } }""", lockBag)
        val lockCodes = lockBag.errors.map { it.code }.toSet()
        assertTrue("KDR1071" in lockCodes)
        assertTrue("KDR1075" in lockCodes)

        val pkgBag = DiagnosticBag()
        assertFalse(KodraFormatValidator.validateNotArchiveAsSource("packages/demo.kpkg", pkgBag))
        assertTrue(pkgBag.errors.any { it.code == "KDR1080" })
    }

    @Test
    fun `rejects unsupported kd extension and warns on legacy kodra with migration plan`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "Legacy", "package": "com.example.legacy", "startScreen": "home" }
                }
            """.trimIndent(),
            "screens/home.kodra" to """
                {
                  "id": "home",
                  "title": "Home",
                  "components": [{ "type": "text", "value": "Legacy screen" }]
                }
            """.trimIndent(),
            "src/main/invalid.kd" to "fn nope() {}"
        )

        val snap = KodraCompilerPipeline.compile(files)
        assertTrue(snap.diagnostics.any { it.code == "KDR1090" }) // deprecated .kodra warning
        assertTrue(snap.diagnostics.any { it.code == "KDR1091" }) // unsupported .kd error
        assertEquals(1, snap.program?.screens?.size) // legacy screen still parsed!

        val plan = KodraProjectMigrator.planMigration(files)
        assertEquals(1, plan.items.size)
        assertEquals("screens/home.kodra", plan.items[0].sourcePath)
        assertEquals("src/main/home.kod", plan.items[0].targetPath)
    }

    @Test
    fun `lexes text-based kod imports and reports honest parser notice`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "TextKod", "package": "com.example.textkod" }
                }
            """.trimIndent(),
            "src/main/main.kod" to """
                import { Button } from "kodra:ui"
                import { helper } from "./helper"
                fn greet(): string -> "hi"
            """.trimIndent(),
            "src/main/helper.kod" to """
                export fn helper(): int -> 1
            """.trimIndent()
        )

        val snap = KodraCompilerPipeline.compile(files)
        val parseOrLexErrors = snap.diagnostics.filter {
            it.severity.name == "ERROR" && it.stage.name != "SEMANTIC"
        }
        assertTrue("Expected no lexer/parser/import errors, got: $parseOrLexErrors", parseOrLexErrors.isEmpty())
        assertEquals(2, snap.program?.langFiles?.size)
        assertTrue(snap.program?.functions?.any { it.name == "helper" } == true)
    }
}
