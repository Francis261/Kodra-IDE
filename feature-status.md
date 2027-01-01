# Kodra Feature Status Tracker

Last updated: `2027-01-01` (Phase 4 — Part 1 Native Android Capabilities, Adaptive Icons & Build Cache complete)
Master specification: [`goal.md`](goal.md)
Latest phase report: [`docs/phase-reports/phase-4-part-1-android-capabilities.md`](docs/phase-reports/phase-4-part-1-android-capabilities.md)

Status legend (per `goal.md` Part 20 — never confuse `IMPLEMENTED` with `VERIFIED`):
- `NOT STARTED` — No implementation yet.
- `IN PROGRESS` — Partially implemented or actively being built.
- `IMPLEMENTED` — Code exists and compiles, but not yet end-to-end verified in target environment.
- `VERIFIED` — Verified by executed automated tests and/or confirmed runtime evidence.
- `BLOCKED` — Cannot proceed without resolving an explicit external blocker or prerequisite.

---

## Phase 1: Foundation Audit & Compiler Stability

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Codebase & execution-path audit (Part 1) | VERIFIED | Documented in `docs/phase-reports/phase-1-audit.md`. |
| Pure-Kotlin compiler isolation | VERIFIED | Zero `android.*` / `org.json.*` imports in `compiler/`, `core/`, `language/`, `IrJsonSerializer.kt`. |
| Multi-module Gradle split (`:kodra-core` vs `:app`) | VERIFIED | Pure-Kotlin/JVM `:kodra-core` module extracted (13 source files + `KodraCoreSmokeTest`). Both `:kodra-core:test` and `:app:testDebugUnitTest` (29/29) pass. |
| JSON/Schema parser & `SourceSpan` tracking (`JsonAst.kt`, `KodraParser.kt`) | VERIFIED | Tested by `KodraCompilerTest` (line/column diagnostics, trailing comma, formatting). |
| Expression parser (`ExpressionParser.kt`) | VERIFIED | Precedence, ternary, modulo, interpolation, member/index/call tested in `KodraCompilerTest`. |
| Secondary `.kodra` file parsing (`models`, `enums`, `bottomNav`) | VERIFIED | `KodraParser.kt` now extracts `models`, `enums`, and `bottomNav` from secondary `.kodra` / `screens/*.json` files; verified by unit test. |
| Semantic analyzer & type checker (`SemanticAnalyzer.kt`) | VERIFIED | `KDR2001`–`KDR3043` incl. `KDR2032`, `KDR2070`, `KDR3002`–`KDR3005`, `KDR3013`, `KDR3043` tested (29/29 pass). |
| Typed IR v1.4 (`KodraIr.kt`) & `IrJsonSerializer.kt` | VERIFIED | `IrJsonSerializer.kt` emits explicit `"irVersion": "1.4"`, `"compilerVersion": "1.4"`, and `"requiredPermissions"`; verified by round-trip tests. |
| IR optimizer (`IrOptimizer.kt`) | VERIFIED | Folding, const prop, dead widget/branch/loop/fn/screen removal, inlining, HOF folding, and post-opt `requiredPermissions` recompute tested. |
| Compose Kotlin code generator (`KotlinCodeGenerator.kt`) | IMPLEMENTED | Emits Kotlin files & Gradle project ZIP (asserted via string checks in tests; generated project not compiled with `kotlinc` in CI). |
| On-device APK builder (`OnDeviceApkBuilder.kt`) | IMPLEMENTED | Bundles `libaapt2.so` (4 ABIs) + `android.jar` (verified by test); ECJ/D8/R8/apksig pipeline exists, **not end-to-end executed on device/emulator**. |
| Release signing validation (`ReleaseSigningValidator`) | VERIFIED | Refuses silent debug-key signing for `RELEASE` builds and validates `KODRA_RELEASE_*` env vars without leaking secrets (unit tested; real keystore signing still unverified on device). |
| `pick_media` in generated standalone APK runtime | IMPLEMENTED | Standalone `MainActivity.java` now launches zero-permission `Intent.ACTION_OPEN_DOCUMENT` with `onActivityResult` + `onSuccess` callback (not yet executed on device/emulator). |
| Compiler unit test suite (`KodraCompilerTest.kt`) | VERIFIED | 29/29 JVM unit tests pass via `./gradlew :app:testDebugUnitTest`. |
| CI debug APK workflow (`.github/workflows/build-debug-apk.yml`) | IMPLEMENTED | Updated for direct `sdkmanager --licenses`; remote GitHub Actions execution not yet verified here. |

