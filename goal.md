# Kodra Master Goal & Specification

> Saved verbatim from user specification (`Paste_January_01__2027_-_9_29AM_27b5eae7`).
> Build **phase by phase, part by part**, documenting every phase honestly in `feature-status.md` and `docs/phase-reports/`.

KODRA: COMPLETE LANGUAGE, COMPILER, IDE, CLI AND PACKAGE ECOSYSTEM

You are the principal software architect and senior compiler engineer responsible for developing Kodra, a programming language and complete application development ecosystem.

Your task is to evolve the existing Kodra project into a powerful, production-quality development platform for building native Android applications without requiring users to write Kotlin or Java manually.

Kodra must eventually provide an experience comparable to Flutter, React Native and other serious development ecosystems, while having its own language, compiler, native build system, IDE, package ecosystem and developer tools.

This is not a request to create mockups, documentation-only features or superficial implementations. You must inspect the existing codebase, understand its architecture, identify missing capabilities, and implement them properly.

Do not unnecessarily rewrite working systems. Extend and improve the existing implementation while maintaining backward compatibility wherever reasonably possible.

---

PART 1 — INITIAL PROJECT AUDIT

Before implementing anything, thoroughly inspect the entire existing Kodra project.

Investigate:

1. Current language syntax and parser.
2. AST implementation.
3. Intermediate representation (IR).
4. Type checking and semantic analysis.
5. Compiler and code generation.
6. Native Android build engine.
7. AAPT2 integration.
8. Java/Kotlin compilation.
9. D8/R8 integration.
10. APK packaging and signing.
11. Existing package and dependency implementation.
12. Project and module management.
13. Android IDE architecture.
14. Project storage and file structure.
15. Existing runtime and standard library.
16. Error reporting and diagnostics.
17. Existing tests and build automation.
18. Existing APIs and integration boundaries.

Identify:

- What is already implemented.
- What is partially implemented.
- What is missing.
- What is incorrectly implemented.
- What is duplicated.
- What is architecturally unsuitable for future expansion.
- What currently prevents reliable APK generation.

Create an internal implementation roadmap based on the actual codebase.

Do not assume that a feature works simply because its classes, files or UI screens exist.

Verify implementations by following their actual execution paths.

Preserve existing working functionality and avoid introducing regressions.

---

PART 2 — KODRA LANGUAGE

Kodra must be a real programming language, not merely a JSON configuration format with a few predefined actions.

Users should be able to write complex application logic using Kodra syntax without manually writing Kotlin or Java.

Develop and improve the following language capabilities.

2.1 Language fundamentals

Support:

- Variables and constants.
- Strings and string interpolation.
- Integers and floating-point numbers.
- Booleans.
- Arrays and lists.
- Maps and dictionaries.
- Objects.
- Functions.
- Parameters and return values.
- Conditional statements.
- Loops.
- Switch or match expressions.
- Classes or an equivalent structured abstraction.
- Interfaces or protocols.
- Enums.
- Generics.
- Custom types.
- Nullable types.
- Type inference.
- Access modifiers.
- Imports and exports.
- Exception and error handling.
- Asynchronous operations.
- Event-driven programming.
- Closures and callbacks.

Design the language so that beginners can use it while experienced developers can build complex applications.

2.2 Type system

Implement a proper semantic type system.

The compiler should detect:

- Invalid type assignments.
- Invalid function arguments.
- Missing return values.
- Invalid property access.
- Unresolved symbols.
- Invalid imports.
- Incorrect null handling.
- Incompatible interfaces.
- Invalid generic types.

Errors must identify the original Kodra file and source location.

Do not rely on runtime failures for mistakes that can be detected during compilation.

2.3 Parser and AST

Create a reliable compiler frontend:

Source code → Tokens → AST → Semantic Analysis → Typed IR → Optimization → Backend.

Requirements:

- Meaningful syntax errors.
- Source position tracking.
- Useful error messages.
- Stable AST definitions.
- Efficient parsing.
- Incremental parsing where practical.
- Versioned language syntax.
- Clear compiler diagnostics.

Do not allow the AST and IR to become tightly coupled to the Android UI.

2.4 Intermediate representation

The IR must be independent of the editor and build interface.

It should represent:

- Functions.
- Types.
- Variables.
- Expressions.
- Statements.
- Control flow.
- Modules.
- Imports.
- Dependencies.
- Resources.
- Native API calls.
- Async operations.
- Platform-specific operations.

It should be serializable when needed for caching, build reuse and debugging.

Use a well-defined, versioned schema. JSON can be used for readable project metadata, while a compact binary representation can be considered for optimized internal storage.

Do not use JSONL or JSONB indiscriminately. Choose formats according to their actual purpose.

Maintain compatibility between compiler versions and stored intermediate representations.

2.5 Optimization

Implement optimization passes where appropriate:

- Constant folding.
- Dead-code elimination.
- Unreachable-code elimination.
- Common subexpression elimination.
- Unused import removal.
- Basic control-flow optimization.
- IR simplification.

Optimizations must preserve application behaviour.

---

PART 3 — KODRA CORE ENGINE

Create a clean, reusable Kodra Core Engine.

This must be the central implementation used by every Kodra development environment.

It should contain:

- Lexer.
- Parser.
- AST.
- Semantic analyzer.
- Type checker.
- IR generator.
- IR optimizer.
- Module resolver.
- Package resolver.
- Standard library integration.
- Build orchestration.
- Diagnostics.
- Compiler APIs.

Keep the compiler independent of Android-specific UI code.

The Android IDE, desktop CLI and future integrations must use the same compiler implementation.

Avoid maintaining separate compiler implementations for different platforms.

Architecture requirement

Design clear interfaces between:

1. Language frontend.
2. Compiler core.
3. Package and module system.
4. Platform backends.
5. Build engine.
6. Developer tools.

The architecture should allow additional backends to be introduced in the future without rewriting the language frontend.

---

PART 4 — NATIVE ANDROID BUILD BACKEND

Kodra must generate genuine native Android applications.

Do not generate an ordinary website and simply wrap it in a WebView while claiming it is a native application.

The application must be installable as a normal Android APK and use Android platform capabilities.

Inspect and improve the existing on-device build implementation.

The Android build pipeline should support:

1. Reading the Kodra project.
2. Resolving dependencies.
3. Compiling modules.
4. Generating platform-specific intermediate code.
5. Compiling resources.
6. Linking Android resources.
7. Generating required resource classes.
8. Compiling generated Java/Kotlin code.
9. Converting compiled code to DEX.
10. Applying release optimizations.
11. Packaging APK files.
12. Signing APK files.
13. Verifying APK signatures.
14. Producing build reports and checksums.

Use compatible versions of:

- AAPT2.
- Android platform libraries.
- Java/Kotlin compiler components as required.
- D8/R8.
- Android signing libraries.

Do not assume that the presence of a compiler binary means the build pipeline is functional.

Verify every stage.

4.1 Build modes

Support:

- Debug builds.
- Release builds.
- Signed release builds.
- APK output.
- AAB output.
- Build variants where appropriate.
- Build caching.
- Incremental compilation.

4.2 Build configuration

Support:

- Application ID.
- App name.
- Version code.
- Version name.
- Minimum SDK.
- Target SDK.
- Android permissions.
- App icon.
- Splash screen.
- Package dependencies.
- Build type.
- Signing configuration.

Keep signing credentials secure. Never expose passwords or private keys in logs, source files or build reports.

4.3 Native API integration

Create a proper Kodra Android standard library.

Users should be able to access Android functionality through Kodra APIs without manually writing Kotlin.

Implement APIs for:

- Activity and application lifecycle.
- Navigation.
- Intents.
- Permissions.
- Notifications.
- Camera.
- Microphone.
- Media playback.
- File access.
- Storage.
- Networking.
- Bluetooth.
- Wi-Fi.
- Location.
- Sensors.
- Background work.
- SQLite/database access.
- Clipboard.
- Sharing.
- System information.
- Device capabilities.

Do not create fake APIs that only return hardcoded results.

Implement real Android integrations and proper permission handling.

4.4 Native extensions

Design an extension mechanism for advanced developers.

Allow a Kodra package to expose supported Java or Kotlin libraries through a controlled native binding layer.

A normal Kodra user should not need to write Kotlin.

However, advanced developers should have a documented way to integrate existing Android libraries when necessary.

