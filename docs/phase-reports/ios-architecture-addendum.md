# Architecture Addendum — Native iOS Development Support

Date: `2027-01-01`
Reference specification: [`goal.md`](../../goal.md) (Additional Requirement — Native iOS Development Support)
Status tracker: [`feature-status.md`](../../feature-status.md)

## Design Principles

1. **Platform-neutral core (`:kodra-core`):** Language syntax, tokens, AST, semantic analyzer, IR, optimizer, and package resolver must stay independent of both Android and Apple SDKs. Android-specific permissions (like `android.permission.INTERNET`) belong in the **Android backend**, mapped from platform-neutral `PlatformCapability` declarations (`NETWORKING`).
2. **Genuine native rendering:** The iOS backend will emit native **Swift + SwiftUI** source files and an Xcode project/package consuming Apple's native frameworks (`Foundation`, `SwiftUI`, `UIKit`, `AVFoundation`, `CoreLocation`, `Security`/Keychain, etc.) — never WebView wrapping.
3. **Honest host-toolchain detection:** Standard native iOS compilation, framework linking, signing, and `.ipa` packaging require **macOS + Xcode + Apple iOS SDK**. Linux and Windows hosts will only be able to *validate Kodra code*, *generate/prepare the iOS Xcode project*, or dispatch to a future **remote macOS build service** — never falsely claiming local `.ipa` compilation.
4. **Secure signing:** Signing identities, private keys, and provisioning credentials must come exclusively from macOS Keychain or CI environment variables — never stored inside `kodra.json` or logs.

## How iOS Fits Into the Existing Phase Roadmap

- **Now (Added to `:kodra-core`):** `KodraPlatform`, `PlatformCapability`, `IosProjectConfig`, and `PlatformCompatibility` contracts.
- **Phase 2 (Language Completeness):** Design the new text-based Kodra language, AST, and IR with platform-neutral UI/logic constructs and compile-time target capability checks (plus optional `platform.android` / `platform.ios` override blocks).
- **Phase 3 (Project & Module System):** Extend `kodra.json` with optional `platforms`, `android`, and `ios` blocks (bundleId, deploymentTarget, deviceFamilies, capabilities, entitlements).
- **Phase 4b (iOS Native Backend):** Build `:kodra-ios-backend` generating Swift/SwiftUI projects from shared IR (Swift/Obj-C interop, asset catalog, `Info.plist`, entitlements, native stdlib bindings). Full `.app`/`.ipa` signing & simulator launch verification requires a macOS/Xcode CI runner.
- **Phase 5 (Package Manager):** Require packages to declare `platforms` and optional platform-specific dependencies.
- **Phase 6 (CLI):** Implement `kodra doctor ios`, `kodra build ios` (`--release`, `--simulator`), and `kodra run ios` with real macOS/Xcode detection and clear error messages on Linux/Windows.
