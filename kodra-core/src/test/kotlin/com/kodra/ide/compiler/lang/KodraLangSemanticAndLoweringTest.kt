package com.kodra.ide.compiler.lang

import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KodraLangSemanticAndLoweringTest {

    @Test
    fun `compiles pure text-based kod multi-file app end-to-end into IR and Kotlin`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "KodLangDemo", "package": "com.example.kodlang", "startScreen": "home" }
                }
            """.trimIndent(),
            "src/main/models.kod" to """
                export struct Profile {
                    name: string
                    age: int
                }
                export enum ThemeMode {
                    LIGHT,
                    DARK
                }
            """.trimIndent(),
            "src/main/home.kod" to """
                import { Profile, ThemeMode } from "./models"
                state count: int = 0
                state greeting: string = "Hello Kodra"
                fn bumpCount() {
                    count += 1
                    toast("Count is now updated")
                }
                screen Home {
                    Column {
                        Heading(greeting)
                        Text("Count value")
                        Button("Increment") {
                            bumpCount()
                        }
                    }
                }
                platform android {
                    fn platformLabel(): string -> "Android"
                }
                platform ios {
                    fn iosOnlyHelper(): string -> "iOS"
                }
            """.trimIndent()
        )

        val snap = KodraCompilerPipeline.compile(files)
        assertTrue("Expected clean compile, got diagnostics: ${snap.diagnostics}", snap.success)
        assertEquals(1, snap.program?.models?.size)
        assertEquals(1, snap.program?.enums?.size)
        assertEquals(2, snap.program?.state?.size)
        assertEquals(1, snap.program?.screens?.size)
        assertTrue(snap.program?.functions?.any { it.name == "platformLabel" } == true)
        assertFalse("iOS-only block must not leak into Android lowering", snap.program?.functions?.any { it.name == "iosOnlyHelper" } == true)
        assertTrue(snap.optimizedIr != null)
        assertTrue(snap.generatedKotlinFiles.isNotEmpty())
        assertTrue(snap.combinedKotlin.contains("enum class ThemeMode"))
        assertTrue(snap.combinedKotlin.contains("data class Profile"))
    }

    @Test
    fun `enforces export visibility across kod files`() {
        val bag = DiagnosticBag()
        val lib = KodraLangParser.parse(
            "src/main/lib.kod",
            """
                fn secret(): int -> 7
                export fn publicFn(): int -> 1
            """.trimIndent(),
            bag
        )
        val app = KodraLangParser.parse(
            "src/main/app.kod",
            """
                import { secret, publicFn } from "./lib"
                fn run(): int -> publicFn()
            """.trimIndent(),
            bag
        )
        KodraLangSemanticAnalyzer.analyze(listOf(lib, app), bag)
        assertTrue("Expected KDR2203 for private import: ${bag.errors}", bag.errors.any { it.code == "KDR2203" && it.message.contains("secret") })
        assertFalse(bag.errors.any { it.code == "KDR2203" && it.message.contains("publicFn") })
    }

    @Test
    fun `validates interface contracts and inheritance`() {
        val bag = DiagnosticBag()
        val file = KodraLangParser.parse(
            "src/main/oop.kod",
            """
                interface Greeter {
                    fn greet(name: string): string
                }
                struct BadGreeter implements Greeter {
                    id: string
                }
                class Child extends MissingBase {
                    x: int
                }
                class BadExt extends BadGreeter {
                    y: int
                }
            """.trimIndent(),
            bag
        )
        KodraLangSemanticAnalyzer.analyze(listOf(file), bag)
        val codes = bag.errors.map { it.code }.toSet()
        assertTrue("Expected KDR2206 (missing interface method): $codes", "KDR2206" in codes)
        assertTrue("Expected KDR2204 (unknown superclass): $codes", "KDR2204" in codes)
        assertTrue("Expected KDR2205 (extending non-class): $codes", "KDR2205" in codes)
    }

    @Test
    fun `reports immutability null-safety type mismatch return await and undefined identifier errors`() {
        val bag = DiagnosticBag()
        val file = KodraLangParser.parse(
            "src/main/checks.kod",
            """
                fn syncTest(): int {
                    let x: int = "wrong"
                    x = 2
                    let y: string = null
                    let z = await fetchThing()
                    let w = missingVar
                    return "notInt"
                }
                fn fetchThing(): string -> "ok"
            """.trimIndent(),
            bag
        )
        KodraLangSemanticAnalyzer.analyze(listOf(file), bag)
        val codes = bag.errors.map { it.code }.toSet()
        assertTrue("Expected KDR3203 (type mismatch): $codes", "KDR3203" in codes)
        assertTrue("Expected KDR3201 (let reassignment): $codes", "KDR3201" in codes)
        assertTrue("Expected KDR3202 (null safety): $codes", "KDR3202" in codes)
        assertTrue("Expected KDR3205 (await outside async): $codes", "KDR3205" in codes)
        assertTrue("Expected KDR3206 (undefined identifier): $codes", "KDR3206" in codes)
        assertTrue("Expected KDR3204 or KDR3203 (return mismatch): $codes", "KDR3203" in codes || "KDR3204" in codes)
    }

    @Test
    fun `warns on non-exhaustive enum match and unsupported IR constructs`() {
        val bag = DiagnosticBag()
        val file = KodraLangParser.parse(
            "src/main/match.kod",
            """
                enum Status {
                    IDLE,
                    LOADING,
                    DONE
                }
                interface Runner {
                    fn run(): void
                }
                fn label(s: Status): string {
                    return match (s) {
                        Status.IDLE => "idle",
                        Status.LOADING => "loading"
                    }
                }
                async fn loadData(): void {
                    toast("hi")
                }
            """.trimIndent(),
            bag
        )
        KodraLangSemanticAnalyzer.analyze(listOf(file), bag)
        KodraLangLowering.lower(listOf(file), bag)
        val warnCodes = bag.warnings.map { it.code }.toSet()
        assertTrue("Expected KDR3207 (non-exhaustive match): $warnCodes", "KDR3207" in warnCodes)
        assertTrue("Expected KDR1093 (unsupported IR lowering notice): $warnCodes", "KDR1093" in warnCodes)
    }

    @Test
    fun `targetPlatform ios selects ios platform block instead of android`() {
        val bag = DiagnosticBag()
        val file = KodraLangParser.parse(
            "src/main/plat.kod",
            """
                platform android {
                    fn androidFn(): void { toast("a") }
                }
                platform ios {
                    fn iosFn(): void { toast("i") }
                }
            """.trimIndent(),
            bag
        )
        val loweredIos = KodraLangLowering.lower(listOf(file), bag, targetPlatform = "ios")
        assertTrue(loweredIos.functions.any { it.name == "iosFn" })
        assertFalse(loweredIos.functions.any { it.name == "androidFn" })
    }
}
