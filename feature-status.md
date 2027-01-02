# Kodra Feature Status Tracker

Last updated: `2027-01-02` (Native `.kod` DSL + `kodra.toml` v1.6 migration & showcase templates)
Master specification: [`goal.md`](goal.md)
Native DSL migration plan: [`docs/kodra-native-dsl-migration-plan.md`](docs/kodra-native-dsl-migration-plan.md)
Latest phase report: [`docs/phase-reports/phase-9-hardening-and-release-readiness.md`](docs/phase-reports/phase-9-hardening-and-release-readiness.md)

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
| IR optimizer (`IrOptimizer.kt`) | VERIFIED | Folding, const prop, local CSE (`applyLocalCse` with mutation/barrier invalidation), dead widget/branch/loop/fn/screen removal, inlining, HOF folding, and post-opt `requiredPermissions` recompute tested (`Phase9HardeningAndExamplesTest` 4/4). |
| Compose Kotlin code generator (`KotlinCodeGenerator.kt`) | IMPLEMENTED | Emits Kotlin files & Gradle project ZIP (asserted via string checks in tests; generated project not compiled with `kotlinc` in CI). |
| On-device APK builder (`OnDeviceApkBuilder.kt`) | IMPLEMENTED | Bundles `libaapt2.so` (4 ABIs) + `android.jar` (verified by test); ECJ/D8/R8/apksig pipeline exists, **not end-to-end executed on device/emulator**. |
| Release signing validation (`ReleaseSigningValidator`) | VERIFIED | Refuses silent debug-key signing for `RELEASE` builds and validates `KODRA_RELEASE_*` env vars without leaking secrets (unit tested; real keystore signing still unverified on device). |
| `pick_media` in generated standalone APK runtime | IMPLEMENTED | Standalone `MainActivity.java` now launches zero-permission `Intent.ACTION_OPEN_DOCUMENT` with `onActivityResult` + `onSuccess` callback (not yet executed on device/emulator). |
| Compiler unit test suite (`KodraCompilerTest.kt`) | VERIFIED | 29/29 JVM unit tests pass via `./gradlew :app:testDebugUnitTest`. |
| CI debug APK workflow (`.github/workflows/build-debug-apk.yml`) | IMPLEMENTED | Updated for direct `sdkmanager --licenses`; remote GitHub Actions execution not yet verified here. |

