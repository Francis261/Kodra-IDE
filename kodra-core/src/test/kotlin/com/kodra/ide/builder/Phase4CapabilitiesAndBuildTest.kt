package com.kodra.ide.builder

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.ir.IrBuilder
import com.kodra.ide.compiler.optimizer.IrOptimizer
import com.kodra.ide.compiler.parser.KodraParser
import com.kodra.ide.core.PlatformCapability
import com.kodra.ide.core.PlatformCapabilityMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4CapabilitiesAndBuildTest {

    @Test
    fun mapsPlatformNeutralCapabilitiesToAndroidPermissionsAndIosMetadata() {
        val caps = listOf(
            PlatformCapability.NETWORKING,
            PlatformCapability.CAMERA,
            PlatformCapability.MEDIA_PICKER,
            PlatformCapability.LOCATION,
            PlatformCapability.KEYCHAIN
        )

        val androidPerms = PlatformCapabilityMapper.androidPermissionsFor(caps)
        assertEquals(
            listOf(
                "android.permission.ACCESS_COARSE_LOCATION",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.CAMERA",
                "android.permission.INTERNET"
            ),
            androidPerms
        )
        assertTrue(PlatformCapabilityMapper.findProhibitedCreatorProgramPermissions(androidPerms).isEmpty())

        val iosMeta = PlatformCapabilityMapper.iosMetadataFor(caps)
        assertTrue(iosMeta.infoPlistKeys.containsKey("NSCameraUsageDescription"))
        assertTrue(iosMeta.infoPlistKeys.containsKey("NSLocationWhenInUseUsageDescription"))
        assertTrue(iosMeta.infoPlistKeys.containsKey("NSPhotoLibraryUsageDescription"))
        assertTrue(iosMeta.frameworks.contains("AVFoundation"))
        assertTrue(iosMeta.frameworks.contains("CoreLocation"))
        assertTrue(iosMeta.frameworks.contains("Security"))
    }

    @Test
    fun flagsProhibitedCreatorProgramPermissions() {
        val flagged = PlatformCapabilityMapper.findProhibitedCreatorProgramPermissions(
            listOf(
                "android.permission.INTERNET",
                "android.permission.READ_SMS",
                "android.permission.BIND_ACCESSIBILITY_SERVICE"
            )
        )
        assertEquals(
            listOf(
                "android.permission.BIND_ACCESSIBILITY_SERVICE",
                "android.permission.READ_SMS"
            ),
            flagged
        )
    }

    @Test
    fun irAndOptimizerDeriveAndSerializePlatformNeutralCapabilities() {
        val project = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.0" },
                  "app": { "name": "CapApp", "package": "com.example.capapp" },
                  "state": {
                    "note": { "type": "string", "initial": "hi", "persist": true },
                    "picked": { "type": "string", "initial": "" }
                  },
                  "screens": [
                    {
                      "id": "home",
                      "title": "Home",
                      "components": [
                        {
                          "type": "button",
                          "text": "Pick",
                          "action": { "type": "pickMedia", "targetVar": "picked", "mediaType": "image" }
                        },
                        {
                          "type": "button",
                          "text": "Copy",
                          "action": { "type": "clipboardCopy", "value": "hello" }
                        },
                        {
                          "type": "button",
                          "text": "Dead Fetch",
                          "action": {
                            "type": "if",
                            "condition": false,
                            "then": [ { "type": "httpGet", "url": "https://example.com/api" } ]
                          }
                        }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val diag = DiagnosticBag()
        val program = KodraParser.parseProject(project, diag)
        assertNotNull(program)
        assertFalse("Unexpected errors: ${diag.all}", diag.hasErrors)

        val rawIr = IrBuilder.build(program!!)
        assertTrue(PlatformCapability.NETWORKING in rawIr.requiredCapabilities)
        assertTrue(PlatformCapability.MEDIA_PICKER in rawIr.requiredCapabilities)
        assertTrue(PlatformCapability.CLIPBOARD in rawIr.requiredCapabilities)
        assertTrue(PlatformCapability.STORAGE in rawIr.requiredCapabilities)
        assertTrue(PlatformCapability.UI in rawIr.requiredCapabilities)

        val optIr = IrOptimizer.optimize(rawIr).ir
        assertFalse("Dead branch HTTP should be pruned from capabilities", PlatformCapability.NETWORKING in optIr.requiredCapabilities)
        assertTrue("Optimized offline app should require zero Android permissions", optIr.requiredPermissions.isEmpty())
        assertTrue(PlatformCapability.MEDIA_PICKER in optIr.requiredCapabilities)
        assertTrue(PlatformCapability.CLIPBOARD in optIr.requiredCapabilities)

        val json = IrJsonSerializer.toJson(optIr)
        assertTrue(json.contains("\"requiredCapabilities\":["))
        assertTrue(json.contains("\"media_picker\""))
        assertTrue(json.contains("\"clipboard\""))
    }

    @Test
    fun generatesValidAdaptiveIconsAndAndroid12SplashWithSafeColorFallback() {
        val project = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.0" },
                  "app": { "name": "Pulse & Go", "package": "com.example.pulse" },
                  "theme": {
                    "primary": "not-a-color",
                    "secondary": "#10b981",
                    "background": "#0f172a",
                    "surface": "#1e293b"
                  },
                  "screens": [
                    { "id": "home", "title": "Home", "components": [ { "type": "text", "value": "Hi" } ] }
                  ]
                }
            """.trimIndent()
        )
        val diag = DiagnosticBag()
        val ir = IrBuilder.build(KodraParser.parseProject(project, diag)!!)
        val assets = AndroidIconAndSplashGenerator.generate(ir, styleName = "Theme.KodraApp")

        assertTrue(assets.containsKey("res/mipmap-anydpi-v26/ic_launcher.xml"))
        assertTrue(assets.containsKey("res/mipmap-anydpi-v26/ic_launcher_round.xml"))
        assertTrue(assets.containsKey("res/drawable/ic_launcher_background.xml"))
        assertTrue(assets.containsKey("res/drawable/ic_launcher_foreground.xml"))
        assertTrue(assets.containsKey("res/drawable/ic_launcher_monochrome.xml"))
        assertTrue(assets.containsKey("res/values-v31/styles.xml"))

        val fg = assets.getValue("res/drawable/ic_launcher_foreground.xml")
        assertTrue("Malformed primary color should fall back cleanly", fg.contains("#22D3EE"))
        assertTrue("Valid secondary color should be uppercased", fg.contains("#10B981"))
        assertTrue("XML special chars in app name must be escaped", fg.contains("Pulse &amp; Go"))

        val adaptive = assets.getValue("res/mipmap-anydpi-v26/ic_launcher.xml")
        assertTrue(adaptive.contains("<monochrome android:drawable=\"@drawable/ic_launcher_monochrome\" />"))

        val v31 = assets.getValue("res/values-v31/styles.xml")
        assertTrue(v31.contains("name=\"Theme.KodraApp\""))
        assertTrue(v31.contains("android:windowSplashScreenBackground"))
    }

    @Test
    fun androidBuildCacheFingerprintsDeterministicallyAndValidatesReuse() {
        val project = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.0" },
                  "app": { "name": "CacheApp", "package": "com.example.cache" },
                  "screens": [
                    { "id": "home", "title": "Home", "components": [ { "type": "text", "value": "v1" } ] }
                  ]
                }
            """.trimIndent()
        )
        val diag = DiagnosticBag()
        val ir = IrBuilder.build(KodraParser.parseProject(project, diag)!!)
        val irJson = IrJsonSerializer.toJson(ir)
        val res = AndroidIconAndSplashGenerator.generate(ir)

        val fp1 = AndroidBuildCache.computeFingerprint(ir, "DEBUG", 35, irJson, res)
        val fp2 = AndroidBuildCache.computeFingerprint(ir, "DEBUG", 35, irJson, res)
        val fpRelease = AndroidBuildCache.computeFingerprint(ir, "RELEASE", 35, irJson, res)
        val fpChangedIr = AndroidBuildCache.computeFingerprint(ir, "DEBUG", 35, irJson.replace("v1", "v2"), res)

        assertEquals(fp1, fp2)
        assertNotEquals(fp1, fpRelease)
        assertNotEquals(fp1, fpChangedIr)

        val state = AndroidBuildCacheState(
            fingerprint = fp1,
            outputPath = "/tmp/cacheapp_debug.apk",
            outputSha256 = "deadbeef",
            outputSizeBytes = 1024L,
            builtAtMs = 123456L
        )
        val roundTrip = AndroidBuildCache.deserialize(AndroidBuildCache.serialize(state))
        assertEquals(state, roundTrip)

        assertTrue(AndroidBuildCache.canReuse(fp1, roundTrip, "DEADBEEF"))
        assertFalse("Changed fingerprint must miss cache", AndroidBuildCache.canReuse(fpChangedIr, roundTrip, "deadbeef"))
        assertFalse("Tampered/missing output SHA must miss cache", AndroidBuildCache.canReuse(fp1, roundTrip, "0000"))
        assertFalse("Null actual SHA must miss cache", AndroidBuildCache.canReuse(fp1, roundTrip, null))
    }
}
