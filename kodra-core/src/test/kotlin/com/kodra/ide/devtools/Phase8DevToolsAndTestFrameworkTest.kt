package com.kodra.ide.devtools

import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase8DevToolsAndTestFrameworkTest {

    @Test
    fun testRunnerExecutesPassingTestsWithCrossFileHelpersAndControlFlow() {
        val files = mapOf(
            "src/main/math.kod" to """
                pub fn add(a: Int, b: Int): Int {
                    return a + b
                }

                pub fn clamp(x: Int, lo: Int, hi: Int): Int {
                    if (x < lo) {
                        return lo
                    }
                    if (x > hi) {
                        return hi
                    }
                    return x
                }
            """.trimIndent(),
            "tests/math_test.kod" to """
                fn test_add_and_clamp() {
                    assertEq(7, add(3, 4))
                    assertEq(10, clamp(25, 0, 10))
                    assertEq(0, clamp(-5, 0, 10))
                    assertTrue(add(2, 2) == 4)
                    assertFalse(add(2, 2) == 5)
                }

                fn test_loops_arrays_and_strings() {
                    var sum = 0
                    for (i in 1..5) {
                        sum += i
                    }
                    assertEq(15, sum)
                    let items = [10, 20, 30]
                    push(items, 40)
                    assertEq(4, len(items))
                    assertEq(40, items[3])
                    let label = "sum=${'$'}{sum}"
                    assertEq("sum=15", label)
                }

                fn test_try_catch_and_match() {
                    var caught = ""
                    try {
                        throw "boom"
                    } catch (e) {
                        caught = e
                    }
                    assertEq("boom", caught)
                    let grade = match 2 {
                        1 => "one",
                        2 => "two",
                        _ => "other"
                    }
                    assertEq("two", grade)
                }
            """.trimIndent()
        )

        val result = KodraTestRunner.runProjectTests(files)
        assertTrue("Expected tests to pass:\n${result.formatText()}", result.success)
        assertEquals(3, result.total)
        assertEquals(3, result.passed)
        assertEquals(0, result.failed)

        val diag = DiagnosticBag()
        val parsed = JsonParser("test-report.json", result.toJson(), diag).parse() as? JsonObject
        assertNotNull(parsed)
        assertEquals(true, parsed?.boolean("success"))
    }

    @Test
    fun testRunnerReportsExactFailureSpanAndGuardsInfiniteLoops() {
        val files = mapOf(
            "tests/fail_test.kod" to """
                fn test_wrong_sum() {
                    assertEq(10, 2 + 2, "math check")
                }

                fn test_runaway_loop() {
                    var i = 0
                    while (true) {
                        i += 1
                    }
                }
            """.trimIndent()
        )
        val result = KodraTestRunner.runProjectTests(files)
        assertFalse(result.success)
        assertEquals(2, result.failed)

        val wrong = result.cases.first { it.name == "test_wrong_sum" }
        assertTrue(wrong.failureMessage.orEmpty().contains("math check"))
        assertEquals("tests/fail_test.kod", wrong.failureSpan?.file)
        assertEquals(2, wrong.failureSpan?.line)

        val loop = result.cases.first { it.name == "test_runaway_loop" }
        assertTrue(loop.failureMessage.orEmpty().contains("step limit"))
    }

    @Test
    fun sourceMapRoundTripsAndSymbolicatesGeneratedTrace() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "name": "demo-app",
                  "version": "1.0.0",
                  "app": { "name": "Demo", "package": "com.example.demo", "startScreen": "home" },
                  "platforms": ["android"]
                }
            """.trimIndent(),
            "src/main/home.kod" to """
                state count: int = 0
                screen Home {
                    Column {
                        Text("Hello")
                    }
                }
            """.trimIndent()
        )

        val snap = KodraCompilerPipeline.compile(files)
        assertTrue("Expected compile success: ${snap.diagnostics}", snap.success)
        val sm = KodraSourceMapBuilder.build(files, snap)
        assertTrue("Expected at least one source map entry", sm.entries.isNotEmpty())

        val json = sm.toJson()
        val roundTrip = KodraSourceMap.fromJson(json)
        assertNotNull(roundTrip)
        assertEquals(sm.entries.size, roundTrip!!.entries.size)

        val first = sm.entries.first()
        val trace = "at ${first.generatedFile}:${first.generatedLine}"
        val symbolicated = roundTrip.symbolicateTrace(trace)
        assertTrue("Expected symbolicated trace to include source file: $symbolicated", symbolicated.contains(first.sourceFile))
    }

    @Test
    fun buildReportProducesAccurateMetricsAndJson() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "name": "report-demo",
                  "version": "1.0.0",
                  "app": { "name": "Report Demo", "package": "com.example.report", "startScreen": "home" },
                  "platforms": ["android", "ios"]
                }
            """.trimIndent(),
            "src/main/home.kod" to """
                state title: string = "Hi"
                screen Home {
                    Column {
                        Text("Hello")
                    }
                }
            """.trimIndent()
        )

        val snap = KodraCompilerPipeline.compile(files)
        val sm = KodraSourceMapBuilder.build(files, snap)
        val report = KodraBuildReport.fromSnapshot(snap, sm)

        assertTrue("Expected build report success: ${snap.diagnostics}", report.success)
        assertTrue(report.generatedFileCount > 0)
        assertTrue(report.generatedTotalBytes > 0)
        assertTrue(report.timings.isNotEmpty())
        assertTrue(report.formatText().contains("Kodra Build & Profile Report (SUCCESS)"))

        val diag = DiagnosticBag()
        val obj = JsonParser("report.json", report.toJson(), diag).parse() as? JsonObject
        assertNotNull(obj)
        assertEquals(true, obj?.boolean("success"))
    }
}
