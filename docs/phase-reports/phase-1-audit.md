# Phase 1 Engineering Report — Part 1: Initial Project Audit

Date: `2027-01-01`
Reference specification: [`goal.md`](../../goal.md)
Status tracker: [`feature-status.md`](../../feature-status.md)

## 1. What Was Inspected (Execution Paths Verified)

Inspected all 36 Kotlin source files under `app/src/main/java/com/kodra/ide/`, Gradle config, CI workflow, bundled native assets, and compiler test suite:
- **Gradle & project layout:** `settings.gradle.kts`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, `.github/workflows/build-debug-apk.yml`.
- **Language & Compiler:** `language/KodraSpec.kt`, `compiler/CompilerPipeline.kt`, `compiler/parser/KodraParser.kt`, `compiler/ast/KodraAst.kt`, `compiler/semantic/SemanticAnalyzer.kt`, `compiler/ir/KodraIr.kt`, `compiler/optimizer/IrOptimizer.kt`, `compiler/codegen/kotlin/KotlinCodeGenerator.kt`, `builder/IrJsonSerializer.kt`.
- **Core abstractions:** `core/PlatformAbstractions.kt`.
- **Build & Packaging:** `builder/BuildSystem.kt`, `builder/OnDeviceApkBuilder.kt`, `app/src/main/assets/android.jar`, `app/src/main/jniLibs/*/libaapt2.so`.
- **Storage, DB, Shell, UI:** `project/ProjectFileManager.kt`, `data/db/KodraDatabase.kt`, `terminal/TerminalEngine.kt`.
- **Tests:** `app/src/test/java/com/kodra/ide/KodraCompilerTest.kt` (25 tests).

## 2. Audit Findings Across All 18 Investigation Areas

| # | Area | Actual State | Findings / Gaps |
| --- | --- | --- | --- |
| 1 | Language syntax & parser | Partial (JSON DSL) | `JsonParser` → `KodraParser` parses JSON-schema `.kodra` files with recursive-descent `ExpressionParser`. **Not yet** a general-purpose text programming language. Secondary `.kodra` files (`KodraParser.kt:142-177`) skip `models`, `enums`, and `bottomNav`. |
| 2 | AST | Implemented (Pure Kotlin) | `KodraAst.kt` holds `KodraProgram`, models, enums, state, functions, screens, components, actions, and `SourceSpan`. No Android coupling. |
| 3 | IR | Partial (Pure Kotlin) | `KodraIr.kt` represents app/models/enums/state/functions/screens/widgets/instructions. Missing modules, imports, package deps, resources, source maps, and explicit `irVersion`/`schemaVersion` field in `IrJsonSerializer.kt`. |
| 4 | Type checking & semantic analysis | Implemented & Tested | `SemanticAnalyzer.kt` enforces `KDR2001`–`KDR3043` (nullability, generics initializers, direct enum initializers, loop depth, arity, return types). Missing: model property type checks, exhaustive enum `switch`, deep mutation generic checks, import/interface checking. |
| 5 | Compiler & codegen | Implemented (Compose Kotlin) | `KotlinCodeGenerator.kt` emits Kotlin Compose sources (`data class`, `enum class`, `NavigationBar`, `PickVisualMedia`, `KodraStdLib`). Generated Kotlin is verified by string assertions, not compiled by `kotlinc` in tests. |
| 6 | Native Android build engine | Partial | `BuildOrchestrator` supports On-Device APK, Gradle ZIP export, and Remote Gradle upload. `CompilerTarget.KOTLINC_EXPERIMENTAL` is an unreferenced enum value. No build caching or incremental builds (`kodra_build_<timestamp>` deleted after every run). |
| 7 | AAPT2 integration | Implemented (Unverified on device) | `libaapt2.so` bundled for 4 ABIs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) and verified present by test. Calls `aapt2 compile` + `link`. Cannot be executed in this container (no Android device/emulator). |
| 8 | Java/Kotlin compilation | Partial | On-device pipeline uses Eclipse ECJ `3.26.0` (`-1.8`) to compile generated `MainActivity.java` + `R.java`. No on-device Kotlin compiler. |
| 9 | D8/R8 integration | Implemented (Unverified on device) | Uses `com.android.tools:r8:8.5.35` (`D8` for debug, `R8` for release with basic ProGuard rules). |
| 10 | APK packaging & signing | **Defect / Partial** | **Finding:** `OnDeviceApkBuilder.kt:310` calls `loadOrGenerateDebugKey()` with hardcoded `"android"` password for **both DEBUG and RELEASE** builds. No user release keystore support or AAB generation exists. `ApkVerifier` runs after signing. |
| 11 | Packages & dependencies | Missing | Zero package manifest, semver resolver, lockfile, cache, integrity verification, or registry client. |
| 12 | Project & module management | Missing | `ProjectFileManager.kt` creates `screens/`, `logic/`, `assets/` instead of `src/main/`, `modules/`, `resources/`, `tests/`, `build/`, `exports/`. No module graph, cycle detection, or visibility rules. |
| 13 | Android IDE architecture | Implemented | Clean MVVM Compose app (`Dashboard`, `Docs`, `Explorer`, `Workspace` w/ wide split preview, `Settings`, `KodraIdeViewModel`). |
| 14 | Project storage & structure | Implemented | Room DB (`kodra_ide.db`, `version = 1`, `exportSchema = false`) for metadata/history + sandboxed disk files under `filesDir/kodra_projects/<safeId>` with canonical path traversal guard. |
| 15 | Runtime & standard library | **Partial / Gap** | `KodraPreviewRuntime.kt` implements 25 widgets, 35 built-ins, HTTP, prefs, haptics, `PickVisualMedia`. **Gap:** In standalone `MainActivity.java:1378`, `pick_media` only displays a Toast notice instead of launching the system picker. Camera, mic, media playback, Bluetooth, Wi-Fi, location, sensors, background work, SQLite, and notifications are missing. |
| 16 | Error reporting & diagnostics | Implemented | Structured `Diagnostic` (`code`, `severity`, `stage`, `message`, `span`, `hint`) pointing to original Kodra file/line/col. Missing source maps for runtime errors in generated code. |
| 17 | Tests & build automation | Partial | 25/25 compiler JVM tests pass. No user-facing `kodra test` runner, no on-device/emulator APK execution test, and GitHub Action `.github/workflows/build-debug-apk.yml` hasn't run on remote CI from this session. |
| 18 | APIs & integration boundaries | Partial | Compiler/core packages are **100% pure Kotlin** (0 Android/`org.json` imports), which is great! However, `settings.gradle.kts` only has `:app`, and `core/PlatformAbstractions.kt` interfaces have **zero concrete implementations** yet. |

