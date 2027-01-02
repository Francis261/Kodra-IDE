# Kodra Native Language & Declarative UI DSL Migration Plan

Last updated: `2027-01-02`
Status: **Core migration COMPLETE — full pure-`.kod` + `kodra.toml` compilation verified in `:kodra-core` & `:app`**

## Strategic Goal
Evolve Kodra from a JSON-configured app schema (`kodra.json` + JSON widget trees/actions) into a genuine native general-purpose programming language and declarative UI DSL where developers write entire apps in `.kod` files configured by `kodra.toml`.

## Architecture (Zero Fake Wrappers)
```
kodra.toml + src/*.kod
  → KodraTomlManifest / KodraLexer
  → KodraLangParser (formal AST, zero JsonParser)
  → KodraLangSemanticAnalyzer (types, null safety, scopes, exports, enum exhaustiveness)
  → KodraLangLowering (direct AST lowering — NO text-to-JSON conversion)
  → SemanticAnalyzer → Typed IR v1.4 → IrOptimizer
  → KotlinCodeGenerator (Android Compose) / IosSwiftUiGenerator (SwiftUI)
```

## Completed Milestones
1. **Native Manifest (`kodra.toml`)**
   - Pure-Kotlin zero-dependency parser & serializer (`KodraTomlManifest.kt`).
   - Preferred over `kodra.json` in `KodraSourceDiscovery` while keeping `kodra.json` 100% backward compatible.
   - Protected from accidental `rm` in terminal and syntax-highlighted in the IDE editor.
2. **Expanded Native `.kod` DSL**
   - Aliases: `fun` (alongside `fn`) and `when` (alongside `match`).
   - New declarations: `app Name { start Screen; navigation { screen ... } }`, `computed name = expr`.
   - Screen-local `state`, `computed`, and `fun` declarations inside `screen { ... }`.
   - Named widget arguments (`column(padding = 20, spacing = 16)`, `input(placeholder = "...", binding = x)`, `button("Send", variant = "primary") { ... }`) and lowercase/PascalCase UI DSL parity.
   - Dotted imports (`import app.models.User`, `import app.screens.*`) alongside relative/module/stdlib imports.
   - Class `init(...)` constructor syntax parsing.
3. **AST-Based Legacy Migrator & One-Tap IDE UI**
   - `KodraJsonToDslMigrator` converts any legacy `kodra.json` project into `kodra.toml`, `src/models.kod`, `src/logic.kod`, `src/screens/<id>.kod`, and `src/main.kod`.
   - Exposed in terminal via `kodra migrate-dsl [--apply]` and inside the Workspace Inspector via a non-destructive **Migrate to .kod** banner and preview dialog.
4. **Pure-`.kod` Flagship Templates (including Live 2D/3D Canvas)**
   - `NovaBank Fintech` (`fintech_bank`) — accounts, balance, transfer validation, savings vault, card freeze.
   - `VoltMart Store` (`ecommerce_store`) — catalog, product cards, reactive cart, computed totals, checkout.
   - `OrbitDash 2D Game` (`game_2d`) — live `canvas(id = "game2d_canvas")` space arena with ship/lanes/fuel, combo/lives/level.
   - `VeloCube 3D Studio` (`game_3d`) — live `canvas(id = "scene3d_canvas")` rotating 3D wireframe cube with yaw/pitch/zoom/FOV/light projection.
   - `PulseChat Social` (`realtime_chat`) — channels, unread badges, message composer, presence toggle.
   - `AuthGate Security` (`auth_flow`) — login validation, 2FA toggle, session profile, sign out.
   - `LedgerNotes` (`sqlite_notes`) — structured notes, priority enum, completion progress.
5. **True Reactive `computed`, `async`/`suspend`, & Reusable `component` Expansion**
   - `computed` lowers with `isComputed = true` across AST/IR/optimizer/serializer and emits real Kotlin getters (`AppUiState { val x: T get() = ... }`), SwiftUI computed properties (`var x: T { ... }`), and live recomputation in `KodraPreviewRuntime`.
   - `async fun` lowers to `suspend fun` + `launchAsync` in Kotlin and `func ... async` + `Task { await ... }` in SwiftUI (no `KDR1093`).
   - Reusable `component Name(params) { ... }` calls expand directly in `KodraLangLowering` with recursion protection (no `KDR1093`).
6. **Native 2D & 3D `canvas` Backend**
   - `canvas(id, height)` emits real Compose `Canvas` in `KotlinCodeGenerator`, real SwiftUI `Canvas` in `IosSwiftUiGenerator`, and interactive live rendering in `KodraPreviewRuntime` without changing the legacy v1.4 `KodraSpec` schema count (25 components).

## Honest Pending Runtime Work
- **Rich IR Dispatch (`KDR1093`)**:
  - Class inheritance vtables, interface dynamic dispatch, and first-class closure capture lowering.
- **Hardware GPU Shaders**:
  - OpenGL ES / Vulkan / Metal shader pipelines for full GPU-accelerated 3D rendering remain beyond the current vector `Canvas` projection renderer.
- **On-Device / macOS Xcode Execution**:
  - Automated JVM unit tests and `compile_applet` pass in this cloud container; running generated Android APKs on a physical device/emulator and compiling/signing SwiftUI exports require an Android device and macOS with Xcode.
