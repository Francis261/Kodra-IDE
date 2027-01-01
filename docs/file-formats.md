# Kodra Official File Extensions & Project Format Specification

Last updated: `2027-01-01`
Source of truth in code: `kodra-core/src/main/kotlin/com/kodra/ide/core/KodraFileFormats.kt`

## 1. Official File Extensions

| Extension / Filename | Purpose | Status |
| --- | --- | --- |
| `.kod` | Official Kodra source code (`main.kod`, `home.kod`, `settings.kod`, `auth.kod`) | Official primary extension (`VERIFIED` in compiler/lexer/IDE) |
| `.kodra` | Workspace/project file (temporarily accepted inside source folders as deprecated legacy source with warning `KDR1090`) | Supported for backward compatibility |
| `.kmod` | Kodra module manifest (JSON schema validated by `KodraFormatValidator`) | `VERIFIED` validator |
| `.kpkg` | Kodra package archive (binary archive stored under `packages/`; never parsed as source text) | Guarded against source compilation (`KDR1080`) |
| `.klock` / `kodra.lock` | Dependency lockfile (JSON schema validated by `KodraFormatValidator`) | `VERIFIED` validator |
| `kodra.json` | Primary project manifest | `VERIFIED` |
| `.kd` | **Not used** — rejected as unsupported source extension with error `KDR1091` | Rejected |

## 2. Standard Project Structure

Newly created projects created by `ProjectFileManager` initialize these directories:

```text
my_app/
├── kodra.json
├── kodra.lock
├── src/
│   └── main/
│       ├── main.kod
│       ├── home.kod
│       └── settings.kod
├── modules/
│   ├── core/
│   │   ├── module.kmod
│   │   └── core.kod
│   └── authentication/
│       ├── module.kmod
│       └── authentication.kod
├── packages/
├── assets/
├── resources/
├── tests/
├── build/
└── exports/
```

Built-in templates now place source files under `src/main/*.kod`. Existing projects containing `screens/*.kodra` or `logic/*.kodra` continue to compile with deprecation warning `KDR1090` so no user code is lost.

## 3. Module Manifest (`.kmod`) Schema

```json
{
  "formatVersion": "1.0",
  "name": "core",
  "version": "1.0.0",
  "entry": "core.kod",
  "exports": ["formatTitle"],
  "platforms": ["android", "ios"],
  "dependencies": {}
}
```

Validation rules (`KodraFormatValidator.validateModuleManifest`):
- Root must be a JSON object (`KDR1060`).
- `formatVersion` checked against supported versions (`KDR1061` warning if unknown).
- `name` (`KDR1062`) and `version` (`KDR1063`) are required.
- `entry`, when specified, must end with `.kod` (`KDR1064`) and exist in the project (`KDR1065`).

## 4. Lockfile (`kodra.lock` / `.klock`) Schema

```json
{
  "lockVersion": "1.0",
  "packages": {
    "kodra-http": {
      "version": "1.2.0",
      "source": "registry",
      "integrity": "sha256:..."
    }
  }
}
```

Validation rules (`KodraFormatValidator.validateLockfile`):
- Root must be a JSON object (`KDR1070`).
- `lockVersion` (`KDR1071`) and `packages` object (`KDR1073`) are required.
- Every package entry must be an object (`KDR1074`) containing `version` (`KDR1075`).

## 5. Import Syntax & Resolution

Both text-based `.kod` files and JSON-schema `.kod` files (`"imports": [...]`) use `KodraSourceDiscovery.resolveImport(...)`:

```kod
import { Button, Text } from "kodra:ui"
import { Database } from "kodra:database"
import { AuthService } from "../../modules/authentication/auth"
import { formatTitle } from "core"
import { Client } from "kodra-http"
```

Resolution order:
1. Standard library modules (`kodra:ui`, `kodra:core`, `kodra:database`, `kodra:storage`, `kodra:network`, `kodra:http`, `kodra:auth`, `kodra:camera`, `kodra:media`, `kodra:location`, `kodra:sensors`, `kodra:permissions`, `kodra:notifications`, `kodra:navigation`, `kodra:device`).
2. Relative imports (`./...`, `../...`).
3. Declared module names from `.kmod` manifests.
4. Package imports from `kodra.lock` or `packages/*.kpkg`.
5. Project-level paths (`src/main/...`, `modules/...`).

Circular imports emit `KDR1095` with the full cycle path. Unresolved imports emit `KDR1094`.

## 6. Migration from Legacy `.kodra` Sources

Legacy projects are never silently renamed or deleted. Inside the IDE Terminal:
- `kodra files` — lists discovered `.kod`, `.kmod`, `.kpkg`, `.klock`, deprecated `.kodra`, and unsupported files.
- `kodra migrate` — previews a non-destructive migration plan (`screens/*.kodra` / `logic/*.kodra` → `src/main/*.kod`).
- `kodra migrate --apply` — copies legacy source files to `.kod` while preserving the original `.kodra` files.

## 7. IDE Shell / CLI Commands

Currently implemented in the in-IDE sandboxed shell (`TerminalEngine.kt`):
- `kodra files` — discover official file types across the active project.
- `kodra check [file]` — run parse, semantic, and type checking (optionally targeting an explicit file).
- `kodra migrate [--apply]` — preview or apply non-destructive `.kodra` → `.kod` migration.
- `kodra format <file>` — pretty-print JSON / `.kod` (JSON-schema) / `.kmod` files.
- `kodra build [--release]` — run the Android build pipeline.

Standalone desktop/CI CLI binary commands (`kodra create`, `kodra build apk`, `kodra build aab`, `kodra test`, `kodra clean`) are scheduled for Phase 6 (`:kodra-cli`).
