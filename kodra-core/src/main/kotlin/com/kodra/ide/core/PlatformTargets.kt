package com.kodra.ide.core

/**
 * Platform-neutral target and capability contracts shared by Kodra's AST, IR,
 * package manager, CLI, Android backend, and future iOS (Swift/SwiftUI) backend.
 *
 * Pure Kotlin — zero Android or Apple SDK imports.
 */
enum class KodraPlatform(
    val id: String,
    val displayName: String,
    val hostToolchainRequirement: String
) {
    ANDROID("android", "Android", "Android SDK (or bundled on-device aapt2 + ECJ + D8/R8)"),
    IOS("ios", "iOS", "macOS with Xcode, Apple iOS SDK, linker, and code signing"),
    DESKTOP("desktop", "Desktop (JVM)", "JDK 17+"),
    WEB("web", "Web", "Future backend (not yet implemented)")
}

/**
 * Platform-neutral capability identifiers so packages, APIs, and the compiler can
 * detect unsupported target APIs at compile time before hitting native toolchains.
 */
enum class PlatformCapability(val id: String) {
    UI("ui"),
    NAVIGATION("navigation"),
    NETWORKING("networking"),
    STORAGE("storage"),
    FILE_ACCESS("file_access"),
    CLIPBOARD("clipboard"),
    SHARE("share"),
    HAPTICS("haptics"),
    MEDIA_PICKER("media_picker"),
    MEDIA_PLAYBACK("media_playback"),
    CAMERA("camera"),
    MICROPHONE("microphone"),
    LOCATION("location"),
    BLUETOOTH("bluetooth"),
    SENSORS("sensors"),
    NOTIFICATIONS("notifications"),
    SQLITE("sqlite"),
    KEYCHAIN("keychain"),
    BACKGROUND_WORK("background_work"),
    PERMISSIONS("permissions")
}

/**
 * Non-secret iOS project metadata (signing passwords, private keys, and tokens
 * must come exclusively from secure OS keychain or CI environment variables).
 */
data class IosProjectConfig(
    val bundleId: String,
    val displayName: String,
    val deploymentTarget: String = "16.0",
    val version: String = "1.0.0",
    val buildNumber: Int = 1,
    val deviceFamilies: Set<String> = setOf("iphone", "ipad"),
    val entitlements: Map<String, String> = emptyMap(),
    val capabilities: Set<PlatformCapability> = emptySet(),
    val signingTeamId: String? = null,
    val provisioningProfileName: String? = null
)

data class TargetCompatibilityReport(
    val target: KodraPlatform,
    val supported: Boolean,
    val unsupportedCapabilities: List<PlatformCapability>,
    val hostToolchainRequirement: String
)

/**
 * Validates whether a requested set of capabilities can be compiled for a target platform.
 */
object PlatformCompatibility {
    fun check(
        target: KodraPlatform,
        requiredCapabilities: Set<PlatformCapability>,
        supportedByTarget: Set<PlatformCapability>
    ): TargetCompatibilityReport {
        val missing = requiredCapabilities.filter { it !in supportedByTarget }.sortedBy { it.id }
        return TargetCompatibilityReport(
            target = target,
            supported = missing.isEmpty(),
            unsupportedCapabilities = missing,
            hostToolchainRequirement = target.hostToolchainRequirement
        )
    }
}
