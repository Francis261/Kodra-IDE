# Kodra IDE — App Progress

Last updated: Kodra v1.4 — Generics, models, enums, HOFs, bottomNav, 5 new M3 widgets, device actions, split-pane preview, and desktop abstractions

## Completed
- **Project Identity & Structure**
  - Package / `applicationId` / `namespace`: `com.kodra.ide`
  - Builder package moved to `com.kodra.ide.builder` (`builder/`) to prevent folder-name stripping.
  - Persistent metadata & build history via Room (`KodraDatabase.kt`).
  - IDE preferences store (`IdeSettingsStore.kt`).
  - Multi-file project storage & templates (`ProjectFileManager.kt`, `ProjectTemplates.kt`).
- **Workspace & UI (Jetpack Compose + Material 3)**
  - Dark developer-focused theme (`Color.kt`, `Theme.kt`, `Type.kt`).
  - Dashboard (`DashboardScreen.kt`): recent projects, templates (incl. **Task Hub v1.4** & **REST API Explorer**), new/import/open, build history, search, settings, dynamic compiler badge (`KodraSpec.SPEC_VERSION` = `v1.4`), Changelog card (`Latest v1.4.0 notes`).
  - Explorer panel (`ExplorerPanel.kt`): multi-file `.kodra`, `.json`, `.kt`, `.xml`, `.gradle.kts`, `.properties` tree.
  - Code Editor (`EditorEngine.kt`, `KodraCodeEditor.kt`): syntax highlighting, line numbers, undo/redo, bracket matching, code folding, search & replace, symbol finder, completions, and **live built-in parameter signature hints** (35 built-ins via `KodraSpec.builtinSignatures`).
  - Workspace panels (`WorkspacePanels.kt`, `WorkspaceScreen.kt`): toggleable **split-pane Editor + Live Preview** on wide screens (`>= 840.dp`), Live Preview (with **Log Console**), Diagnostics (with **Copy Fix** quick-fix cards), AST/IR/Kotlin viewer, Build Output, Terminal (`TerminalEngine.kt`).
  - Settings screen (`SettingsScreen.kt`).
  - Dedicated tabbed **Docs & Changelog** screen (`DocsScreen.kt` + `KodraDocsRepository.kt`): `ScrollableTabRow` with **Overview**, **UI Widgets**, **Logic**, **Types & Expr**, **Built-ins**, **Errors**, and **Changelog** (`v1.4.0`).
  - Root `CHANGELOG.md` kept in sync with `KodraDocsRepository.changelog`.
  - Pure-Kotlin desktop portability interfaces (`core/PlatformAbstractions.kt`: `ProjectWorkspaceStore`, `CompilerBackend`, `BuildArtifactDescriptor`, `BuildExecutionTarget`).
- **Live Preview Runtime (`KodraPreviewRuntime.kt`)**
  - Full Kodra Typed IR v1.4 interpreter: lifecycle hooks, recursion-guarded value-returning user functions, **35 built-ins** (incl. 8 HOFs), `break`/`continue`, `try`/`catch`, alerts, toasts, haptics (`LocalHapticFeedback`), zero-permission `PickVisualMedia` picker, `SharedPreferences` KV storage (`storageWrite`/`storageRead`), and streamed **Log Console**.
  - Real `ClipboardManager`, `Intent.ACTION_SEND` share sheet, coroutine `delay()`, and async `HttpURLConnection` (`Dispatchers.IO`).
  - **25 Material 3 widgets** incl. `chip`, `snackbar`, `grid`, `modal`, `bottomSheet`, root `bottomNav` `NavigationBar`, per-screen `backgroundColor`, and `list` with `itemTemplate`.