Define:

- Native binding declarations.
- Type conversion.
- Method invocation.
- Error propagation.
- Dependency declarations.
- Android manifest contribution.
- Resource contribution.
- ABI compatibility where relevant.

Do not allow arbitrary extension execution without appropriate security and compatibility checks.

---

PART 5 — PROJECT AND MODULE SYSTEM

Kodra must support large applications divided into independent modules.

A project should not be limited to one enormous source file.

5.1 Project structure

Implement a consistent structure similar to:

my_app/
├── kodra.json
├── kodra.lock
├── src/
│   └── main/
├── modules/
│   ├── core/
│   ├── authentication/
│   ├── database/
│   └── dashboard/
├── assets/
├── resources/
├── tests/
├── build/
└── exports/

Adapt this structure to the existing project format if necessary, but preserve the same separation of responsibilities.

5.2 Module functionality

Implement:

- Creating modules.
- Importing modules.
- Removing modules.
- Renaming modules safely.
- Module dependencies.
- Module configuration.
- Module source files.
- Module resources.
- Module exports.
- Module visibility.
- Module compilation.
- Module-level caching.

5.3 Module build system

Implement a dependency graph.

The build system should:

- Determine correct build order.
- Detect circular dependencies.
- Compile independent modules in parallel where safe.
- Cache unchanged module outputs.
- Rebuild affected modules when dependencies change.
- Reuse compiled outputs.
- Report module-specific errors.
- Support debug and release configurations.

Avoid rebuilding the entire application for every small change.

5.4 Module compatibility

Define how modules expose public APIs and consume other modules.

Prevent accidental dependency on private module implementation details.

Make module interfaces stable and versionable.

---

PART 6 — KODRA PACKAGE MANAGER

Kodra needs a real package management system.

Implement a package manager similar in purpose to npm, pub.dev and other established ecosystems.

Commands should eventually include:

kodra add kodra:ui
kodra add kodra:http
kodra remove kodra:http
kodra update
kodra install
kodra publish

6.1 Package metadata

Every package should have a manifest describing:

- Package name.
- Package version.
- Description.
- Author or publisher.
- License.
- Kodra engine compatibility.
- Dependencies.
- Supported platforms.
- Module exports.
- Required native capabilities.
- Resources.
- Entry points.

6.2 Version management

Use semantic versioning.

Support:

- Exact versions.
- Compatible version ranges.
- Minimum versions.
- Maximum versions.
- Pre-release versions.
- Dependency resolution.
- Transitive dependencies.
- Version conflict detection.

Generate and maintain a lockfile containing exact resolved versions and integrity information.

6.3 Package sources

Support three package sources:

1. Official Kodra registry.
2. GitHub-hosted packages.
3. Local package directories or archives.

Example:

kodra add kodra:ui
kodra add github:developer/package
kodra add ./local-package

The official registry should be the default source.

GitHub should initially be usable as package source and release storage, but the package system must not permanently depend on GitHub.

6.4 Package cache

Implement a local package cache.

Requirements:

- Reuse already downloaded versions.
- Verify package integrity.
- Support offline installation when cached dependencies are available.
- Detect corrupted packages.
- Avoid duplicate downloads.
- Support cache cleanup.
- Handle interrupted downloads safely.

6.5 Package security

Implement:

- SHA-256 integrity verification.
- Publisher verification.
- Package ownership.
- Dependency auditing.
- Security warnings.
- Deprecated package notices.
- Suspicious package reporting.
- Version immutability after publication where appropriate.

Never silently install an unverified replacement for an already locked package.

---

PART 7 — OFFICIAL KODRA PACKAGE REGISTRY

Create an architecture for an official package registry website.

Suggested domain:

packages.kodra.dev

The registry should provide:

- Package search.
- Package details.
- Package versions.
- Documentation.
- Installation instructions.
- Dependency information.
- Compatibility information.
- Publisher profiles.
- Package categories.
- Download statistics.
- Security notices.
- Deprecation notices.
- Package publishing.
- Ownership management.

7.1 Registry backend

Implement an API for:

- Searching packages.
- Reading package metadata.
- Resolving package versions.
- Downloading packages.
- Publishing packages.
- Updating metadata.
- Managing package ownership.
- Reporting packages.
- Checking compatibility.

