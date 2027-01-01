# Phase 2 Engineering Report — Official File Extensions & Format System (`.kod`)

Date: `2027-01-01`
Reference specification: [`goal.md`](../../goal.md) & [`docs/file-formats.md`](../file-formats.md)
Previous report: [`docs/phase-reports/phase-2-part-1-lexer.md`](phase-2-part-1-lexer.md)
Status tracker: [`feature-status.md`](../../feature-status.md)

## 1. What Was Inspected

- Searched `:kodra-core` and `:app` for all references to `.kodra`, `.kod`, `.kd`, `kodra.json`, `kodra.lock`, `.kmod`, and `.kpkg`.
- Inspected `KodraParser.kt`, `CompilerPipeline.kt`, `JsonAst.kt`, `ProjectFileManager.kt`, `ProjectTemplates.kt`, `EditorEngine.kt`, `ExplorerPanel.kt`, `TerminalEngine.kt`, `KodraIdeViewModel.kt`, `MainActivity.kt`, `AndroidManifest.xml`, `strings.xml`, `DashboardScreen.kt`, `WorkspaceScreen.kt`, and `KodraDocsRepository.kt`.

## 2. What Was Implemented

- **Shared format registry & validation (`:kodra-core`)**:
  - Created `KodraFileFormats.kt` defining `.kod` (official source), `.kodra` (workspace / deprecated legacy source), `.kmod` (module manifest), `.kpkg` (package archive), `.klock` / `kodra.lock` (lockfile), `kodra.json` (project manifest), and rejecting `.kd`.
  - Implemented `KodraFormatValidator` for `.kmod` (`KDR1060`–`KDR1065`), `kodra.lock` / `.klock` (`KDR1070`–`KDR1075`), `.kpkg` archive guard (`KDR1080`), and `kodra.json` extensions (`KDR1006`–`KDR1008`).
  - Implemented `KodraSourceDiscovery` for file discovery, deprecated `.kodra` warnings (`KDR1090`), unsupported `.kd` errors (`KDR1091`), stdlib/relative/module/package/project import resolution (`KDR1094` unresolved), and DFS circular dependency detection (`KDR1095`).
  - Implemented non-destructive `KodraProjectMigrator` (never deletes or overwrites user originals).
- **Compiler integration (`KodraParser.kt`)**:
  - Integrated discovery, `.kmod`/`.klock`/`kodra.json` validation, `.kpkg` guard, JSON `"imports"` resolution, text-based `.kod` lexing + `import ... from "..."` resolution + cycle detection, and honest `KDR1092` notice for text-based `.kod` files awaiting Phase 2 Part 2 AST lowering.
  - Preserved full backward compatibility with legacy `.kodra` source files (emits `KDR1090` warning).
- **Android IDE & project templates (`:app`)**:
  - Updated `ProjectFileManager.kt` to create the standard directory structure (`src/main`, `modules`, `packages`, `assets`, `resources`, `tests`, `build`, `exports`) and route imported `.kod`, `.kmod`, `.kpkg`, `.klock`/`kodra.lock`, `.kodra`, and `kodra.json` files properly.
  - Updated all built-in templates in `ProjectTemplates.kt` to use `src/main/*.kod`.
  - Updated `KodraIdeViewModel.kt` to open `src/main/home.kod` first and generate `.kod`/`.kmod`/`.klock` starters.
  - Updated `ExplorerPanel.kt` to suggest `.kod` for new files and show distinct icons/colors for `.kod`, `.kmod`, `.kpkg`, `.klock`/`kodra.lock`, `.kodra`, and `.json`.
  - Updated `EditorEngine.kt` with real `KodraLexer`-backed syntax highlighting and symbol extraction for text-based `.kod` files (while preserving JSON highlighting for JSON-schema `.kod`/`.kodra`).
  - Updated `TerminalEngine.kt` with `kodra files`, `kodra migrate [--apply]`, and optional explicit file arg for `kodra check [file]`.
  - Added `ACTION_VIEW` intent-filter in `AndroidManifest.xml` for `.kod`/`.kodra`/`.kmod` and wired incoming URI import in `MainActivity.kt`.
  - Updated `strings.xml`, `DashboardScreen.kt`, `WorkspaceScreen.kt`, `KodraDocsRepository.kt`, and created `docs/file-formats.md`.

## 3. Files & Modules Changed

