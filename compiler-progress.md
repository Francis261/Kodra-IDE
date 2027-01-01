# Kodra Compiler Progress

Spec Version: **1.4** (backwards-compatible with `1.0`–`1.3` and `.0` variants)

## Pipeline Overview
```
JSON / .kodra source
  → JsonParser (line/col spans)
  → KodraParser + ExpressionParser (recursive descent)
  → KodraProgram AST (v1.4)
  → SemanticAnalyzer (symbols, models, enums, generics, nullability, loop depth, value returns, type checking)
  → IrBuilder → Typed IR (IrApp v1.4)
  → IrOptimizer (folding, const prop, HOF folding, inlining, unreachable/screen/dead-fn elimination)
  → Backends:
      1. KotlinCodeGenerator (Compose + data/enum classes + NavigationBar + PickVisualMedia + KodraStdLib)
      2. IrJsonSerializer (pure-Kotlin RFC-8259 assets/kodra_app.json)
      3. KodraPreviewRuntime (in-IDE Compose IR interpreter + Log Console + KV + Haptics + Photo Picker)
      4. OnDeviceApkBuilder (embedded Java 8 MainActivity.java + aapt2 + ECJ + D8/R8 + apksig)
```

## Completed Compiler Features (v1.4)

### 1. Frontend & Parser
- Multi-file project parsing: `kodra.json`, `screens/*.kodra`, `logic/*.kodra`, standalone `.kodra`.
- Line/column `SourceSpan` preservation and trailing-comma detection.
- Recursive-descent `ExpressionParser`:
  - Precedence: `||` → `&&` → `== !=` → `< <= > >=` → `+ -` → `* / %` → unary `! -` → postfix `.member`, `[index]`, `(args)` → primary.
  - Parenthesized subexpressions, ternary `cond ? a : b`, array literals `[...]`, string/number/bool/null literals.
  - Nested `${...}` template interpolation in `KodraParser`.
  - Structured expression objects: `{"ref": ...}`, `{"call": ..., "args": [...]}`, `{"op": ..., "left": ..., "right": ...}`, and raw `ObjectLit` maps.
- Nullable type annotations via trailing `?` (e.g., `string?`, `int?`, `object?`).

### 2. Type System (`KodraType`)
- Primitives: `string`, `int`, `long`, `float`, `number` (double), `char`, `boolean`.
- Collections & Generics: `array` / `array<T>` (`List<T>`), `object` / `object<K, V>` (`Map<K, V>`).
- User-Defined Declarations: `models` (structs → Kotlin `data class`) and `enums` (→ Kotlin `enum class`).
- Semantic string subtypes: `color`, `url`, `date`.
- Special types: `any`, `void`, `function`, `unknown`.
- Nullability tracking on state slots and function parameters (`nullable: Boolean`).
- Numeric widening: `int → long → float → number`.

### 3. Semantic Analysis & Diagnostics
- **Parser (`KDR1xxx`)**: `KDR1001`–`KDR1052` (incl. `KDR1024`–`KDR1025` for `models` and `KDR1026`–`KDR1027` for `enums`).
- **Semantic (`KDR2xxx`)**:
  - `KDR2001`–`KDR2003`: App name, package regex, `minSdk` range.
  - `KDR2010`–`KDR2011`: State identifiers & duplicates.
  - `KDR2020`–`KDR2022`: Screen count, duplicates, startScreen target.
  - `KDR2030`–`KDR2032`: Duplicate functions (`KDR2030`), duplicate models/enums/fields (`KDR2032`).
  - `KDR2040`–`KDR2045`: Component schema, required props, undefined binding.
  - `KDR2050`–`KDR2056`: Undefined navigate/`bottomNav` screen, state mutation targets, toggle/call targets, undefined array (`KDR2055`) / object (`KDR2056`) targets.
  - `KDR2060`–`KDR2061`: Undefined state reference, unknown built-in function.
  - `KDR2070`: `break` or `continue` used outside a `forEach`, `repeat`, or `while` loop (`loopDepth` tracking).
  - `KDR2090`–`KDR2092`: Unused state / screen / function warnings.
- **Type Checker (`KDR3xxx`)**:
  - `KDR3001`–`KDR3005`: State initializer mismatch (`KDR3001`), non-nullable null init (`KDR3002`), `array<T>` element mismatch (`KDR3003`), `object<K, V>` entry mismatch (`KDR3004`), invalid enum value (`KDR3005`).
  - `KDR3010`–`KDR3013`: `progress` numeric (`KDR3010`), `visibleIf` boolean (`KDR3011`), `toggle`/`checkbox` boolean binding (`KDR3012`), `slider` numeric binding (`KDR3013`).
  - `KDR3020`–`KDR3029`: Assignments, numeric compound mutations (`+=`, `-=`, `*=`, `/=`, `%=`), toggle, array ops, map ops, `if`/`while` boolean condition, `forEach` array collection, `repeat` numeric count.
  - `KDR3030`–`KDR3035`: Unary `!`/`-`, binary arithmetic/`%`/logical ops, array index numeric check, ternary condition boolean check.
  - `KDR3040`–`KDR3043`: Function call arity (`KDR3040`), argument type (`KDR3041`), built-in function arity (`KDR3042`), return value type mismatch (`KDR3043`).