Use a database for metadata.

Use a scalable storage abstraction for package archives.

Initially, GitHub Releases or another reliable artifact-storage mechanism may be used, but design the storage interface so it can later be replaced with object storage and a CDN.

Do not make the CLI depend on a particular storage provider.

7.2 Publisher authentication

Support secure authentication.

Design:

- User accounts.
- Publisher profiles.
- API tokens.
- Package ownership.
- Publishing permissions.
- Token revocation.
- Account recovery.

Never expose publishing tokens in logs or source control.

7.3 Registry quality

Implement rate limiting, input validation, file-size limits, package validation and abuse protection.

The registry must not blindly trust package metadata or uploaded archives.

---

PART 8 — CROSS-PLATFORM KODRA CLI

Build an official Kodra CLI.

It must work on:

- Linux.
- Ubuntu.
- Debian.
- Other supported Linux distributions.
- Windows 10.
- Windows 11.
- macOS where practical.

A developer should be able to use Kodra on a VPS without installing the Android Kodra IDE.

8.1 Recommended commands

Implement the following command structure:

kodra create my_app
kodra init
kodra run
kodra build
kodra build apk
kodra build aab
kodra test
kodra add package
kodra remove package
kodra update
kodra install
kodra publish
kodra modules
kodra clean
kodra doctor
kodra version
kodra help

Use consistent command syntax and meaningful exit codes.

8.2 CLI functionality

The CLI must:

- Create projects.
- Read project configuration.
- Compile Kodra source.
- Resolve packages.
- Resolve modules.
- Build Android applications.
- Run tests.
- Manage dependencies.
- Publish packages.
- Display useful errors.
- Produce machine-readable build results where appropriate.

Support non-interactive execution for CI/CD.

Provide progress information during long operations.

Support cancellation without corrupting project files or build outputs.

8.3 Development mode

Implement a development command:

kodra dev

It should support:

- File watching.
- Incremental compilation.
- Rebuilding affected modules.
- Development logs.
- Build error reporting.
- Device deployment where supported.
- Fast feedback during development.

Do not advertise hot reload unless the underlying runtime actually supports it.

8.4 Installation and distribution

Provide simple installation methods.

Linux:

curl -fsSL [OFFICIAL_INSTALLER_URL] | sh

Windows:

irm [OFFICIAL_INSTALLER_URL] | iex

The actual installation URLs should only be published when the corresponding official installers exist.

Provide versioned binaries or installers for supported platforms.

Users should not need to install Java manually if the chosen distribution bundles a compatible runtime.

Investigate Kotlin/JVM packaging, jlink and GraalVM Native Image.

Prioritize reliability and portability over forcing everything into one binary.

---

PART 9 — SHARED ENGINE ARCHITECTURE

This is one of the most important requirements.

The Android IDE and desktop CLI must not have separate implementations of the Kodra compiler.

Use a shared core architecture.

Recommended initial architecture:

- Kodra Core: language, parser, AST, semantic analysis and IR.
- Kodra Build Core: build orchestration and caching.
- Kodra Package Core: dependency resolution and package verification.
- Kodra Android Backend: Android compilation and packaging.
- Kodra CLI: desktop command-line interface.
- Kodra IDE Integration: Android IDE integration.

The existing Kotlin/JVM implementation can be reused where appropriate.

The CLI should call the same core APIs used by the Android IDE.

Define stable interfaces so future editor integrations can use the engine.

The architecture should also allow additional platform backends in the future.

Do not create unnecessary duplicated compiler logic.

---

PART 10 — DEBUGGER AND DEVELOPER EXPERIENCE

Kodra should provide professional debugging and development tools.

Implement progressively:

- Source-level debugging.
- Breakpoints.
- Variable inspection.
- Call stack.
- Runtime logs.
- Build logs.
- Error navigation.
- Source maps between Kodra and generated code.
- Performance profiling.
- Memory monitoring.
- CPU monitoring.

A user should be able to understand an error in Kodra source without manually inspecting generated Java or DEX code.

Implement structured diagnostics with:

- Error code.
- Severity.
- File.
- Line.
- Column.
- Description.
- Suggested correction where possible.

---

PART 11 — TESTING FRAMEWORK

