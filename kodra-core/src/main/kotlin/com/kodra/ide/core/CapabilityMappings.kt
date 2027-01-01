package com.kodra.ide.core

/**
 * Android manifest permission specification derived from a platform-neutral [PlatformCapability].
 */
data class AndroidPermissionSpec(
    val permission: String,
    val isRuntime: Boolean = false,
    val isSensitive: Boolean = false,
    val creatorProgramProhibited: Boolean = false,
    val note: String = ""
)

/**
 * Apple iOS Info.plist, entitlement, and native framework requirements derived from a
 * platform-neutral [PlatformCapability].
 */
data class IosCapabilitySpec(
    val infoPlistKeys: Map<String, String> = emptyMap(),
    val entitlements: Map<String, String> = emptyMap(),
    val frameworks: List<String> = emptyList(),
    val note: String = ""
)

/**
 * Single source of truth mapping platform-neutral [PlatformCapability] entries to
 * least-privilege Android manifest permissions and iOS Info.plist / framework metadata.
 *
 * Pure Kotlin — zero Android or Apple SDK imports.
 */
object PlatformCapabilityMapper {

    /**
     * Unconditionally prohibited permissions on the Google Play Creator Program.
     * Kept as an audit set so generated projects/extensions can flag them early.
     */
    val CREATOR_PROGRAM_PROHIBITED_PERMISSIONS: Set<String> = setOf(
        "android.permission.BIND_ACCESSIBILITY_SERVICE",
        "android.permission.REQUEST_INSTALL_PACKAGES",
        "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
        "android.permission.READ_CALL_LOG",
        "android.permission.WRITE_CALL_LOG",
        "android.permission.PROCESS_OUTGOING_CALLS",
        "android.permission.READ_SMS",
        "android.permission.SEND_SMS",
        "android.permission.WRITE_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.RECEIVE_WAP_PUSH",
        "android.permission.RECEIVE_MMS"
    )

    fun androidSpecsFor(capability: PlatformCapability): List<AndroidPermissionSpec> = when (capability) {
        PlatformCapability.UI,
        PlatformCapability.NAVIGATION,
        PlatformCapability.STORAGE,
        PlatformCapability.CLIPBOARD,
        PlatformCapability.SHARE,
        PlatformCapability.SQLITE,
        PlatformCapability.KEYCHAIN,
        PlatformCapability.PERMISSIONS -> emptyList()

        PlatformCapability.FILE_ACCESS -> emptyList() // Storage Access Framework (ACTION_OPEN_DOCUMENT)
        PlatformCapability.MEDIA_PICKER -> emptyList() // Zero-permission Photo Picker / ACTION_OPEN_DOCUMENT
        PlatformCapability.HAPTICS -> emptyList() // View.performHapticFeedback requires no permission
        PlatformCapability.MEDIA_PLAYBACK -> emptyList()
        PlatformCapability.BACKGROUND_WORK -> emptyList() // WorkManager requires no extra manifest permission
        PlatformCapability.SENSORS -> emptyList() // Standard motion sensors require no permission

        PlatformCapability.NETWORKING -> listOf(
            AndroidPermissionSpec("android.permission.INTERNET", isRuntime = false)
        )
        PlatformCapability.CAMERA -> listOf(
            AndroidPermissionSpec("android.permission.CAMERA", isRuntime = true)
        )
        PlatformCapability.MICROPHONE -> listOf(
            AndroidPermissionSpec("android.permission.RECORD_AUDIO", isRuntime = true)
        )
        PlatformCapability.LOCATION -> listOf(
            AndroidPermissionSpec("android.permission.ACCESS_FINE_LOCATION", isRuntime = true),
            AndroidPermissionSpec("android.permission.ACCESS_COARSE_LOCATION", isRuntime = true)
        )
        PlatformCapability.BLUETOOTH -> listOf(
            AndroidPermissionSpec("android.permission.BLUETOOTH_SCAN", isRuntime = true),
            AndroidPermissionSpec("android.permission.BLUETOOTH_CONNECT", isRuntime = true)
        )
        PlatformCapability.NOTIFICATIONS -> listOf(
            AndroidPermissionSpec(
                "android.permission.POST_NOTIFICATIONS",
                isRuntime = true,
                note = "Required on Android 13+ (API 33+)."
            )
        )
    }