## Phase 2: Language Completeness

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| JSON-schema DSL (v1.4: 25 widgets, 39 actions, 35 built-ins) | VERIFIED | Covered by `KodraCompilerTest` (incl. `nativeCall`) and synced docs. |
| Text-based Kodra lexer & token stream (`KodraLexer.kt`) | VERIFIED | Pure-Kotlin lexer in `:kodra-core` with `KodraSourceFormat.detect()`, 48 keywords, operators, nested block comments, hex/bin/scientific numbers, nested `${...}` interpolation, and `KDR0001`–`KDR0007` diagnostics. 5/5 tests in `KodraLexerTest` pass. |
| Text-based Kodra language syntax (lexer → AST → parser → semantic → IR) | VERIFIED | Pure text-based `.kod` apps compile end-to-end into `IrApp`, Kotlin, and SwiftUI (`NativeDslAndTomlTest`). Reusable `component` expansion, reactive `computed` getters, `async`/`suspend`, and 2D/3D `canvas` lower directly. Remaining inheritance/vtables/closures report honest `KDR1093`. |
| User-defined `models` (structs) & `enums` | VERIFIED | Tested (`data class`, `enum class`, `KDR2032`, `KDR3005`, plus `.kod` `struct`/`enum` lowering). |
| Interfaces / protocols & access modifiers | IN PROGRESS | `interface`, `pub`/`private`/`internal`, `export`, `extends`/`implements` checked statically (`KDR2203`–`KDR2206`); runtime dispatch vtables await richer IR (`KDR1093`). |
| Generic collections (`array<T>`, `object<K, V>`) | VERIFIED | Initializer validation tested (`KDR3003`, `KDR3004`); deep mutation checking still partial. |
| First-class closures / lambdas | IN PROGRESS | Lambdas parsed & lexically scope-checked; runtime closure IR lowering awaits richer IR. |
| Imports & exports across files/modules | VERIFIED | `KodraLangParser` + `KodraSourceDiscovery` + `KodraLangSemanticAnalyzer` resolve imports, detect cycles (`KDR1095`), and enforce `export`/`pub` visibility (`KDR2203`). |
| Async/await & structured error handling | VERIFIED | `try`/`catch` lowers to IR; `async fun` lowers to `suspend fun` + `launchAsync` (Kotlin) and `async` + `Task { await ... }` (SwiftUI), verified in `NativeDslAndTomlTest`. `await` outside `async fn` is rejected (`KDR3205`). |
| Native 2D/3D `canvas` rendering & one-tap JSON→`.kod` UI | IMPLEMENTED | Compose `Canvas`, SwiftUI `Canvas`, and live preview 2D/3D wireframe renderers + Inspector **Migrate to .kod** dialog compile cleanly and pass JVM unit tests. Physical device/emulator and macOS Xcode execution are unavailable in this cloud container. |
| Source maps (Kodra → generated Kotlin/Java) | VERIFIED | `KodraSourceMap` / `KodraSourceMapBuilder` in `:kodra-core` maps generated Kotlin lines back to `.kod`/`.kodra` file/line/column/symbol, supports JSON round-trip & stack-trace symbolication, and is wired into `kodra sourcemap` in CLI & IDE (`Phase8DevToolsAndTestFrameworkTest` 4/4). |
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
| Native Android stdlib (lifecycle, nav, clipboard, share, HTTP, prefs, haptic, PickVisualMedia, plus generated SDK wrappers) | VERIFIED | `AndroidStdLibGenerator` in `:kodra-core` emits 11 real Android SDK wrapper modules (`kodra:permissions`, `device`, `notifications`, `database`, `sensors`, `location`, `media`, `audio`, `camera`, `bluetooth`, `background`) scoped strictly to `PlatformCapability` with least-privilege permissions (unit tested in `NativeExtensionsAndStdLibTest` 4/4 and wired into `BuildSystem.kt`). Runtime execution on Android device/emulator not yet verified. |
| Native extension binding layer (Java/Kotlin interop + `nativeCall`) | VERIFIED | `NativeExtensions.kt` + end-to-end `nativeCall` across JSON/`.kod` parser, AST, `SemanticAnalyzer` (`KDR1413`/`KDR1414`), `IrInstruction.NativeCall`, `IrOptimizer`, `IrJsonSerializer`, `KotlinCodeGenerator`, and honest `KodraPreviewRuntime` fallback (`NativeExtensionsAndStdLibTest` 4/4, `Phase4CompleteAndIosBackendTest` 6/6). |
| Android resource validation (`AndroidResourceValidator`) | VERIFIED | Pure-Kotlin preflight validator (`KDR1501`–`KDR1506`) checks resource filenames, XML entities/angle brackets, hex colors, and entry names (allowing `android:` style attr prefixes). Wired into `BuildSystem.kt` and `OnDeviceApkBuilder.kt`. |
| Custom app icon & splash screen generation | VERIFIED | Pure-Kotlin `AndroidIconAndSplashGenerator` emits API 26+ adaptive icons, API 33+ monochrome layer, and Android 12+ `values-v31/styles.xml` with safe color fallback & XML escaping (unit tested; wired into both `BuildSystem.kt` and `OnDeviceApkBuilder.kt`). |

## Phase 5: Package Manager

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Package manifest, semver resolver, `kodra.lock` | VERIFIED | Pure-Kotlin `SemVer`/`SemVerRange`, `KodraPackageManifestParser`, `DependencyResolver` (transitive resolution, conflicts `KDR1612`, cycles `KDR1615`, engine/platform compatibility `KDR1610`–`KDR1611`), and `KodraLockfileCodec` validated against `KodraFormatValidator.validateLockfile` (`Phase5PackageManagerTest` 6/6). |
| Package sources (registry, GitHub, local) | IN PROGRESS | `PackageSource` abstraction (`registry:`, `github:`, `local:` with traversal guard), `LocalPackageDirectoryProvider`, and live HTTP `RemoteRegistryPackageProvider` (`RegistryClient.kt`) are verified against `:kodra-registry`. Live GitHub Release downloader and public `packages.kodra.dev` domain hosting await deployment. |
| Local cache & SHA-256 integrity checks | VERIFIED | `KodraPackageCache` implements atomic temp-file writes, SHA-256 verification on put/get, corruption detection, pruning, and `PackageSecurityAuditor` (deprecation `KDR1613`, unverified publisher `KDR1614`, prohibited permissions `KDR1616`, tampered lock `KDR1620`). Wired to `kodra pkg` in `TerminalEngine.kt`. |

