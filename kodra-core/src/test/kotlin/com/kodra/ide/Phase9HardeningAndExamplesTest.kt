package com.kodra.ide

import com.kodra.ide.builder.AndroidStdLibGenerator
import com.kodra.ide.builder.ios.IosSwiftUiGenerator
import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.ast.KodraExpr
import com.kodra.ide.compiler.ast.KodraType
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.ir.IrExpr
import com.kodra.ide.compiler.ir.IrInstruction
import com.kodra.ide.compiler.optimizer.IrOptimizer
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser
import com.kodra.ide.compiler.parser.StructuredJsonExprParser
import com.kodra.ide.core.PlatformCapability
import com.kodra.ide.devtools.KodraBuildReport
import com.kodra.ide.devtools.KodraSourceMapBuilder
import com.kodra.ide.devtools.KodraTestRunner
import com.kodra.ide.stdlib.KodraStdAsync
import com.kodra.ide.stdlib.KodraStdCollections
import com.kodra.ide.stdlib.KodraStdCrypto
import com.kodra.ide.stdlib.KodraStdFs
import com.kodra.ide.stdlib.KodraStdJson
import com.kodra.ide.stdlib.KodraStdLibCatalog
import com.kodra.ide.stdlib.KodraStdLogging
import com.kodra.ide.stdlib.KodraStdMath
import com.kodra.ide.stdlib.KodraStdNet
import com.kodra.ide.stdlib.KodraStdTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeoutException

class Phase9HardeningAndExamplesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun standardLibraryAll16ModulesAndRuntimeSecurityChecksWork() {
        assertEquals(16, KodraStdLibCatalog.modules.size)
        assertNotNull(KodraStdLibCatalog.find("std.crypto"))
        assertNotNull(KodraStdLibCatalog.find("std.database"))
        assertNotNull(KodraStdLibCatalog.find("std.http"))

        // Audited JDK crypto primitives
        val h1 = KodraStdCrypto.sha256Hex("kodra")
        assertEquals(64, h1.length)
        assertEquals(128, KodraStdCrypto.sha512Hex("kodra").length)
        val mac = KodraStdCrypto.hmacSha256Hex("key".toByteArray(), "payload".toByteArray())
        assertEquals(64, mac.length)
        assertTrue(KodraStdCrypto.constantTimeEquals(h1.toByteArray(), h1.toByteArray()))
        val rnd = KodraStdCrypto.randomBytes(16)
        assertEquals(16, rnd.size)
        val b64 = KodraStdCrypto.base64Encode(rnd)
        assertTrue(KodraStdCrypto.constantTimeEquals(rnd, KodraStdCrypto.base64Decode(b64)))

        // Math, collections, json, time, logging redaction
        assertEquals(10.0, KodraStdMath.clamp(25.0, 0.0, 10.0), 0.001)
        assertEquals(3.0, KodraStdMath.mean(listOf(2.0, 3.0, 4.0)), 0.001)
        assertEquals(listOf(listOf(1, 2), listOf(3)), KodraStdCollections.chunked(listOf(1, 2, 3), 2))
        assertTrue(KodraStdJson.isValid("""{"ok":true}"""))
        assertFalse(KodraStdJson.isValid("""{broken"""))
        assertTrue(KodraStdTime.nowIsoUtc().contains("T"))
        val redacted = KodraStdLogging.redact("token=secret123 authorization=BearerXYZ")
        assertFalse(redacted.contains("secret123"))
        assertTrue(redacted.contains("[REDACTED]"))

        // Root-confined std.fs blocks path traversal
        val fs = KodraStdFs(tempFolder.newFolder("sandbox_fs"))
        fs.writeText("notes/hello.txt", "world")
        assertEquals("world", fs.readText("notes/hello.txt"))
        assertTrue(fs.exists("notes/hello.txt"))
        var blocked = false
        try {
            fs.readText("../escape.txt")
        } catch (_: IllegalArgumentException) {
            blocked = true
        }
        assertTrue("Expected traversal path to be blocked", blocked)

        // URL allowlist
        assertTrue(KodraStdNet.isAllowedHttpUrl("https://packages.kodra.dev/api/v1/health"))
        assertFalse(KodraStdNet.isAllowedHttpUrl("file:///etc/passwd"))
        assertFalse(KodraStdNet.isAllowedHttpUrl("javascript:alert(1)"))

