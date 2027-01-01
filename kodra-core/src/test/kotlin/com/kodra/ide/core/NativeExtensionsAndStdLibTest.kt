package com.kodra.ide.core

import com.kodra.ide.builder.AndroidStdLibGenerator
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.DiagnosticSeverity
import com.kodra.ide.compiler.diagnostics.SourceSpan
import com.kodra.ide.compiler.ir.IrBuilder
import com.kodra.ide.compiler.parser.KodraParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeExtensionsAndStdLibTest {

    @Test
    fun parsesValidExtensionAndGeneratesTypedBridgeAndResources() {
        val manifest = """
            {
              "name": "device-crypto",
              "version": "1.2.3",
              "platform": "android",
              "entryClass": "com.example.crypto.CryptoBridge",
              "minSdk": 24,
              "supportedAbis": ["arm64-v8a", "x86_64"],
              "capabilities": ["keychain", "storage"],
              "dependencies": ["androidx.security:security-crypto:1.1.0"],
              "methods": [
                {
                  "name": "hashText",
                  "nativeMethod": "sha256",
                  "params": [
                    { "name": "input", "type": "string" },
                    { "name": "rounds", "type": "int" }
                  ],
                  "returns": "string",
                  "static": true,
                  "async": true,
                  "summary": "Computes a SHA-256 digest."
                },
                {
                  "name": "verify",
                  "params": [
                    { "name": "payload", "type": "bytes" },
                    { "name": "sig", "type": "string?" }
                  ],
                  "returns": "boolean"
                }
              ],
              "androidManifest": {
                "metaData": [{ "name": "com.example.crypto.MODE", "value": "strict" }],
                "queriesPackages": ["com.example.vault"],
                "components": [{ "kind": "service", "className": ".CryptoService", "exported": false }]
              },
              "resources": [
                { "type": "string", "name": "crypto_label", "value": "Safe & Sound" },
                { "type": "color", "name": "crypto_accent", "value": "#22D3EE" }
              ]
            }
        """.trimIndent()

        val diag = DiagnosticBag()
        val ext = NativeExtensionParser.parse("extensions/device_crypto.kbind", manifest, diag, projectMinSdk = 24)
        assertNotNull(ext)
        assertFalse("Unexpected errors: ${diag.all}", diag.hasErrors)
        assertEquals("device-crypto", ext!!.name)
        assertEquals(2, ext.methods.size)
        assertEquals("com.example.vault", ext.androidManifest.queriesPackages.single())

        val (errPath, errCode) = NativeExtensionCodeGenerator.generateErrorSupportFile("com.acme.app")
        assertTrue(errPath.endsWith("nativeext/KodraNativeError.kt"))
        assertTrue(errCode.contains("class KodraNativeError"))

        val (bridgePath, bridgeCode) = NativeExtensionCodeGenerator.generateBridgeFile("com.acme.app", ext)
        assertTrue(bridgePath.endsWith("nativeext/DeviceCryptoBridge.kt"))
        assertTrue(bridgeCode.contains("suspend fun hashText(input: String, rounds: Int): Result<String>"))
        assertTrue(bridgeCode.contains("withContext(Dispatchers.IO) { com.example.crypto.CryptoBridge.sha256(input, rounds) }"))
        assertTrue(bridgeCode.contains("fun verify(payload: ByteArray, sig: String?): Result<Boolean>"))
        assertTrue(bridgeCode.contains("PERMISSION_DENIED"))
        assertFalse("Must not emit arbitrary reflection", bridgeCode.contains("Class.forName"))

        val res = NativeExtensionCodeGenerator.generateResourceOverrides(listOf(ext))
        assertTrue(res.getValue("res/values/strings_extensions.xml").contains("Safe &amp; Sound"))
        assertTrue(res.getValue("res/values/colors_extensions.xml").contains("#22D3EE"))

        // Type converter sanity checks across Kotlin/Java/Swift
        assertEquals("String?", KodraNativeTypeConverter.toKotlinType(KodraNativeType.STRING, nullable = true))
        assertEquals("Integer", KodraNativeTypeConverter.toJavaType(KodraNativeType.INT, nullable = true))
        assertEquals("Data", KodraNativeTypeConverter.toSwiftType(KodraNativeType.BYTES, nullable = false))
    }

    @Test
    fun rejectsUnsafeIncompatibleAndProhibitedExtensions() {
        val badManifest = """
            {
              "name": "x",
              "version": "not-semver",
              "platform": "android",
              "entryClass": "BadClassNoPackage",
              "minSdk": 31,
              "supportedAbis": ["mips"],
              "dependencies": [
                "com.example:lib:latest.release",
                "https://evil.example.com/payload.dex"
              ],
              "methods": [
                { "name": "run", "returns": "void" },
                { "name": "run", "returns": "void" },
                { "name": "runBad", "returns": "madeup_type" }
              ],
              "androidManifest": {
                "permissions": ["android.permission.READ_SMS"],
                "components": [{ "kind": "receiver", "className": ".OpenReceiver", "exported": true }]
              },
              "resources": [
                { "type": "script", "name": "Bad-Name", "value": "oops" }
              ]
            }
        """.trimIndent()

        val diag = DiagnosticBag()
        NativeExtensionParser.parse("extensions/bad.kbind", badManifest, diag, projectMinSdk = 24)
        val errorCodes = diag.all.filter { it.severity == DiagnosticSeverity.ERROR }.map { it.code }.toSet()
        val warningCodes = diag.all.filter { it.severity == DiagnosticSeverity.WARNING }.map { it.code }.toSet()

        assertTrue("Expected KDR1401: $errorCodes", "KDR1401" in errorCodes)
        assertTrue("Expected KDR1402: $errorCodes", "KDR1402" in errorCodes)
        assertTrue("Expected KDR1403: $errorCodes", "KDR1403" in errorCodes)
        assertTrue("Expected KDR1404: $errorCodes", "KDR1404" in errorCodes)
        assertTrue("Expected KDR1405: $errorCodes", "KDR1405" in errorCodes)
        assertTrue("Expected KDR1406: $errorCodes", "KDR1406" in errorCodes)
        assertTrue("Expected KDR1408: $errorCodes", "KDR1408" in errorCodes)
        assertTrue("Expected KDR1409: $errorCodes", "KDR1409" in errorCodes)
        assertTrue("Expected KDR1410: $errorCodes", "KDR1410" in errorCodes)
        assertTrue("Expected KDR1411: $errorCodes", "KDR1411" in errorCodes)
        assertTrue("Expected KDR1412: $errorCodes", "KDR1412" in errorCodes)
        assertTrue("Expected KDR1407 warning: $warningCodes", "KDR1407" in warningCodes)
    }

    @Test
    fun validatesNativeExtensionInvocationNameAndArity() {
        val manifest = """
            {
              "name": "biometrics",
              "version": "1.0.0",
              "platform": "android",
              "entryClass": "com.example.bio.BioBridge",
              "methods": [
                { "name": "authenticate", "params": [{ "name": "prompt", "type": "string" }], "returns": "boolean" }
              ]
            }
        """.trimIndent()

        val diag = DiagnosticBag()
        val ext = NativeExtensionParser.parse("extensions/bio.kbind", manifest, diag)!!
        assertFalse(diag.hasErrors)

        val okMethod = NativeExtensionValidator.validateInvocation(
            listOf(ext), "biometrics", "authenticate", 1, SourceSpan.unknown("main.kod"), diag
        )
        assertNotNull(okMethod)
        assertFalse(diag.hasErrors)

        NativeExtensionValidator.validateInvocation(
            listOf(ext), "unknownExt", "authenticate", 1, SourceSpan.unknown("main.kod"), diag
        )
        NativeExtensionValidator.validateInvocation(
            listOf(ext), "biometrics", "authenticate", 2, SourceSpan.unknown("main.kod"), diag
        )
        val codes = diag.all.map { it.code }.toSet()
        assertTrue("KDR1413" in codes)
        assertTrue("KDR1414" in codes)
    }

    @Test
    fun androidStdLibGeneratorEmitsOnlyNeededRealSdkModules() {
        val project = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.0" },
                  "app": { "name": "OfflineApp", "package": "com.example.offline" },
                  "screens": [
                    { "id": "home", "title": "Home", "components": [{ "type": "text", "value": "Hi" }] }
                  ]
                }
            """.trimIndent()
        )
        val diag = DiagnosticBag()
        val ir = IrBuilder.build(KodraParser.parseProject(project, diag)!!)

        val minimal = AndroidStdLibGenerator.generate(ir)
        assertEquals(listOf("app/src/main/java/com/example/offline/stdlib/KodraDeviceInfo.kt"), minimal.keys.toList())

        val fullCaps = setOf(
            PlatformCapability.NOTIFICATIONS,
            PlatformCapability.SQLITE,
            PlatformCapability.SENSORS,
            PlatformCapability.LOCATION,
            PlatformCapability.MEDIA_PLAYBACK,
            PlatformCapability.MICROPHONE,
            PlatformCapability.CAMERA,
            PlatformCapability.BLUETOOTH,
            PlatformCapability.BACKGROUND_WORK
        )
        val expanded = AndroidStdLibGenerator.generate(ir, fullCaps)
        assertEquals(11, expanded.size)
        assertTrue(expanded.keys.any { it.endsWith("KodraPermissions.kt") })
        assertTrue(expanded.values.any { it.contains("SQLiteOpenHelper") && it.contains("rawQuery(sql, selectionArgs)") })
        assertTrue(expanded.values.any { it.contains("NotificationChannel") && it.contains("POST_NOTIFICATIONS") })
        assertTrue(expanded.values.any { it.contains("SensorManager") && it.contains("TYPE_ACCELEROMETER") })
        assertTrue(expanded.values.any { it.contains("LocationManager") && it.contains("SecurityException") })
        assertTrue(expanded.values.any { it.contains("MediaPlayer") && it.contains("prepareAsync()") })
        assertTrue(expanded.values.any { it.contains("MediaRecorder") && it.contains("RECORD_AUDIO") })
        assertTrue(expanded.values.any { it.contains("ACTION_IMAGE_CAPTURE") })
        assertTrue(expanded.values.any { it.contains("BluetoothManager") && it.contains("BLUETOOTH_CONNECT") })
        assertTrue(expanded.values.any { it.contains("JobScheduler") })
        assertTrue(AndroidStdLibGenerator.CATALOG.size == 11)
    }
}
