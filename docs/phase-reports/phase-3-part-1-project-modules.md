# Phase 3 — Part 1: Multi-Platform Project Manifest, Module Graph & Incremental Cache

Date: `2027-01-01`
Status: **Verified (JVM unit tests & applet compilation)**

## Scope Implemented

1. **Multi-Platform `kodra.json` Manifest (`KodraProjectSystem.kt` in `:kodra-core`)**
   - Added pure-Kotlin `AndroidProjectConfig`, `KodraProjectManifest`, and `KodraProjectManifestParser.parse(...)` reusing `JsonParser`, `KodraFormatValidator.validateProjectManifestExtensions`, `KodraPlatform`, `PlatformCapability`, and `IosProjectConfig` from `PlatformTargets.kt`.
   - Backward compatible: omits `platforms` → defaults to `[android]`.
   - Diagnostics:
     - `KDR1301`: unknown target platform name.
     - `KDR1302`: missing or blank `ios.bundleId` when an `ios` block is declared.
     - `KDR1303` (warning): secret hygiene check flagging password/passphrase/secret/privateKey/apiKey/token/certificate/p12/keystore fields in `ios`.
     - `KDR1304` (warning): unknown iOS capability identifier.

2. **`.kmod` Module Dependency Graph (`KodraModuleGraphBuilder` in `:kodra-core`)**
   - Discovers `.kmod` module manifests via `KodraSourceDiscovery` and validates them via `KodraFormatValidator.validateModuleManifest`.
   - Collects `.kod` source files inside each module directory (never treats `.kpkg` archives as source files).
   - Computes deterministic topological build order (Kahn's algorithm with sorted ready queue; dependencies before dependents) and exposes `transitiveDependentsOf(moduleName)`.
   - Diagnostics:
     - `KDR1310`: duplicate module name across `.kmod` manifests.
     - `KDR1311`: missing module/package dependency (respects `kodra.lock`, `kodra.json` dependencies, and `kodra:*` stdlib imports).
     - `KDR1312`: circular module dependency with exact cycle path.
     - `KDR1313`: module platform incompatibility when a project targets a platform omitted from a module's declared `platforms` list.

3. **SHA-256 Incremental Module Cache (`KodraIncrementalCache` in `:kodra-core`)**
   - Pure-JVM `MessageDigest.getInstance("SHA-256")` hashing each module's `.kmod` manifest, sorted `.kod` source files, and transitive dependency hashes.
   - Tracks `ModuleBuildStatus` (`COMPILED`, `CACHE_HIT`, `INVALIDATED_SELF`, `INVALIDATED_DEP`) so unchanged modules are skipped while only edited modules and their transitive dependents are invalidated.
   - Provides `serialize(...)` and `deserialize(...)` for `build/module-cache.index` (`name=selfHash:combinedHash`, with single-hash fallback).

4. **In-IDE Terminal Command (`TerminalEngine.kt` in `:app`)**
   - Added `kodra modules` / `kodra graph` command displaying target platforms, optional iOS `bundleId`/`deploymentTarget`, topological module build order, per-module dependencies and `.kod` file counts, and any diagnostics.
   - Updated `help` output to list `kodra modules`.

## Verification

- `./gradlew :kodra-core:test :app:testDebugUnitTest` → **BUILD SUCCESSFUL (62/62 tests passed, 0 failed, 0 skipped)**:
  - `:kodra-core:test`: **33/33** (`KodraProjectSystemTest` 6/6, `KodraFileFormatsTest` 7/7, `KodraLangParserTest` 7/7, `KodraLangSemanticAndLoweringTest` 6/6, `KodraLexerTest` 5/5, `KodraCoreSmokeTest` 2/2)
  - `:app:testDebugUnitTest`: **29/29** (`KodraCompilerTest` 27/27, `ExampleRobolectricTest` 1/1, `ExampleUnitTest` 1/1)
- `compile_applet` → **Build succeeded**

## Honest Gaps / Deferred Work

- `KodraIncrementalCache` is implemented and unit tested as a pure-Kotlin cache planner; wiring it into the Android on-device APK/DEX build pipeline (replacing ephemeral `kodra_build_<timestamp>` directories) belongs to **Phase 4**.
- Native iOS `.app`/`.ipa` compilation, linking, and signing remain **BLOCKED** on a macOS host with Xcode, Apple iOS SDK, and signing credentials.
- `TerminalEngine` `kodra modules` command compiles cleanly, though interactive UI execution was not run on an Android emulator in this environment.