## Phase 2: Language Completeness

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| JSON-schema DSL (v1.4: 25 widgets, 38 actions, 35 built-ins) | VERIFIED | Covered by `KodraCompilerTest` and synced docs. |
| Text-based Kodra lexer & token stream (`KodraLexer.kt`) | VERIFIED | Pure-Kotlin lexer in `:kodra-core` with `KodraSourceFormat.detect()`, 48 keywords, operators, nested block comments, hex/bin/scientific numbers, nested `${...}` interpolation, and `KDR0001`–`KDR0007` diagnostics. 5/5 tests in `KodraLexerTest` pass. |
| Text-based Kodra language syntax (lexer → AST → parser → semantic → IR) | VERIFIED | Pure text-based `.kod` apps compile end-to-end into `IrApp` and Kotlin (`KodraLexer` 5/5, `KodraLangParser` 7/7, `KodraLangSemanticAndLoweringTest` 6/6). Richer IR dispatch (inheritance/vtables/`async`/component expansion) reports honest `KDR1093`. |
| User-defined `models` (structs) & `enums` | VERIFIED | Tested (`data class`, `enum class`, `KDR2032`, `KDR3005`, plus `.kod` `struct`/`enum` lowering). |
| Interfaces / protocols & access modifiers | IN PROGRESS | `interface`, `pub`/`private`/`internal`, `export`, `extends`/`implements` checked statically (`KDR2203`–`KDR2206`); runtime dispatch vtables await richer IR (`KDR1093`). |
| Generic collections (`array<T>`, `object<K, V>`) | VERIFIED | Initializer validation tested (`KDR3003`, `KDR3004`); deep mutation checking still partial. |
| First-class closures / lambdas | IN PROGRESS | Lambdas parsed & lexically scope-checked; runtime closure IR lowering awaits richer IR. |
| Imports & exports across files/modules | VERIFIED | `KodraLangParser` + `KodraSourceDiscovery` + `KodraLangSemanticAnalyzer` resolve imports, detect cycles (`KDR1095`), and enforce `export`/`pub` visibility (`KDR2203`). |
| Async/await & structured error handling | IN PROGRESS | `try`/`catch` lowers to IR and `await` outside `async fn` is rejected (`KDR3205`); general `Future<T>` / coroutine IR lowering awaits future phase (`KDR1093`). |
| Source maps (Kodra → generated Kotlin/Java) | NOT STARTED | Diagnostics map to `.kod`/JSON spans; no runtime stack-trace source map yet. |
| Official file extensions (`.kod`, `.kodra`, `.kmod`, `.kpkg`, `.klock`, `kodra.json`) & validators | VERIFIED | `KodraFileFormats.kt` + `KodraParser.kt` enforce `.kod`, reject `.kd` (`KDR1091`), guard `.kpkg` (`KDR1080`), validate `.kmod`/`kodra.lock`/`kodra.json`, resolve imports, detect cycles (`KDR1095`), preserve `.kodra` (`KDR1090`), and plan non-destructive migration. 7/7 tests in `KodraFileFormatsTest` pass. |
| IDE `.kod` support (templates, icons, lexer-based syntax highlighting, symbols, `kodra files/migrate`, `ACTION_VIEW`) | IMPLEMENTED | Built & compiled cleanly (`compile_applet`, 29/29 `:app` tests pass); UI/file-manager launch not yet emulator-verified. |
| Exhaustive `switch` / `match` & model field type checking | IN PROGRESS | Enum `match` exhaustiveness warning (`KDR3207`) verified in `.kod` semantic analyzer; chained field-type inference pending. |

## Phase 3: Project & Module System

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Standardized project layout (`src/main`, `modules/`, `packages/`, `assets/`, `resources/`, `tests/`, `build/`, `exports/`) | IMPLEMENTED | `ProjectFileManager.kt` creates `KodraFileFormats.STANDARD_DIRECTORIES` and `ProjectTemplates.kt` emits `src/main/*.kod` (not yet emulator-verified). |
| Module manifest, exports, visibility & dependency graph | VERIFIED | `KodraModuleGraphBuilder` in `:kodra-core` discovers `.kmod`, collects `.kod` files, computes deterministic topological order, and checks `KDR1310`–`KDR1313` (6/6 tests in `KodraProjectSystemTest` pass). `kodra modules` command added to `TerminalEngine.kt`. |
| Incremental module compilation & caching | VERIFIED | Pure-JVM SHA-256 `KodraIncrementalCache` plans `COMPILED`/`CACHE_HIT`/`INVALIDATED_SELF`/`INVALIDATED_DEP` and serializes `build/module-cache.index` (unit tested in `KodraProjectSystemTest`; on-device APK cache wiring pending Phase 4). |

