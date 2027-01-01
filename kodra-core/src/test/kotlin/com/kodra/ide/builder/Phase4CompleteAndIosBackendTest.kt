package com.kodra.ide.builder

import com.kodra.ide.builder.ios.IosHostToolchainDetector
import com.kodra.ide.builder.ios.IosStdLibGenerator
import com.kodra.ide.builder.ios.IosSwiftUiGenerator
import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.core.IosProjectConfig
import com.kodra.ide.core.NativeExtensionParser
import com.kodra.ide.core.PlatformCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4CompleteAndIosBackendTest {

    @Test
    fun nativeCallCompilesEndToEndFromJsonThroughIrAndKotlinCodegen() {
        val extManifest = """
            {
              "name": "biometrics",
              "version": "1.0.0",
              "platform": "android",
              "entryClass": "com.example.bio.BioHelper",
              "methods": [
                {
                  "name": "authenticate",
                  "params": [{ "name": "prompt", "type": "string" }],
                  "returns": "boolean",
                  "static": true
                }
              ]
            }
        """.trimIndent()

        val mainJson = """
            {
              "app": { "name": "BioDemo", "package": "com.example.biodemo", "startScreen": "home" },
              "state": [
                { "name": "status", "type": "string", "initial": "locked" }
              ],
              "screens": [
                {
                  "id": "home",
                  "title": "Bio",
                  "components": [
                    {
                      "type": "button",
                      "text": "Unlock",
                      "action": {
                        "type": "nativeCall",
                        "extension": "biometrics",
                        "method": "authenticate",
                        "args": ["Unlock vault"],
                        "targetVar": "status",
                        "onSuccess": [{ "type": "toast", "message": "Unlocked" }],
                        "onError": [{ "type": "log", "level": "error", "message": "${'$'}error" }]
                      }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val snap = KodraCompilerPipeline.compile(
            mapOf(
                "main.kodra" to mainJson,
                "extensions/biometrics.kbind" to extManifest
            )
        )
        assertTrue("Expected clean compile, got: ${snap.diagnostics.map { it.formatLine() }}", snap.success)
        assertNotNull(snap.optimizedIr)
        assertTrue(snap.optimizedIrDump.contains("native.call @biometrics.authenticate"))

        val irJson = IrJsonSerializer.toJson(snap.optimizedIr!!)
        assertTrue(irJson.contains("\"op\":\"native_call\""))
        assertTrue(irJson.contains("\"extension\":\"biometrics\""))
        assertTrue(snap.combinedKotlin.contains("nativeext.BiometricsBridge(context).authenticate(\"Unlock vault\")"))
    }

    @Test
    fun nativeCallReportsUndeclaredExtensionOrWrongArityInPipeline() {
        val mainJson = """
            {
              "app": { "name": "BadBio", "package": "com.example.badbio", "startScreen": "home" },
              "state": [],
              "screens": [
                {
                  "id": "home",
                  "title": "Home",
                  "components": [
                    {
                      "type": "button",
                      "text": "Call",
                      "action": {
                        "type": "nativeCall",
                        "extension": "missingExt",
                        "method": "ping",
                        "args": []
                      }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val snap = KodraCompilerPipeline.compile(mapOf("main.kodra" to mainJson))
        assertFalse(snap.success)
        val codes = snap.diagnostics.map { it.code }.toSet()
        assertTrue("Expected KDR1413 in $codes", "KDR1413" in codes)

        val withExt = KodraCompilerPipeline.compile(
            mapOf(
                "main.kodra" to mainJson.replace("missingExt", "biometrics"),
                "extensions/biometrics.kbind" to """
                    {
                      "name": "biometrics",
                      "version": "1.0.0",
                      "platform": "android",
                      "entryClass": "com.example.bio.BioHelper",
                      "methods": [
                        { "name": "ping", "params": [{ "name": "id", "type": "int" }], "returns": "void" }
                      ]
                    }
                """.trimIndent()
            )
        )
        assertFalse(withExt.success)
        assertTrue("Expected KDR1414 in ${withExt.diagnostics.map { it.code }}", withExt.diagnostics.any { it.code == "KDR1414" })
    }

    @Test
    fun nativeCallLowersFromTextKodSyntax() {
        val manifest = """
            {
              "kodra": { "version": "1.4" },
              "app": { "name": "KodBio", "package": "com.example.kodbio", "startScreen": "home" }
            }
        """.trimIndent()
        val kod = """
            state status: string = "idle"

            screen Home {
                Column {
                    Button("Run") {
                        nativeCall("biometrics", "authenticate", "Verify")
                    }
                }
            }
        """.trimIndent()

        val ext = """
            {
              "name": "biometrics",
              "version": "1.0.0",
              "platform": "android",
              "entryClass": "com.example.bio.BioHelper",
              "methods": [
                { "name": "authenticate", "params": [{ "name": "prompt", "type": "string" }], "returns": "boolean", "static": true }
              ]
            }
        """.trimIndent()

        val snap = KodraCompilerPipeline.compile(
            mapOf(
                "kodra.json" to manifest,
                "src/main/app.kod" to kod,
                "extensions/biometrics.kbind" to ext
            )
        )
        assertTrue("Expected clean .kod compile, got: ${snap.diagnostics.map { it.formatLine() }}", snap.success)
        assertTrue(snap.optimizedIrDump.contains("native.call @biometrics.authenticate"))
        assertTrue(snap.combinedKotlin.contains("BiometricsBridge(context).authenticate(\"Verify\")"))
    }

    @Test
    fun iosSwiftUiGeneratorEmitsNativeProjectInfoPlistEntitlementsAndBridges() {
        val baseIr = IrApp(
            name = "Field Guide",
            packageName = "com.example.fieldguide",
            versionName = "1.2.0",
            versionCode = 5,
            minSdk = 24,
            startScreen = "home",
            primaryColor = "#2563EB",
            secondaryColor = "#10B981",
            backgroundColor = "#0F172A",
            surfaceColor = "#1E293B",
            darkMode = true,
            stateSlots = emptyList(),
            functions = emptyList(),
            screens = emptyList(),
            requiredCapabilities = listOf(PlatformCapability.CAMERA, PlatformCapability.BACKGROUND_WORK)
        )
        val diag = DiagnosticBag()
        val iosExt = NativeExtensionParser.parse(
            "extensions/haptic_pro.kbind",
            """
                {
                  "name": "hapticPro",
                  "version": "1.0.0",
                  "platform": "ios",
                  "entryClass": "HapticProKit",
                  "capabilities": ["haptics"],
                  "methods": [
                    { "name": "pulse", "params": [{ "name": "strength", "type": "double" }], "returns": "void", "static": true, "throws": false }
                  ]
                }
            """.trimIndent(),
            diag
        )!!
        assertFalse(diag.hasErrors)

        val files = IosSwiftUiGenerator.generateProject(
            ir = baseIr,
            iosConfig = IosProjectConfig(
                bundleId = "com.example.fieldguide",
                displayName = "Field & Guide",
                deploymentTarget = "17.0",
                version = "1.2.0",
                buildNumber = 5,
                deviceFamilies = setOf("iphone", "ipad")
            ),
            extensions = listOf(iosExt)
        )

        assertTrue("Package.swift" in files)
        assertTrue("project.yml" in files)
        assertTrue("Sources/App/ContentView.swift" in files)
        assertTrue("Sources/App/AppStateStore.swift" in files)
        assertTrue("Sources/App/Resources/Info.plist" in files)
        assertTrue("Sources/App/Resources/FieldGuide.entitlements" in files)
        assertTrue("Sources/App/StdLib/KodraCamera.swift" in files)
        assertTrue("Sources/App/StdLib/KodraBackgroundTasks.swift" in files)
        assertTrue("Sources/App/NativeExtensions/HapticProBridge.swift" in files)
        assertFalse("Should not emit unrelated bluetooth stdlib", "Sources/App/StdLib/KodraBluetooth.swift" in files)

        val plist = files.getValue("Sources/App/Resources/Info.plist")
        assertTrue(plist.contains("Field &amp; Guide"))
        assertTrue(plist.contains("NSCameraUsageDescription"))

        val bridge = files.getValue("Sources/App/NativeExtensions/HapticProBridge.swift")
        assertTrue(bridge.contains("public func pulse(_ strength: Double)"))
        assertTrue(bridge.contains("HapticProKit.pulse(strength)"))
        assertEquals(11, IosStdLibGenerator.CATALOG.size)
    }

    @Test
    fun iosHostToolchainDetectorReportsHonestlyOnNonMacHosts() {
        val linux = IosHostToolchainDetector.detect(osNameOverride = "Linux", probeXcode = false)
        assertFalse(linux.isMacOs)
        assertTrue(linux.canGenerateXcodeProject)
        assertFalse(linux.canCompileAndSignIpa)
        assertTrue(linux.summary.contains("macOS"))

        val windows = IosHostToolchainDetector.detect(osNameOverride = "Windows 11", probeXcode = false)
        assertFalse(windows.isMacOs)
        assertFalse(windows.canCompileAndSignIpa)
    }

    @Test
    fun androidResourceValidatorAcceptsCleanAndRejectsMalformedResources() {
        val cleanDiag = DiagnosticBag()
        val ok = AndroidResourceValidator.validate(
            mapOf(
                "res/values/strings.xml" to "<resources><string name=\"app_name\">A &amp; B</string></resources>",
                "res/values/colors.xml" to "<resources><color name=\"brand_blue\">#2563EB</color></resources>"
            ),
            cleanDiag
        )
        assertTrue(ok)
        assertFalse(cleanDiag.hasErrors)

        val badDiag = DiagnosticBag()
        val bad = AndroidResourceValidator.validate(
            mapOf(
                "res/values/Bad-File.xml" to "<resources><string name=\"bad-name\">A & B</string><color name=\"c\">not-a-color</color></resources",
            ),
            badDiag
        )
        assertFalse(bad)
        val codes = badDiag.errors.map { it.code }.toSet()
        assertTrue("Expected KDR1501 in $codes", "KDR1501" in codes)
        assertTrue("Expected KDR1502 in $codes", "KDR1502" in codes)
        assertTrue("Expected KDR1503 in $codes", "KDR1503" in codes)
        assertTrue("Expected KDR1504 in $codes", "KDR1504" in codes)
        assertTrue("Expected KDR1505 in $codes", "KDR1505" in codes)
    }
}
