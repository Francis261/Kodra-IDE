# Phase 4 — Part 3: `nativeCall` End-to-End, Resource Validation & Phase 4b iOS Swift/SwiftUI Backend

Date: `2027-01-01`
Status: **Phase 4 complete for JVM-verifiable scope** (external blockers explicitly documented below)

## Scope Implemented

1. **End-to-End `nativeCall` Pipeline**
   - `KodraAction.NativeCall` (`KodraAst.kt`) and `ActionSpec("nativeCall", ...)` (`KodraSpec.kt`, now 39 actions).
   - JSON schema parser support in `KodraParser.kt` (`"type": "nativeCall"` with `extension`, `method`, `args`, `targetVar`, `errorVar`, `onSuccess`, `onError`).
   - Text `.kod` lowering in `KodraLangLowering.kt` (`nativeCall("ext", "method", ...args)`) and built-in registration in `KodraLangSemanticAnalyzer.kt`.
   - `CompilerPipeline.kt` discovers & validates project native extension manifests and passes them into `SemanticAnalyzer.analyze(...)`.
   - `SemanticAnalyzer.kt` stores `nativeExtensions` on `SymbolTable`, validates extension/method existence and arity (`KDR1413` / `KDR1414`), checks `targetVar`, and type-checks `onSuccess`/`onError` blocks.
   - `IrInstruction.NativeCall` wired through `KodraIr.kt` (builder, capability analyzer, printer), all `IrOptimizer.kt` passes, `IrJsonSerializer.kt` (`"op":"native_call"`), and `KotlinCodeGenerator.kt` (direct zero-reflection `Result`-based bridge call).
   - `KodraPreviewRuntime.kt` handles `IrInstruction.NativeCall` honestly without mocking native extensions (logs warning and invokes `onError`).

2. **Phase 4b Native iOS Swift/SwiftUI Backend (`kodra-core/.../builder/ios/`)**
   - `IosHostToolchainDetector.kt`: pure-Kotlin honest host OS & `xcodebuild` detector (reports clearly on Linux/Windows that `.app`/`.ipa` signing requires macOS + Xcode).
   - `IosStdLibGenerator.kt`: 11 capability-scoped real Apple SDK Swift wrapper modules (`Keychain`, `Permissions`, `Notifications`, `SQLite`, `Sensors`, `Location`, `MediaPlayer`, `AudioRecorder`, `Camera`, `Bluetooth`, `BackgroundTasks`).
   - `IosSwiftUiGenerator.kt`: generates genuine Swift 5.9+ / SwiftUI XcodeGen + SwiftPM projects (`Package.swift`, `project.yml`, `@main App`, `Models.swift`, `AppStateStore.swift`, `ContentView.swift`, per-screen views, XML-escaped `Info.plist`, conditional `.entitlements`, `Assets.xcassets`, capability-scoped Swift stdlib, and Swift native extension bridges). Zero WebView wrapping and zero hardcoded signing secrets.
   - Added `kodra doctor ios` and `kodra export ios` commands to `TerminalEngine.kt`.

3. **Android Resource Preflight Validator (`AndroidResourceValidator.kt`)**
   - Pure-Kotlin validator (`KDR1501`–`KDR1506`) enforcing valid resource filenames, escaped XML entities, balanced XML angle brackets, valid `#RRGGBB`/`#AARRGGBB` hex colors, and valid entry names (including `android:` namespace prefixes for styles/themes).
   - Wired into both `BuildSystem.kt` and `OnDeviceApkBuilder.kt` before exporting/caching or running `aapt2`.

## Changed Files
- `kodra-core/src/main/kotlin/com/kodra/ide/compiler/ast/KodraAst.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/language/KodraSpec.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/compiler/parser/KodraParser.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/compiler/lang/KodraLangLowering.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/compiler/lang/KodraLangSemanticAnalyzer.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/compiler/semantic/SemanticAnalyzer.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/compiler/CompilerPipeline.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/compiler/ir/KodraIr.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/compiler/optimizer/IrOptimizer.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/builder/IrJsonSerializer.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/compiler/codegen/kotlin/KotlinCodeGenerator.kt`
- `kodra-core/src/main/kotlin/com/kodra/ide/builder/AndroidResourceValidator.kt` (new)
- `kodra-core/src/main/kotlin/com/kodra/ide/builder/ios/IosHostToolchainDetector.kt` (new)
- `kodra-core/src/main/kotlin/com/kodra/ide/builder/ios/IosStdLibGenerator.kt` (new)
- `kodra-core/src/main/kotlin/com/kodra/ide/builder/ios/IosSwiftUiGenerator.kt` (new)
- `kodra-core/src/test/kotlin/com/kodra/ide/builder/Phase4CompleteAndIosBackendTest.kt` (new)
- `app/src/main/java/com/kodra/ide/preview/KodraPreviewRuntime.kt`
- `app/src/main/java/com/kodra/ide/builder/BuildSystem.kt`
- `app/src/main/java/com/kodra/ide/builder/OnDeviceApkBuilder.kt`
- `app/src/main/java/com/kodra/ide/terminal/TerminalEngine.kt`
- `app/src/test/java/com/kodra/ide/KodraCompilerTest.kt` (updated expected `KodraSpec.actions.size` to 39)
- `feature-status.md`
- `docs/phase-reports/phase-4-part-3-complete-and-ios-backend.md` (new)

## New Dependencies
- **None.**

## Verification
- `./gradlew :kodra-core:test :app:testDebugUnitTest --console=plain` → **BUILD SUCCESSFUL (77/77 tests passed, 0 failed, 0 errors, 0 skipped)**:
  - `:kodra-core:test`: **48/48** (`Phase4CapabilitiesAndBuildTest` 5/5, `Phase4CompleteAndIosBackendTest` 6/6, `KodraLangParserTest` 7/7, `KodraLangSemanticAndLoweringTest` 6/6, `KodraLexerTest` 5/5, `KodraCoreSmokeTest` 2/2, `KodraFileFormatsTest` 7/7, `NativeExtensionsAndStdLibTest` 4/4, `KodraProjectSystemTest` 6/6)
  - `:app:testDebugUnitTest`: **29/29** (`ExampleRobolectricTest` 1/1, `ExampleUnitTest` 1/1, `KodraCompilerTest` 27/27)
- `compile_applet` → **Build succeeded - the applet is compiled**

## Known External Blockers / Deferred Items
- **Direct on-device binary `.aab` packaging:** Requires protobuf-format `aapt2 --proto-format` + `BundleConfig.pb` / `bundletool` (not bundled); exported Gradle ZIP projects build real `.aab` files via `./gradlew bundleDebug` / `./gradlew bundleRelease`.
- **Signed iOS `.app` / `.ipa` compilation & simulator launch:** Blocked in this Linux environment — requires a macOS host with Xcode, Apple iOS SDK, and signing credentials.
- **Android emulator / physical device runtime testing:** Not available in this container; generated APK/Kotlin/Swift output has been verified via JVM unit tests and compilation only.

## Next Phase
- **Phase 5: Package Manager** (package manifests, semver resolver, `kodra.lock`, local/GitHub/registry sources, SHA-256 package cache & integrity checks).
