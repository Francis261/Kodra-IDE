package com.kodra.ide

import com.kodra.ide.builder.AndroidProjectGenerator
import com.kodra.ide.builder.BuildType
import com.kodra.ide.builder.IrJsonSerializer
import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.ir.IrExpr
import com.kodra.ide.compiler.ir.IrInstruction
import com.kodra.ide.compiler.parser.JsonFormatter
import com.kodra.ide.compiler.parser.JsonParser
import java.io.File
import com.kodra.ide.editor.BracketMatcher
import com.kodra.ide.editor.CodeFoldingEngine
import com.kodra.ide.editor.SearchReplaceEngine
import com.kodra.ide.editor.SymbolFinder
import com.kodra.ide.editor.UndoRedoStack
import com.kodra.ide.project.ProjectTemplates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KodraCompilerTest {

    @Test
    fun `valid starter templates compile cleanly to Kotlin and Gradle project`() {
        ProjectTemplates.all.forEach { tpl ->
            val files = tpl.buildFiles("SampleApp", "com.example.sampleapp")
            val snap = KodraCompilerPipeline.compile(files)
            assertTrue("Template ${tpl.id} failed: ${snap.diagnostics}", snap.success)
            assertNotNull(snap.program)
            assertNotNull(snap.optimizedIr)
            assertTrue(snap.generatedKotlinFiles.isNotEmpty())
            assertTrue(snap.combinedKotlin.contains("class MainActivity"))
            val gradleProject = AndroidProjectGenerator.assembleGradleProject(snap, BuildType.DEBUG, "")
            assertTrue(gradleProject.containsKey("app/build.gradle.kts"))
            assertTrue(gradleProject.containsKey("settings.gradle.kts"))
            assertTrue(gradleProject.containsKey("app/src/main/AndroidManifest.xml"))
        }
    }

    @Test
    fun `invalid JSON reports exact line and column diagnostics`() {
        val bad = "{\n  \"app\": {\n    \"name\": \"Broken\",\n  }\n}"
        val bag = DiagnosticBag()
        JsonParser("kodra.json", bad, bag).parse()
        assertTrue(bag.hasErrors)
        assertTrue(bag.errors.any { it.message.contains("Trailing comma") && it.span.line == 4 })
    }

    @Test
    fun `semantic checker detects invalid navigate target and undefined state`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.0" },
                  "app": { "name": "BadApp", "package": "com.example.badapp", "startScreen": "home" },
                  "state": { "flag": { "type": "boolean", "initial": false } },
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "text", "value": "${'$'}{missingVar}" },
                        { "type": "button", "text": "Go", "action": { "type": "navigate", "screen": "ghost" } },
                        { "type": "button", "text": "Inc", "action": { "type": "increment", "var": "flag", "by": 1 } }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        assertFalse(snap.success)
        assertTrue(snap.diagnostics.any { it.code == "KDR2060" }) // undefined state ref
        assertTrue(snap.diagnostics.any { it.code == "KDR2050" }) // missing screen
        assertTrue(snap.diagnostics.any { it.code == "KDR3023" }) // increment on boolean
    }

    @Test
    fun `optimizer removes dead widget and constant-folded branch`() {
        val files = ProjectTemplates.byId("optimizer_lab").buildFiles("LabApp", "com.example.labapp")
        val snap = KodraCompilerPipeline.compile(files)
        assertTrue(snap.success)
        val stats = snap.optimizationStats!!
        assertTrue("Expected dead widget removed", stats.deadWidgetsRemoved >= 1)
        assertTrue("Expected dead branch removed", stats.deadBranchesRemoved >= 1)
        val optLab = snap.optimizedIr!!.screens.first()
        val button = optLab.widgets.first { it.kind == "button" }
        assertTrue("Branch should be folded directly to AddState", button.onClick.first() is IrInstruction.AddState)
        assertEquals(1, button.onClick.size)
        val foldedDelta = (button.onClick.first() as IrInstruction.AddState).delta as IrExpr.ConstNumber
        assertEquals(5.0, foldedDelta.value, 0.001)
    }

    @Test
    fun `json formatter pretty prints valid source and rejects broken source`() {
        val pretty = JsonFormatter.format("""{"a":1,"b":[true,null]}""", 2)
        assertNotNull(pretty)
        assertTrue(pretty!!.contains("\n  \"a\": 1"))
        val bad = JsonFormatter.format("""{"a":}""", 2)
        assertEquals(null, bad)
    }

    @Test
    fun `editor utilities work accurately`() {
        val sample = "{\n  \"id\": \"home\",\n  \"components\": [\n    { \"type\": \"text\" }\n  ]\n}"
        val match = BracketMatcher.findMatch(sample, 1)
        assertNotNull(match)
        assertEquals(0, match!!.openOffset)
        assertEquals(sample.lastIndex, match.closeOffset)

        val regions = CodeFoldingEngine.detectRegions(sample)
        assertTrue(regions.isNotEmpty())

        val symbols = SymbolFinder.findSymbols("home.kodra", sample)
        assertTrue(symbols.any { it.name == "home" })

        val (replaced, count) = SearchReplaceEngine.replaceAll(sample, "text", "heading", false)
        assertEquals(1, count)
        assertTrue(replaced.contains("heading"))

        val undo = UndoRedoStack()
        undo.push("v1", "v2")
        assertEquals("v1", undo.undo("v2"))
        assertEquals("v2", undo.redo("v1"))
    }

    @Test
    fun `ir json serializer produces valid parseable json for all templates`() {
        ProjectTemplates.all.forEach { tpl ->
            val files = tpl.buildFiles("SampleApp", "com.example.sampleapp")
            val snap = KodraCompilerPipeline.compile(files)
            assertTrue("Template ${tpl.id} failed to compile", snap.success)
            val json = IrJsonSerializer.toJson(snap.optimizedIr!!)
            val bag = DiagnosticBag()
            val parsed = JsonParser("kodra_app.json", json, bag).parse()
            assertNotNull("IrJsonSerializer output failed to parse for ${tpl.id}", parsed)
            assertFalse("IrJsonSerializer output had JSON errors for ${tpl.id}: ${bag.errors}", bag.hasErrors)
        }
    }

    @Test
    fun `on-device toolchain assets and all 4 aapt2 abis are bundled`() {
        val base = if (File("src/main").exists()) File("src/main") else File("app/src/main")
        val abis = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        abis.forEach { abi ->
            val so = File(base, "jniLibs/$abi/libaapt2.so")
            assertTrue("Missing libaapt2.so for $abi at ${so.absolutePath}", so.exists() && so.length() > 1_000_000L)
        }
        val androidJar = File(base, "assets/android.jar")
        assertTrue("Missing bundled android.jar at ${androidJar.absolutePath}", androidJar.exists() && androidJar.length() > 1_000_000L)
    }
}
