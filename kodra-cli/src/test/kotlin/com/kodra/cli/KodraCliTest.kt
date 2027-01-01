package com.kodra.cli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files

class KodraCliTest {

    private fun runCli(dir: File, vararg args: String, os: String = "Linux"): Triple<Int, String, String> {
        val outBuf = ByteArrayOutputStream()
        val errBuf = ByteArrayOutputStream()
        val cli = KodraCli(
            workingDir = dir,
            stdout = PrintStream(outBuf, true, "UTF-8"),
            stderr = PrintStream(errBuf, true, "UTF-8"),
            osNameOverride = os,
            probeXcode = false
        )
        val code = cli.run(args.toList())
        return Triple(code, outBuf.toString("UTF-8"), errBuf.toString("UTF-8"))
    }

    @Test
    fun versionHelpAndUnknownCommandReturnExpectedExitCodes() {
        val dir = Files.createTempDirectory("kodra_cli_basic").toFile()
        try {
            val (vc, vo) = runCli(dir, "version")
            assertEquals(0, vc)
            assertTrue(vo.contains("Kodra CLI"))

            val (hc, ho) = runCli(dir, "help")
            assertEquals(0, hc)
            assertTrue(ho.contains("create <name>"))

            val (uc, _, ue) = runCli(dir, "bogus")
            assertEquals(KodraCli.EXIT_USAGE, uc)
            assertTrue(ue.contains("Unknown command"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun createCheckBuildAndroidIosDevAndCleanEndToEnd() {
        val root = Files.createTempDirectory("kodra_cli_e2e").toFile()
        try {
            val (cc, co, ce) = runCli(root, "create", "DemoApp")
            assertEquals("create failed: $ce", 0, cc)
            assertTrue(co.contains("DemoApp"))

            val appDir = File(root, "DemoApp")
            assertTrue(File(appDir, "kodra.json").exists())
            assertTrue(File(appDir, "src/main/home.kod").exists())

            val (kc, ko, ke) = runCli(appDir, "check")
            assertEquals("check failed: $ke\n$ko", 0, kc)
            assertTrue(ko.contains("Check succeeded"))

            val (jc, jo) = runCli(appDir, "check", "--json")
            assertEquals(0, jc)
            assertTrue(jo.contains("\"success\":true"))

            val (capC, capO) = runCli(appDir, "capabilities")
            assertEquals(0, capC)
            assertTrue(capO.contains("Android permissions"))

            val (mc, mo) = runCli(appDir, "modules", "--json")
            assertEquals(0, mc)
            assertTrue(mo.contains("\"success\":true"))

            val (ac, ao, ae) = runCli(appDir, "build", "android")
            assertEquals("build android failed: $ae", 0, ac)
            assertTrue(ao.contains("Generated"))
            assertTrue(File(appDir, "build/android").isDirectory)

            val (ic, io, ie) = runCli(appDir, "build", "ios")
            assertEquals("build ios export failed: $ie", 0, ic)
            assertTrue(io.contains("Swift/SwiftUI"))
            assertTrue(File(appDir, "build/ios/Package.swift").exists())
            assertTrue(File(appDir, "build/ios/project.yml").exists())

            // Requesting native .ipa on Linux must exit honestly with code 3
            val (ipaC, _, ipaE) = runCli(appDir, "build", "ios", "--ipa", os = "Linux")
            assertEquals(KodraCli.EXIT_UNSUPPORTED_HOST, ipaC)
            assertTrue(ipaE.contains("macOS"))

            val (docC, _, docE) = runCli(appDir, "doctor", "ios", os = "Linux")
            assertEquals(KodraCli.EXIT_UNSUPPORTED_HOST, docC)
            assertTrue(docE.contains("macOS"))

            val (dc, doOut) = runCli(appDir, "dev", "--once")
            assertEquals(0, dc)
            assertTrue(doOut.contains("[dev] OK"))

            val (clc, clo) = runCli(appDir, "clean")
            assertEquals(0, clc)
            assertTrue(clo.contains("Cleaned"))
            assertFalse(File(appDir, "build").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun pkgLockAndAuditWorkAgainstLocalPackages() {
        val appDir = Files.createTempDirectory("kodra_cli_pkg").toFile()
        try {
            CliProjectIo.writeAtomic(
                appDir,
                "kodra.json",
                """
                {
                  "name": "pkg-demo",
                  "version": "1.0.0",
                  "platforms": ["android"],
                  "dependencies": {
                    "acme/math": "^1.0.0"
                  }
                }
                """.trimIndent()
            )
            CliProjectIo.writeAtomic(
                appDir,
                "packages/math/kodra-package.json",
                """
                {
                  "name": "acme/math",
                  "version": "1.2.0",
                  "platforms": ["android"],
                  "exports": ["src/math.kod"]
                }
                """.trimIndent()
            )
            CliProjectIo.writeAtomic(appDir, "packages/math/src/math.kod", "export fn inc(x: int): int -> x + 1")

            val (lc, lo, le) = runCli(appDir, "pkg", "lock")
            assertEquals("pkg lock failed: $le\n$lo", 0, lc)
            assertTrue(File(appDir, "kodra.lock").exists())
            assertTrue(lo.contains("Locked 1 package"))

            val (ac, _, ae) = runCli(appDir, "pkg", "audit")
            assertEquals("pkg audit failed: $ae", 0, ac)
        } finally {
            appDir.deleteRecursively()
        }
    }

    @Test
    fun traversalAttemptInCreateIsRejectedSafely() {
        val root = Files.createTempDirectory("kodra_cli_sec").toFile()
        try {
            val (code, _, err) = runCli(root, "create", "../escape")
            assertEquals(KodraCli.EXIT_ERROR, code)
            assertTrue(err.contains("Security error"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun testReportSourceMapAndPublishDryRunWorkEndToEnd() {
        val root = Files.createTempDirectory("kodra_cli_p8").toFile()
        try {
            val (cc, _, ce) = runCli(root, "create", "DevToolsApp")
            assertEquals("create failed: $ce", 0, cc)
            val appDir = File(root, "DevToolsApp")
            CliProjectIo.writeAtomic(
                appDir,
                "tests/sample_test.kod",
                """
                fn test_basic_math() {
                    assertEq(4, 2 + 2)
                    assertTrue("kodra" != "other")
                }
                """.trimIndent()
            )

            val (tc, to, te) = runCli(appDir, "test", "--json")
            assertEquals("kodra test failed: $te\n$to", 0, tc)
            assertTrue(to.contains("\"passed\": 1"))

            val (rc, ro, re) = runCli(appDir, "report", "--json")
            assertEquals("kodra report failed: $re\n$ro", 0, rc)
            assertTrue(ro.contains("\"timings\""))

            val (sc, so, se) = runCli(appDir, "sourcemap")
            assertEquals("kodra sourcemap failed: $se\n$so", 0, sc)
            assertTrue(File(appDir, "build/sourcemap.json").exists())

            val (pc, po, pe) = runCli(appDir, "publish", "--dry-run", "--json")
            assertEquals("kodra publish --dry-run failed: $pe\n$po", 0, pc)
            assertTrue(po.contains("\"dryRun\":true"))
        } finally {
            root.deleteRecursively()
        }
    }
}