Create a Kodra testing system.

Support:

1. Unit tests.
2. Integration tests.
3. Module tests.
4. Compiler tests.
5. Package tests.
6. Native API tests.
7. Build pipeline tests.

Create automated test projects that exercise real language features.

Include test cases for:

- Variables and functions.
- Type checking.
- Classes and interfaces.
- Imports.
- Module dependencies.
- Package resolution.
- Async operations.
- Native API calls.
- Resource compilation.
- APK generation.
- APK signing.
- Release builds.

Test on actual Android devices or emulators where available.

The CLI should provide:

kodra test

Build and test results should be machine-readable for CI integration.

---

PART 12 — CI/CD AND AUTOMATION

Make Kodra suitable for professional development workflows.

Provide GitHub Actions examples and templates.

Support:

- Automated compilation.
- Unit testing.
- APK builds.
- AAB builds.
- Release builds.
- Artifact upload.
- Package validation.
- Compatibility testing.
- Version publishing.

The build system must work in headless Linux environments.

Do not require a graphical desktop or Android Studio for normal CLI builds.

---

PART 13 — FUTURE PLATFORM EXTENSIBILITY

Although Android is the initial priority, design the language and IR so that additional targets can be supported later.

Possible future targets:

- iOS.
- Desktop applications.
- Web applications.
- Other native platforms.

Do not claim support for these platforms until working backends exist.

Keep Android-specific APIs separated from platform-independent language features.

A platform-specific package should declare its platform requirements.

The compiler should produce meaningful errors when a project uses unsupported platform APIs.

---

PART 14 — DOCUMENTATION

Create proper developer documentation.

Required documentation:

1. Kodra language guide.
2. Syntax reference.
3. Type system.
4. Compiler architecture.
5. AST and IR architecture.
6. Project structure.
7. Module system.
8. Package manager.
9. Package publishing.
10. Registry API.
11. CLI installation.
12. CLI commands.
13. Native Android API reference.
14. Native extension development.
15. Build configuration.
16. Debugging.
17. Testing.
18. CI/CD.
19. Migration and compatibility.

Include real examples that can be compiled and tested.

Do not document nonexistent functionality as implemented.

---

PART 15 — PERFORMANCE AND RELIABILITY

Kodra must remain usable on resource-constrained devices.

Consider that the Android IDE may run on phones with limited memory and CPU.

Implement:

- Incremental compilation.
- Build caching.
- Efficient IR serialization.
- Memory-conscious parsing.
- Controlled parallel compilation.
- Resource cleanup.
- Cancellation.
- Recovery from interrupted builds.
- Dependency caching.
- Efficient project indexing.

Do not load an entire large project into memory unnecessarily.

Avoid blocking the Android main thread.

Use background execution for compilation and other heavy tasks.

---

PART 16 — COMPATIBILITY AND MIGRATION

Kodra will evolve over time.

Implement versioning for:

- Language syntax.
- Compiler.
- IR.
- Project format.
- Package manifest.
- Module manifest.
- CLI.
- Registry API.

When formats change, provide migration tools where practical.

Do not silently corrupt or rewrite existing projects.

Provide clear compatibility errors.

Maintain tests that verify older supported project formats continue to work.

---

PART 17 — IMPLEMENTATION RULES

Follow these rules throughout development.

1. Inspect existing code before changing it.
2. Reuse working implementations.
3. Avoid unnecessary architectural rewrites.
4. Do not introduce fake or placeholder implementations.
5. Do not create UI screens that have no functioning backend.
6. Do not mark a feature complete just because it compiles.
7. Do not claim native support when the implementation is actually WebView-based.
8. Do not hardcode package responses or fake registry results.
9. Do not hardcode successful build results.
10. Do not silently ignore errors.
11. Do not expose credentials or signing keys.
12. Do not break existing projects.
13. Keep code modular and maintainable.
14. Add tests for important functionality.
15. Use compatible dependency versions.
16. Document architectural decisions.
17. Avoid unnecessary dependencies.
18. Keep the CLI and IDE compiler implementations shared.
19. Never claim an end-to-end test passed without actually executing it.
20. Do not replace a functioning subsystem merely to make the code look cleaner.

