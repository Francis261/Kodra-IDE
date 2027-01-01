# Phase 7: Official Kodra Package Registry

Date: `2027-01-01`
Status: **Verified (end-to-end local HTTP integration tests, `installDist`, and Android compilation; public domain hosting deferred)**

## Scope Implemented

1. **Registry Client & Provider in `:kodra-core` (`RegistryClient.kt`)**
   - Pure-JVM `RegistryHttpClient` using Android API 24+ compatible `HttpURLConnection` (strict `http`/`https` scheme validation, bounded reads, `instanceFollowRedirects = false`, URL-encoded path/query segments).
   - `RemoteRegistryPackageProvider` implementing `PackageIndexProvider` so CLI and future IDE clients share one pluggable registry contract without coupling to any storage backend.

2. **Standalone `:kodra-registry` Server Module**
   - Registered `:kodra-registry` in `settings.gradle.kts` (`kotlin.jvm` + `application`, zero new third-party dependencies).
   - `RegistryModels.kt`: user, API token, package, version, report, category allowlist, and config models.
   - `RegistryStorage.kt`: swappable `RegistryMetadataStore` (atomic JSON-file `FileRegistryMetadataStore`) and `PackageArtifactStorage` (root-confined atomic `LocalArtifactStorage` ready to swap for S3/GCS/CDN or GitHub Releases).
   - `RegistrySecurity.kt`: JDK `PBKDF2WithHmacSHA256` password hashing (120k iterations + random salt), SHA-256-hashed `kdr_` API tokens & recovery codes, constant-time comparisons (`MessageDigest.isEqual`), sliding-window `RegistryRateLimiter`, and safe `.kpkg` ZIP archive validator (size limit, entry/uncompressed limits, traversal guard, manifest + Creator Program permission checks).
   - `RegistryServer.kt` & `Main.kt`: JDK `com.sun.net.httpserver.HttpServer` serving `/api/v1/*` (`health`, `categories`, `auth/register`, `auth/recover`, `auth/tokens`, `publishers/{username}`, `packages` search/publish, `{name}` get/`PUT`/`PATCH`, `compatibility`, `owners`, `report`, `versions/{version}/download`). Security headers (`X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, strict `Content-Security-Policy`) enabled on all responses.
   - `RegistryWebUi.kt`: server-rendered discovery website (`/`, `/packages/{name}`, `/docs/api`) with strict HTML escaping and zero external JS CDN dependencies.

3. **CLI Integration (`kodra-cli/.../KodraCli.kt`)**
   - Added `kodra search <query>` and `kodra publish [--dry-run] [--category <cat>]` (reads token from `KODRA_TOKEN`, packs `.kpkg` ZIP excluding `build/`, `.kodra-cache/`, `.git/`, and unsafe paths).
   - Wired `RemoteRegistryPackageProvider` into `kodra pkg lock` when `KODRA_REGISTRY_URL` or `--remote` is supplied (keeping offline/local builds fast).

## Changed Files
- `settings.gradle.kts` (modified — added `include(":kodra-registry")`)
- `kodra-core/src/main/kotlin/com/kodra/ide/packages/RegistryClient.kt` (new)
- `kodra-cli/src/main/kotlin/com/kodra/cli/KodraCli.kt` (modified)
- `kodra-registry/build.gradle.kts` (new)
- `kodra-registry/src/main/kotlin/com/kodra/registry/RegistryModels.kt` (new)
- `kodra-registry/src/main/kotlin/com/kodra/registry/RegistryStorage.kt` (new)
- `kodra-registry/src/main/kotlin/com/kodra/registry/RegistrySecurity.kt` (new)
- `kodra-registry/src/main/kotlin/com/kodra/registry/RegistryWebUi.kt` (new)
- `kodra-registry/src/main/kotlin/com/kodra/registry/RegistryServer.kt` (new)
- `kodra-registry/src/main/kotlin/com/kodra/registry/Main.kt` (new)
- `kodra-registry/src/test/kotlin/com/kodra/registry/KodraRegistryIntegrationTest.kt` (new)
- `feature-status.md` (updated)
- `docs/phase-reports/phase-7-official-package-registry.md` (new)

## New Dependencies
- **None.**

## Verification
- `./gradlew :kodra-core:test :kodra-cli:test :kodra-registry:test :kodra-cli:installDist :kodra-registry:installDist :app:testDebugUnitTest --console=plain` (followed by fixing `PATCH` → `PUT`/`PATCH` compatibility and re-running `:kodra-registry:test :kodra-registry:installDist`) → **BUILD SUCCESSFUL**
- XML test report summary (**90/90 tests passed, 0 failed, 0 errors, 0 skipped**):
  - `:kodra-core:test`: **54/54** (10 suites)
  - `:kodra-cli:test`: **4/4** (1 suite)
  - `:kodra-registry:test`: **3/3** (1 suite — live HTTP integration covering auth/token hashing/recovery/revocation, immutable publish, ownership, search, compatibility, `PUT` metadata update, reporting, `DependencyResolver` + `KodraPackageCache` SHA-256 verification, download count increment, XSS escaping, traversal/oversized ZIP rejection, and HTTP 429 rate limiting)
  - `:app:testDebugUnitTest`: **29/29** (3 suites)
- `installDist` scripts generated under `kodra-registry/build/install/kodra-registry/bin/` (`kodra-registry` + `kodra-registry.bat`).
- `compile_applet` → **Build succeeded - the applet is compiled**

## Issue Found & Fixed During Verification
- Java 11 `HttpURLConnection` rejects the `"PATCH"` method with `ProtocolException`. Updated `RegistryServer` to accept both `PATCH` and `PUT` for metadata updates so Android API 24+ and standard JVM clients work without extra HTTP libraries.

## Known Limitations / Deferred Work
- **Production deployment:** `https://packages.kodra.dev` is not deployed from this container. The server is runnable locally/on any VPS via `kodra-registry/build/install/kodra-registry/bin/kodra-registry`, and `RegistryMetadataStore` / `PackageArtifactStorage` are ready for PostgreSQL/Cloud SQL and S3/GCS/CDN adapters when deploying publicly.
- **No pre-seeded fake packages:** Fresh registry instances start empty per `goal.md` Part 17.
- **Live GitHub Release HTTP fetcher:** Still deferred; local directories and `/api/v1` registry sources work end to end.

## Next Phase
- **Phase 8: Developer Tools & Testing Framework** (`kodra test` user-project test runner, source-level diagnostics/source maps, build reporting, and profiling hooks).
