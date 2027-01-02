package com.kodra.ide

import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.DiagnosticSeverity
import com.kodra.ide.compiler.migration.KodraJsonToDslMigrator
import com.kodra.ide.core.KodraTomlManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeDslAndTomlTest {

    @Test
    fun `kodra toml parses app theme nav and serializes cleanly`() {
        val raw = KodraTomlManifest.serialize(
            name = "NovaBank",
            packageName = "com.example.novabank",
            startScreen = "home",
            entry = "src/main.kod",
            primaryColor = "#10B981",
            bottomNav = listOf(
                Triple("Home", "home", "home"),
                Triple("Transfer", "transfer", "send")
            ),
            minSdk = 26
        )
        val diag = DiagnosticBag()
        val parsed = KodraTomlManifest.parse("kodra.toml", raw, diag)
        assertNotNull(parsed)
        assertFalse(diag.all.joinToString { it.formatLine() }, diag.hasErrors)
        assertEquals("NovaBank", parsed!!.app.name)
        assertEquals("com.example.novabank", parsed.app.packageName)
        assertEquals(26, parsed.androidMinSdk)
        assertEquals("#10B981", parsed.theme.primaryColor)
        assertEquals(2, parsed.bottomNav.size)
        assertEquals("transfer", parsed.bottomNav[1].screenId)
    }

    @Test
    fun `pure native kod project with kodra toml compiles with zero json`() {
        val files = mapOf(
            "kodra.toml" to KodraTomlManifest.serialize(
                name = "PureKodApp",
                packageName = "com.example.purekod",
                startScreen = "home",
                entry = "src/main.kod"
            ),
            "src/models.kod" to """
                export enum AccountType {
                    SAVINGS,
                    CURRENT
                }
                export struct User {
                    name: String
                    email: String
                }
            """.trimIndent(),
            "src/main.kod" to """
                import app.models.User

                app PureKodApp {
                    start Home
                    navigation {
                        screen Home(label = "Home", icon = "home")
                        screen Transfer(label = "Transfer", icon = "send")
                    }
                }

                state accountType: String = "savings"

                fun accountLabel(kind: String): String {
                    return when kind {
                        "savings" -> "Savings Account"
                        "current" -> "Current Account"
                        else -> "Unknown"
                    }
                }

                screen Home {
                    state balance: Double = 250000.0
                    state username: String = "Francis"
                    computed bonus: Double = balance * 0.05

                    column(padding = 20, spacing = 16) {
                        heading(value = "Welcome, ${'$'}{username}")
                        card(padding = 16, spacing = 8) {
                            text(value = "Balance: $${'$'}{balance}", size = 24)
                            text(value = "Bonus: $${'$'}{bonus}")
                        }
                        button("Send Money", variant = "primary") {
                            navigate(Transfer)
                        }
                    }
                }

                screen Transfer {
                    state recipient: String = ""
                    column(padding = 20, spacing = 12) {
                        heading(value = "Transfer")
                        input(placeholder = "Recipient", binding = recipient)
                        button("Confirm", variant = "primary") {
                            toast("Transfer submitted")
                        }
                    }
                }
            """.trimIndent()
        )

        val snap = KodraCompilerPipeline.compile(files)
        val errors = snap.diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }.joinToString("\n") { it.formatLine() }
        assertEquals("Unexpected compiler errors:\n$errors", 0, snap.errorCount)
        assertNotNull(snap.program)
        assertEquals("PureKodApp", snap.program!!.app.name)
        assertEquals("home", snap.program!!.app.startScreen)
        assertEquals(2, snap.program!!.screens.size)
        assertEquals(2, snap.program!!.bottomNav.size)
        assertEquals(1, snap.program!!.models.size)
        assertEquals(1, snap.program!!.enums.size)
        assertTrue(snap.generatedKotlinFiles.isNotEmpty())
        val homeScreen = snap.program!!.screens.first { it.id == "home" }
        assertEquals(20, homeScreen.components.first().paddingDp)
        assertEquals(16, homeScreen.components.first().spacingDp)
    }

    @Test
    fun `standalone kod file without any manifest compiles cleanly`() {
        val files = mapOf(
            "src/main.kod" to """
                app MiniCalc {
                    start Calc
                }
                screen Calc {
                    state count: Int = 1
                    fun bump() {
                        count += 1
                    }
                    column(padding = 16, spacing = 8) {
                        heading(value = "Count: ${'$'}{count}")
                        button("+1") {
                            bump()
                        }
                    }
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        val errors = snap.diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }.joinToString("\n") { it.formatLine() }
        assertEquals("Unexpected errors:\n$errors", 0, snap.errorCount)
        assertEquals("MiniCalc", snap.program?.app?.name)
    }

    @Test
    fun `json to native dsl migrator emits compilable kod and toml`() {
        val legacy = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": {
                    "name": "Legacy Counter",
                    "package": "com.example.legacy",
                    "startScreen": "home"
                  },
                  "state": {
                    "count": { "type": "int", "initial": 0 }
                  },
                  "functions": [
                    {
                      "name": "inc",
                      "actions": [
                        { "type": "increment", "var": "count", "by": 1 }
                      ]
                    }
                  ],
                  "screens": [
                    {
                      "id": "home",
                      "title": "Home",
                      "components": [
                        { "type": "heading", "value": "Count: ${'$'}{count}" },
                        { "type": "button", "text": "Add", "action": { "type": "call", "function": "inc" } }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val migrated = KodraJsonToDslMigrator.migrate(legacy)
        assertTrue(migrated.diagnostics.all.joinToString { it.formatLine() }, migrated.succeeded)
        assertTrue(migrated.files.containsKey("kodra.toml"))
        assertTrue(migrated.files.containsKey("src/main.kod"))
        assertTrue(migrated.files.containsKey("src/logic.kod"))
        assertTrue(migrated.files.containsKey("src/screens/home.kod"))

        val recompiled = KodraCompilerPipeline.compile(migrated.files)
        val errors = recompiled.diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }.joinToString("\n") { it.formatLine() }
        assertEquals("Migrated native DSL failed to compile:\n$errors", 0, recompiled.errorCount)
        assertNotNull(recompiled.program)
        assertEquals(1, recompiled.program!!.screens.size)
        assertEquals(1, recompiled.program!!.functions.size)
    }

    @Test
    fun `reactive computed emits real kotlin getter and swift computed property`() {
        val files = mapOf(
            "kodra.toml" to KodraTomlManifest.serialize(
                name = "ComputedDemo",
                packageName = "com.example.computed",
                startScreen = "home",
                entry = "src/main.kod"
            ),
            "src/main.kod" to """
                app ComputedDemo { start Home }
                state price: Double = 25.0
                state qty: Int = 4
                computed total: Double = price * qty

                screen Home {
                    column(padding = 16, spacing = 8) {
                        heading(value = "Total: ${'$'}{total}")
                    }
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        val errors = snap.diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }.joinToString("\n") { it.formatLine() }
        assertEquals("Unexpected errors:\n$errors", 0, snap.errorCount)
        val ir = snap.optimizedIr ?: snap.rawIr
        assertNotNull(ir)
        assertTrue(ir!!.stateSlots.first { it.name == "total" }.isComputed)

        val appStateKt = snap.generatedKotlinFiles.entries.first { it.key.endsWith("AppState.kt") }.value
        assertTrue("Expected reactive Kotlin getter in AppState.kt:\n$appStateKt", appStateKt.contains("val total: Double get() ="))

        val iosFiles = com.kodra.ide.builder.ios.IosSwiftUiGenerator.generateProject(ir)
        val swiftStore = iosFiles.entries.first { it.key.endsWith("AppStateStore.swift") }.value
        assertTrue("Expected SwiftUI computed var in AppStateStore.swift:\n$swiftStore", swiftStore.contains("var total: Double {"))
        assertFalse("Computed property must not be @Published:\n$swiftStore", swiftStore.contains("@Published var total:"))
    }

    @Test
    fun `async fun and reusable component lower cleanly without KDR1093`() {
        val files = mapOf(
            "kodra.toml" to KodraTomlManifest.serialize(
                name = "RichIrDemo",
                packageName = "com.example.richir",
                startScreen = "home",
                entry = "src/main.kod"
            ),
            "src/main.kod" to """
                app RichIrDemo { start Home }
                state status: String = "idle"

                async fun syncData() {
                    status = "synced"
                }

                component InfoBanner(label: String) {
                    card(padding = 12, spacing = 6) {
                        text(value = label)
                    }
                }

                screen Home {
                    column(padding = 16, spacing = 8) {
                        InfoBanner(label = "Welcome")
                        button("Sync") {
                            syncData()
                        }
                    }
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        val errors = snap.diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }.joinToString("\n") { it.formatLine() }
        assertEquals("Unexpected errors:\n$errors", 0, snap.errorCount)
        assertTrue("Did not expect KDR1093 warning, got: ${snap.diagnostics.map { it.code }}", snap.diagnostics.none { it.code == "KDR1093" })

        val ir = snap.optimizedIr ?: snap.rawIr!!
        assertTrue(ir.functions.first { it.name == "syncData" }.isAsync)
        val appStateKt = snap.generatedKotlinFiles.entries.first { it.key.endsWith("AppState.kt") }.value
        assertTrue(appStateKt.contains("suspend fun syncData()"))
        assertTrue(appStateKt.contains("fun launchAsync("))

        val homeKt = snap.generatedKotlinFiles.entries.first { it.key.endsWith("HomeScreen.kt") }.value
        assertTrue("Expected expanded component card text in HomeScreen.kt:\n$homeKt", homeKt.contains("Welcome"))
        assertTrue("Expected launchAsync call in HomeScreen.kt:\n$homeKt", homeKt.contains("vm.launchAsync { vm.syncData() }"))

        val iosFiles = com.kodra.ide.builder.ios.IosSwiftUiGenerator.generateProject(ir)
        val swiftStore = iosFiles.entries.first { it.key.endsWith("AppStateStore.swift") }.value
        assertTrue(swiftStore.contains("func syncData() async"))
        val swiftHome = iosFiles.entries.first { it.key.endsWith("HomeView.swift") }.value
        assertTrue(swiftHome.contains("Task { await store.syncData() }"))
    }

    @Test
    fun `2d and 3d canvas widgets generate real Compose and SwiftUI Canvas code`() {
        val files = mapOf(
            "kodra.toml" to KodraTomlManifest.serialize(
                name = "CanvasArcade",
                packageName = "com.example.canvasarcade",
                startScreen = "arena",
                entry = "src/main.kod"
            ),
            "src/main.kod" to """
                app CanvasArcade { start Arena }
                state playerX: Int = 50
                state score: Int = 100
                state combo: Int = 2
                state fuel: Double = 80.0
                state yawDeg: Double = 35.0
                state pitchDeg: Double = 22.0
                state zoom: Double = 1.4
                state fov: Double = 60.0
                state lightIntensity: Double = 85.0

                screen Arena {
                    column(padding = 16, spacing = 12) {
                        canvas(id = "game2d_canvas", height = 220)
                        canvas(id = "scene3d_canvas", height = 240)
                    }
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        val errors = snap.diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }.joinToString("\n") { it.formatLine() }
        assertEquals("Unexpected errors:\n$errors", 0, snap.errorCount)
        val arenaKt = snap.generatedKotlinFiles.entries.first { it.key.endsWith("ArenaScreen.kt") }.value
        assertTrue(arenaKt.contains("import androidx.compose.foundation.Canvas"))
        assertTrue(arenaKt.contains("drawPath(ship"))
        assertTrue(arenaKt.contains("cos(yaw)"))

        val ir = snap.optimizedIr ?: snap.rawIr!!
        val iosFiles = com.kodra.ide.builder.ios.IosSwiftUiGenerator.generateProject(ir)
        val swiftArena = iosFiles.entries.first { it.key.endsWith("ArenaView.swift") }.value
        assertTrue(swiftArena.contains("Canvas { context, size in"))
        assertTrue(swiftArena.contains("cos(yaw)"))
    }
}