When a feature cannot be fully implemented because of a missing dependency, platform limitation or architectural issue, clearly report the blocker and implement the strongest safe foundation possible.

---

PART 18 — IMPLEMENTATION ORDER

Do not attempt to implement every subsystem simultaneously.

Use the following phases.

Phase 1: Foundation audit and compiler stability

- Audit the existing project.
- Fix compiler errors.
- Stabilize parser and AST.
- Stabilize semantic analysis.
- Improve IR.
- Add compiler tests.
- Verify existing Android build pipeline.

Phase 2: Language completeness

- Improve types.
- Add missing language constructs.
- Improve imports.
- Add async and error handling.
- Improve diagnostics.
- Add source mapping.

Phase 3: Project and module system

- Standardize project manifests.
- Implement modules.
- Implement dependency graphs.
- Implement incremental module compilation.
- Add module tests.

Phase 4: Native Android capabilities

- Complete Android standard library.
- Add permission management.
- Add native API bindings.
- Improve resource handling.
- Verify APK and AAB generation.

Phase 5: Package manager

- Package manifests.
- Version resolver.
- Lockfile.
- Local packages.
- GitHub packages.
- Package cache.
- Integrity checks.

Phase 6: Cross-platform CLI

- Implement CLI.
- Connect it to shared Kodra Core.
- Support Linux.
- Support Windows.
- Add Android build commands.
- Add CI-compatible operation.
- Package distributable binaries.

Phase 7: Official registry

- Registry API.
- Metadata database.
- Package storage abstraction.
- Search website.
- Publisher accounts.
- Package publishing.
- Security and validation.

Phase 8: Developer tools

- Debugging.
- Testing.
- Profiling.
- Development mode.
- Build reporting.

Phase 9: Hardening and release readiness

- Full regression tests.
- Cross-platform tests.
- Performance tests.
- Security audit.
- Documentation.
- Installation verification.
- Sample projects.
- Release preparation.

You may adjust the order if the existing architecture requires it, but document why.

---

PART 19 — ACCEPTANCE CRITERIA

Do not declare Kodra complete until the following can be demonstrated.

Language

- A user can write a real Kodra application.
- The compiler parses and type-checks it.
- Errors point to original Kodra source locations.
- Complex application logic is supported.

Native build

- A Kodra project produces a genuine installable APK.
- The APK installs and launches on Android.
- Android APIs work through Kodra interfaces.
- Release APK signing can be verified.

Modules

- A project can contain multiple modules.
- Module dependencies resolve correctly.
- Circular dependencies are detected.
- Incremental builds work.

Packages

- A package can be installed.
- Dependencies resolve.
- Versions are locked.
- Packages can be cached.
- Package integrity is verified.

CLI

- The same project builds through the CLI and Android IDE.
- Linux builds work.
- Windows builds work.
- Headless Linux builds work.
- APK and AAB commands produce real artifacts.

Registry

- Packages can be searched.
- Package metadata can be retrieved.
- Authenticated publishers can publish packages.
- Package versions can be resolved by the CLI.
- Download integrity is verified.

Testing

- Automated tests run.
- Build failures are reported correctly.
- Successful end-to-end APK builds are demonstrated.
- Existing project functionality remains intact.

---

PART 20 — FINAL DELIVERABLES AND REPORTING

At the end of each implementation phase, provide a concise but detailed engineering report containing:

1. What you inspected.
2. What you implemented.
3. Which files and modules changed.
4. New dependencies.
5. Architectural decisions.
6. Tests executed.
7. Actual test results.
8. Known limitations.
9. Remaining work.
10. The next recommended implementation phase.

Maintain a feature-status document with these states:

- NOT STARTED
- IN PROGRESS
- IMPLEMENTED
- VERIFIED
- BLOCKED

Do not confuse IMPLEMENTED with VERIFIED.

For every major subsystem, provide evidence of its functionality.

When possible, create and run real demonstration projects.

Examples:

- A basic counter application.
- A multi-screen application.
- An application using HTTP networking.
- An application using SQLite.
- An application using multiple modules.
- An application installing and using a third-party Kodra package.
- An application built using the Linux CLI.
- The same application built using the Windows CLI.

The same source project should behave consistently across supported Kodra environments.

---

FINAL DIRECTIVE

