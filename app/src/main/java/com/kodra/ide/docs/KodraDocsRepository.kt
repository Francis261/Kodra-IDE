package com.kodra.ide.docs

import com.kodra.ide.language.KodraSpec

enum class DocCategory(val label: String) {
    OVERVIEW("Overview"),
    WIDGETS("UI Widgets"),
    LOGIC("Logic"),
    TYPES("Types & Expr"),
    BUILTINS("Built-ins"),
    ERRORS("Errors")
}

data class DocSection(
    val id: String,
    val category: DocCategory,
    val title: String,
    val summary: String,
    val bullets: List<String> = emptyList(),
    val codeTitle: String? = null,
    val code: String? = null
)

data class DiagnosticDoc(
    val code: String,
    val stage: String,
    val description: String
)

enum class ChangeKind(val label: String) {
    ADDED("ADDED"),
    IMPROVED("IMPROVED"),
    FIXED("FIXED"),
    CHANGED("CHANGED")
}

data class ChangelogEntry(
    val kind: ChangeKind,
    val text: String
)

data class ChangelogRelease(
    val version: String,
    val date: String,
    val title: String,
    val isLatest: Boolean = false,
    val highlights: List<ChangelogEntry>
)

/**
 * Single in-app source of truth for Kodra Language Docs and Release Changelog.
 * Mirrors CHANGELOG.md, kodra-logic.md, compiler-progress.md, and KodraSpec v1.4.
 */
object KodraDocsRepository {

    val specVersion: String = KodraSpec.SPEC_VERSION

