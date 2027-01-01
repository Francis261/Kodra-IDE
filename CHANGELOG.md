# Changelog

All notable changes to **Kodra IDE** and the **Kodra Language & Compiler** are recorded here.
This file mirrors the in-app **Docs & Changelog** screen (`KodraDocsRepository.kt`).

Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [1.4.0] — 2027-01-01
### Generics, Models, Enums, HOFs, bottomNav, Device Actions & Split Preview
#### Added
- Generic collections (`array<T>`, `object<K, V>` with **`KDR3003`** / **`KDR3004`**) plus user-defined `models` (structs) and `enums` (**`KDR1024`–`KDR1027`**, **`KDR2032`**, **`KDR3005`**).
- 8 higher-order collection built-ins: `map`, `filter`, `find`, `sortBy`, `reduce`, `distinct`, `reverse`, and `slice` (**35 built-ins** total).
- 5 new Material 3 widgets (`chip`, `snackbar`, `grid`, `modal`, `bottomSheet` — **25 widgets** total), root `bottomNav` `NavigationBar`, and per-screen `backgroundColor`.
- 4 device actions: `haptic`, zero-permission `pickMedia` (`PickVisualMedia`), `storageWrite`, and `storageRead` (**38 actions** total), plus custom icon/splash color resources (`colors.xml`, `kodra_splash_bg`).
- `IrOptimizer` function inlining (`inlinedCalls`) and unreachable screen elimination (`unreachableScreensRemoved`), plus HOF literal folding (`reverse`, `distinct`, `slice`).
- Toggleable split-pane Editor + Live Preview on wide screens (`>= 840dp`), 2 new templates (**Task Hub v1.4** `v14_showcase` and **REST API Explorer** `api_client`), `CompilerTarget` descriptor, and pure-Kotlin desktop portability interfaces (`core/PlatformAbstractions.kt`).

#### Improved
- Updated `KodraDocsRepository`, `DashboardScreen` Changelog card (`Latest v1.4.0 notes`), `IrPrinter` (`; Kodra Typed IR v1.4`), `app-progress.md`, `compiler-progress.md`, and `kodra-logic.md`.

## [1.3.0] — 2026-12-31
### Widgets, Lifecycle, Value-Returning Functions, HTTP & Dedicated Docs Tabs
#### Added
- Value-returning user functions callable directly inside expressions with return-type checking (**`KDR3043`**) and transitive dead-function elimination in `IrOptimizer` (`OptimizationStats.deadFunctionsRemoved`).
- Lifecycle hooks and input events: `onAppStart`, `onScreenEnter`, `onScreenExit`, `onChange` (passing local `value`), and `list` `onItemClick` (passing locals `item` and `index`).
- 7 new Material 3 UI widgets: `image`, `slider` (with **`KDR3013`** numeric binding check), `checkbox`, `radio`, `dropdown`, `tabs`, and `fab`, plus dynamic `list.itemTemplate` interpolation.
- Real app actions & state persistence: `persist: true` (`SharedPreferences`), `clipboardCopy`, `share`, `httpGet`, `httpPost`, and `delay` (with `INTERNET` permission in generated manifests).
- In-app **Log Console** inside Live Preview (`PreviewPanel`) streaming `log`, lifecycle, and HTTP entries with timestamps, level filter chips, and Clear button.
- Live built-in parameter **signature hints** inside `KodraCodeEditor` (`KodraSpec.builtinSignatures`) and **Copy Fix** quick-fix cards in Diagnostics (`InspectorPanel`).

#### Improved
- Split **Kodra Docs** (`DocsScreen.kt`) into dedicated `ScrollableTabRow` tabs: **Overview**, **UI Widgets** (widgets only with prop chips and copyable JSON snippets), **Logic** (lifecycle, functions, control flow, and actions only), **Types & Expr**, **Built-ins** (all 27 signatures), **Errors** (`KDR1001`–`KDR3043`), and **Changelog**.
- Updated Dashboard quick-access Changelog card subtitle to `v1.3.0`.

