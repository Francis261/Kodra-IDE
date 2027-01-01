# Phase 4 — Part 2: Native Extension Binding Layer & Android Native StdLib Generators

Date: `2027-01-01`
Status: **Verified (JVM unit tests & compilation; not yet executed on Android device/emulator)**

## Inspected Files
- `kodra-core/src/main/kotlin/com/kodra/ide/compiler/diagnostics/Diagnostics.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/core/NativeExtensions.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/builder/AndroidStdLibGenerator.kt`
- `app/src/main/java/com/kodra/ide/builder/BuildSystem.kt`
- `app/src/main/java/com/kodra/ide/builder/OnDeviceApkBuilder.kt`
- `app/src/main/java/com/kodra/ide/terminal/TerminalEngine.kt`
- `feature-status.md`
- `docs/phase-reports/phase-4-part-1-android-capabilities.md`

## Scope Implemented

1. **Native Extension Binding Layer (`kodra-core/src/main/kotlin/com/kodra/ide/core/NativeExtensions.kt`)**
   - Pure-Kotlin models (`KodraNativeType`, `NativeBindingParam`, `NativeBindingMethod`, `NativeManifestMetaData`, `NativeManifestComponent`, `NativeAndroidManifestContribution`, `NativeResourceEntry`, `NativeExtensionManifest`).
   - `KodraNativeTypeConverter` for bidirectional Kodra ↔ Kotlin / Java / Swift type mapping.
   - `NativeExtensionParser` discovering `.kbind` and `extensions/<name>.json` manifests using the existing pure-Kotlin `JsonParser`.
   - `NativeExtensionValidator` enforcing codes `KDR1401`–`KDR1414`: name/semver/class-name regexes, ABI validation, pinned Maven dependency enforcement, Google Play Creator Program prohibited permission ban (via `PlatformCapabilityMapper`), component security warnings, resource entry validation, remote `.dex`/`.jar`/`.so` dynamic code loading ban, `minSdk` compatibility, duplicate/unknown types, and invocation name/arity checks.
   - `NativeExtensionCodeGenerator` generating `KodraNativeError.kt`, type-safe zero-reflection `<Ext>Bridge.kt` wrappers returning `Result<T>` (`PERMISSION_DENIED` / `NATIVE_FAILURE`), and XML-escaped resource overrides (`strings_extensions.xml`, `colors_extensions.xml`, `bools_extensions.xml`, `integers_extensions.xml`).
   - Fixed a nested block-comment issue in KDoc (`extensions/*.json` → `extensions/<name>.json`) and aligned `DiagnosticBag.errors.size` and `CompilerStage.TYPE_CHECK`.

2. **Expanded Native Android StdLib Generators (`kodra-core/src/main/kotlin/com/kodra/ide/builder/AndroidStdLibGenerator.kt`)**
   - Capability-scoped generation of 11 real Android SDK wrapper modules (no mocks or fake stubs):
     `kodra:permissions`, `kodra:device`, `kodra:notifications`, `kodra:database`, `kodra:sensors`, `kodra:location`, `kodra:media`, `kodra:audio`, `kodra:camera`, `kodra:bluetooth`, and `kodra:background`.
   - Emits only wrappers required by `ir.requiredCapabilities` and extra capabilities contributed by validated extensions.

3. **Build Pipeline & Terminal Integration**
   - `app/src/main/java/com/kodra/ide/builder/BuildSystem.kt`: validates project native extensions, emits `AndroidStdLibGenerator` wrappers, `KodraNativeError.kt`, `<Ext>Bridge.kt`, pinned Maven dependencies, merged manifest permissions/`<queries>`/`<meta-data>`/components, escaped `app_name`, and extension resource overrides.
   - `app/src/main/java/com/kodra/ide/builder/OnDeviceApkBuilder.kt`: validates extensions prior to caching/building (aligned `extDiag.errors.size`), merges extension resource overrides into `generatedRes` (so `AndroidBuildCache` fingerprints invalidate automatically), and merges manifest contributions in `buildManifestXml`.
   - `app/src/main/java/com/kodra/ide/terminal/TerminalEngine.kt`: added `kodra capabilities` (`caps`) and `kodra extensions` (`bindings`) commands.

## Changed Files
- `kodra-core/src/main/kotlin/com/kodra/ide/core/NativeExtensions.kt` (new + fixed KDoc/DiagnosticBag/CompilerStage)
- `kodra-core/src/main/kotlin/com/kodra/ide/builder/AndroidStdLibGenerator.kt` (new)
- `kodra-core/src/test/kotlin/com/kodra/ide/core/NativeExtensionsAndStdLibTest.kt` (new + fixed duplicate/unknown-type test case)
- `app/src/main/java/com/kodra/ide/builder/BuildSystem.kt` (modified)
- `app/src/main/java/com/kodra/ide/builder/OnDeviceApkBuilder.kt` (modified + fixed `extDiag.errors.size`)
- `app/src/main/java/com/kodra/ide/terminal/TerminalEngine.kt` (modified)
- `feature-status.md` (updated)
- `docs/phase-reports/phase-4-part-2-native-extensions-stdlib.md` (new)

## New Dependencies
- **None.**

## Architectural Decisions
- Kept `:kodra-core` 100% pure Kotlin (zero `android.*` or `org.json.*` imports).
- Enforced zero reflection and banned remote dynamic code loading (`.dex`/`.jar`/`.so`) in native extension manifests.
- Scoped generated stdlib wrappers strictly to declared/derived `PlatformCapability` sets to keep exported projects minimal and least-privilege.
- Preserved pre-existing `REQUEST_INSTALL_PACKAGES` in `app/src/main/AndroidManifest.xml` untouched (no unrelated retrofit).

## Verification
- `./gradlew :kodra-core:test :app:testDebugUnitTest --console=plain` → **BUILD SUCCESSFUL (71/71 tests passed, 0 failed, 0 errors, 0 skipped)**:
  - `:kodra-core:test`: **42/42** (`Phase4CapabilitiesAndBuildTest` 5/5, `KodraLangParserTest` 7/7, `KodraLangSemanticAndLoweringTest` 6/6, `KodraLexerTest` 5/5, `KodraCoreSmokeTest` 2/2, `KodraFileFormatsTest` 7/7, `NativeExtensionsAndStdLibTest` 4/4, `KodraProjectSystemTest` 6/6)
  - `:app:testDebugUnitTest`: **29/29** (`ExampleRobolectricTest` 1/1, `ExampleUnitTest` 1/1, `KodraCompilerTest` 27/27)
- `compile_applet` → **Build succeeded - the applet is compiled**

## Known Limitations / Deferred Work
- **No device/emulator execution:** Generated Kotlin wrappers, bridge code, manifest merging, and `OnDeviceApkBuilder` extension validation have not been executed on an Android emulator or physical device in this container.
- **Parser/IR `nativeCall` action:** `NativeExtensionValidator.validateInvocation` is implemented and unit tested, but a `nativeCall` action is not yet wired into the JSON/text `.kod` parser and IR lowering.
- **Direct on-device binary `.aab` packaging:** Still deferred (exported Gradle ZIP projects document `./gradlew bundle<BuildType>`).
- **Android stdlib generated wrappers:** Generated wrappers have not yet been compiled individually with `kotlinc` inside an exported standalone Gradle build in CI.

## Next Recommended Step
- Wire `nativeCall` into the JSON/text parser and IR lowering (completing end-to-end extension calls from `.kod` source), or begin **Phase 4b: iOS Swift/SwiftUI project generator** (or **Phase 5: Package Manager**).
