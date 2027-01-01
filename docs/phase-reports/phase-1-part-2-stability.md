# Phase 1 Engineering Report — Part 2: Compiler Stability & Audit Fixes

Date: `2027-01-01`
Reference specification: [`goal.md`](../../goal.md)
Previous report: [`docs/phase-reports/phase-1-audit.md`](phase-1-audit.md)
Status tracker: [`feature-status.md`](../../feature-status.md)

## 1. What Was Inspected

- `KodraIr.kt` (`IrApp`, `IrInstruction`, `IrBuilder`)
- `IrOptimizer.kt` (`optApp` final assembly)
- `KodraParser.kt` (multi-file `.kodra` merging loop)
- `IrJsonSerializer.kt` (JSON header output)
- `BuildSystem.kt` (`AndroidProjectGenerator.assembleGradleProject`)
- `OnDeviceApkBuilder.kt` (signing selection, `buildManifestXml`, embedded Java 8 `MainActivity.java` `pick_media` and `onActivityResult`)

## 2. What Was Implemented

1. **Explicit IR schema versioning (`IrJsonSerializer.kt`):**
   - Added `IR_SCHEMA_VERSION = "1.4"` and emitted `"irVersion"`, `"compilerVersion"`, and `"requiredPermissions"` (when non-empty).
2. **Multi-file parsing completeness (`KodraParser.kt`):**
   - Extracted `parseBottomNav` and invoked `parseModels`, `parseEnums`, and `parseBottomNav` on secondary `.kodra` and `screens/*.json` files.
3. **Least-privilege dynamic permission derivation (`KodraIr.kt`, `IrOptimizer.kt`, `BuildSystem.kt`, `OnDeviceApkBuilder.kt`):**
   - Added `IrApp.requiredPermissions` and pure-Kotlin `IrPermissionAnalyzer.derive(app)` (scans live instructions and `image` widget URLs recursively).
   - Recomputes `requiredPermissions` after optimization so dead `httpGet`/`httpPost` branches drop `INTERNET`.
   - Both `AndroidProjectGenerator` and `OnDeviceApkBuilder.buildManifestXml` now emit only derived permissions.
4. **Real standalone `pick_media` flow (`OnDeviceApkBuilder.kt` embedded `MainActivity.java`):**
   - Replaced Toast-only placeholder with zero-permission `Intent.ACTION_OPEN_DOCUMENT` (`CATEGORY_OPENABLE`, MIME filter for `image/*`, `video/*`, `*/*`), `startActivityForResult`, and `onActivityResult` that stores the chosen URI into `targetVar`, invokes `onSuccess` callbacks with `value`/`uri` locals, and re-renders.
5. **Safe release signing validation (`OnDeviceApkBuilder.kt`):**
   - Added pure-Kotlin `ReleaseSigningConfig` + `ReleaseSigningValidator.resolveFromEnv(...)` reading `KODRA_RELEASE_KEYSTORE`, `KODRA_RELEASE_STORE_PASSWORD`, `KODRA_RELEASE_KEY_ALIAS` (or request alias override), and `KODRA_RELEASE_KEY_PASSWORD`.
   - Refuses to silently sign `BuildType.RELEASE` with the debug keystore and never leaks secret values in logs or errors.

## 3. Files Changed

- Modified: `app/src/main/java/com/kodra/ide/compiler/ir/KodraIr.kt`
- Modified: `app/src/main/java/com/kodra/ide/compiler/optimizer/IrOptimizer.kt`
- Modified: `app/src/main/java/com/kodra/ide/compiler/parser/KodraParser.kt`
- Modified: `app/src/main/java/com/kodra/ide/builder/IrJsonSerializer.kt`
- Modified: `app/src/main/java/com/kodra/ide/builder/BuildSystem.kt`
- Modified: `app/src/main/java/com/kodra/ide/builder/OnDeviceApkBuilder.kt`
- Modified: `app/src/test/java/com/kodra/ide/KodraCompilerTest.kt`
- Modified: `feature-status.md`
- Created: `docs/phase-reports/phase-1-part-2-stability.md`

## 4. New Dependencies

- None.

## 5. Architectural Decisions

- Kept `IrPermissionAnalyzer` pure Kotlin inside `compiler/ir/KodraIr.kt` so both IDE/APK builds and the future `:kodra-cli` module share exact permission derivation.
- Kept `ReleaseSigningValidator` pure Kotlin with injectable `env` map so signing enforcement is directly unit-testable on the JVM without Android `Context`.
- Used zero-permission `ACTION_OPEN_DOCUMENT` in standalone `MainActivity.java` instead of broad storage/media permissions.

## 6. Tests Executed & Actual Results

- `./gradlew :app:testDebugUnitTest` → **`BUILD SUCCESSFUL in 25s` (29/29 tests passed)**:
  - Added `phase1 ir serializer emits explicit irVersion compilerVersion and requiredPermissions`
  - Added `phase1 dead http branch drops INTERNET permission after optimization`
  - Added `phase1 parser reads models enums and bottomNav from secondary kodra files`
  - Added `phase1 release signing validator refuses missing credentials and never leaks secrets`
- `compile_applet` → running next to confirm full Android APK build succeeds.

## 7. Known Limitations

- No Android emulator/device or ADB is available here, so `ACTION_OPEN_DOCUMENT` and full `libaapt2.so` + ECJ + D8/R8 + `apksig` APK signing remain `IMPLEMENTED` (not `VERIFIED` on device).
- `loadReleaseKey()` was compiled but not executed against a real `.p12`/`.jks` release keystore in an automated test.
- Pre-existing deprecation warnings remain in `KodraPreviewRuntime.kt` / `WorkspacePanels.kt` (`TabRow`, `ScrollableTabRow`, `MenuAnchorType`) and one `!!` warning in `KotlinCodeGenerator.kt:519`.

## 8. Remaining Work in Phase 1

- Phase 1 audit fixes are complete! Optional next step before Phase 2 language work:
  - Extract pure-Kotlin compiler packages into a shared Gradle module (`:kodra-core`) so both `:app` and a future `:kodra-cli` compile against the exact same engine (per `goal.md` Parts 3 & 9).

## 9. Next Recommended Implementation Phase

**Phase 2 — Part 1: Shared `:kodra-core` Extraction + Text-Based Kodra Language Lexer Foundation** (or **Phase 1 — Part 3: Extract `:kodra-core` Gradle Module** first so every Phase 2 language addition lives directly inside the shared pure-Kotlin core module).