## 3. Summary of Key Architectural Issues to Fix First

1. **Release Signing Defect (`OnDeviceApkBuilder.kt:310`)**: Never silently sign `RELEASE` builds with a hardcoded debug keystore; clearly warn/require explicit release signing configuration when targeting release.
2. **IR Schema Versioning (`IrJsonSerializer.kt`)**: Add explicit `"irVersion"` and `"compilerVersion"` fields for safe caching and compatibility checks.
3. **Multi-file Parser Gap (`KodraParser.kt:142-177`)**: Secondary `.kodra` files must also parse `models`, `enums`, and `bottomNav` (not just `screens`/`state`/`functions`).
4. **Standalone `pick_media` Gap (`OnDeviceApkBuilder.kt:1378`)**: Replace the Toast notice with a real `ACTION_OPEN_DOCUMENT` / `PickVisualMedia` intent + `onActivityResult` flow or document it honestly as preview-only until implemented.
5. **Single-module Gradle Repo (`settings.gradle.kts`)**: Extract pure-Kotlin compiler code into a shared `:kodra-core` Gradle module (later consumed by both `:app` and `:kodra-cli`) once Phase 1 stability fixes are done.
6. **Dynamic Manifest Permissions**: Stop emitting `android.permission.INTERNET` unconditionally when an app uses no HTTP/network features.

## 4. What Was Implemented in This Step

- Saved the complete master specification verbatim to [`goal.md`](../../goal.md).
- Created honest status tracker [`feature-status.md`](../../feature-status.md) using the Part 20 status states.
- Created this Phase 1 Part 1 audit report at [`docs/phase-reports/phase-1-audit.md`](phase-1-audit.md).
- No production code was modified in this audit step.

## 5. Files Changed

- Created: `/goal.md`
- Created: `/feature-status.md`
- Created: `/docs/phase-reports/phase-1-audit.md`

## 6. New Dependencies

- None.

## 7. Tests Executed & Actual Results

- Executed earlier in this session (unchanged codebase):
  - `compile_applet` → `Build succeeded - the applet is compiled`
  - `./gradlew :app:testDebugUnitTest` → `BUILD SUCCESSFUL` (25/25 tests passed)
- Note: No production code changed in this turn.

## 8. Known Limitations

- No Android emulator or ADB is available in this environment, so `OnDeviceApkBuilder` (`libaapt2.so` + ECJ + D8/R8 + `apksig`) cannot be executed end-to-end on a device here.
- Generated Kotlin projects are not compiled with a real `kotlinc` invocation during unit tests.

## 9. Next Recommended Implementation Phase

**Phase 1 — Part 2: Compiler Stability & Audit Fixes** (small, verifiable step):
1. Add explicit `"irVersion"` and `"compilerVersion"` to `IrJsonSerializer.kt` + round-trip assertion.
2. Parse `models`, `enums`, and `bottomNav` from secondary `.kodra` files in `KodraParser.kt` + multi-file test.
3. Add a `requiredPermissions` derivation pass on `IrApp` so `BuildSystem.kt` and `OnDeviceApkBuilder.kt` only declare `INTERNET` when HTTP/image URLs are actually used.
4. Implement real `ACTION_GET_CONTENT` / `PickVisualMedia` intent handling in `OnDeviceApkBuilder.kt` `MainActivity.java` (removing the Toast-only placeholder for `pick_media`).
5. Add safe release signing validation in `OnDeviceApkBuilder.kt` (explicitly flag when a release build falls back vs using a configured keystore, and never log credentials).
6. Then move on to **Phase 2** (extracting `:kodra-core`, real text-based language frontend / lexer, imports, closures, source maps).
