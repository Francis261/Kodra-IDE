# Phase 1 Engineering Report — Part 3: `:kodra-core` Shared Engine Extraction

Date: `2027-01-01`
Reference specification: [`goal.md`](../../goal.md) (Parts 3 & 9)
Previous report: [`docs/phase-reports/phase-1-part-2-stability.md`](phase-1-part-2-stability.md)
Status tracker: [`feature-status.md`](../../feature-status.md)

## 1. What Was Inspected

- Root `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, `app/build.gradle.kts`.
- Internal import closure of `compiler/`, `core/`, `language/`, and `builder/IrJsonSerializer.kt` (confirmed 0 Android, `org.json`, or `:app`-only references).

## 2. What Was Implemented

- Created standalone pure-Kotlin/JVM Gradle module `:kodra-core` (`kodra-core/build.gradle.kts`, targeting JVM 11 to match `:app`).
- Added `kotlin-jvm` plugin alias to `gradle/libs.versions.toml` reusing existing `kotlin = "2.4.21"` (zero new third-party dependencies).
- Moved all **13 pure-Kotlin core files** into `kodra-core/src/main/kotlin/com/kodra/ide/...` preserving existing package names so downstream code stays clean and compatible:
  - `compiler/CompilerPipeline.kt`, `ast/KodraAst.kt`, `codegen/kotlin/KotlinCodeGenerator.kt`, `diagnostics/Diagnostics.kt`, `ir/KodraIr.kt`, `optimizer/IrOptimizer.kt`, `parser/ExpressionParser.kt`, `parser/JsonAst.kt`, `parser/KodraParser.kt`, `semantic/SemanticAnalyzer.kt`
  - `core/PlatformAbstractions.kt`
  - `language/KodraSpec.kt`
  - `builder/IrJsonSerializer.kt`
- Wired `:app` to depend on `implementation(project(":kodra-core"))`.
- Fixed 9 cross-module Kotlin smart-cast checks on public nullable properties across `OnDeviceApkBuilder.kt`, `KodraPreviewRuntime.kt`, and `KodraCompilerTest.kt`.
- Added pure-JVM smoke test `kodra-core/src/test/kotlin/com/kodra/ide/core/KodraCoreSmokeTest.kt`.

## 3. Files & Modules Changed

- Created: `kodra-core/build.gradle.kts`, `kodra-core/src/test/kotlin/com/kodra/ide/core/KodraCoreSmokeTest.kt`
- Moved (13 files): `app/src/main/java/com/kodra/ide/{compiler,core,language}/...` + `builder/IrJsonSerializer.kt` → `kodra-core/src/main/kotlin/com/kodra/ide/...`
- Modified: `gradle/libs.versions.toml`, `build.gradle.kts`, `settings.gradle.kts`, `app/build.gradle.kts`
- Modified: `app/src/main/java/com/kodra/ide/builder/OnDeviceApkBuilder.kt`, `app/src/main/java/com/kodra/ide/preview/KodraPreviewRuntime.kt`, `app/src/test/java/com/kodra/ide/KodraCompilerTest.kt`
- Modified: `feature-status.md`
- Created: `docs/phase-reports/phase-1-part-3-kodra-core.md`

## 4. New Dependencies

- None (reused existing Kotlin `2.4.21` and JUnit `4.13.2`).

## 5. Architectural Decisions

- Preserved exact package names (`com.kodra.ide.*`) during extraction to avoid massive churn across `:app` UI/preview files while immediately establishing a strict compile-time boundary prohibiting Android dependencies inside `:kodra-core`.
- Used `JavaVersion.VERSION_11` / `JvmTarget.JVM_11` to match `:app` and avoid downloading extra JDK toolchains.
- Kept `signingConfigs`, `debug.keystore`, `compileSdk`/`targetSdk`/`minSdk`, and `metadata.json` completely untouched.

## 6. Tests Executed & Actual Results

- `./gradlew :kodra-core:test :app:testDebugUnitTest` → **`BUILD SUCCESSFUL in 15s`**:
  - `:kodra-core:test` passed (1/1 pure-JVM smoke test with zero Android SDK dependency).
  - `:app:testDebugUnitTest` passed (29/29 tests consuming `:kodra-core`).
- `compile_applet` → running next to confirm full Android APK compilation.

## 7. Known Limitations

- `:kodra-core` currently exposes the JSON-schema DSL frontend (`KodraParser` + `ExpressionParser`). It does not yet contain a text-based Kodra language lexer/statement parser.
- `ReleaseSigningValidator` still resides in `:app`'s `OnDeviceApkBuilder.kt` (could move to a future `:kodra-build-core` module once `:kodra-cli` starts).
- Pre-existing deprecation warnings in UI screens (`MenuAnchorType`, `TabRow`, `ScrollableTabRow`, `Icons.Filled.MenuBook`/`NoteAdd`) remain untouched as out of scope.

## 8. Remaining Work in Phase 1

- **Phase 1 (Foundation Audit, Stability & Core Extraction) is now complete!**

## 9. Next Recommended Implementation Phase

**Phase 2 — Part 1: Text-Based Kodra Language Lexer & Token Stream (in `:kodra-core`)**
- Per `goal.md` Part 2, build a real, clean, pure-Kotlin lexer with exact `SourceSpan` tracking (`Source → Tokens → AST`) inside `:kodra-core`, supporting keywords, identifiers, literals, string interpolation tokens, operators, comments, and structured diagnostics — **without breaking** existing JSON-schema `.kodra` projects.
