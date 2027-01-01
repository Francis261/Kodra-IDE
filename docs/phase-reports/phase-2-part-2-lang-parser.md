# Phase 2 Engineering Report — Part 2: Text-Based `.kod` AST & Recursive-Descent Parser

Date: `2027-01-01`
Reference specification: [`goal.md`](../../goal.md) (Part 2) & [`docs/file-formats.md`](../file-formats.md)
Previous report: [`docs/phase-reports/phase-2-file-extensions.md`](phase-2-file-extensions.md)
Status tracker: [`feature-status.md`](../../feature-status.md)

## 1. What Was Inspected

- Existing `KodraLexer.kt` tokens (`KodraTokenKind`, `KodraToken`), `SourceSpan`, `DiagnosticBag`, and `CompilerStage`.
- Existing `KodraAst.kt` (`KodraProgram`), `KodraParser.kt` integration hook for `KodraSourceFormat.KODRA_LANG`, and `KodraCompilerPipeline.kt`.

## 2. What Was Implemented

- **Platform-neutral text-based `.kod` AST (`KodraLangAst.kt` in `:kodra-core`)**:
  - `KodraLangFile` with `moduleName`, `imports`, `declarations`, `span`, and `dumpTree()`.
  - `KodraVisibility` (`PUBLIC`, `PRIVATE`, `INTERNAL`), `KodraTypeRef` (`Named` with generics/nullability, `FunctionType`).
  - `KodraImportDecl` supporting named/aliased, namespace wildcard (`* as`), default, and side-effect imports.
  - Declarations: `VarDecl`, `FnDecl` (`async`, `override`, generics, block & `->` expr body), `StructDecl`, `ClassDecl` (`extends`/`implements`), `InterfaceDecl`, `EnumDecl`, `TypeAliasDecl`, `ScreenDecl`, `ComponentDecl`, `StateDecl`, and `PlatformBlockDecl` (`platform android { ... }` / `platform ios { ... }`).
  - Statements: `Block`, `VarStmt`, `ExprStmt`, `ReturnStmt`, `ThrowStmt`, `BreakStmt`, `ContinueStmt`, `IfStmt`, `WhileStmt`, `ForInStmt`, `TryCatchStmt`.
  - Expressions: literals, nested `${...}` `StringInterp`, `Binary`, `Unary`, `Await`, `Assign`, `Member` (`.`/`?.`), `Index`, `NonNull` (`!!`), `Call`, `ArrayLit`, `ObjectLit`, `Range` (`..`/`..<`), `Lambda`, `IfExpr`, `MatchExpr`.
- **Recursive-descent parser (`KodraLangParser.kt` in `:kodra-core`)**:
  - Consumes `KodraLexer` tokens with structured `KDR1200`–`KDR1229` diagnostics on `CompilerStage.PARSER` and synchronization-based error recovery (`synchronizeDecl`, `synchronizeStmt`).
  - Unambiguous lookahead for lambdas (`looksLikeLambda()`) and safe `allowTrailingBlock` flag so declarative UI blocks like `Column { Badge("Hello") }` parse inside `screen`/`component` without colliding with `if`/`while`/`match` braces.
- **Compiler pipeline wiring (`KodraAst.kt` & `KodraParser.kt`)**:
  - Added `langFiles: List<KodraLangFile> = emptyList()` to `KodraProgram` and appended parsed `.kod` AST trees in `KodraProgram.dumpTree()`.
  - Replaced the previous raw-token `FROM` scan in `KodraParser.kt` with `KodraLangParser.parse(...)`, feeding real `KodraImportDecl` entries into import resolution (`KDR1094`) and circular import detection (`KDR1095`).
  - Updated `KDR1092` warning text to reflect honestly that `.kod` files are now parsed into ASTs while semantic analysis & IR lowering land in **Phase 2 — Part 3**.

## 3. Files & Modules Changed

- Created:
  - `kodra-core/src/main/kotlin/com/kodra/ide/compiler/lang/KodraLangAst.kt`
  - `kodra-core/src/main/kotlin/com/kodra/ide/compiler/lang/KodraLangParser.kt`
  - `kodra-core/src/test/kotlin/com/kodra/ide/compiler/lang/KodraLangParserTest.kt`
  - `docs/phase-reports/phase-2-part-2-lang-parser.md`
- Modified:
  - `kodra-core/src/main/kotlin/com/kodra/ide/compiler/ast/KodraAst.kt`
  - `kodra-core/src/main/kotlin/com/kodra/ide/compiler/parser/KodraParser.kt`
  - `feature-status.md`

## 4. New Dependencies

- None.

## 5. Architectural Decisions

- Kept the text-based `.kod` AST completely platform-neutral inside `:kodra-core` with zero Android or Apple SDK imports, and included first-class `platform android { ... }` / `platform ios { ... }` blocks per the Native iOS requirement.
- Kept legacy JSON-schema `.kod` / `.kodra` projects untouched and working side-by-side through `KodraSourceFormat.detect()`.
- Scoped `allowTrailingBlock` strictly to `screen`/`component` bodies (disabled in `parseCondition()`) to avoid grammar ambiguity while keeping declarative UI syntax ergonomic.

## 6. Tests Executed & Actual Results

- `./gradlew :kodra-core:test :app:testDebugUnitTest` → **`BUILD SUCCESSFUL in 19s`**:
  - `KodraLangParserTest`: **7/7 passed** (`0.331s`) — covers module/imports, structs/classes/interfaces/enums/type aliases/visibility, control flow/`try`/`catch`/`await`/lambdas/`match`/interpolation, precedence/ranges/object literals, `screen`/`component`/`state`/`platform` blocks, syntax error recovery, and `CompilerPipeline` AST + circular import integration (`KDR1095`).
  - `KodraLexerTest`: **5/5 passed** (`0.058s`).
  - `KodraFileFormatsTest`: **7/7 passed** (`0.089s`).
  - `KodraCoreSmokeTest`: **2/2 passed** (`0.042s`).
  - `KodraCompilerTest`: **27/27 passed** (`0.355s`).
  - `ExampleRobolectricTest`: **1/1 passed** (`5.742s`).
  - `ExampleUnitTest`: **1/1 passed** (`0.001s`).
  - Total: **50/50 tests passed** (21 in `:kodra-core`, 29 in `:app`).

## 7. Known Limitations

- Text-based `.kod` AST nodes are parsed, import-resolved, and dumped, but are **not yet type-checked or lowered into shared IR** — that is **Phase 2 — Part 3**.
- Generic call type arguments (e.g. `parse<User>(json)`), named call arguments (e.g. `Row(spacing = 8)`), and destructuring declarations are not yet parsed in `KodraLangParser`.
- `KDR1092` remains active for text-based `.kod` files until semantic analysis & IR lowering land.

## 8. Next Recommended Step

**Phase 2 — Part 3: Semantic Analysis, Type Checking & Shared IR Lowering for `.kod` AST (in `:kodra-core`)**
- Type-check `KodraLangFile` declarations (`struct`/`class`/`interface`/`enum`/`fn`/`let`/`var`/`const`, visibility, `export` checks, `match` exhaustiveness, `async`/`await`, closures) and lower supported constructs into the shared platform-neutral Kodra IR so real `.kod` files compile through `CompilerPipeline` into native output without `KDR1092`.
