# Phase 2 Engineering Report — Part 1: Text-Based Kodra Language Lexer & Token Stream

Date: `2027-01-01`
Reference specification: [`goal.md`](../../goal.md) (Part 2)
Previous report: [`docs/phase-reports/phase-1-part-3-kodra-core.md`](phase-1-part-3-kodra-core.md)
Status tracker: [`feature-status.md`](../../feature-status.md)

## 1. What Was Inspected

- Existing `:kodra-core` compiler diagnostics (`CompilerStage`, `DiagnosticBag`, `SourceSpan`) to align lexer errors with existing span and stage structures.
- Existing `:kodra-core` module configuration and pure-JVM test suite (`KodraCoreSmokeTest`).
- Newly added `KodraLexer.kt` and `KodraLexerTest.kt`, identifying a minor API hazard where `tokenize()` bypassed `next()`'s queued interpolation state (`pendingInterpStart` / `pendingStringContinuation`).

## 2. What Was Implemented

- Implemented platform-neutral `KodraLexer` and token definitions in `:kodra-core`:
  - `KodraSourceFormat.detect(source)` to distinguish legacy JSON-schema `.kodra` files (`{...}`) from native text-based Kodra language source (`KODRA_LANG`).
  - `KodraTokenKind` and `KodraToken` covering identifiers, integer/float/char/string literals, interpolation tokens (`STRING_START`, `STRING_PART`, `STRING_END`, `INTERP_START`, `INTERP_END`), 48 keywords (`let`, `const`, `var`, `fn`, `class`, `struct`, `interface`, `enum`, `type`, `import`, `export`, `pub`, `private`, `internal`, `platform`, `screen`, `state`, `component`, `match`, `async`, `await`, `try`, `catch`, `finally`, `throw`, etc.), delimiters, and multi-character operators (`->`, `=>`, `..`, `..<`, `?:`, `?.`, `!!`, `::`, compound assignments).
  - Exact 1-based `SourceSpan` tracking across newlines, `//` line comments, and nested `/* ... */` block comments.
  - Numeric literals with `_` separators, `0x` hexadecimal, `0b` binary, floats (without breaking `1..5` ranges or `42.toString()` member calls), and scientific exponents.
  - Escape sequences (`\n`, `\r`, `\t`, `\\`, `\"`, `\'`, `\$`, `\0`, `\uXXXX`) and nested `${...}` string interpolation via a brace-depth mode stack (`interpBraceStack`).
  - Structured lexer diagnostics on `CompilerStage.LEXER`: `KDR0001` (unterminated string), `KDR0002` (unterminated block comment), `KDR0003` (invalid escape/unicode), `KDR0004` (malformed numeric literal), `KDR0005` (malformed/unterminated char literal), `KDR0006` (unexpected character), `KDR0007` (unterminated string interpolation).
- Delegated `tokenize()` directly to `tokenizeAll()` so both list-producing entrypoints always sequence interpolation continuation tokens accurately through `next()`.
- Added unit tests in `KodraLexerTest.kt` covering format detection, declarations/operators/comments/numbers/spans, nested string interpolation with braces, range/member dots after integers, and lexer error recovery.

## 3. Files & Modules Changed

- Created: `kodra-core/src/main/kotlin/com/kodra/ide/compiler/lexer/KodraLexer.kt`
- Created: `kodra-core/src/test/kotlin/com/kodra/ide/compiler/lexer/KodraLexerTest.kt`
- Modified: `feature-status.md`
- Created: `docs/phase-reports/phase-2-part-1-lexer.md`

## 4. New Dependencies

- None (pure Kotlin stdlib + existing JUnit `4.13.2`).

## 5. Architectural Decisions

- Kept the lexer 100% pure Kotlin inside `:kodra-core` with zero Android or Apple SDK imports, ensuring it serves Android, iOS, and future CLI targets equally.
- Added `KodraSourceFormat.detect()` so the upcoming Phase 2 parser can cleanly route JSON-schema `.kodra` projects and text-based `.kodra` files without breaking existing v1.4 projects.
- Used an explicit brace-depth stack (`ArrayDeque<Int>`) with pull-style continuation sequencing (`pendingInterpStart` / `pendingStringContinuation`) so arbitrary nested `{ ... }` blocks and nested strings inside `${ ... }` tokenize cleanly in a single pass.
- Emitted `ERROR` tokens and continued scanning on malformed literals/comments so IDE diagnostics and downstream recovery receive multiple errors in one pass.

## 6. Tests Executed & Actual Results

- `./gradlew :kodra-core:test --rerun-tasks` → **`BUILD SUCCESSFUL in 18s`**:
  - `com.kodra.ide.compiler.lexer.KodraLexerTest`: **5 tests, 0 failures, 0 errors, 0 skipped** (`0.087s`).
  - `com.kodra.ide.core.KodraCoreSmokeTest`: **2 tests, 0 failures, 0 errors, 0 skipped** (`0.165s`).
  - Total `:kodra-core:test`: **7/7 passed**.
- Note: `:app` was not modified in this part, so `:app:testDebugUnitTest` and `compile_applet` were not re-run. One pre-existing warning remains in `KotlinCodeGenerator.kt:519` (unnecessary `!!`, untouched).

## 7. Known Limitations

- The lexer is not yet wired into `CompilerPipeline.kt` or `KodraParser.kt`; JSON-schema `.kodra` files continue using the existing frontend until Part 2 lands.
- Escape validation for `KDR0003`, unexpected character `KDR0006`, and unterminated interpolation `KDR0007` are implemented in `KodraLexer.kt` but not yet individually asserted in `KodraLexerTest.kt`.
- Raw/multiline triple-quoted strings (`"""..."""`) and unicode identifier classes beyond `Char.isLetter()` are deferred until needed.

## 8. Remaining Work in Phase 2

- Text-based Kodra language AST & recursive-descent parser (Part 2).
- Semantic analysis / type checking for new language constructs (classes, structs, interfaces, access modifiers, closures, `match`, `async`/`await`, imports/exports).
- Lowering text-based AST into the shared platform-neutral IR and connecting to `CompilerPipeline.kt`.
- Source maps (Kodra → generated backend code).

## 9. Next Recommended Implementation Phase

**Phase 2 — Part 2: Text-Based Kodra Language AST & Recursive-Descent Parser (in `:kodra-core`)**
- Build the platform-neutral AST and recursive-descent parser consuming `KodraLexer` tokens for declarations (`let`/`const`/`var`, `fn`, `struct`/`class`, `interface`, `enum`, `import`/`export`), statements, expressions (including interpolation, closures, `match`, `try`/`catch`, `async`/`await`), and error recovery with `SourceSpan`s — while keeping JSON-schema `.kodra` projects working via `KodraSourceFormat.detect()`.