        // Timeout guard
        assertEquals(42, KodraStdAsync.withTimeout(1000L) { 42 })
        var timedOut = false
        try {
            KodraStdAsync.withTimeout(50L) {
                Thread.sleep(500L)
                99
            }
        } catch (_: TimeoutException) {
            timedOut = true
        }
        assertTrue("Expected timeout exception", timedOut)
    }

    @Test
    fun structuredJsonExpressionParserSupportsTypedAstAndLegacyStrings() {
        val diag = DiagnosticBag()
        val structured = JsonParser(
            "expr.json",
            """{"op":"if","condition":{"op":"gte","left":{"op":"var","name":"count"},"right":{"op":"const","value":10}},"then":{"op":"call","name":"clamp","args":[{"op":"var","name":"count"},0,100]},"else":{"op":"add","left":{"op":"var","name":"count"},"right":1}}""",
            diag
        ).parse() as JsonObject
        val expr = StructuredJsonExprParser.parse(structured)
        assertTrue("Expected Ternary AST node, got $expr", expr is KodraExpr.Ternary)
        val desc = expr!!.describe()
        assertTrue(desc.contains(">="))
        assertTrue(desc.contains("clamp"))

        // Legacy interpolation string remains backward compatible
        val legacyObj = JsonParser("legacy.json", """{"expr":"${'$'}{count} >= 10"}""", diag).parse() as JsonObject
        val legacyExpr = StructuredJsonExprParser.parse(legacyObj.get("expr")!!)
        assertTrue("Expected Binary AST node for legacy string, got $legacyExpr", legacyExpr is KodraExpr.Binary)
    }

    @Test
    fun localCseReusesPureExpressionsAndInvalidatesOnMutation() {
        val sumExpr = IrExpr.BinOp("+", IrExpr.LoadState("a", KodraType.INT), IrExpr.LoadState("b", KodraType.INT), KodraType.INT)
        val seq = listOf(
            IrInstruction.StoreState("x", sumExpr),
            IrInstruction.StoreState("y", sumExpr), // should reuse x
            IrInstruction.StoreState("a", IrExpr.ConstNumber(5.0, true)), // invalidates a+b
            IrInstruction.StoreState("z", sumExpr) // must recompute a+b
        )
        val (optimized, count) = IrOptimizer.applyLocalCse(seq)
        assertEquals(1, count)
        val storeY = optimized[1] as IrInstruction.StoreState
        val storeZ = optimized[3] as IrInstruction.StoreState
        assertTrue("Expected y to load cached x", storeY.value is IrExpr.LoadState && storeY.value.name == "x")
        assertTrue("Expected z to recompute BinOp after mutation of a", storeZ.value is IrExpr.BinOp)
    }

    @Test
    fun exampleAppsCompileExportAndPassRegressionAndPerformanceBudget() {
        // 1. Multi-screen Counter app (Android + iOS export + source map + report)
        val counterProject = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "name": "counter-app",
                  "version": "1.0.0",
                  "platforms": ["android", "ios"],
                  "app": { "name": "Counter", "package": "com.example.counter", "startScreen": "home" }
                }
            """.trimIndent(),
            "src/main/home.kod" to """
                state count: int = 0
                fn increment() { count += 1 }
                screen Home {
                    Column {
                        Heading("Counter")
                        Text("${'$'}{count}")
                        Button("+1") { increment() }
                    }
                }
                screen Details {
                    Column {
                        Text("Details view")
                    }
                }
                screen DeadUnused {
                    Column { Text("Unused") }
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(counterProject)
        assertTrue("Counter failed: ${snap.diagnostics}", snap.success)
        assertTrue("Expected compile under 2000ms, got ${snap.totalDurationMs}ms", snap.totalDurationMs < 2000L)
        val ir = snap.optimizedIr!!
        // Unreachable screens pruned by optimizer
        assertTrue(ir.screens.none { it.id == "deadunused" })

        val androidStdlib = AndroidStdLibGenerator.generate(ir)
        val iosFiles = IosSwiftUiGenerator.generateProject(ir)
        assertTrue(iosFiles.containsKey("Package.swift"))
        assertTrue(iosFiles.containsKey("project.yml"))
        assertTrue(androidStdlib.isNotEmpty() || ir.requiredCapabilities.isEmpty())

        val sm = KodraSourceMapBuilder.build(counterProject, snap)
        val report = KodraBuildReport.fromSnapshot(snap, sm)
        assertTrue(report.success)

        // 2. Calculator example with real executable .kod tests
        val calculatorProject = mapOf(
            "src/main/calc.kod" to """
                pub fn add(a: int, b: int): int { return a + b }
                pub fn sub(a: int, b: int): int { return a - b }
                pub fn mul(a: int, b: int): int { return a * b }
                pub fn safeDiv(a: int, b: int): int {
                    if (b == 0) { return 0 }
                    return a / b
                }
            """.trimIndent(),
            "tests/calc_test.kod" to """
                fn test_calculator_ops() {
                    assertEq(9, add(4, 5))
                    assertEq(6, sub(10, 4))
                    assertEq(42, mul(6, 7))
                    assertEq(5, safeDiv(10, 2))
                    assertEq(0, safeDiv(10, 0))
                }
            """.trimIndent()
        )
        val testRes = KodraTestRunner.runProjectTests(calculatorProject)
        assertTrue("Calculator tests failed: ${testRes.formatText()}", testRes.success)

        // 3. REST & SQLite capability least-privilege check (legacy JSON v1.0 compatibility)
        val legacyRestJson = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.0" },
                  "app": { "name": "RestApp", "package": "com.example.rest", "startScreen": "home" },
                  "state": { "status": { "type": "string", "initial": "idle" } },
                  "screens": [
                    {
                      "id": "home",
                      "title": "API Client",
                      "components": [
                        { "type": "text", "value": "Status: ${'$'}{status}" },
                        {
                          "type": "button",
                          "text": "Fetch",
                          "action": {
                            "type": "httpGet",
                            "url": "https://api.example.com/status",
                            "onSuccess": [{ "type": "setState", "name": "status", "value": "ok" }]
                          }
                        }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val legacySnap = KodraCompilerPipeline.compile(legacyRestJson)
        assertTrue("Legacy v1.0 JSON failed: ${legacySnap.diagnostics}", legacySnap.success)
        val legacyIr = legacySnap.optimizedIr!!
        assertTrue(
            "Expected NETWORKING capability for http action",
            PlatformCapability.NETWORKING in legacyIr.requiredCapabilities
        )
        assertTrue(
            "Expected least-privilege INTERNET permission",
            "android.permission.INTERNET" in legacyIr.requiredPermissions
        )
    }
}