## Phase 4: Native Android Capabilities

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Dynamic manifest permissions based on APIs used | VERIFIED | `IrPermissionAnalyzer.deriveCapabilities()` + `PlatformCapabilityMapper` compute least-privilege `requiredCapabilities` & `requiredPermissions` post-optimization; Creator Program permission audit included (`Phase4CapabilitiesAndBuildTest` 5/5). |
| Build modes: Debug APK / Release APK | IMPLEMENTED | Debug uses debug keystore; Release requires `KODRA_RELEASE_*` env vars via `ReleaseSigningValidator` (not yet executed against a real keystore on device). |
| Build mode: AAB output | IN PROGRESS | Exported Gradle ZIP projects document `./gradlew bundle<BuildType>`; direct on-device protobuf `.aab` packaging is not yet implemented (`bundletool` not bundled). |
| Build caching & incremental APK builds | IMPLEMENTED | Pure-Kotlin SHA-256 `AndroidBuildCache` unit tested (`Phase4CapabilitiesAndBuildTest`) and wired into `OnDeviceApkBuilder.kt` (`kodra_build_cache/.../build_cache.index`); on-device cache hit execution not yet emulator-verified. |
| Native Android stdlib (lifecycle, nav, clipboard, share, HTTP, prefs, haptic, PickVisualMedia in preview) | IN PROGRESS | Implemented partially across `KodraPreviewRuntime` and `MainActivity.java`; camera, mic, media playback, Bluetooth, Wi-Fi, location, sensors, background work, SQLite, notifications not started. |
| Native extension binding layer (Java/Kotlin interop) | NOT STARTED | Planned for Phase 4 — Part 2. |
| Custom app icon & splash screen generation | VERIFIED | Pure-Kotlin `AndroidIconAndSplashGenerator` emits API 26+ adaptive icons, API 33+ monochrome layer, and Android 12+ `values-v31/styles.xml` with safe color fallback & XML escaping (unit tested; wired into both `BuildSystem.kt` and `OnDeviceApkBuilder.kt`). |

## Phase 5: Package Manager

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Package manifest, semver resolver, `kodra.lock` | NOT STARTED | No package manager code exists yet. |
| Package sources (registry, GitHub, local) | NOT STARTED | Not started. |
| Local cache & SHA-256 integrity checks | NOT STARTED | Not started. |

## Phase 6: Cross-Platform CLI

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Shared `:kodra-core` + standalone `:kodra-cli` module | IN PROGRESS | `:kodra-core` is extracted and verified (`:kodra-core:test`); `:kodra-cli` module is not started yet. |
| Linux / Windows / macOS CLI binaries & installers | NOT STARTED | Only in-IDE sandboxed `TerminalEngine.kt` exists today. |
| `kodra dev` watch mode | NOT STARTED | Not started. |

## Phase 7: Official Package Registry (`packages.kodra.dev`)

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Registry API, database, storage abstraction, auth & web UI | NOT STARTED | Not started. |

## Phase 8: Developer Tools & Testing Framework

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| IDE Editor, Explorer, Diagnostics, Quick-fixes, Docs/Changelog, Split Preview, Log Console | IMPLEMENTED | Builds cleanly via `compile_applet`; UI not emulator-verified here. |
| Source-level debugger, breakpoints, profiling | NOT STARTED | Not started. |
| Kodra user-project test framework (`kodra test`) | NOT STARTED | Existing tests test the compiler itself, not user `.kodra` test suites. |

## Native iOS Support (Added Requirement — Cross-Platform)

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Platform-neutral target & capability contracts (`PlatformTargets.kt` in `:kodra-core`) | VERIFIED | Pure-Kotlin `KodraPlatform`, `PlatformCapability`, `IosProjectConfig`, `PlatformCompatibility` added and unit tested. |
| Platform-neutral IR capabilities (mapping to Android permissions / iOS entitlements) | VERIFIED | `IrApp.requiredCapabilities` + `PlatformCapabilityMapper` map every `PlatformCapability` to least-privilege Android permissions and iOS `Info.plist`/frameworks; serialized in `IrJsonSerializer` (`Phase4CapabilitiesAndBuildTest` 5/5). |
| Multi-platform `kodra.json` (`platforms`, `ios`, `android` config blocks) | VERIFIED | `KodraProjectManifestParser` in `:kodra-core` parses `android` and `ios` (`IosProjectConfig`), defaults omitted `platforms` to `[android]`, checks `KDR1301`–`KDR1304` incl. secret hygiene warning (verified in `KodraProjectSystemTest`). |
| iOS Swift/SwiftUI backend & Xcode project generator | NOT STARTED | Planned for Phase 4b (`docs/phase-reports/ios-architecture-addendum.md`). |
| iOS native standard library (Keychain, CoreLocation, AVFoundation, etc.) | NOT STARTED | Planned for Phase 4b. |
| iOS toolchain detection & CLI (`kodra doctor/build/run ios`) | NOT STARTED | Planned for Phase 6; requires macOS + Xcode for native compilation/signing/IPA. |
| Signed `.app` / `.ipa` build & simulator/device launch | BLOCKED | Requires macOS host with Xcode, Apple SDK, and signing credentials (unavailable in this Linux container). |

## Phase 9: Hardening & Release Readiness

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Full regression, cross-platform, security, performance & migration tests | NOT STARTED | Scheduled after Phases 2–8. |
| Comprehensive ecosystem docs (19 topics from Part 14) | IN PROGRESS | Language guide, logic ref, compiler progress, and changelog exist (`kodra-logic.md`, `compiler-progress.md`, `CHANGELOG.md`, `KodraDocsRepository.kt`). |
