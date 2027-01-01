# Phase 4 — Part 1: Platform-Neutral IR Capabilities, Adaptive Icons/Splash & Build Cache

Date: `2027-01-01`
Status: **Verified (JVM unit tests & applet compilation)**

## Scope Implemented

1. **Platform-Neutral Capability Mapping (`CapabilityMappings.kt` in `:kodra-core`)**
   - Added `PlatformCapabilityMapper` mapping every `PlatformCapability` to least-privilege `AndroidPermissionSpec` entries and `IosCapabilitySpec` metadata (`Info.plist` usage descriptions, entitlements, and Apple frameworks).
   - Zero-permission defaults honored (`MEDIA_PICKER` → Photo Picker / `ACTION_OPEN_DOCUMENT`, `FILE_ACCESS` → SAF, `HAPTICS` → `performHapticFeedback`, `BACKGROUND_WORK` → WorkManager).
   - Added `findProhibitedCreatorProgramPermissions(...)` auditing against the 12 Google Play Creator Program blocked permissions.

2. **IR Capability Derivation & Serialization (`KodraIr.kt`, `IrOptimizer.kt`, `IrJsonSerializer.kt`)**
   - Added `requiredCapabilities: List<PlatformCapability>` to `IrApp` (default empty for backward compatibility).
   - Added `IrPermissionAnalyzer.deriveCapabilities(app)` and updated `derive(app)` to delegate to `PlatformCapabilityMapper.androidPermissionsFor(...)`.
   - `IrOptimizer` now recomputes both `requiredCapabilities` and `requiredPermissions` post-optimization (dead HTTP branches prune both `NETWORKING` and `INTERNET`).
   - `IrJsonSerializer` emits `"requiredCapabilities"` when non-empty.

3. **Adaptive App Icon & Android 12+ Splash Generator (`AndroidIconAndSplashGenerator.kt` in `:kodra-core`)**
   - Generates `res/mipmap-anydpi-v26/ic_launcher.xml`, `ic_launcher_round.xml`, `res/drawable/ic_launcher_background.xml`, `ic_launcher_foreground.xml` (safe-zone vector badge), `ic_launcher_monochrome.xml` (Android 13+ themed icon layer), and `res/values-v31/styles.xml` (`windowSplashScreen*`).
   - Normalizes/validates hex colors (`#RRGGBB` / `#AARRGGBB`) with safe fallbacks and escapes XML special characters so malformed theme metadata cannot break `aapt2`.
   - Accepts `styleName` so `BuildSystem.kt` emits `Theme.KodraApp` and `OnDeviceApkBuilder.kt` emits `KodraTheme`.

4. **Persistent SHA-256 Android Build Cache (`AndroidBuildCache.kt` + `OnDeviceApkBuilder.kt`)**
   - Pure-Kotlin deterministic SHA-256 fingerprinting over package name, build mode (`DEBUG`/`RELEASE`), version info, SDK levels, serialized IR JSON, and generated resources.
   - `OnDeviceApkBuilder.kt` checks `kodra_build_cache/<project>_<mode>/build_cache.index` before running `aapt2`/`ECJ`/`D8`/`apksig`; if both fingerprint and on-disk APK SHA-256 match, it returns immediately as a verified cache hit.
   - `BuildSystem.kt` (`AndroidProjectGenerator`) also includes adaptive icons, manifest `@mipmap/ic_launcher` references, and documents `./gradlew bundle<BuildType>` for AAB generation in exported Gradle projects.

## Verification

- `./gradlew :kodra-core:test :app:testDebugUnitTest` → **BUILD SUCCESSFUL (67/67 tests passed, 0 failed, 0 skipped)**:
  - `:kodra-core:test`: **38/38** (`Phase4CapabilitiesAndBuildTest` 5/5, `KodraProjectSystemTest` 6/6, `KodraFileFormatsTest` 7/7, `KodraLangParserTest` 7/7, `KodraLangSemanticAndLoweringTest` 6/6, `KodraLexerTest` 5/5, `KodraCoreSmokeTest` 2/2)
  - `:app:testDebugUnitTest`: **29/29** (`KodraCompilerTest` 27/27, `ExampleRobolectricTest` 1/1, `ExampleUnitTest` 1/1)
- `compile_applet` → **Build succeeded**

## Honest Gaps / Deferred Work

- **On-device APK execution & cache hit runtime:** `OnDeviceApkBuilder.kt` integration compiles cleanly, but `aapt2`/`ECJ`/`D8`/`apksig` and adaptive icon rendering were not executed on an Android device/emulator in this container.
- **Direct on-device binary `.aab` generation:** Exported Gradle ZIP projects document `./gradlew bundleDebug` / `./gradlew bundleRelease`, but on-device protobuf `.aab` packaging is **not yet implemented** (requires `aapt2 --proto-format` + `BundleConfig.pb` / `bundletool`).
- **Native extension binding layer (Java/Kotlin & Swift interop):** Deferred to Phase 4 — Part 2.
- **Expanded native stdlib (camera, microphone, Bluetooth, location, sensors, SQLite, notifications, WorkManager):** Deferred to subsequent Phase 4 parts.
