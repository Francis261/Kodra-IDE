package com.kodra.ide.builder.ios

import com.kodra.ide.core.KodraPlatform
import java.io.File

data class IosToolchainStatus(
    val hostOs: String,
    val isMacOs: Boolean,
    val hasXcodeBuild: Boolean,
    val xcodeVersion: String?,
    val canGenerateXcodeProject: Boolean,
    val canCompileAndSignIpa: Boolean,
    val summary: String,
    val requirement: String
)

/**
 * Honest host toolchain detector for native iOS compilation.
 * Linux and Windows hosts can validate Kodra code and generate Swift/SwiftUI Xcode projects,
 * but cannot compile, link, sign, or package `.app`/`.ipa` artifacts without macOS + Xcode.
 */
object IosHostToolchainDetector {

    fun detect(
        osNameOverride: String? = null,
        probeXcode: Boolean = true
    ): IosToolchainStatus {
        val osName = (osNameOverride ?: System.getProperty("os.name").orEmpty()).ifBlank { "Unknown" }
        val isMac = osName.contains("mac", ignoreCase = true) || osName.contains("darwin", ignoreCase = true)
        var hasXcode = false
        var version: String? = null

        if (isMac && probeXcode) {
            val xcodeBuildFile = File("/usr/bin/xcodebuild")
            if (xcodeBuildFile.exists()) {
                val out = runCatching {
                    val proc = ProcessBuilder(xcodeBuildFile.absolutePath, "-version")
                        .redirectErrorStream(true)
                        .start()
                    val text = proc.inputStream.bufferedReader().readText().trim()
                    val code = proc.waitFor()
                    if (code == 0) text else null
                }.getOrNull()
                if (!out.isNullOrBlank()) {
                    hasXcode = true
                    version = out.lineSequence().firstOrNull()?.trim()
                }
            }
        }

        val canIpa = isMac && hasXcode
        val summary = when {
            canIpa -> "macOS detected with ${version ?: "Xcode"} — native iOS compilation and signing available."
            isMac -> "macOS detected, but xcodebuild was not found. Install Xcode and run 'xcode-select --install'."
            else -> "Host OS '$osName' cannot compile or sign native iOS .app/.ipa artifacts. " +
                "Kodra can still validate your project and export a Swift/SwiftUI Xcode project for a macOS/Xcode build host."
        }

        return IosToolchainStatus(
            hostOs = osName,
            isMacOs = isMac,
            hasXcodeBuild = hasXcode,
            xcodeVersion = version,
            canGenerateXcodeProject = true,
            canCompileAndSignIpa = canIpa,
            summary = summary,
            requirement = KodraPlatform.IOS.hostToolchainRequirement
        )
    }
}