- Created:
  - `kodra-core/src/main/kotlin/com/kodra/ide/core/KodraFileFormats.kt`
  - `kodra-core/src/test/kotlin/com/kodra/ide/core/KodraFileFormatsTest.kt`
  - `docs/file-formats.md`
  - `docs/phase-reports/phase-2-file-extensions.md`
- Modified:
  - `kodra-core/src/main/kotlin/com/kodra/ide/compiler/parser/KodraParser.kt`
  - `app/src/main/java/com/kodra/ide/project/ProjectFileManager.kt`
  - `app/src/main/java/com/kodra/ide/project/ProjectTemplates.kt`
  - `app/src/main/java/com/kodra/ide/viewmodel/KodraIdeViewModel.kt`
  - `app/src/main/java/com/kodra/ide/ui/screens/ExplorerPanel.kt`
  - `app/src/main/java/com/kodra/ide/editor/EditorEngine.kt`
  - `app/src/main/java/com/kodra/ide/terminal/TerminalEngine.kt`
  - `app/src/main/java/com/kodra/ide/MainActivity.kt`
  - `app/src/main/AndroidManifest.xml`
  - `app/src/main/res/values/strings.xml`
  - `app/src/main/java/com/kodra/ide/ui/screens/DashboardScreen.kt`
  - `app/src/main/java/com/kodra/ide/ui/screens/WorkspaceScreen.kt`
  - `app/src/main/java/com/kodra/ide/docs/KodraDocsRepository.kt`
  - `feature-status.md`

## 4. New Dependencies

- None.

## 5. Architectural Decisions

- Single source of truth (`KodraFileFormats` in `:kodra-core`) ensures compiler, Android IDE, and future CLI share identical extension classification, validation rules, and import resolution.
- Preserved backward compatibility for `.kodra` source files via `KDR1090` deprecation warning and non-destructive copy-based migration (`kodra migrate --apply`) so no user code is lost.
- Kept Android manifest file-type association free of any new dangerous or prohibited permissions (zero storage permissions added).

## 6. Tests Executed & Actual Results

- `./gradlew :kodra-core:test :app:testDebugUnitTest` → **`BUILD SUCCESSFUL in 19s`**:
  - `KodraFileFormatsTest`: **7/7 passed** (`0.339s`) — covers classification, multi-file `.kod`+`.kmod`+`kodra.lock` demo compilation, stdlib/relative/module/package import resolution, circular import detection (`KDR1095`), `.kmod`/`.klock`/`.kpkg` validation, `.kd` rejection (`KDR1091`), legacy `.kodra` warning (`KDR1090`) + migration plan, and text-based `.kod` lexing/import check (`KDR1092`).
  - `KodraLexerTest`: **5/5 passed** (`0.004s`).
  - `KodraCoreSmokeTest`: **2/2 passed** (`0.059s`).
  - `KodraCompilerTest`: **27/27 passed** (`0.295s`).
  - `ExampleRobolectricTest`: **1/1 passed** (`7.728s`).
  - `ExampleUnitTest`: **1/1 passed**.
  - Total: **43/43 tests passed** (14 in `:kodra-core`, 29 in `:app`).
- `compile_applet` → **`Build succeeded - the applet is compiled`**.

## 7. Known Limitations

- Full AST parsing/lowering of text-based `.kod` statements, classes, structs, interfaces, and UI blocks is not implemented yet — it lands in **Phase 2 — Part 2**. Currently text-based `.kod` files are lexed, import-checked, and emit `KDR1092`.
- On-device APK compilation of a multi-file `.kod` demo project, Android file-manager `ACTION_VIEW` launch, and syntax highlighting rendering were not executed on an emulator/device (no ADB/emulator in this container).
- Full autocomplete, find-references, rename-symbol across `.kod` modules, and `.kpkg` ZIP/binary archive extraction/publishing belong to Phases 2, 5, and 8.
- Standalone cross-platform CLI commands (`kodra create`, `kodra build apk`, `kodra build aab`, `kodra test`, `kodra clean`) belong to Phase 6 (`:kodra-cli`).

## 8. Next Recommended Step

**Phase 2 — Part 2: Text-Based `.kod` Language AST & Recursive-Descent Parser (in `:kodra-core`)**
- Build the platform-neutral AST and recursive-descent parser consuming `KodraLexer` tokens for `.kod` declarations (`let`/`const`/`var`, `fn`, `struct`/`class`, `interface`, `enum`, `import`/`export`), statements, expressions, `match`, `try`/`catch`, and `async`/`await`.