## Phase 6: Cross-Platform CLI

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Shared `:kodra-core` + standalone `:kodra-cli` module | VERIFIED | Pure-Kotlin/JVM `:kodra-cli` application module wired directly to `:kodra-core` with `version`, `help`, `create`, `init`, `check`, `ast`, `ir`, `optimize`, `modules`, `extensions`, `capabilities`, `pkg`, `build`, `dev`, `clean`, `doctor`, `--json` CI mode, and exit codes `0`/`1`/`2`/`3` (`KodraCliTest` 4/4; total 87/87 JVM tests). |
| Linux / Windows / macOS CLI binaries & installers | IN PROGRESS | `./gradlew :kodra-cli:installDist` builds runnable cross-platform launch scripts (`kodra` for Linux/macOS and `kodra.bat` for Windows, smoke-tested on Linux). Remote curl/PowerShell installers and native OS binary installers await a release distribution host. |
| `kodra dev` watch mode | VERIFIED | Incremental `kodra dev [--once]` watcher implemented in `:kodra-cli` using tree SHA-256 digests and `--once` CI mode (verified via `KodraCliTest`). Recompiles/checks on file changes; does not claim fake live hot reload. |

## Phase 7: Official Package Registry (`packages.kodra.dev`)

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Registry API, database, storage abstraction, auth & web UI | VERIFIED | Pure-Kotlin/JVM `:kodra-registry` server implementing REST API v1 (search, details, versions, compatibility, download + SHA-256, immutable publish, metadata update `PATCH`/`PUT`, owners, reports, categories, publisher profiles), swappable `RegistryMetadataStore` (`FileRegistryMetadataStore`) & `PackageArtifactStorage` (`LocalArtifactStorage`), PBKDF2-HMAC-SHA256 auth + SHA-256-hashed `kdr_` API tokens + recovery/revocation, rate limiter, `.kpkg` ZIP validator, and XSS-escaped HTML search UI (`KodraRegistryIntegrationTest` 3/3; total 90/90 JVM tests). Public production hosting at `packages.kodra.dev` and SQL/S3 adapters are external deployment steps. |

## Phase 8: Developer Tools & Testing Framework

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| IDE Editor, Explorer, Diagnostics, Quick-fixes, Docs/Changelog, Split Preview, Log Console | IMPLEMENTED | Builds cleanly via `compile_applet`; `kodra test`, `kodra report`, and `kodra sourcemap` added to `TerminalEngine.kt`. UI not emulator-verified here. |
| Source-level diagnostics, source maps & build profiling | IN PROGRESS | `KodraSourceMap` (`--lookup`, symbolication) and `KodraBuildReport` (stage timings, IR/codegen metrics, capability audit, JSON/text) are verified (`kodra report`, `kodra sourcemap`). Live JDWP/device breakpoints and live runtime CPU/memory profiling remain deferred (require attached device/emulator). |
| Kodra user-project test framework (`kodra test`) | VERIFIED | Pure-JVM `KodraTestRunner` in `:kodra-core` discovers `tests/*.kod` and `*_test.kod`, loads cross-file helper functions, executes `fn test_*()` with real assertions (`assertTrue`, `assertFalse`, `assertEq`, `assertNeq`, `assertNull`, `assertNotNull`, `fail`), step/recursion guards, exact failure locations, and CI-ready `--json` output (verified in `:kodra-core` 58/58 and `:kodra-cli` 5/5; total 95/95 JVM tests). |