    val sections: List<DocSection> by lazy {
        listOf(
            // ── OVERVIEW ─────────────────────────────────────────────────
            DocSection(
                id = "native_dsl",
                category = DocCategory.OVERVIEW,
                title = "Native Kodra DSL & kodra.toml (v1.6)",
                summary = "Write entire mobile apps in pure .kod source files configured by a clean kodra.toml manifest — no JSON UI trees or JSON action objects required. Legacy kodra.json projects stay supported and can be migrated with `kodra migrate-dsl`.",
                bullets = listOf(
                    "Keywords: app, navigation, start, screen, component, state, computed, let, var, const, fun/fn, class/init, struct, enum, interface, when/match, if/else, for/in, while, try/catch, async/await.",
                    "Declarative UI DSL supports named arguments and trailing blocks: column(padding = 20, spacing = 16) { heading(value = \"Hi\"); button(\"Send\", variant = \"primary\") { navigate(Transfer) } }.",
                    "Pipeline: kodra.toml + .kod → KodraLexer → KodraLangParser → KodraLangSemanticAnalyzer → KodraLangLowering → SemanticAnalyzer → Typed IR → Optimizer → Kotlin Compose / SwiftUI.",
                    "Flagship templates: NovaBank Fintech, VoltMart E-Commerce, OrbitDash 2D Game, VeloCube 3D Math, PulseChat, AuthGate, and LedgerNotes."
                ),
                codeTitle = "src/main.kod",
                code = """
                    app NovaBank {
                        start Home
                        navigation {
                            screen Home(label = "Home", icon = "home")
                        }
                    }

                    state balance: Double = 250000.0
                    computed formatted = "$${'$'}{balance}"

                    screen Home {
                        column(padding = 20, spacing = 16) {
                            heading(value = "Welcome back")
                            text(value = formatted, size = 24)
                            button("Send Money", variant = "primary") {
                                balance -= 500.0
                                toast("Transfer sent!")
                            }
                        }
                    }
                """.trimIndent()
            ),
            DocSection(
                id = "quickstart",
                category = DocCategory.OVERVIEW,
                title = "Legacy JSON Schema Quickstart (v$specVersion)",
                summary = "Existing kodra.json projects remain 100% supported. Run `kodra migrate-dsl` in the terminal to convert any JSON project into pure native kodra.toml + .kod files.",
                bullets = listOf(
                    "Pipeline: .kod / JSON → Lexer/Parser → AST → Semantic/TypeCheck → Typed IR v$specVersion → Optimizer (incl. CSE) → Kotlin Compose / APK & SwiftUI.",
                    "Multi-file projects automatically load src/*.kod, src/main/*.kod, modules/*/*.kmod, tests/*_test.kod, and legacy *.kodra files alongside kodra.toml or kodra.json.",
                    "Use Smart Auto-Complete, one-tap Auto-Fix, AI Vibecode (Gemini via Firebase AI Logic), Play preview, or Build APK / Export iOS right from Workspace."
                ),
                codeTitle = "kodra.json",
                code = """
                    {
                      "kodra": { "version": "1.4" },
                      "app": {
                        "name": "Quick Counter",
                        "package": "com.example.counter",
                        "startScreen": "home"
                      },
                      "state": {
                        "count": { "type": "int", "initial": 0, "persist": true }
                      },
                      "onAppStart": [
                        { "type": "log", "level": "info", "message": "App started" }
                      ],
                      "screens": [
                        {
                          "id": "home",
                          "title": "Counter",
                          "onScreenEnter": [
                            { "type": "toast", "message": "Count: ${'$'}{count}" }
                          ],
                          "components": [
                            { "type": "heading", "value": "Count: ${'$'}{count}" },
                            { "type": "button", "text": "+1", "action": { "type": "increment", "var": "count", "by": 1 } }
                          ]
                        }
                      ]
                    }
                """.trimIndent()
            ),
            DocSection(
                id = "optimizer_pipeline",
                category = DocCategory.OVERVIEW,
                title = "IR Optimizer Passes (v1.4)",
                summary = "Multi-pass behavior-preserving optimizer runs automatically before Preview, Kotlin generation, and APK packaging.",
                bullets = listOf(
                    "Constant folding: arithmetic (+, -, *, /, %), comparisons, logical identities, and ternary conditionals.",
                    "Pure built-in folding: evaluates math/string/collection built-ins including distinct, reverse, and slice on literal lists.",
                    "Constant propagation: forwards literal StoreState values into straight-line LoadState reads until invalidated.",
                    "Function inlining (v1.4): inlines small parameterless helper functions (<= 3 instructions, no return).",
                    "Unreachable code elimination: strips dead instructions after return, break, or continue in the same block.",
                    "Dead function elimination: drops unreferenced functions transitively across InvokeFn and expression calls.",
                    "Unreachable screen elimination (v1.4): BFS from startScreen and bottomNav drops unreferenced screens.",
                    "Common Subexpression Elimination (CSE): deduplicates identical pure expressions into shared IR temporaries.",
                    "Dead widget/branch/loop removal & string concat merging."
                )
            ),
            DocSection(
                id = "stdlib_16",
                category = DocCategory.OVERVIEW,
                title = "Standard Library (16 std.* Modules)",
                summary = "Modular, platform-neutral standard libraries shared by the compiler, CLI, registry, and IDE autocomplete.",
                bullets = listOf(
                    "Pure modules: std.core, std.collections, std.math, std.string, std.io, std.json, std.time, std.crypto (JDK SHA-256/512, HMAC, SecureRandom, Base64), std.async, std.concurrent, std.logging, std.testing.",
                    "Capability-gated modules: std.fs (storage), std.net & std.http (networking), std.database (sqlite).",
                    "Run `kodra stdlib` in the Terminal to browse all 16 modules and exported functions."
                )
            ),
            DocSection(
                id = "devtools_ios_ai",
                category = DocCategory.OVERVIEW,
                title = "DevTools, iOS Export & AI Vibecode",
                summary = "Full developer workflow inside Kodra IDE backed by the real compiler and Firebase AI Logic.",
                bullets = listOf(
                    "Smart Auto-Complete: context-aware suggestions for .kod DSL, JSON schema, std.* members, structured ops, .kmod/.klock, and Kotlin.",
                    "Auto-Fix: one-tap single fix and batch Fix All in Editor and Inspector Problems tab, plus Ask AI to Fix.",
                    "AI Vibecode: Gemini streaming assistant via Firebase AI Logic + App Check (no API key) with Apply, New File, Insert, and Copy cards.",
                    "Testing & Profiling: run `kodra test`, `kodra report`, `kodra sourcemap`, and inspect Caps/Tests/Report tabs.",
                    "iOS Export: generate Swift/SwiftUI Xcode project files (`kodra export ios` / Build tab). Signing .ipa requires macOS + Xcode."
                )
            ),

            // ── TYPES & EXPRESSIONS ──────────────────────────────────────
            DocSection(
                id = "types_nullability",
                category = DocCategory.TYPES,
                title = "Type System, Nullability & Persistence",
                summary = "Kodra statically checks state initializers, assignments, bindings, and function arguments with numeric widening (int → long → float → number).",
                bullets = listOf(
                    "Primitives: string, int, long, float, number (double), char, boolean.",
                    "Collections: array (List<Any?>), object (Map<String, Any?>).",
                    "Semantic strings: color, url, date (interoperable with string).",
                    "Special types: any, void (function return type).",
                    "Append '?' to allow null (e.g., string?, int?). Assigning null to a non-nullable slot raises KDR3002.",
                    "Set \"persist\": true on a state slot to save/restore its value across app restarts via SharedPreferences (v1.3)."
                ),
                codeTitle = "Nullable, Generic, Model, Enum & Persistent State",
                code = """
                    "models": [
                      { "name": "Task", "fields": [{ "name": "title", "type": "string" }] }
                    ],
                    "enums": [
                      { "name": "Priority", "values": ["LOW", "MEDIUM", "HIGH"] }
                    ],
                    "state": {
                      "score": { "type": "int", "initial": 0, "persist": true },
                      "note": { "type": "string?", "initial": null },
                      "tags": { "type": "array<string>", "initial": ["kotlin", "kodra"] },
                      "priorities": { "type": "array<Priority>", "initial": ["HIGH"] },
                      "counts": { "type": "object<string, int>", "initial": { "done": 2 } }
                    }
                """.trimIndent()
            ),
            DocSection(
                id = "models_enums_generics",
                category = DocCategory.TYPES,
                title = "Models, Enums & Generic Collections (v1.4)",
                summary = "Declare typed structs (models), constrained enums, and generic collections (array<T>, object<K, V>) validated at compile time.",
                bullets = listOf(
                    "models[] — generates Kotlin data classes in AppState.kt; duplicate names/fields emit KDR2032.",
                    "enums[] — generates Kotlin enum classes; invalid values in array<EnumName> or object<K, EnumName> emit KDR3005.",
                    "array<T> checks element initializer types (KDR3003).",
                    "object<K, V> checks map value initializer types (KDR3004)."
                )
            ),
            DocSection(
                id = "expressions",
                category = DocCategory.TYPES,
                title = "Expressions & Precedence",
                summary = "Recursive-descent expression parser supporting precedence, parentheses, ternary conditionals, member/index access, user function calls, and nested string interpolation.",
                bullets = listOf(
                    "Lowest → Highest: ternary (?:) → || → && → == != → < <= > >= → + - → * / % → unary (! -) → postfix (.member, [idx], fn()).",
                    "Member helpers: .length, .size (int), .isEmpty (boolean), and .key lookup on objects.",
                    "Interpolate any expression inside strings with \${expr}, including value-returning Kodra functions (v1.3)."
                ),
                codeTitle = "Expression Examples",
                code = """
                    "value": "Total: ${'$'}{clamp(count * 2 + 1, 0, 100)}"
                    "value": "User: ${'$'}{upper(trim(user.name))}"
                    "value": "Bonus: ${'$'}{computeBonus(score)}"
                    "value": "Tier: ${'$'}{score >= 50 ? \"Gold\" : \"Starter\"}"
                    "visibleIf": "${'$'}{len(tags) > 0 && !isEmpty(user.name)}"
                """.trimIndent()
            ),
            DocSection(
                id = "structured_ops",
                category = DocCategory.TYPES,
                title = "Structured JSON Expressions (op Nodes)",
                summary = "Alongside backward-compatible \${expr} strings, JSON manifests accept typed structured AST expression objects.",
                bullets = listOf(
                    "Arithmetic & logic: add, sub, mul, div, mod, eq, neq, gt, gte, lt, lte, and, or, not, neg.",
                    "Data & calls: const, var, if, call, member, index, object."
                ),
                codeTitle = "Structured Expression Example",
                code = """
                    {
                      "op": "gte",
                      "left": { "op": "add", "left": { "op": "var", "name": "count" }, "right": { "op": "const", "value": 1 } },
                      "right": { "op": "const", "value": 10 }
                    }
                """.trimIndent()
            ),

            // ── LOGIC ────────────────────────────────────────────────────
            DocSection(
                id = "lifecycle_hooks",
                category = DocCategory.LOGIC,
                title = "Lifecycle Hooks & Input Events (v1.3)",
                summary = "React to app startup, screen navigation, and live user input just like React Native and Flutter.",
                bullets = listOf(
                    "onAppStart (root) — runs once when the app launches.",
                    "onScreenEnter (screen) — runs whenever a screen becomes active.",
                    "onScreenExit (screen) — runs when leaving a screen.",
                    "onChange (input/toggle/checkbox/slider/radio/dropdown/tabs) — fires with local variable 'value'.",
                    "list action / onItemClick — fires when tapping a list row with locals 'item' and 'index'."
                ),
                codeTitle = "Lifecycle & onChange Example",
                code = """
                    "onAppStart": [{ "type": "log", "level": "info", "message": "Boot complete" }],
                    "onScreenEnter": [{ "type": "toast", "message": "Welcome back" }],
                    "components": [
                      {
                        "type": "slider",
                        "text": "Volume",
                        "binding": "volume",
                        "min": 0,
                        "max": 100,
                        "onChange": [
                          { "type": "log", "level": "debug", "message": "Volume = ${'$'}{value}" }
                        ]
                      }
                    ]
                """.trimIndent()
            ),
            DocSection(
                id = "functions",
                category = DocCategory.LOGIC,
                title = "Value-Returning Functions (v1.3)",
                summary = "Declare reusable functions with typed/nullable parameters and typed return values. Call them directly inside expressions or via the 'call' action; compiler checks arity (KDR3040), arg types (KDR3041), and return type (KDR3043).",
                codeTitle = "Typed Return Function",
                code = """
                    "functions": [
                      {
                        "name": "doubleScore",
                        "params": [{ "name": "n", "type": "int" }],
                        "returns": "int",
                        "actions": [
                          { "type": "return", "value": "${'$'}{n * 2}" }
                        ]
                      }
                    ],
                    "screens": [
                      {
                        "id": "home",
                        "components": [
                          { "type": "text", "value": "Doubled: ${'$'}{doubleScore(score)}" }
                        ]
                      }
                    ]
                """.trimIndent()
            ),
            DocSection(
                id = "control_flow",
                category = DocCategory.LOGIC,
                title = "Control Flow, Loops & Error Handling",
                summary = "Full procedural logic directly inside actions and functions. Loops are iteration-capped (max 10,000) for UI responsiveness.",
                bullets = listOf(
                    "if / else — boolean condition check (KDR3022).",
                    "switch — value matching with cases[].match/actions and optional default.",
                    "forEach — iterates an array binding itemVar (KDR3028).",
                    "repeat — bounded numeric loop binding indexVar (default 'i').",
                    "while — guarded conditional loop (default maxIterations = 1000).",
                    "break / continue — exits or skips innermost loop iteration (KDR2070 outside loops).",
                    "try / onError — catches runtime errors into errorVar.",
                    "return — exits function early, optionally returning a typed value."
                ),
                codeTitle = "Loops with break & continue",
                code = """
                    {
                      "type": "repeat",
                      "count": 10,
                      "indexVar": "i",
                      "body": [
                        { "type": "if", "condition": "${'$'}{i % 2 == 0}", "then": [{ "type": "continue" }] },
                        { "type": "if", "condition": "${'$'}{i >= 7}", "then": [{ "type": "break" }] },
                        { "type": "arrayPush", "var": "items", "value": "Odd ${'$'}{i}" }
                      ]
                    }
                """.trimIndent()
            ),
            DocSection(
                id = "real_app_actions",
                category = DocCategory.LOGIC,
                title = "Device, Media, Storage & Network Actions (v1.4)",
                summary = "Interact with native Android APIs, zero-permission Photo Picker, local KV storage, and async network endpoints directly from Kodra actions.",
                bullets = listOf(
                    "clipboardCopy — copies text/expression to the system clipboard.",
                    "share — opens the native Android share sheet.",
                    "httpGet / httpPost — async HttpURLConnection; stores body in targetVar and runs onSuccess/onError.",
                    "delay — waits N ms using coroutines before executing nested actions.",
                    "haptic (v1.4) — triggers light or heavy tactile feedback.",
                    "pickMedia (v1.4) — opens zero-permission Android Photo Picker (PickVisualMedia) into targetVar.",
                    "storageWrite / storageRead (v1.4) — persists key/value pairs locally via SharedPreferences."
                ),
                codeTitle = "Device Actions Example",
                code = """
                    { "type": "haptic", "style": "light" }
                    { "type": "pickMedia", "targetVar": "photoUri", "mediaType": "image" }
                    { "type": "storageWrite", "key": "draft", "value": "${'$'}{note}" }
                    { "type": "storageRead", "key": "draft", "targetVar": "note", "default": "" }
                """.trimIndent()
            ),
            DocSection(
                id = "bottom_nav_and_widgets",
                category = DocCategory.WIDGETS,
                title = "Bottom Navigation & v1.4 M3 Widgets",
                summary = "Build multi-tab apps with root bottomNav, per-screen backgroundColor, and 25 native Material 3 widgets.",
                bullets = listOf(
                    "bottomNav — root array of { label, screen, icon } rendered as an M3 NavigationBar.",
                    "screen.backgroundColor — overrides the global theme background for a specific screen.",
                    "New in v1.4: chip, snackbar, grid (columns), modal, and bottomSheet."
                )
            )
        )
    }

