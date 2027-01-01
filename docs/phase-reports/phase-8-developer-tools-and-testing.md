# Phase 8: Developer Tools & Testing Framework

Date: `2027-01-01`
Status: **Verified (JVM tests across all 4 modules, `installDist`, and Android compilation; live device debugger/profiler deferred)**

## Scope Implemented

1. **Source Maps & Stack-Trace Symbolication (`kodra-core/.../devtools/KodraSourceMap.kt`)**
   - Versioned `KodraSourceMap` (`mapVersion = "1.0"`) with `lookupGeneratedLine`, `breakpointsForSource`, `symbolicateTrace`, and JSON serialization/deserialization (`toJson` / `fromJson`).
   - `KodraSourceMapBuilder` maps generated Kotlin declarations back to original `.kod` source files (via `KodraLexer`/`KodraLangParser`) and falls back to `KodraProgram` AST spans for JSON-schema `.kodra` / `kodra.json` projects.

2. **Build Reporting & Profiling (`kodra-core/.../devtools/KodraBuildReport.kt`)**
   - Structured `KodraBuildReport.fromSnapshot` producing stage-by-stage timing percentages, diagnostic counts, IR metrics (screens, state slots, functions, models, enums, widgets), optimizer summary, codegen byte/line sizes (top 5 largest files), source-map counts, derived capabilities, least-privilege Android permissions, iOS frameworks, and Creator Program compliance blockers.
   - Emits both human-readable text (`formatText()`) and CI-ready JSON (`toJson()`).

3. **Executable User-Project Testing Framework (`kodra-core/.../devtools/KodraTestRunner.kt`)**
   - Discovers real `.kod` test files under `tests/` or matching `*_test.kod` / `*.test.kod`.
   - Loads cross-file helper functions and constants from non-test project `.kod` files and parses with `KodraLexer` + `KodraLangParser`.
   - Executes `fn test_*()` functions in a pure-JVM, bounded interpreter (step limit `100,000`, recursion depth cap `64`) supporting variables, mutations, arithmetic/logic, ranges, arrays, objects, string interpolation, `if`/`else`, `while`, `for .. in`, `try`/`catch`/`throw`, `match`, and `return`/`break`/`continue`.
   - Built-in assertions (`assertTrue`, `assertFalse`, `assertEq`, `assertNeq`, `assertNull`, `assertNotNull`, `fail`) reporting exact source file/line/column on failure, plus pure helpers (`len`, `abs`, `min`, `max`, `toString`, `toInt`, `trim`, `upper`, `lower`, `contains`, `startsWith`, `endsWith`, `push`).
   - Also excluded test files from production app compilation inside `KodraCompilerPipeline.compile` so `tests/*.kod` never pollute `kodra check`, `kodra build`, or `kodra report`.

4. **Shared CLI & IDE Integration**
   - Added `kodra test [--json]`, `kodra report [--json]`, and `kodra sourcemap [--lookup <file:line>] [--json]` to `:kodra-cli` (`KodraCli.kt`).
   - Added `kodra test`, `kodra report`, and `kodra sourcemap` to `:app` (`TerminalEngine.kt`) reusing the exact same `:kodra-core` classes.

## Changed Files
- `kodra-core/src/main/kotlin/com/kodra/ide/devtools/KodraSourceMap.kt` (new)
- `kodra-core/src/main/kotlin/com/kodra/ide/devtools/KodraBuildReport.kt` (new)
- `kodra-core/src/main/kotlin/com/kodra/ide/devtools/KodraTestRunner.kt` (new)
- `kodra-core/src/main/kotlin/com/kodra/ide/compiler/CompilerPipeline.kt` (modified — exclude test files from app compile)
- `kodra-core/src/test/kotlin/com/kodra/ide/devtools/Phase8DevToolsAndTestFrameworkTest.kt` (new)
- `kodra-cli/src/main/kotlin/com/kodra/cli/KodraCli.kt` (modified)
- `kodra-cli/src/test/kotlin/com/kodra/cli/KodraCliTest.kt` (modified)
- `app/src/main/java/com/kodra/ide/terminal/TerminalEngine.kt` (modified)
- `feature-status.md` (updated)
- `docs/phase-reports/phase-8-developer-tools-and-testing.md` (new)

## New Dependencies
- **None.**

## Verification
- `./gradlew :kodra-core:test :kodra-cli:test :kodra-registry:test :kodra-cli:installDist :app:testDebugUnitTest --console=plain` → **BUILD SUCCESSFUL**
- XML test report summary (**95/95 tests passed, 0 failed, 0 errors, 0 skipped**):
  - `:kodra-core:test`: **58/58** (11 suites — incl. `Phase8DevToolsAndTestFrameworkTest` 4/4)
  - `:kodra-cli:test`: **5/5** (1 suite — incl. `testReportSourceMapAndPublishDryRunWorkEndToEnd`)
  - `:kodra-registry:test`: **3/3** (1 suite)
  - `:app:testDebugUnitTest`: **29/29** (3 suites)
- `compile_applet` → **Build succeeded - the applet is compiled**

## Issues Found & Fixed During Verification
- `KodraBuildReport` / `KodraSourceMapBuilder` initially referenced `IrScreen.body`/`name`/`span`; fixed to use `IrScreen.widgets`/`id` and `KodraProgram` AST spans.
- `KodraCompilerPipeline.compile` previously parsed `tests/*.kod` as production app code, causing false errors in `kodra report`; fixed by filtering out `KodraTestRunner.isTestFile` before parsing app sources.

## Known Limitations / Deferred Work
- **Live debugger & runtime profiler:** Source-map lookup and compile-time profiling are complete; attaching a live JDWP/device debugger with step breakpoints and live CPU/memory sampling requires an attached Android device or emulator (not available in this container).
- **Android emulator UI verification:** `TerminalEngine.kt` compiles cleanly and reuses `:kodra-core`, but IDE terminal rendering was not executed on an emulator.

## Next Phase
- **Phase 9: Hardening & Release Readiness** (comprehensive regression/sample projects, GitHub Actions CI templates, security audit, and developer documentation index).