- **On-Device APK Build Pipeline (`OnDeviceApkBuilder.kt`, `IrJsonSerializer.kt`, `BuildSystem.kt`)**
  - CodeAssist-style on-device toolchain: `libaapt2.so` bundled for `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, slimmed `assets/android.jar`, `ecj:3.26.0`, `r8:8.5.35`, `apksig:8.5.2`, `bcpkix-jdk18on:1.78.1`, 4-byte `resources.arsc` alignment.
  - Honest `CompilerTarget` descriptor (`COMPOSE_KOTLIN`, `ON_DEVICE_APK`, `KOTLINC_EXPERIMENTAL`) and generated `colors.xml` + `@color/kodra_splash_bg` splash/status bar theme resources.
  - Added `INTERNET` permission for `httpGet` / `httpPost`.
  - Pure-Kotlin RFC-8259 IR JSON serializer (`assets/kodra_app.json`) supporting IR v1.4 (`models`, `enums`, `bottomNav`, `genericArg`, `screen.backgroundColor`, `widget.columns`, `haptic`, `pick_media`, `store_write`, `store_read`).
  - Embedded pure-Java 8 `MainActivity.java` runtime mirrored to Kodra v1.4 (incl. `bottomNav`, per-screen `backgroundColor`, 25 widgets, 35 built-ins, `haptic`/`store_write`/`store_read`/`pick_media`).
  - Package install flow via `REQUEST_INSTALL_PACKAGES` + `FileProvider`.
- **CI/CD**
  - GitHub Action `.github/workflows/build-debug-apk.yml` using direct `sdkmanager --licenses` against `/usr/local/lib/android/sdk`.

## Next Up (v1.5 Roadmap)
- **Language & Compiler**
  - First-class lambda expressions (`(x) => expr`) and closure capture.
  - Full type inference for `models` property access and `enum` exhaustive `switch` checks.
  - Live `kotlinc` embedded compiler backend alongside ECJ Java runtime.
- **UI Components & Layout**
  - Custom fonts/typography tokens per screen, swipe/gesture modifiers, and animation specs (`animateTo`).
  - Camera capture and runtime location actions with Compose permission flows.
- **Desktop Portability**
  - Implement JVM desktop `ProjectWorkspaceStore` & `CompilerBackend` adapters on top of `core/PlatformAbstractions.kt`.

## Architecture Snapshot
```
app/src/main/java/com/kodra/ide/
├── builder/          BuildSystem (CompilerTarget + colors.xml), IrJsonSerializer, OnDeviceApkBuilder (v1.4)
├── compiler/
│   ├── ast/          KodraAst (v1.4 models, enums, generics, bottomNav, device actions)
│   ├── codegen/kotlin/ KotlinCodeGenerator (data/enum classes, NavigationBar, PickVisualMedia, KodraStdLib v1.4)
│   ├── diagnostics/  DiagnosticBag, SourceSpan, CompilerStage
│   ├── ir/           KodraIr (IrApp, IrBuilder, IrPrinter v1.4)
│   ├── optimizer/    IrOptimizer (folding + const prop + inlining + unreachable/screen/fn elimination)
│   ├── parser/       JsonAst, ExpressionParser, KodraParser (KDR1024–KDR1027)
│   └── semantic/     SemanticAnalyzer (KDR2032, KDR3003–KDR3005, 35 built-ins, bottomNav refs)
├── core/             PlatformAbstractions (pure-Kotlin desktop portability interfaces)
├── data/db/          KodraDatabase (Room)
├── docs/             KodraDocsRepository (v1.4 dedicated Docs & Changelog source of truth)
├── editor/           EditorEngine, KodraCodeEditor (35 parameter signature hints)
├── language/         KodraSpec (v1.4 single source of truth: 25 widgets, 38 actions, 35 built-ins)
├── preview/          KodraPreviewRuntime (v1.4 live interpreter + PickVisualMedia + KV + haptics)
├── project/          ProjectFileManager, ProjectTemplates (incl. v14_showcase & api_client)
├── settings/         IdeSettingsStore
├── terminal/         TerminalEngine
├── ui/screens/       Dashboard, Docs (7 tabs), Explorer, Workspace (split preview), Panels, Settings
├── ui/theme/         Color, Theme, Type
└── viewmodel/        KodraIdeViewModel
```