## Native iOS Support (Added Requirement — Cross-Platform)

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Platform-neutral target & capability contracts (`PlatformTargets.kt` in `:kodra-core`) | VERIFIED | Pure-Kotlin `KodraPlatform`, `PlatformCapability`, `IosProjectConfig`, `PlatformCompatibility` added and unit tested. |
| Platform-neutral IR capabilities (mapping to Android permissions / iOS entitlements) | VERIFIED | `IrApp.requiredCapabilities` + `PlatformCapabilityMapper` map every `PlatformCapability` to least-privilege Android permissions and iOS `Info.plist`/frameworks; serialized in `IrJsonSerializer` (`Phase4CapabilitiesAndBuildTest` 5/5). |
| Multi-platform `kodra.json` (`platforms`, `ios`, `android` config blocks) | VERIFIED | `KodraProjectManifestParser` in `:kodra-core` parses `android` and `ios` (`IosProjectConfig`), defaults omitted `platforms` to `[android]`, checks `KDR1301`–`KDR1304` incl. secret hygiene warning (verified in `KodraProjectSystemTest`). |
| iOS Swift/SwiftUI backend & Xcode project generator | VERIFIED | `IosSwiftUiGenerator` in `:kodra-core` emits genuine Swift 5.9+/SwiftUI `Package.swift`, `project.yml`, `@main App`, `Models.swift`, `AppStateStore.swift`, `ContentView.swift`, screen views, `Info.plist`, entitlements, `Assets.xcassets`, and Swift extension bridges (`Phase4CompleteAndIosBackendTest` 6/6; wired to `kodra export ios`). Swift compilation itself requires macOS/Xcode. |
| iOS native standard library (Keychain, CoreLocation, AVFoundation, etc.) | VERIFIED | `IosStdLibGenerator` in `:kodra-core` emits 11 capability-scoped real Apple SDK Swift wrapper modules (`Keychain`, `Permissions`, `Notifications`, `SQLite`, `Sensors`, `Location`, `MediaPlayer`, `AudioRecorder`, `Camera`, `Bluetooth`, `BackgroundTasks`). Unit tested in `Phase4CompleteAndIosBackendTest`. |
| iOS toolchain detection & CLI (`kodra doctor/export ios`) | VERIFIED | `IosHostToolchainDetector` honestly reports macOS/Xcode availability vs non-macOS blockers; `kodra doctor ios` and `kodra export ios` added to `TerminalEngine.kt`. Standalone `:kodra-cli` remains Phase 6. |
| Signed `.app` / `.ipa` build & simulator/device launch | BLOCKED | Requires macOS host with Xcode, Apple SDK, and signing credentials (unavailable in this Linux container). |

## Phase 9: Hardening & Release Readiness

| Subsystem | Status | Evidence / Notes |
| --- | --- | --- |
| Full regression, cross-platform, security, performance & migration tests | VERIFIED | `Phase9HardeningAndExamplesTest` (4/4) verifies 16-module `std.*` catalog & runtime security (`KodraStdCrypto`, root-confined `KodraStdFs`, URL allowlist, `KodraStdLogging.redact`, `KodraStdAsync.withTimeout`), `StructuredJsonExprParser` (typed `op` AST + legacy `${...}` compatibility), `IrOptimizer.applyLocalCse`, Counter (Android+iOS+dead-screen pruning+sourcemap+report+<2000ms), Calculator (`.kod` tests), and Legacy v1.0 REST least-privilege check. Total: **99/99 JVM tests** (`:kodra-core` 62, `:kodra-cli` 5, `:kodra-registry` 3, `:app` 29), `compile_applet` succeeded, `:kodra-cli:installDist` & `:kodra-registry:installDist` verified. |
| Modular standard library (`std.*` — 16 modules) | VERIFIED | `KodraStdLib.kt` defines all 16 `std.*` module specs (`std.core`..`std.testing`) with pure-Kotlin/JVM implementations for crypto (JDK SHA-256/512, HmacSHA256, `SecureRandom`, `MessageDigest.isEqual`, Base64), math, collections, JSON, time, logging redaction, root-confined fs, allowlisted HTTP/HTTPS, and async timeout guard. |
| Structured JSON expression nodes (`StructuredJsonExprParser.kt`) | VERIFIED | Parses typed `op`-based JSON expression ASTs (`const`, `var`, binary, `not`/`neg`, `if`/`ternary`, `call`, `member`, `index`, `object`) while keeping legacy `"${count} >= 10"` strings backward compatible. |
| Headless ecosystem CI workflow template | IMPLEMENTED | `.github/workflows/kodra-ecosystem-ci.yml` runs `:kodra-core:test`, `:kodra-cli:test`, `:kodra-registry:test`, `installDist`, and `kodra version` smoke check. Remote GitHub Actions execution not yet verified in this container. |
| Comprehensive ecosystem docs (19 topics from Part 14) | VERIFIED | `docs/README.md` indexes all 19 ecosystem topics from `goal.md` Part 14 mapped directly to existing repository documentation and phase reports. |