    val diagnosticsRef: List<DiagnosticDoc> = listOf(
        DiagnosticDoc("KDR1001–KDR1005", "Parser", "Missing manifest, invalid root object, version header mismatch, or missing app config."),
        DiagnosticDoc("KDR1010–KDR1052", "Parser", "Malformed screen/state/model/enum/function/component/action JSON or unknown action type (KDR1024–KDR1027 for models/enums)."),
        DiagnosticDoc("KDR2001–KDR2003", "Semantic", "Blank app name, invalid package regex, or unusual minSdk warning."),
        DiagnosticDoc("KDR2010–KDR2032", "Semantic", "Invalid/duplicate state identifiers, missing/duplicate screens, invalid startScreen, duplicate functions, or duplicate models/enums/fields (KDR2032)."),
        DiagnosticDoc("KDR2040–KDR2045", "Semantic", "Unknown component type, recommended prop missing, or undefined state binding."),
        DiagnosticDoc("KDR2050–KDR2056", "Semantic", "Undefined navigate/bottomNav screen, state mutation, toggle, function, array, or object target."),
        DiagnosticDoc("KDR2060–KDR2061", "Semantic", "Undefined state variable reference or unknown built-in/user function."),
        DiagnosticDoc("KDR2070", "Semantic", "'break' or 'continue' used outside a forEach, repeat, or while loop."),
        DiagnosticDoc("KDR2090–KDR2092", "Semantic", "Warnings for unused state variables, unreachable screens, or uncalled functions."),
        DiagnosticDoc("KDR3001–KDR3005", "Type Check", "State mismatch (KDR3001), non-null null init (KDR3002), array<T> mismatch (KDR3003), object<K,V> mismatch (KDR3004), or invalid enum value (KDR3005)."),
        DiagnosticDoc("KDR3010–KDR3013", "Type Check", "progress requires numeric (KDR3010), visibleIf requires boolean (KDR3011), toggle/checkbox requires boolean (KDR3012), slider requires numeric (KDR3013)."),
        DiagnosticDoc("KDR3020–KDR3029", "Type Check", "Type mismatches in assignments, compound math, array/map ops, if/while, forEach, or repeat."),
        DiagnosticDoc("KDR3030–KDR3035", "Type Check", "Unary/binary/modulo/logical operator mismatches, non-numeric index, or non-boolean ternary condition."),
        DiagnosticDoc("KDR3040–KDR3043", "Type Check", "Function argument count mismatch (KDR3040), argument type mismatch (KDR3041), built-in arity error (KDR3042), or return value type mismatch (KDR3043).")
    )