## [1.2.0] — 2026-12-31
### In-App Docs, Changelog & Loop Control
#### Added
- Interactive **Docs & Changelog** screen (`DocsScreen.kt` + `KodraDocsRepository.kt`) accessible from Dashboard and Workspace top bars, featuring live search, category filter chips, spec stats banner, copyable monospace code snippets, Diagnostics Reference table (`KDR1001`–`KDR3042`), and release timeline.
- `break` and `continue` loop control actions across `KodraSpec`, `KodraAst`, `KodraParser`, `SemanticAnalyzer`, `KodraIr`, `IrOptimizer`, `KotlinCodeGenerator`, `IrJsonSerializer`, `KodraPreviewRuntime`, and the embedded Java 8 APK runtime.
- Compile-time diagnostic **`KDR2070`** when `break` or `continue` is used outside a `forEach`, `repeat`, or `while` loop.
- Straight-line constant propagation pass in `IrOptimizer` (forwards literal `StoreState` values into `LoadState` reads until invalidated; tracked via `OptimizationStats.propagatedLoads`).
- Unreachable instruction elimination in `IrOptimizer` after `return`, `break`, or `continue` within the same block (tracked via `OptimizationStats.unreachableRemoved`).
- Root `CHANGELOG.md` tracking file synced with in-app changelog, `app-progress.md`, `compiler-progress.md`, and `kodra-logic.md`.

#### Improved
- Updated `KotlinCodeGenerator` to emit Kotlin `for (i in 0 until ...)` loops for `repeat` so native `break` and `continue` compile cleanly.
- Synced Dashboard compiler version badge dynamically with `KodraSpec.SPEC_VERSION` (`v1.2`).
- Added quick-access **Docs** and **Changelog** cards on the Dashboard.

#### Fixed
- Fixed `ExpressionParser` misparsing prose labels containing space-separated parentheses (e.g., `"Items (${count})"`, `"Queue (${tasks.size})"`) as unknown built-in function calls (`KDR2061`).

## [1.1.0] — 2026-12-31
### Kodra Language v1.1 Expansion
#### Added
- Recursive-descent `ExpressionParser` with full operator precedence, parentheses, ternaries (`?:`), indexing, member access, and nested `${...}` string interpolation.
- Expanded type system: `long`, `float`, `char`, `url`, `date`, `any`, `object`, and nullable `?` annotations (`KDR3002`).
- 27 built-in standard library functions across math, string, collection, and conversion categories with compile-time optimizer folding.
- Parameterized functions with arity/type checking (`KDR3040`, `KDR3041`) and scoped local variables.
- Actions: `multiply`, `divide`, `modulo`, `arrayPush`, `arrayRemoveAt`, `arrayClear`, `mapSet`, `mapRemove`, `toast`, `log`, `switch`, `forEach`, `repeat`, `while`, `try`/`catch`, and `return`.
- Tracking docs: `app-progress.md`, `compiler-progress.md`, and `kodra-logic.md`.

#### Improved
- Upgraded `IrJsonSerializer`, `KodraPreviewRuntime` (with inline toast banner and bound lists), `KotlinCodeGenerator` (`KodraStdLib`), and embedded Java 8 APK runtime.

## [1.0.0] — 2026-12-30
### On-Device APK Toolchain & CI
#### Added
- CodeAssist-style on-device APK build pipeline bundling `libaapt2.so` (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`), `android.jar`, ECJ `3.26.0`, D8/R8 `8.5.35`, and `apksig` `8.5.2`.
- 4-byte `resources.arsc` alignment, v1/v2/v3 APK signing with `ApkVerifier`, and `REQUEST_INSTALL_PACKAGES` install flow.

#### Changed
- Renamed app namespace and `applicationId` to `com.kodra.ide` and moved builder code to `com.kodra.ide.builder`.

#### Fixed
- Fixed Live Preview crash by removing nested `verticalScroll` and guarding `NaN`/`Infinity` progress values.
- Fixed GitHub Actions debug APK workflow by replacing deprecated `setup-android@v3` `tools` install with direct `sdkmanager --licenses`.

## [0.9.0] — 2026-12-29
### Initial Kodra IDE Release
#### Added
- Multi-file JSON/Kodra parser, AST, semantic analyzer, Typed IR, optimizer, and Jetpack Compose Kotlin generator.
- Dashboard, Room project database, project templates, explorer, syntax-highlighting code editor, diagnostics, terminal, and live preview.
