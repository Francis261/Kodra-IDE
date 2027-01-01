# Phase 6: Cross-Platform CLI

Date: `2027-01-01`
Status: **Verified (JVM tests, `installDist` distribution smoke test & Android compilation; hosted installers and remote registry deferred)**

## Scope Implemented

1. **Standalone `:kodra-cli` Gradle JVM Application Module**
   - Added `:kodra-cli` to `settings.gradle.kts` with `kotlin.jvm` and `application` plugins (`applicationName = "kodra"`, `mainClass = "com.kodra.cli.MainKt"`).
   - Depends exclusively on `project(":kodra-core")` (zero `android.*` / `org.json.*` imports and zero new third-party dependencies).

2. **Safe Project I/O & Scaffolding (`kodra-cli/.../CliProjectIo.kt`)**
   - Project-root-confined file read/write helper blocking path traversal attempts.
   - Atomic temp-file writes (`ATOMIC_MOVE`).
   - `scaffoldProject` generating standard Kodra project layouts with lowercase top-level `"name"` (matching `KodraPackageManifestParser` rules) while preserving display `"app.name"`.
   - Deterministic SHA-256 `computeTreeDigest` used by `kodra dev`.

3. **CLI Command Suite & CI Mode (`kodra-cli/.../KodraCli.kt`, `Main.kt`)**
   - Injectable `workingDir`, `stdout`, `stderr`, `osNameOverride`, and `probeXcode` for deterministic JVM testing.
   - Structured `--json` output mode for CI integration and standard exit codes: `0` (OK), `1` (error), `2` (usage), `3` (unsupported host toolchain).
   - Implemented commands: `version`, `help`, `create`, `init`, `check`, `ast`, `ir`, `optimize`, `modules`, `extensions`/`bindings`, `capabilities`/`caps`, `pkg` (`list|lock|install|audit|cache|add`), `build` (`android|apk|aab|ios [--ipa]`), `dev [--once]`, `clean`, and `doctor [ios|android]`.
   - Honest toolchain gating: `build ios --ipa` and `doctor ios` exit with code `3` on Linux/Windows hosts; `build apk`/`aab` check `ANDROID_SDK_ROOT`/`ANDROID_HOME`; `dev` performs incremental tree-digest check/rebuild without claiming fake hot reload.

4. **End-to-End CLI Tests (`kodra-cli/src/test/kotlin/com/kodra/cli/KodraCliTest.kt`)**
   - `versionHelpAndUnknownCommandReturnExpectedExitCodes`
   - `createCheckBuildAndroidIosDevAndCleanEndToEnd`
   - `pkgLockAndAuditWorkAgainstLocalPackages`
   - `traversalAttemptInCreateIsRejectedSafely`

## Changed Files
- `settings.gradle.kts` (modified — added `include(":kodra-cli")`)
- `kodra-cli/build.gradle.kts` (new)
- `kodra-cli/src/main/kotlin/com/kodra/cli/Main.kt` (new)
- `kodra-cli/src/main/kotlin/com/kodra/cli/CliProjectIo.kt` (new)
- `kodra-cli/src/main/kotlin/com/kodra/cli/KodraCli.kt` (new)
- `kodra-cli/src/test/kotlin/com/kodra/cli/KodraCliTest.kt` (new)
- `feature-status.md` (updated)
- `docs/phase-reports/phase-6-cross-platform-cli.md` (new)

## New Dependencies
- **None.**

## Verification
- `./gradlew :kodra-core:test :kodra-cli:test :kodra-cli:installDist :app:testDebugUnitTest --console=plain` → **BUILD SUCCESSFUL**
- XML test report summary (**87/87 tests passed, 0 failed, 0 errors, 0 skipped**):
  - `:kodra-core:test`: **54/54** (10 suites)
  - `:kodra-cli:test`: **4/4** (1 suite)
  - `:app:testDebugUnitTest`: **29/29** (3 suites)
- `installDist` output verified under `kodra-cli/build/install/kodra/bin/`:
  - `kodra` (POSIX shell script for Linux/macOS) — executable
  - `kodra.bat` (Windows batch launcher)
- Linux distribution smoke test:
  - `kodra-cli/build/install/kodra/bin/kodra version` → `Kodra CLI v1.0.0 (Language & IR spec v1.4)`
  - `kodra-cli/build/install/kodra/bin/kodra --json version` → `{"kodra":"1.4","cli":"1.0.0"}`
- `compile_applet` → **Build succeeded - the applet is compiled**

## Known Limitations / Deferred Work
- **Hosted CLI installers & native binaries:** Remote curl/PowerShell installer URLs and packaged native OS binaries (`.deb`, `.msi`, Homebrew) are not hosted yet; cross-platform launch scripts are built locally via `:kodra-cli:installDist`.
- **Live hot reload:** `kodra dev [--once]` runs incremental file-digest rechecks and rebuilds; it does not simulate live device hot reload.
- **Remote package registry (`packages.kodra.dev`):** `kodra pkg` operates against real local packages (`packages/`) and `kodra.lock`; the official remote registry belongs to **Phase 7**.
- **Native iOS `.ipa` & Android emulator/device execution:** Unavailable in this Linux container; `doctor ios` and `build ios --ipa` honestly report unsupported host (exit code `3`).

## Next Phase
- **Phase 7: Official Package Registry (`packages.kodra.dev`)** — registry API contract, backend/storage design, authentication, and discovery UI.