- Local variable scoping for function `params`, `forEach` `itemVar`, `repeat` `indexVar`, `try` `errorVar`, `onChange` `value`, `list` `item`/`index`, and HTTP `response`/`errorVar`.
- Expression-level user-defined function calls and all 35 built-ins (incl. 8 HOFs) validated against signatures and return types.

### 4. Typed IR v1.4 (`KodraIr.kt`)
- `IrModelField`, `IrModel`, `IrEnum`, `IrNavItem`, `IrApp.models`/`enums`/`bottomNav`, `IrApp.onAppStart`.
- `IrStateSlot.nullable`, `IrStateSlot.persist`, `IrStateSlot.genericArg`, `IrParam.genericArg`.
- `IrScreen.backgroundColor`, `IrScreen.onScreenEnter`/`onScreenExit`.
- `IrWidget.columns` (for `grid`), `minValue`, `maxValue`, `stepValue`, `itemTemplate`, `onChange` supporting **25 widget kinds**.
- `IrExpr`: `ConstString`, `ConstNumber`, `ConstBool`, `ConstNull`, `LoadState`, `Concat`, `BinOp`, `UnOp`, `ListLiteral`, `MapLiteral`, `IndexGet`, `MemberGet`, `Call` (with resolved user return type), `Ternary`.
- `IrInstruction`: adds `Haptic`, `PickMedia`, `StorageWrite`, `StorageRead` alongside `ClipboardCopy`, `Share`, `HttpRequest`, `Delay`, and all v1.2 instructions (**38 actions**).
- `IrPrinter` updated to `; Kodra Typed IR v1.4`.

### 5. Optimizer (`IrOptimizer.kt`)
- Constant folding for unary `!`/`-`, binary arithmetic (including `%`), comparisons, logical ops, algebraic identities, and ternaries.
- Pure built-in call folding including literal folding for **`reverse`**, **`distinct`**, and **`slice`**.
- Constant `IndexGet` / `MemberGet` folding on literal arrays/maps/strings and string `Concat` merging.
- Straight-line constant propagation (`propagatedLoads`) and unreachable instruction elimination (`unreachableRemoved`).
- Redundant consecutive `StoreState`, dead `Branch`, dead `visibleIf=false` widget, and dead loop elimination.
- **Transitive dead-function elimination** (`deadFunctionsRemoved`): traces reachability from `onAppStart`, `onScreenEnter`, `onScreenExit`, and widget handlers across `InvokeFn` and `IrExpr.Call`.
- **Function inlining (v1.4)** (`inlinedCalls`): inlines parameterless, non-recursive, `1..3` instruction helper functions with no `Return`.
- **Unreachable screen elimination (v1.4)** (`unreachableScreensRemoved`): BFS from `startScreen` + `bottomNav` targets + `onAppStart` + live functions.

### 6. Backends & Runtimes
- `KotlinCodeGenerator`: Emits `enum class`, `data class` models, `MediaPickRequest`, `NavigationBar` (`bottomNav`), `SnackbarHost`, `PickVisualMedia` launcher, haptic trigger, `SharedPreferences` KV helpers, 8 new `KodraStdLib` HOF functions, per-screen `backgroundColor`, and all 25 widgets.
- `IrJsonSerializer`: Pure-Kotlin RFC-8259 serializer supporting all v1.4 declarations, `bottomNav`, `genericArg`, `backgroundColor`, `columns`, and `haptic`/`pick_media`/`store_write`/`store_read`.
- `KodraPreviewRuntime` & `OnDeviceApkBuilder` (`MainActivity.java`): Both execute all v1.4 instructions, 25 widgets, 35 built-in functions, `bottomNav`, and per-screen `backgroundColor`.

## Recently Completed in v1.4 (Moved from Roadmap)
- [x] Higher-order array transforms (`map`, `filter`, `find`, `sortBy`, `reduce`, `distinct`, `reverse`, `slice`).
- [x] Generic collection types (`array<T>`, `object<K, V>` with `KDR3003`/`KDR3004`).
- [x] User-defined structs (`models`) & `enums` (`KDR1024–KDR1027`, `KDR2032`, `KDR3005`).
- [x] Function inlining (`inlinedCalls`) and unreachable screen elimination (`unreachableScreensRemoved`).

## Planned Roadmap (v1.5+)
- First-class lambda expressions (`(x) => expr`) and closure capture.
- Exhaustive `switch` checks for `enums` and typed field checking on `models`.
- Live embedded `kotlinc` compilation backend alongside ECJ Java runtime.