    fun iosSpecFor(capability: PlatformCapability): IosCapabilitySpec = when (capability) {
        PlatformCapability.UI -> IosCapabilitySpec(frameworks = listOf("SwiftUI"))
        PlatformCapability.NAVIGATION -> IosCapabilitySpec(frameworks = listOf("SwiftUI"))
        PlatformCapability.NETWORKING -> IosCapabilitySpec(frameworks = listOf("Foundation"))
        PlatformCapability.STORAGE -> IosCapabilitySpec(frameworks = listOf("Foundation"))
        PlatformCapability.FILE_ACCESS -> IosCapabilitySpec(frameworks = listOf("UniformTypeIdentifiers"))
        PlatformCapability.CLIPBOARD -> IosCapabilitySpec(frameworks = listOf("UIKit"))
        PlatformCapability.SHARE -> IosCapabilitySpec(frameworks = listOf("UIKit"))
        PlatformCapability.HAPTICS -> IosCapabilitySpec(frameworks = listOf("UIKit"))
        PlatformCapability.MEDIA_PICKER -> IosCapabilitySpec(
            infoPlistKeys = mapOf(
                "NSPhotoLibraryUsageDescription" to "Allows selecting photos and videos from your library."
            ),
            frameworks = listOf("PhotosUI")
        )
        PlatformCapability.MEDIA_PLAYBACK -> IosCapabilitySpec(frameworks = listOf("AVFoundation"))
        PlatformCapability.CAMERA -> IosCapabilitySpec(
            infoPlistKeys = mapOf(
                "NSCameraUsageDescription" to "Allows capturing photos and video inside the app."
            ),
            frameworks = listOf("AVFoundation")
        )
        PlatformCapability.MICROPHONE -> IosCapabilitySpec(
            infoPlistKeys = mapOf(
                "NSMicrophoneUsageDescription" to "Allows recording audio inside the app."
            ),
            frameworks = listOf("AVFoundation")
        )
        PlatformCapability.LOCATION -> IosCapabilitySpec(
            infoPlistKeys = mapOf(
                "NSLocationWhenInUseUsageDescription" to "Allows using your location while the app is open."
            ),
            frameworks = listOf("CoreLocation")
        )
        PlatformCapability.BLUETOOTH -> IosCapabilitySpec(
            infoPlistKeys = mapOf(
                "NSBluetoothAlwaysUsageDescription" to "Allows connecting to nearby Bluetooth devices."
            ),
            frameworks = listOf("CoreBluetooth")
        )
        PlatformCapability.SENSORS -> IosCapabilitySpec(frameworks = listOf("CoreMotion"))
        PlatformCapability.NOTIFICATIONS -> IosCapabilitySpec(frameworks = listOf("UserNotifications"))
        PlatformCapability.SQLITE -> IosCapabilitySpec(frameworks = listOf("SQLite3"))
        PlatformCapability.KEYCHAIN -> IosCapabilitySpec(frameworks = listOf("Security"))
        PlatformCapability.BACKGROUND_WORK -> IosCapabilitySpec(
            entitlements = mapOf("com.apple.developer.background-tasks" to "true"),
            frameworks = listOf("BackgroundTasks")
        )
        PlatformCapability.PERMISSIONS -> IosCapabilitySpec(frameworks = listOf("Foundation"))
    }

    /**
     * Returns deduplicated, sorted Android manifest permission names for the given capabilities.
     */
    fun androidPermissionsFor(capabilities: Collection<PlatformCapability>): List<String> =
        capabilities
            .flatMap { androidSpecsFor(it) }
            .map { it.permission }
            .distinct()
            .sorted()

    /**
     * Merges iOS Info.plist keys, entitlements, and Apple frameworks for the given capabilities.
     */
    fun iosMetadataFor(capabilities: Collection<PlatformCapability>): IosCapabilitySpec {
        val plist = linkedMapOf<String, String>()
        val entitlements = linkedMapOf<String, String>()
        val frameworks = linkedSetOf<String>()
        capabilities.forEach { cap ->
            val spec = iosSpecFor(cap)
            plist.putAll(spec.infoPlistKeys)
            entitlements.putAll(spec.entitlements)
            frameworks.addAll(spec.frameworks)
        }
        return IosCapabilitySpec(
            infoPlistKeys = plist,
            entitlements = entitlements,
            frameworks = frameworks.sorted()
        )
    }

    /**
     * Returns any permissions in [permissions] that are blocked by the Google Play Creator Program.
     */
    fun findProhibitedCreatorProgramPermissions(permissions: Collection<String>): List<String> =
        permissions.filter { it in CREATOR_PROGRAM_PROHIBITED_PERMISSIONS }.distinct().sorted()
}