Your ultimate goal is to make Kodra a complete and extensible programming ecosystem.

A developer should be able to:

1. Install Kodra on Android, Linux or Windows.
2. Create a project.
3. Write application logic using Kodra language.
4. Organize code into modules.
5. Install third-party packages.
6. Access native Android features.
7. Compile and debug applications.
8. Run automated tests.
9. Generate signed Android APKs and AABs.
10. Publish reusable packages to the Kodra registry.

The Kodra Android IDE, Kodra CLI, Kodra compiler, Kodra package manager and Kodra registry must work together as one ecosystem.

Start by auditing the existing codebase. Then produce the architecture assessment and implementation roadmap. After that, begin implementation in the correct order. Do not stop after producing the roadmap.

Prioritize correctness, maintainability, real functionality, native performance, security and long-term extensibility over superficial feature count.


---

ADDITIONAL REQUIREMENT — NATIVE iOS DEVELOPMENT SUPPORT

Extend Kodra's architecture to support building genuine native iOS applications in addition to Android applications.

Do not make Kodra's language, AST, IR, package manager or project format dependent on Android-specific functionality.

## iOS Compiler Backend

Design and implement a separate iOS backend that consumes the shared Kodra IR.

The backend should support:
- Native iOS application generation (Swift / SwiftUI).
- Swift and Objective-C interoperability.
- Native framework integration.
- Resource and asset compilation.
- Application metadata and configuration.
- Framework linking.
- iOS application packaging.
- Code signing.
- IPA generation.
- Debug and release configurations.

Use Apple's official development toolchain and supported SDKs. Investigate LLVM-based compilation where appropriate, but do not assume that generating LLVM IR alone is sufficient to produce a working iOS application. Proper integration with Apple's SDK, frameworks, linker and signing process is required.

## Native iOS Standard Library

Provide Kodra APIs for:
- Application lifecycle.
- Navigation.
- UI components.
- Networking.
- File management.
- Notifications.
- Camera.
- Microphone.
- Media playback.
- Location.
- Bluetooth.
- Sensors.
- Local databases.
- Keychain.
- Permissions.
- Background operations.
- Device capabilities.

Users should access these capabilities through Kodra without manually writing Swift.

## Cross-Platform UI Architecture

Design a shared UI abstraction that allows a Kodra developer to create interfaces using the same Kodra source code on Android and iOS. Use platform-native rendering and behaviour where appropriate. Do not require WebView-based rendering as the default solution.

Clearly separate:
- Shared application logic.
- Shared UI descriptions.
- Android-specific implementations.
- iOS-specific implementations.

Support platform-specific overrides where native platform differences require them.

## iOS Build Environment

Recognize that native iOS compilation requires macOS and Apple's official toolchain. The Kodra CLI should:
- Detect whether a compatible macOS build environment exists.
- Check Xcode and SDK availability.
- Validate signing configuration.
- Report missing requirements.
- Prepare iOS build projects on other operating systems.
- Support remote macOS build execution through a future build service.

Never claim that a Linux or Windows machine can perform a standard native iOS build without the required Apple toolchain.

## CLI Commands (Planned)

- `kodra build ios`
- `kodra build ios --release`
- `kodra build ios --simulator`
- `kodra run ios`
- `kodra doctor ios`

Only expose commands as fully functional when their underlying implementation is ready.

## Project Configuration

Support platform-specific settings, including:
- Bundle identifier.
- Deployment target.
- App display name.
- Version and build number.
- Signing identity (env/keychain only — never hardcoded).
- Provisioning profile.
- Entitlements.
- Supported device families.
- iOS capabilities.

Keep signing credentials secure.

## Compatibility

A single Kodra project should be able to target Android and iOS when its dependencies and APIs support both platforms. Packages must declare supported platforms and platform-specific dependencies. Detect unsupported APIs at compile time wherever possible.

## iOS Acceptance Criteria

Do not mark iOS support as complete until:
1. A real Kodra application can compile through the iOS backend.
2. It uses Apple's native frameworks.
3. It produces a valid iOS application bundle.
4. It can be signed using valid Apple signing credentials.
5. It can be installed and launched on an appropriate iOS simulator or device.
6. Android builds continue working independently.
7. Shared Kodra source code works consistently across both platforms where supported.
