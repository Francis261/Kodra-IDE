# Kodra Ecosystem Documentation Index

This index maps the 19 documentation topics from `goal.md` (Part 14) to real, current documentation and verified source files. Features not yet executed on target devices or public hosts are clearly marked.

1. **Kodra Language Guide**: `kodra-logic.md`, `compiler-progress.md`, `docs/phase-reports/phase-2-part-1-lexer.md`
2. **Syntax Reference**: `kodra-core/src/main/kotlin/com/kodra/ide/language/KodraSpec.kt`, `kodra-core/src/main/kotlin/com/kodra/ide/compiler/lexer/KodraLexer.kt`
3. **Type System**: `kodra-core/src/main/kotlin/com/kodra/ide/compiler/semantic/SemanticAnalyzer.kt`, `docs/phase-reports/phase-2-part-3-semantic-lowering.md`
4. **Compiler Architecture**: `docs/phase-reports/phase-1-part-3-kodra-core.md`, `kodra-core/src/main/kotlin/com/kodra/ide/compiler/CompilerPipeline.kt`
5. **AST and IR Architecture**: `kodra-core/src/main/kotlin/com/kodra/ide/compiler/ast/KodraAst.kt`, `kodra-core/src/main/kotlin/com/kodra/ide/compiler/ir/KodraIr.kt`, `kodra-core/src/main/kotlin/com/kodra/ide/compiler/optimizer/IrOptimizer.kt`
6. **Project Structure**: `docs/file-formats.md`, `docs/phase-reports/phase-3-part-1-project-modules.md`
7. **Module System**: `kodra-core/src/main/kotlin/com/kodra/ide/project/KodraProjectSystem.kt`
8. **Package Manager**: `docs/phase-reports/phase-5-package-manager.md`, `kodra-core/src/main/kotlin/com/kodra/ide/packages/`
9. **Package Publishing**: `kodra-cli/src/main/kotlin/com/kodra/cli/KodraCli.kt` (`kodra publish [--dry-run]`), `docs/phase-reports/phase-7-official-package-registry.md`
10. **Registry API**: `kodra-registry/src/main/kotlin/com/kodra/registry/RegistryServer.kt` (live docs served at `/docs/api` when running the server)
11. **CLI Installation**: Build runnable Linux/macOS/Windows scripts via `./gradlew :kodra-cli:installDist` (`kodra-cli/build/install/kodra/bin/`); hosted curl/PowerShell URLs are deferred until a release server is provisioned.
12. **CLI Commands**: `docs/phase-reports/phase-6-cross-platform-cli.md`, `kodra help`
13. **Native Android API Reference**: `docs/phase-reports/phase-4-part-2-native-extensions-stdlib.md`, `kodra-core/src/main/kotlin/com/kodra/ide/stdlib/KodraStdLib.kt`
14. **Native Extension Development**: `kodra-core/src/main/kotlin/com/kodra/ide/core/NativeExtensions.kt`, `docs/phase-reports/phase-4-part-3-complete-and-ios-backend.md`
15. **Build Configuration**: `docs/phase-reports/phase-4-part-1-android-capabilities.md`, `app/build.gradle.kts`
16. **Debugging & Source Maps**: `docs/phase-reports/phase-8-developer-tools-and-testing.md`, `kodra-core/src/main/kotlin/com/kodra/ide/devtools/KodraSourceMap.kt`
17. **Testing (`kodra test`)**: `kodra-core/src/main/kotlin/com/kodra/ide/devtools/KodraTestRunner.kt`, `docs/phase-reports/phase-8-developer-tools-and-testing.md`
18. **CI/CD**: `.github/workflows/kodra-ecosystem-ci.yml`, `.github/workflows/build-debug-apk.yml`
19. **Migration and Compatibility**: `docs/file-formats.md`, `docs/phase-reports/phase-2-file-extensions.md`, `kodra-core/src/main/kotlin/com/kodra/ide/compiler/parser/StructuredJsonExprParser.kt`

## Cross-Platform & Status Tracking
- Master Specification: [`goal.md`](../goal.md)
- Native `.kod` DSL Migration Plan: [`kodra-native-dsl-migration-plan.md`](kodra-native-dsl-migration-plan.md)
- Honest Feature Status Matrix: [`feature-status.md`](../feature-status.md)
- iOS Architecture Addendum: [`phase-reports/ios-architecture-addendum.md`](phase-reports/ios-architecture-addendum.md)