    val changelog: List<ChangelogRelease> = listOf(
        ChangelogRelease(
            version = "1.6.0",
            date = "2027-01-02",
            title = "Native .kod Language Migration, kodra.toml & Flagship Templates",
            isLatest = true,
            highlights = listOf(
                ChangelogEntry(ChangeKind.ADDED, "Native `kodra.toml` manifest parser & serializer replacing required `kodra.json` (legacy JSON remains fully backward compatible)."),
                ChangelogEntry(ChangeKind.ADDED, "Expanded native `.kod` DSL: `fun`/`when` aliases, `computed`, `app { start; navigation {} }`, screen-local `state`/`computed`/`fun`, named widget args, class `init`, and dotted imports."),
                ChangelogEntry(ChangeKind.ADDED, "Non-destructive AST-based JSON-to-.kod migrator (`KodraJsonToDslMigrator` + `kodra migrate-dsl [--apply]` terminal command)."),
                ChangelogEntry(ChangeKind.ADDED, "7 pure-`.kod` showcase templates: NovaBank Fintech, VoltMart E-Commerce, OrbitDash 2D Game, VeloCube 3D Math, PulseChat, AuthGate, and LedgerNotes."),
                ChangelogEntry(ChangeKind.IMPROVED, "Updated syntax highlighter (TOML + new keywords), autocomplete snippets, AI Vibecode system prompt, and project opener to prioritize `.kod` + `kodra.toml`.")
            )
        ),
        ChangelogRelease(
            version = "1.5.0",
            date = "2027-01-02",
            title = "AI Vibecode, Smart Auto-Complete, Auto-Fix & Phase 4–9 Ecosystem Sync",
            isLatest = false,
            highlights = listOf(
                ChangelogEntry(ChangeKind.ADDED, "AI Vibecode Studio powered by Gemini via Firebase AI Logic + App Check (no API key) with streaming replies and Apply, New File, Insert, and Copy code cards."),
                ChangelogEntry(ChangeKind.ADDED, "Smart Auto-Complete engine across .kod DSL, JSON schema, std.* member exports, structured op nodes, .kmod/.klock, and Kotlin with manual Suggest toggle."),
                ChangelogEntry(ChangeKind.ADDED, "Deterministic in-place Auto-Fix (single Fix + batch Fix All + Ask AI to Fix) wired into both the Editor toolbar and Inspector Problems tab."),
                ChangelogEntry(ChangeKind.ADDED, "Inspector Caps, Tests, and Report tabs, Build panel iOS SwiftUI export & Run Tests actions, and `kodra stdlib` terminal command (16 modules)."),
                ChangelogEntry(ChangeKind.IMPROVED, "Synced IDE docs, Settings toggles, Preview v1.4 badge, Dashboard changelog label, and optimizer CSE reporting with Phases 4–9.")
            )
        ),
        ChangelogRelease(
            version = "1.4.0",
            date = "2027-01-01",
            title = "Generics, Models, Enums, HOFs, bottomNav, Device Actions & Split Preview",
            isLatest = false,
            highlights = listOf(
                ChangelogEntry(ChangeKind.ADDED, "Generic collections (array<T>, object<K, V> with KDR3003/KDR3004) plus user-defined models (structs) and enums (KDR1024–KDR1027, KDR2032, KDR3005)."),
                ChangelogEntry(ChangeKind.ADDED, "8 higher-order collection built-ins: map, filter, find, sortBy, reduce, distinct, reverse, and slice (35 built-ins total)."),
                ChangelogEntry(ChangeKind.ADDED, "5 new Material 3 widgets (chip, snackbar, grid, modal, bottomSheet — 25 total), root bottomNav NavigationBar, and per-screen backgroundColor."),
                ChangelogEntry(ChangeKind.ADDED, "4 device actions: haptic, zero-permission pickMedia (PickVisualMedia), storageWrite, and storageRead (38 actions total), plus custom icon/splash color resources."),
                ChangelogEntry(ChangeKind.ADDED, "IrOptimizer function inlining (inlinedCalls) and unreachable screen elimination (unreachableScreensRemoved), plus HOF literal folding."),
                ChangelogEntry(ChangeKind.ADDED, "Toggleable split-pane Editor + Live Preview on wide screens (>= 840dp), 2 new templates (Task Hub v1.4, REST API Explorer), CompilerTarget descriptor, and pure-Kotlin desktop portability interfaces.")
            )
        ),
        ChangelogRelease(
            version = "1.3.0",
            date = "2026-12-31",
            title = "Widgets, Lifecycle, Value-Returning Functions, HTTP & Dedicated Docs Tabs",
            highlights = listOf(
                ChangelogEntry(ChangeKind.ADDED, "Value-returning user functions callable directly inside expressions with return-type checking (KDR3043) and transitive dead-function elimination in IrOptimizer."),
                ChangelogEntry(ChangeKind.ADDED, "Lifecycle hooks and input events: onAppStart, onScreenEnter, onScreenExit, onChange, and list onItemClick."),
                ChangelogEntry(ChangeKind.ADDED, "7 new Material 3 widgets: image, slider (KDR3013 numeric check), checkbox, radio, dropdown, tabs, and fab, plus dynamic list itemTemplate."),
                ChangelogEntry(ChangeKind.ADDED, "Real app actions & persistence: persist: true (SharedPreferences), clipboardCopy, share, httpGet, httpPost, and delay."),
                ChangelogEntry(ChangeKind.ADDED, "In-app Preview Log Console with timestamp, level filter chips, and Clear button."),
                ChangelogEntry(ChangeKind.ADDED, "Live built-in parameter signature hints inside KodraCodeEditor and Copy Fix quick-fixes in Diagnostics."),
                ChangelogEntry(ChangeKind.IMPROVED, "Split Kodra Docs into dedicated tabs: Overview, UI Widgets, Logic, Types & Expr, Built-ins (27 signatures), Errors, and Changelog.")
            )
        ),
        ChangelogRelease(
            version = "1.2.0",
            date = "2026-12-31",
            title = "In-App Docs, Changelog & Loop Control",
            highlights = listOf(
                ChangelogEntry(ChangeKind.ADDED, "Added interactive Docs & Changelog screen accessible from Dashboard and Workspace."),
                ChangelogEntry(ChangeKind.ADDED, "Added 'break' and 'continue' loop control actions with compile-time KDR2070 check across AST, IR, Optimizer, Kotlin codegen, Live Preview, and standalone APK runtime."),
                ChangelogEntry(ChangeKind.ADDED, "Added straight-line constant propagation pass in IrOptimizer (tracks propagatedLoads metric)."),
                ChangelogEntry(ChangeKind.ADDED, "Added unreachable instruction elimination after return, break, and continue (tracks unreachableRemoved metric)."),
                ChangelogEntry(ChangeKind.IMPROVED, "Updated KotlinCodeGenerator to emit Kotlin for-range loops for repeat so break/continue compile cleanly."),
                ChangelogEntry(ChangeKind.IMPROVED, "Synced Dashboard compiler version badge dynamically with KodraSpec.SPEC_VERSION."),
                ChangelogEntry(ChangeKind.ADDED, "Created root CHANGELOG.md and synced app-progress.md, compiler-progress.md, and kodra-logic.md."),
                ChangelogEntry(ChangeKind.FIXED, "Fixed ExpressionParser misparsing prose labels like \"Items (\${count})\" as unknown function calls (KDR2061).")
            )
        ),
        ChangelogRelease(
            version = "1.1.0",
            date = "2026-12-31",
            title = "Kodra Language v1.1 Expansion",
            highlights = listOf(
                ChangelogEntry(ChangeKind.ADDED, "Recursive-descent ExpressionParser with full operator precedence, parentheses, ternaries (?:), indexing, member access, and nested string interpolation."),
                ChangelogEntry(ChangeKind.ADDED, "Expanded type system: long, float, char, url, date, any, object, and nullable '?' annotations (KDR3002)."),
                ChangelogEntry(ChangeKind.ADDED, "27 built-in standard library functions across math, string, collection, and conversion categories with optimizer folding."),
                ChangelogEntry(ChangeKind.ADDED, "Parameterized functions with arity/type checking (KDR3040, KDR3041) and scoped local variables."),
                ChangelogEntry(ChangeKind.ADDED, "Actions: multiply, divide, modulo, arrayPush, arrayRemoveAt, arrayClear, mapSet, mapRemove, toast, log, switch, forEach, repeat, while, try/catch, and return."),
                ChangelogEntry(ChangeKind.IMPROVED, "Upgraded IrJsonSerializer, KodraPreviewRuntime (with inline toast banner and bound lists), KotlinCodeGenerator (KodraStdLib), and embedded Java 8 APK runtime."),
                ChangelogEntry(ChangeKind.ADDED, "Added app-progress.md, compiler-progress.md, and kodra-logic.md tracking docs.")
            )
        ),
        ChangelogRelease(
            version = "1.0.0",
            date = "2026-12-30",
            title = "On-Device APK Toolchain & CI",
            highlights = listOf(
                ChangelogEntry(ChangeKind.ADDED, "CodeAssist-style on-device APK build pipeline bundling libaapt2.so (arm64-v8a, armeabi-v7a, x86, x86_64), android.jar, ECJ 3.26.0, D8/R8 8.5.35, and apksig 8.5.2."),
                ChangelogEntry(ChangeKind.ADDED, "4-byte resources.arsc alignment, v1/v2/v3 APK signing with ApkVerifier, and REQUEST_INSTALL_PACKAGES install flow."),
                ChangelogEntry(ChangeKind.CHANGED, "Renamed app namespace and applicationId to com.kodra.ide and moved builder code to com.kodra.ide.builder."),
                ChangelogEntry(ChangeKind.FIXED, "Fixed Live Preview crash by removing nested verticalScroll and guarding NaN/Infinity progress values."),
                ChangelogEntry(ChangeKind.FIXED, "Fixed GitHub Actions debug APK workflow by replacing deprecated setup-android@v3 'tools' install with direct sdkmanager --licenses.")
            )
        ),
        ChangelogRelease(
            version = "0.9.0",
            date = "2026-12-29",
            title = "Initial Kodra IDE Release",
            highlights = listOf(
                ChangelogEntry(ChangeKind.ADDED, "Multi-file JSON/Kodra parser, AST, semantic analyzer, Typed IR, optimizer, and Jetpack Compose Kotlin generator."),
                ChangelogEntry(ChangeKind.ADDED, "Dashboard, Room project database, project templates, explorer, syntax-highlighting code editor, diagnostics, terminal, and live preview.")
            )
        )
    )
}
