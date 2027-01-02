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

    @Test
    fun `v1_1 expression precedence, ternary, modulo, and built-ins compile and fold`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.1" },
                  "app": { "name": "ExprLab", "package": "com.example.exprlab", "startScreen": "home" },
                  "state": {
                    "score": { "type": "int", "initial": 10 },
                    "label": { "type": "string", "initial": "${'$'}{upper(trim(\"  kodra  \"))}" },
                    "rem": { "type": "int", "initial": "${'$'}{10 % 3}" },
                    "mathVal": { "type": "number", "initial": "${'$'}{clamp(2 + 3 * 4, 0, 12)}" },
                    "status": { "type": "string", "initial": "${'$'}{true ? \"READY\" : \"WAIT\"}" }
                  },
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "text", "value": "${'$'}{label} ${'$'}{rem} ${'$'}{mathVal} ${'$'}{status} ${'$'}{score}" }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        assertTrue("Expected success, got: ${snap.diagnostics}", snap.success)
        val slots = snap.optimizedIr!!.stateSlots.associateBy { it.name }
        assertEquals("KODRA", (slots["label"]!!.initial as IrExpr.ConstString).value)
        assertEquals(1.0, (slots["rem"]!!.initial as IrExpr.ConstNumber).value, 0.001)
        assertEquals(12.0, (slots["mathVal"]!!.initial as IrExpr.ConstNumber).value, 0.001)
        assertEquals("READY", (slots["status"]!!.initial as IrExpr.ConstString).value)
        assertTrue("Expected folded built-in calls", snap.optimizationStats!!.callsFolded >= 3)
    }

    @Test
    fun `v1_1 nullable types and new numeric types enforce KDR3002`() {
        val badFiles = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.1" },
                  "app": { "name": "NullCheck", "package": "com.example.nullcheck", "startScreen": "home" },
                  "state": {
                    "requiredName": { "type": "string", "initial": null },
                    "optionalNote": { "type": "string?", "initial": null },
                    "bigId": { "type": "long", "initial": 42 },
                    "ratio": { "type": "float", "initial": 0.5 },
                    "grade": { "type": "char", "initial": "A" }
                  },
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "text", "value": "${'$'}{requiredName} ${'$'}{optionalNote} ${'$'}{bigId} ${'$'}{ratio} ${'$'}{grade}" }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(badFiles)
        assertFalse(snap.success)
        assertTrue("Expected KDR3002 for non-nullable null init", snap.diagnostics.any { it.code == "KDR3002" })
        assertEquals(1, snap.diagnostics.count { it.code == "KDR3002" })
    }

    @Test
    fun `v1_1 parameterized functions enforce arity and type errors KDR3040 and KDR3041`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.1" },
                  "app": { "name": "FnArgs", "package": "com.example.fnargs", "startScreen": "home" },
                  "state": { "total": { "type": "int", "initial": 0 } },
                  "functions": [
                    {
                      "name": "addScore",
                      "params": [{ "name": "pts", "type": "int" }],
                      "actions": [{ "type": "increment", "var": "total", "by": "${'$'}{pts}" }]
                    }
                  ],
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "text", "value": "${'$'}{total}" },
                        { "type": "button", "text": "BadArity", "action": { "type": "call", "function": "addScore", "args": [] } },
                        { "type": "button", "text": "BadType", "action": { "type": "call", "function": "addScore", "args": ["oops"] } }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        assertFalse(snap.success)
        assertTrue("Expected KDR3040", snap.diagnostics.any { it.code == "KDR3040" })
        assertTrue("Expected KDR3041", snap.diagnostics.any { it.code == "KDR3041" })
    }

    @Test
    fun `v1_1 full control flow, collections, optimizer loop removal, codegen, and json serializer`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.1" },
                  "app": { "name": "FullV11", "package": "com.example.fullv11", "startScreen": "home" },
                  "state": {
                    "score": { "type": "int", "initial": 1 },
                    "tier": { "type": "string", "initial": "pro" },
                    "items": { "type": "array", "initial": ["a", "b"] },
                    "meta": { "type": "object", "initial": { "owner": "ada" } },
                    "lastErr": { "type": "string?", "initial": null }
                  },
                  "functions": [
                    {
                      "name": "processAll",
                      "params": [{ "name": "bonus", "type": "int" }],
                      "actions": [
                        { "type": "multiply", "var": "score", "by": 4 },
                        { "type": "divide", "var": "score", "by": 2 },
                        { "type": "modulo", "var": "score", "by": 5 },
                        { "type": "arrayPush", "var": "items", "value": "c" },
                        { "type": "arrayRemoveAt", "var": "items", "index": 0 },
                        { "type": "mapSet", "var": "meta", "key": "tier", "value": "${'$'}{tier}" },
                        { "type": "mapRemove", "var": "meta", "key": "temp" },
                        {
                          "type": "switch",
                          "value": "${'$'}{tier}",
                          "cases": [
                            { "match": "pro", "actions": [{ "type": "increment", "var": "score", "by": "${'$'}{bonus}" }] }
                          ],
                          "default": [{ "type": "log", "level": "warn", "message": "unknown" }]
                        },
                        {
                          "type": "forEach",
                          "in": "${'$'}{items}",
                          "itemVar": "entry",
                          "body": [{ "type": "log", "level": "debug", "message": "${'$'}{entry}" }]
                        },
                        { "type": "repeat", "count": 0, "body": [{ "type": "toast", "message": "dead" }] },
                        { "type": "while", "condition": false, "maxIterations": 10, "body": [{ "type": "toast", "message": "dead" }] },
                        {
                          "type": "try",
                          "errorVar": "err",
                          "body": [{ "type": "toast", "message": "ok ${'$'}{len(items)}" }],
                          "onError": [{ "type": "setState", "var": "lastErr", "value": "${'$'}{err}" }]
                        },
                        { "type": "return" }
                      ]
                    }
                  ],
                  "screens": [
                    {
                      "id": "home",
                      "title": "Dashboard",
                      "components": [
                        { "type": "text", "value": "${'$'}{meta.owner} ${'$'}{score} ${'$'}{lastErr}" },
                        { "type": "button", "text": "Run", "action": { "type": "call", "function": "processAll", "args": [5] } },
                        { "type": "button", "text": "Clear", "action": { "type": "arrayClear", "var": "items" } },
                        { "type": "list", "text": "Items", "binding": "items" }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        assertTrue("Expected v1.1 full compile success, got: ${snap.diagnostics}", snap.success)
        assertEquals("Expected 2 dead loops removed", 2, snap.optimizationStats!!.loopsEliminated)

        val kt = snap.combinedKotlin
        assertTrue("Missing KodraStdLib", kt.contains("object KodraStdLib"))
        assertTrue("Missing parameterized function", kt.contains("fun processAll(bonus: Int)"))
        assertTrue("Missing nullable lastErr", kt.contains("val lastErr: String? = null"))
        assertTrue("Missing when switch", kt.contains("when ("))
        assertTrue("Missing forEach loop", kt.contains("for (entry in"))
        assertTrue("Missing try/catch", kt.contains("try {"))
        assertTrue("Missing showToast", kt.contains("showToast("))

        val irJson = IrJsonSerializer.toJson(snap.optimizedIr!!)
        val bag = DiagnosticBag()
        val parsed = JsonParser("kodra_app.json", irJson, bag).parse()
        assertNotNull(parsed)
        assertFalse("IR JSON had parse errors: ${bag.errors}", bag.hasErrors)
        assertTrue(irJson.contains("\"params\":["))
        assertTrue(irJson.contains("\"op\":\"switch\""))
        assertTrue(irJson.contains("\"op\":\"foreach\""))
        assertTrue(irJson.contains("\"op\":\"try\""))
    }

    @Test
    fun `v1_2 break and continue compile inside loops and emit KDR2070 outside loops`() {
        val validFiles = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.2" },
                  "app": { "name": "LoopCtrl", "package": "com.example.loopctrl", "startScreen": "home" },
                  "state": {
                    "items": { "type": "array", "initial": [] },
                    "count": { "type": "int", "initial": 0 }
                  },
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "list", "text": "Items (${'$'}{count})", "binding": "items" },
                        {
                          "type": "button",
                          "text": "Run",
                          "action": {
                            "type": "repeat",
                            "count": 10,
                            "indexVar": "i",
                            "body": [
                              { "type": "if", "condition": "${'$'}{i % 2 == 0}", "then": [{ "type": "continue" }] },
                              { "type": "if", "condition": "${'$'}{i >= 7}", "then": [{ "type": "break" }] },
                              { "type": "arrayPush", "var": "items", "value": "Odd ${'$'}{i}" },
                              { "type": "increment", "var": "count", "by": 1 }
                            ]
                          }
                        }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val ok = KodraCompilerPipeline.compile(validFiles)
        assertTrue("Expected v1.2 loop control compile success, got: ${ok.diagnostics}", ok.success)
        assertTrue("Expected for-range repeat loop", ok.combinedKotlin.contains("for (i in 0 until"))
        assertTrue("Expected break in Kotlin", ok.combinedKotlin.contains("break"))
        assertTrue("Expected continue in Kotlin", ok.combinedKotlin.contains("continue"))

        val irJson = IrJsonSerializer.toJson(ok.optimizedIr!!)
        assertTrue(irJson.contains("\"op\":\"break\""))
        assertTrue(irJson.contains("\"op\":\"continue\""))

        val badFiles = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.2" },
                  "app": { "name": "BadLoop", "package": "com.example.badloop", "startScreen": "home" },
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "button", "text": "BadBreak", "action": { "type": "break" } },
                        { "type": "button", "text": "BadContinue", "action": { "type": "continue" } }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val bad = KodraCompilerPipeline.compile(badFiles)
        assertFalse(bad.success)
        assertEquals(2, bad.diagnostics.count { it.code == "KDR2070" })
    }

    @Test
    fun `v1_2 optimizer propagates constants and eliminates unreachable instructions`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.2" },
                  "app": { "name": "OptV12", "package": "com.example.optv12", "startScreen": "home" },
                  "state": {
                    "x": { "type": "int", "initial": 0 },
                    "y": { "type": "int", "initial": 0 }
                  },
                  "functions": [
                    {
                      "name": "compute",
                      "actions": [
                        { "type": "setState", "var": "x", "value": 42 },
                        { "type": "setState", "var": "y", "value": "${'$'}{x + 8}" },
                        { "type": "return" },
                        { "type": "toast", "message": "unreachable" }
                      ]
                    }
                  ],
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "text", "value": "${'$'}{x} ${'$'}{y}" },
                        { "type": "button", "text": "Compute", "action": { "type": "call", "function": "compute" } }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        assertTrue("Expected compile success, got: ${snap.diagnostics}", snap.success)
        val stats = snap.optimizationStats!!
        assertTrue("Expected propagatedLoads >= 1, got ${stats.propagatedLoads}", stats.propagatedLoads >= 1)
        assertTrue("Expected unreachableRemoved >= 1, got ${stats.unreachableRemoved}", stats.unreachableRemoved >= 1)

        val fnBody = snap.optimizedIr!!.functions.first { it.name == "compute" }.instructions
        val yStore = fnBody.filterIsInstance<IrInstruction.StoreState>().first { it.name == "y" }
        assertEquals(50.0, (yStore.value as IrExpr.ConstNumber).value, 0.001)
        assertFalse("Unreachable toast should be stripped", fnBody.any { it is IrInstruction.Toast })
    }

    @Test
    fun `v1_3 value-returning functions work in expressions and enforce KDR3043`() {
        val validFiles = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.3" },
                  "app": { "name": "RetFn", "package": "com.example.retfn", "startScreen": "home" },
                  "state": {
                    "score": { "type": "int", "initial": 5, "persist": true }
                  },
                  "functions": [
                    {
                      "name": "doubleIt",
                      "params": [{ "name": "n", "type": "int" }],
                      "returns": "int",
                      "actions": [{ "type": "return", "value": "${'$'}{n * 2}" }]
                    },
                    {
                      "name": "unusedHelper",
                      "actions": [{ "type": "toast", "message": "dead" }]
                    }
                  ],
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "text", "value": "Doubled: ${'$'}{doubleIt(score)}" }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val ok = KodraCompilerPipeline.compile(validFiles)
        assertTrue("Expected v1.3 value-returning fn success, got: ${ok.diagnostics}", ok.success)
        assertTrue("Expected dead function eliminated", ok.optimizationStats!!.deadFunctionsRemoved >= 1)
        val okIr = ok.optimizedIr!!
        assertFalse("unusedHelper should be removed", okIr.functions.any { it.name == "unusedHelper" })
        assertTrue("doubleIt must be retained because expression calls it", okIr.functions.any { it.name == "doubleIt" })
        assertTrue("Expected persist slot preserved", okIr.stateSlots.first { it.name == "score" }.persist)

        val badFiles = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.3" },
                  "app": { "name": "BadRet", "package": "com.example.badret", "startScreen": "home" },
                  "functions": [
                    {
                      "name": "wrongReturn",
                      "returns": "int",
                      "actions": [{ "type": "return", "value": "not-an-int" }]
                    }
                  ],
                  "screens": [
                    {
                      "id": "home",
                      "components": [{ "type": "text", "value": "${'$'}{wrongReturn()}" }]
                    }
                  ]
                }
            """.trimIndent()
        )
        val bad = KodraCompilerPipeline.compile(badFiles)
        assertFalse(bad.success)
        assertTrue("Expected KDR3043 for wrong return type", bad.diagnostics.any { it.code == "KDR3043" })
    }

    @Test
    fun `v1_3 lifecycle hooks, new widgets, KDR3013, real app actions, and IR JSON round-trip`() {
        val validFiles = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.3" },
                  "app": { "name": "WidgetsV13", "package": "com.example.widgetsv13", "startScreen": "home" },
                  "state": {
                    "volume": { "type": "number", "initial": 40, "persist": true },
                    "agreed": { "type": "boolean", "initial": false },
                    "plan": { "type": "string", "initial": "Free" },
                    "country": { "type": "string", "initial": "Kenya" },
                    "activeTab": { "type": "string", "initial": "All" },
                    "resp": { "type": "string", "initial": "" },
                    "tasks": { "type": "array", "initial": [{ "title": "Build" }] }
                  },
                  "onAppStart": [
                    { "type": "log", "level": "info", "message": "boot" }
                  ],
                  "screens": [
                    {
                      "id": "home",
                      "title": "Showcase",
                      "onScreenEnter": [
                        { "type": "delay", "ms": 200, "actions": [{ "type": "toast", "message": "ready" }] }
                      ],
                      "onScreenExit": [
                        { "type": "log", "level": "debug", "message": "bye" }
                      ],
                      "components": [
                        { "type": "image", "value": "https://example.com/a.png", "text": "Banner", "height": 120 },
                        { "type": "slider", "text": "Vol", "binding": "volume", "min": 0, "max": 100, "step": 10, "onChange": [{ "type": "log", "level": "debug", "message": "${'$'}{value}" }] },
                        { "type": "checkbox", "text": "Accept", "binding": "agreed" },
                        { "type": "radio", "text": "Plan", "binding": "plan", "items": ["Free", "Pro"] },
                        { "type": "dropdown", "text": "Country", "binding": "country", "items": ["Kenya", "USA"] },
                        { "type": "tabs", "binding": "activeTab", "items": ["All", "Done"] },
                        { "type": "list", "binding": "tasks", "itemTemplate": "${'$'}{index}: ${'$'}{item.title}", "onItemClick": [{ "type": "clipboardCopy", "value": "${'$'}{item.title}" }] },
                        { "type": "button", "text": "Share", "action": { "type": "share", "title": "Share", "text": "Plan: ${'$'}{plan}" } },
                        { "type": "button", "text": "Fetch", "action": { "type": "httpGet", "url": "https://api.example.com/ping", "targetVar": "resp", "errorVar": "err", "onSuccess": [{ "type": "toast", "message": "ok" }], "onError": [{ "type": "log", "level": "error", "message": "${'$'}{err}" }] } },
                        { "type": "fab", "text": "Post", "action": { "type": "httpPost", "url": "https://api.example.com/post", "body": "{}", "targetVar": "resp" } }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(validFiles)
        assertTrue("Expected v1.3 widgets/actions success, got: ${snap.diagnostics}", snap.success)
        assertTrue("Expected INTERNET permission in generated manifest", AndroidProjectGenerator.assembleGradleProject(snap, BuildType.DEBUG, "")["app/src/main/AndroidManifest.xml"]!!.contains("android.permission.INTERNET"))

        val irJson = IrJsonSerializer.toJson(snap.optimizedIr!!)
        val bag = DiagnosticBag()
        val parsed = JsonParser("kodra_app.json", irJson, bag).parse()
        assertNotNull(parsed)
        assertFalse("IR JSON parse errors: ${bag.errors}", bag.hasErrors)
        assertTrue(irJson.contains("\"op\":\"clip\""))
        assertTrue(irJson.contains("\"op\":\"share\""))
        assertTrue(irJson.contains("\"op\":\"http\""))
        assertTrue(irJson.contains("\"op\":\"delay\""))

        val badSlider = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.3" },
                  "app": { "name": "BadSlider", "package": "com.example.badslider", "startScreen": "home" },
                  "state": { "name": { "type": "string", "initial": "oops" } },
                  "screens": [
                    {
                      "id": "home",
                      "components": [{ "type": "slider", "binding": "name" }]
                    }
                  ]
                }
            """.trimIndent()
        )
        val bad = KodraCompilerPipeline.compile(badSlider)
        assertFalse(bad.success)
        assertTrue("Expected KDR3013 for non-numeric slider binding", bad.diagnostics.any { it.code == "KDR3013" })
    }

    @Test
    fun `docs repository stays synced with spec version and v1_4 changelog`() {
        val docs = com.kodra.ide.docs.KodraDocsRepository
        val spec = com.kodra.ide.language.KodraSpec
        assertEquals(spec.SPEC_VERSION, docs.specVersion)
        assertEquals("1.4", spec.SPEC_VERSION)
        assertEquals(35, spec.builtinSignatures.size)
        assertEquals(25, spec.components.size)
        assertEquals(39, spec.actions.size)
        assertTrue(docs.sections.isNotEmpty())
        assertTrue(docs.diagnosticsRef.any { it.code == "KDR2070" })
        assertTrue(docs.diagnosticsRef.any { it.code.contains("3013") })
        assertTrue(docs.diagnosticsRef.any { it.code.contains("3043") })
        assertTrue(docs.diagnosticsRef.any { it.code.contains("3005") })
        assertTrue(docs.changelog.isNotEmpty())
        assertTrue(docs.changelog.first().isLatest)
        assertEquals("1.6.0", docs.changelog.first().version)
    }

    @Test
    fun `all flagship native kod templates compile with zero errors and no json`() {
        val templates = com.kodra.ide.project.NativeDslTemplates.all
        assertTrue("Expected at least 7 native DSL templates", templates.size >= 7)
        templates.forEach { tpl ->
            val files = tpl.buildFiles(tpl.name, "com.example.${tpl.id}")
            assertTrue("Template '${tpl.id}' must contain kodra.toml", files.containsKey("kodra.toml"))
            assertTrue("Template '${tpl.id}' must contain src/main.kod", files.containsKey("src/main.kod"))
            assertTrue("Template '${tpl.id}' must contain zero JSON files", files.keys.none { it.endsWith(".json") })
            val snap = KodraCompilerPipeline.compile(files)
            val errors = snap.diagnostics.filter { it.severity == com.kodra.ide.compiler.diagnostics.DiagnosticSeverity.ERROR }.joinToString("\n") { it.formatLine() }
            assertEquals("Template '${tpl.id}' had compiler errors:\n$errors", 0, snap.errorCount)
            assertNotNull("Template '${tpl.id}' program null", snap.program)
            assertTrue("Template '${tpl.id}' generated no Kotlin files", snap.generatedKotlinFiles.isNotEmpty())
        }
    }

    @Test
    fun `completion engine supports kod dsl stdlib members and json structured ops`() {
        val engine = com.kodra.ide.editor.KodraCompletionEngine
        val dslSuggestions = engine.suggest(
            fileName = "src/main/home.kod",
            text = "screen Home {\n  Col",
            cursor = 19,
            prefix = "Col",
            screenIds = listOf("home"),
            stateNames = listOf("count"),
            functionNames = listOf("reset")
        )
        assertTrue(dslSuggestions.any { it.label == "Column" })

        val stdMember = engine.suggest(
            fileName = "src/main/crypto.kod",
            text = "let h = std.crypto.sha",
            cursor = 22,
            prefix = "sha",
            screenIds = emptyList(),
            stateNames = emptyList(),
            functionNames = emptyList()
        )
        assertTrue(stdMember.any { it.label == "sha256Hex" })

        val opSuggestions = engine.suggest(
            fileName = "kodra.json",
            text = "{ \"op\": \"",
            cursor = 9,
            prefix = "op",
            screenIds = emptyList(),
            stateNames = emptyList(),
            functionNames = emptyList()
        )
        assertTrue(opSuggestions.any { it.label == "op:gte" })
    }

    @Test
    fun `auto fix engine fixes trailing commas nullable types and missing state`() {
        val engine = com.kodra.ide.editor.KodraAutoFixEngine
        val badJson = """{ "a": 1, }"""
        val (fixedJson, count) = engine.applyAllForFile("kodra.json", badJson, emptyList())
        assertEquals(1, count)
        assertEquals("""{ "a": 1 }""", fixedJson)

        val nullDiag = com.kodra.ide.compiler.diagnostics.Diagnostic(
            severity = com.kodra.ide.compiler.diagnostics.DiagnosticSeverity.ERROR,
            stage = com.kodra.ide.compiler.diagnostics.CompilerStage.TYPE_CHECK,
            code = "KDR3002",
            message = "Non-nullable state 'note' cannot be initialized to null.",
            span = com.kodra.ide.compiler.diagnostics.SourceSpan("kodra.json", 1, 1)
        )
        val nullSrc = """"note": { "type": "string", "initial": null }"""
        val nullFix = engine.fixesForDiagnostic(nullDiag, nullSrc).firstOrNull()
        assertNotNull(nullFix)
        assertTrue(nullFix!!.apply(nullSrc)!!.contains(""""type": "string?""""))

        val stateDiag = com.kodra.ide.compiler.diagnostics.Diagnostic(
            severity = com.kodra.ide.compiler.diagnostics.DiagnosticSeverity.ERROR,
            stage = com.kodra.ide.compiler.diagnostics.CompilerStage.SEMANTIC,
            code = "KDR2045",
            message = "Undefined state variable 'isDarkMode'.",
            span = com.kodra.ide.compiler.diagnostics.SourceSpan("kodra.json", 1, 1)
        )
        val manifest = """{ "state": {}, "screens": [] }"""
        val stateFix = engine.fixesForDiagnostic(stateDiag, manifest).firstOrNull()
        assertNotNull(stateFix)
        val patched = stateFix!!.apply(manifest)!!
        assertTrue(patched.contains(""""isDarkMode""""))
        assertTrue(patched.contains(""""boolean""""))

        val blocks = com.kodra.ide.ai.KodraAiViewModel.extractCodeBlocks(
            "Here you go:\n```kod // file: src/main/about.kod\nscreen About {}\n```"
        )
        assertEquals(1, blocks.size)
        assertEquals("src/main/about.kod", blocks.first().suggestedPath)
        assertEquals("screen About {}", blocks.first().code.trim())
    }

    @Test
    fun `v1_4 generic collections enforce KDR3003 and KDR3004`() {
        val valid = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "GenOk", "package": "com.example.genok", "startScreen": "home" },
                  "state": {
                    "nums": { "type": "array<int>", "initial": [1, 2, 3] },
                    "scores": { "type": "object<string, int>", "initial": { "ada": 10 } }
                  },
                  "screens": [
                    {
                      "id": "home",
                      "components": [{ "type": "text", "value": "${'$'}{len(nums)} ${'$'}{scores.ada}" }]
                    }
                  ]
                }
            """.trimIndent()
        )
        val okSnap = KodraCompilerPipeline.compile(valid)
        assertTrue("Expected valid generics to compile, got: ${okSnap.diagnostics}", okSnap.success)

        val invalid = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "GenBad", "package": "com.example.genbad", "startScreen": "home" },
                  "state": {
                    "nums": { "type": "array<int>", "initial": [1, "bad"] },
                    "scores": { "type": "object<string, int>", "initial": { "ada": "nope" } }
                  },
                  "screens": [
                    {
                      "id": "home",
                      "components": [{ "type": "text", "value": "${'$'}{len(nums)} ${'$'}{scores.ada}" }]
                    }
                  ]
                }
            """.trimIndent()
        )
        val badSnap = KodraCompilerPipeline.compile(invalid)
        assertFalse(badSnap.success)
        assertTrue("Expected KDR3003 for array<int> mismatch: ${badSnap.diagnostics}", badSnap.diagnostics.any { it.code == "KDR3003" })
        assertTrue("Expected KDR3004 for object<string, int> mismatch: ${badSnap.diagnostics}", badSnap.diagnostics.any { it.code == "KDR3004" })
    }

    @Test
    fun `v1_4 models and enums emit Kotlin classes and enforce KDR2032 and KDR3005`() {
        val valid = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "ModelsOk", "package": "com.example.modelsok", "startScreen": "home" },
                  "enums": [
                    { "name": "Priority", "values": ["LOW", "HIGH"] }
                  ],
                  "models": [
                    { "name": "Task", "fields": [{ "name": "title", "type": "string" }, { "name": "done", "type": "boolean" }] }
                  ],
                  "state": {
                    "level": { "type": "Priority", "initial": "HIGH" }
                  },
                  "screens": [
                    { "id": "home", "components": [{ "type": "text", "value": "${'$'}{level}" }] }
                  ]
                }
            """.trimIndent()
        )
        val okSnap = KodraCompilerPipeline.compile(valid)
        assertTrue("Expected valid models/enums compile, got: ${okSnap.diagnostics}", okSnap.success)
        assertTrue("Missing enum class Priority", okSnap.combinedKotlin.contains("enum class Priority"))
        assertTrue("Missing data class Task", okSnap.combinedKotlin.contains("data class Task"))

        val bad = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "ModelsBad", "package": "com.example.modelsbad", "startScreen": "home" },
                  "enums": [
                    { "name": "Priority", "values": ["LOW", "HIGH"] },
                    { "name": "Priority", "values": ["MED"] }
                  ],
                  "models": [
                    { "name": "Task", "fields": [{ "name": "title", "type": "string" }] },
                    { "name": "Task", "fields": [{ "name": "id", "type": "int" }] }
                  ],
                  "state": {
                    "level": { "type": "Priority", "initial": "INVALID" }
                  },
                  "screens": [
                    { "id": "home", "components": [{ "type": "text", "value": "${'$'}{level}" }] }
                  ]
                }
            """.trimIndent()
        )
        val badSnap = KodraCompilerPipeline.compile(bad)
        assertFalse(badSnap.success)
        assertTrue("Expected KDR2032 for duplicate model/enum: ${badSnap.diagnostics}", badSnap.diagnostics.any { it.code == "KDR2032" })
        assertTrue("Expected KDR3005 for invalid enum value: ${badSnap.diagnostics}", badSnap.diagnostics.any { it.code == "KDR3005" })
    }

    @Test
    fun `v1_4 higher-order built-ins compile and optimizer folds reverse distinct slice`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "HofLab", "package": "com.example.hoflab", "startScreen": "home" },
                  "state": {
                    "rev": { "type": "array", "initial": "${'$'}{reverse([1, 2, 3])}" },
                    "uniq": { "type": "array", "initial": "${'$'}{distinct([1, 1, 2, 3, 2])}" },
                    "sub": { "type": "array", "initial": "${'$'}{slice([10, 20, 30, 40], 1, 3)}" },
                    "raw": { "type": "array", "initial": [3, 1, 2] }
                  },
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "text", "value": "${'$'}{len(rev)} ${'$'}{len(uniq)} ${'$'}{len(sub)} ${'$'}{reduce(raw, \"sum\", 0)} ${'$'}{len(map(raw, \"x\"))} ${'$'}{len(filter(raw, \">1\"))} ${'$'}{find(raw, \">1\")} ${'$'}{len(sortBy(raw, \"asc\"))}" }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        assertTrue("Expected HOF compile success, got: ${snap.diagnostics}", snap.success)
        val slots = snap.optimizedIr!!.stateSlots.associateBy { it.name }
        val revLit = slots["rev"]!!.initial as IrExpr.ListLiteral
        assertEquals(listOf(3.0, 2.0, 1.0), revLit.elements.map { (it as IrExpr.ConstNumber).value })
        val uniqLit = slots["uniq"]!!.initial as IrExpr.ListLiteral
        assertEquals(listOf(1.0, 2.0, 3.0), uniqLit.elements.map { (it as IrExpr.ConstNumber).value })
        val subLit = slots["sub"]!!.initial as IrExpr.ListLiteral
        assertEquals(listOf(20.0, 30.0), subLit.elements.map { (it as IrExpr.ConstNumber).value })
    }

    @Test
    fun `v1_4 bottomNav, new widgets, device actions, and IR JSON round-trip`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "UiV14", "package": "com.example.uiv14", "startScreen": "home" },
                  "state": {
                    "photoUri": { "type": "string", "initial": "" },
                    "saved": { "type": "string", "initial": "" },
                    "items": { "type": "array", "initial": ["A", "B", "C", "D"] }
                  },
                  "bottomNav": [
                    { "label": "Home", "screen": "home", "icon": "home" },
                    { "label": "Settings", "screen": "settings", "icon": "settings" }
                  ],
                  "screens": [
                    {
                      "id": "home",
                      "title": "Home",
                      "backgroundColor": "#101620",
                      "components": [
                        { "type": "chip", "text": "Tag" },
                        { "type": "snackbar", "text": "Synced" },
                        { "type": "grid", "binding": "items", "columns": 2 },
                        { "type": "modal", "text": "Info Modal" },
                        { "type": "bottomSheet", "text": "Options" },
                        { "type": "button", "text": "Buzz", "action": { "type": "haptic", "style": "light" } },
                        { "type": "button", "text": "Pick", "action": { "type": "pickMedia", "targetVar": "photoUri", "mediaType": "image" } },
                        { "type": "button", "text": "Save", "action": { "type": "storageWrite", "key": "k", "value": "${'$'}{photoUri}" } },
                        { "type": "button", "text": "Load", "action": { "type": "storageRead", "key": "k", "targetVar": "saved", "default": "none" } }
                      ]
                    },
                    {
                      "id": "settings",
                      "title": "Settings",
                      "components": [{ "type": "text", "value": "${'$'}{saved}" }]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        assertTrue("Expected v1.4 UI/device compile success, got: ${snap.diagnostics}", snap.success)
        assertTrue("Missing NavigationBar in Kotlin", snap.combinedKotlin.contains("NavigationBar"))
        assertTrue("Missing PickVisualMedia in Kotlin", snap.combinedKotlin.contains("PickVisualMedia"))

        val irJson = IrJsonSerializer.toJson(snap.optimizedIr!!)
        val bag = DiagnosticBag()
        val parsed = JsonParser("kodra_app.json", irJson, bag).parse()
        assertNotNull(parsed)
        assertFalse("IR JSON parse errors: ${bag.errors}", bag.hasErrors)
        assertTrue(irJson.contains("\"bottomNav\":["))
        assertTrue(irJson.contains("\"op\":\"haptic\""))
        assertTrue(irJson.contains("\"op\":\"pick_media\""))
        assertTrue(irJson.contains("\"op\":\"store_write\""))
        assertTrue(irJson.contains("\"op\":\"store_read\""))
    }

    @Test
    fun `v1_4 optimizer inlines tiny functions and removes unreachable screens while keeping bottomNav targets`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "OptV14", "package": "com.example.optv14", "startScreen": "home" },
                  "state": { "count": { "type": "int", "initial": 0 } },
                  "functions": [
                    {
                      "name": "bump",
                      "actions": [{ "type": "increment", "var": "count", "by": 1 }]
                    }
                  ],
                  "bottomNav": [
                    { "label": "Home", "screen": "home", "icon": "home" },
                    { "label": "About", "screen": "about", "icon": "info" }
                  ],
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "text", "value": "${'$'}{count}" },
                        { "type": "button", "text": "Bump", "action": { "type": "call", "function": "bump" } }
                      ]
                    },
                    {
                      "id": "about",
                      "components": [{ "type": "text", "value": "Kept by bottomNav" }]
                    },
                    {
                      "id": "orphan",
                      "components": [{ "type": "text", "value": "Never reachable" }]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        assertTrue("Expected OptV14 compile success, got: ${snap.diagnostics}", snap.success)
        val stats = snap.optimizationStats!!
        assertTrue("Expected inlinedCalls >= 1, got ${stats.inlinedCalls}", stats.inlinedCalls >= 1)
        assertEquals("Expected 1 unreachable screen removed", 1, stats.unreachableScreensRemoved)
        val screenIds = snap.optimizedIr!!.screens.map { it.id }
        assertTrue("home must be retained", "home" in screenIds)
        assertTrue("about must be retained via bottomNav", "about" in screenIds)
        assertFalse("orphan must be removed", "orphan" in screenIds)
    }

    @Test
    fun `v1_4 showcase and api_client templates compile cleanly`() {
        listOf("v14_showcase", "api_client").forEach { id ->
            val files = ProjectTemplates.byId(id).buildFiles("TestApp", "com.example.testapp")
            val snap = KodraCompilerPipeline.compile(files)
            assertTrue("Template $id failed: ${snap.diagnostics}", snap.success)
            assertTrue("Template $id generated empty Kotlin", snap.combinedKotlin.contains("class MainActivity"))
        }
    }

    @Test
    fun `phase1 ir serializer emits explicit irVersion compilerVersion and requiredPermissions`() {
        val offlineApp = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "OfflineApp", "package": "com.example.offline", "startScreen": "home" },
                  "screens": [
                    { "id": "home", "components": [{ "type": "text", "value": "Hello offline" }] }
                  ]
                }
            """.trimIndent()
        )
        val offlineSnap = KodraCompilerPipeline.compile(offlineApp)
        assertTrue(offlineSnap.success)
        val offlineIr = offlineSnap.optimizedIr!!
        assertTrue("Offline app should not request INTERNET", offlineIr.requiredPermissions.isEmpty())
        val offlineManifest = AndroidProjectGenerator.assembleGradleProject(offlineSnap, BuildType.DEBUG, "")["app/src/main/AndroidManifest.xml"]!!
        assertFalse("Offline manifest must omit INTERNET permission", offlineManifest.contains("android.permission.INTERNET"))
        val offlineJson = IrJsonSerializer.toJson(offlineIr)
        assertTrue(offlineJson.contains("\"irVersion\":\"1.4\""))
        assertTrue(offlineJson.contains("\"compilerVersion\":\"1.4\""))
        assertFalse(offlineJson.contains("\"requiredPermissions\""))

        val onlineApp = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "OnlineApp", "package": "com.example.online", "startScreen": "home" },
                  "state": { "resp": { "type": "string", "initial": "" } },
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "text", "value": "${'$'}{resp}" },
                        { "type": "button", "text": "Fetch", "action": { "type": "httpGet", "url": "https://example.com", "targetVar": "resp" } }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val onlineSnap = KodraCompilerPipeline.compile(onlineApp)
        assertTrue(onlineSnap.success)
        val onlineIr = onlineSnap.optimizedIr!!
        assertEquals(listOf("android.permission.INTERNET"), onlineIr.requiredPermissions)
        val onlineJson = IrJsonSerializer.toJson(onlineIr)
        assertTrue(onlineJson.contains("\"requiredPermissions\":[\"android.permission.INTERNET\"]"))
    }

    @Test
    fun `phase1 dead http branch drops INTERNET permission after optimization`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "DeadHttp", "package": "com.example.deadhttp", "startScreen": "home" },
                  "state": { "resp": { "type": "string", "initial": "" } },
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "text", "value": "${'$'}{resp}" },
                        {
                          "type": "button",
                          "text": "Run",
                          "action": {
                            "type": "if",
                            "condition": false,
                            "then": [{ "type": "httpGet", "url": "https://example.com", "targetVar": "resp" }]
                          }
                        }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files, optimize = true)
        assertTrue(snap.success)
        assertTrue("Raw IR should detect INTERNET", snap.rawIr!!.requiredPermissions.contains("android.permission.INTERNET"))
        assertTrue("Optimized IR should drop INTERNET after dead branch removal", snap.optimizedIr!!.requiredPermissions.isEmpty())
    }

    @Test
    fun `phase1 parser reads models enums and bottomNav from secondary kodra files`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "MultiFileV14", "package": "com.example.multifile", "startScreen": "home" },
                  "state": { "priority": { "type": "Priority", "initial": "HIGH" } }
                }
            """.trimIndent(),
            "logic/types.kodra" to """
                {
                  "enums": [{ "name": "Priority", "values": ["LOW", "HIGH"] }],
                  "models": [{ "name": "Note", "fields": [{ "name": "body", "type": "string" }] }],
                  "bottomNav": [
                    { "label": "Home", "screen": "home", "icon": "home" },
                    { "label": "Info", "screen": "info", "icon": "info" }
                  ]
                }
            """.trimIndent(),
            "screens/home.kodra" to """
                { "id": "home", "components": [{ "type": "text", "value": "${'$'}{priority}" }] }
            """.trimIndent(),
            "screens/info.kodra" to """
                { "id": "info", "components": [{ "type": "text", "value": "Info" }] }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        assertTrue("Expected multi-file compile success, got: ${snap.diagnostics}", snap.success)
        assertTrue(snap.combinedKotlin.contains("enum class Priority"))
        assertTrue(snap.combinedKotlin.contains("data class Note"))
        val multiIr = snap.optimizedIr!!
        assertEquals(2, multiIr.bottomNav.size)
        assertEquals(2, multiIr.screens.size)
    }

    @Test
    fun `phase1 release signing validator refuses missing credentials and never leaks secrets`() {
        val missing = com.kodra.ide.builder.ReleaseSigningValidator.resolveFromEnv(emptyMap())
        assertTrue("Expected failure when release env vars are missing", missing.isFailure)
        val msg = missing.exceptionOrNull()?.message.orEmpty()
        assertTrue(msg.contains("KODRA_RELEASE_KEYSTORE"))
        assertTrue(msg.contains("Refusing to sign a RELEASE build"))

        val fakeSecret = "super_secret_pw_9911"
        val badPath = com.kodra.ide.builder.ReleaseSigningValidator.resolveFromEnv(
            mapOf(
                "KODRA_RELEASE_KEYSTORE" to "/nonexistent/path/release.p12",
                "KODRA_RELEASE_STORE_PASSWORD" to fakeSecret,
                "KODRA_RELEASE_KEY_ALIAS" to "release",
                "KODRA_RELEASE_KEY_PASSWORD" to fakeSecret
            )
        )
        assertTrue(badPath.isFailure)
        assertFalse("Error message must never leak passwords", badPath.exceptionOrNull()?.message.orEmpty().contains(fakeSecret))
    }
}
