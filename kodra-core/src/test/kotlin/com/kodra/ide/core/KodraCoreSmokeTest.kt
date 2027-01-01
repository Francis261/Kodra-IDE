package com.kodra.ide.core

import com.kodra.ide.builder.IrJsonSerializer
import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.language.KodraSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM smoke test verifying :kodra-core compiles, optimizes, derives permissions,
 * generates Kotlin, and serializes IR with zero Android SDK dependency.
 */
class KodraCoreSmokeTest {

    @Test
    fun `kodra-core compiles and serializes offline app without Android SDK`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "${KodraSpec.SPEC_VERSION}" },
                  "app": { "name": "CoreSmoke", "package": "com.example.coresmoke", "startScreen": "home" },
                  "state": { "count": { "type": "int", "initial": 1 } },
                  "screens": [
                    {
                      "id": "home",
                      "components": [
                        { "type": "text", "value": "Count: ${'$'}{count}" },
                        { "type": "button", "text": "+1", "action": { "type": "increment", "var": "count", "by": 1 } }
                      ]
                    }
                  ]
                }
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        assertTrue("Expected compile success: ${snap.diagnostics}", snap.success)
        val ir = snap.optimizedIr!!
        assertTrue("Offline app should need zero permissions", ir.requiredPermissions.isEmpty())
        val irJson = IrJsonSerializer.toJson(ir)
        assertTrue(irJson.contains("\"irVersion\":\"${IrJsonSerializer.IR_SCHEMA_VERSION}\""))
        assertEquals(KodraSpec.SPEC_VERSION, "1.4")
        assertTrue(snap.combinedKotlin.contains("class MainActivity"))
    }

    @Test
    fun `platform compatibility reports unsupported capabilities accurately`() {
        val report = PlatformCompatibility.check(
            target = KodraPlatform.IOS,
            requiredCapabilities = setOf(PlatformCapability.UI, PlatformCapability.NETWORKING, PlatformCapability.KEYCHAIN),
            supportedByTarget = setOf(PlatformCapability.UI, PlatformCapability.NETWORKING)
        )
        assertEquals(KodraPlatform.IOS, report.target)
        assertEquals(false, report.supported)
        assertEquals(listOf(PlatformCapability.KEYCHAIN), report.unsupportedCapabilities)
        assertTrue(report.hostToolchainRequirement.contains("macOS"))
    }
}
