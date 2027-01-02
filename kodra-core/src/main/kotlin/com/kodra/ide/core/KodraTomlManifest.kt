package com.kodra.ide.core

import com.kodra.ide.compiler.ast.KodraAppConfig
import com.kodra.ide.compiler.ast.KodraNavItem
import com.kodra.ide.compiler.ast.KodraThemeConfig
import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan
import com.kodra.ide.language.KodraSpec

/**
 * Typed representation of a native `kodra.toml` project manifest.
 * Replaces legacy `kodra.json` as the preferred configuration format for native `.kod` apps.
 */
data class KodraTomlProjectConfig(
    val specVersion: String = KodraSpec.SPEC_VERSION,
    val app: KodraAppConfig,
    val theme: KodraThemeConfig,
    val platforms: List<String> = listOf("android", "ios"),
    val entry: String = "src/main.kod",
    val bottomNav: List<KodraNavItem> = emptyList(),
    val dependencies: Map<String, String> = emptyMap(),
    val androidMinSdk: Int = 24,
    val androidTargetSdk: Int = 35,
    val iosMinVersion: String = "16.0",
    val rawSections: Map<String, Map<String, Any?>> = emptyMap(),
    val span: SourceSpan
)

/**
 * Zero-dependency pure-Kotlin TOML parser tailored for `kodra.toml` manifests.
 * Supports:
 * - Comments (`# ...`)
 * - Section headers (`[app]`, `[theme]`, `[android]`, `[ios]`, `[dependencies]`)
 * - Array of tables (`[[nav]]` or `[[bottom_nav]]`)
 * - Strings (basic `"..."` and literal `'...'`), booleans, integers, floats, and inline string/number arrays
 * - Exact 1-based [SourceSpan] diagnostics on syntax errors
 */
object KodraTomlManifest {

    fun parse(
        path: String,
        content: String,
        diagnostics: DiagnosticBag = DiagnosticBag()
    ): KodraTomlProjectConfig? {
        val sections = linkedMapOf<String, MutableMap<String, Any?>>()
        val tableArrays = linkedMapOf<String, MutableList<MutableMap<String, Any?>>>()
        var currentSection = ""
        var currentArrayEntry: MutableMap<String, Any?>? = null

        val lines = content.lines()
        if (lines.isEmpty()) {
            diagnostics.error(
                code = "KDR1101",
                stage = CompilerStage.PARSER,
                message = "Project manifest '$path' is empty.",
                span = SourceSpan.unknown(path),
                hint = "Add an [app] section with name and package fields."
            )
            return null
        }

        lines.forEachIndexed { idx, rawLine ->
            val lineNum = idx + 1
            val line = stripComment(rawLine).trim()
            if (line.isEmpty()) return@forEachIndexed
            val span = SourceSpan(file = path, line = lineNum, column = 1, endLine = lineNum, endColumn = rawLine.length.coerceAtLeast(1))

            when {
                line.startsWith("[[") && line.endsWith("]]") -> {
                    val name = line.substring(2, line.length - 2).trim()
                    if (name.isEmpty()) {
                        diagnostics.error("KDR1102", CompilerStage.PARSER, "Empty array-table header in '$path'.", span)
                        return@forEachIndexed
                    }
                    val entry = linkedMapOf<String, Any?>()
                    tableArrays.getOrPut(name) { mutableListOf() }.add(entry)
                    currentSection = name
                    currentArrayEntry = entry
                }
                line.startsWith("[") && line.endsWith("]") -> {
                    val name = line.substring(1, line.length - 1).trim()
                    if (name.isEmpty()) {
                        diagnostics.error("KDR1102", CompilerStage.PARSER, "Empty section header in '$path'.", span)
                        return@forEachIndexed
                    }
                    currentSection = name
                    currentArrayEntry = null
                    sections.getOrPut(name) { linkedMapOf() }
                }
                '=' in line -> {
                    val eqIdx = line.indexOf('=')
                    val key = line.substring(0, eqIdx).trim().trim('"', '\'')
                    val rawVal = line.substring(eqIdx + 1).trim()
                    if (key.isEmpty() || rawVal.isEmpty()) {
                        diagnostics.error("KDR1103", CompilerStage.PARSER, "Invalid key-value entry '$line' in '$path'.", span)
                        return@forEachIndexed
                    }
                    val parsed = parseValue(rawVal, path, lineNum, diagnostics)
                    val target = currentArrayEntry ?: sections.getOrPut(currentSection) { linkedMapOf() }
                    target[key] = parsed
                }
                else -> {
                    diagnostics.error(
                        code = "KDR1104",
                        stage = CompilerStage.PARSER,
                        message = "Unexpected syntax '$line' in '$path'.",
                        span = span,
                        hint = "Use [section] headers or key = value assignments."
                    )
                }
            }
        }

        val root = sections[""].orEmpty()
        val appSec = sections["app"].orEmpty()
        val themeSec = sections["theme"].orEmpty()
        val androidSec = sections["android"].orEmpty()
        val iosSec = sections["ios"].orEmpty()
        val depsSec = sections["dependencies"].orEmpty()
        val kodraSec = sections["kodra"].orEmpty()

        val rootSpan = SourceSpan(file = path, line = 1, column = 1, endLine = lines.size.coerceAtLeast(1), endColumn = 1)
        val appName = (appSec["name"] ?: root["name"])?.toString()?.takeIf { it.isNotBlank() }
        val appPkg = (appSec["package"] ?: appSec["id"] ?: root["package"])?.toString()?.takeIf { it.isNotBlank() }

        if (appName == null) {
            diagnostics.error(
                code = "KDR1006",
                stage = CompilerStage.PARSER,
                message = "Missing required 'name' under [app] in '$path'.",
                span = rootSpan,
                hint = "Add [app]\\nname = \"My App\""
            )
        }
        if (appPkg == null) {
            diagnostics.error(
                code = "KDR1007",
                stage = CompilerStage.PARSER,
                message = "Missing required 'package' under [app] in '$path'.",
                span = rootSpan,
                hint = "Add package = \"com.example.myapp\" under [app]."
            )
        }

        val specVersion = (kodraSec["version"] ?: appSec["kodra_version"] ?: root["kodra_version"])?.toString()
            ?: KodraSpec.SPEC_VERSION
        if (specVersion !in KodraSpec.SUPPORTED_VERSIONS) {
            diagnostics.warning(
                code = "KDR1004",
                stage = CompilerStage.PARSER,
                message = "Kodra spec version '$specVersion' in '$path' may not match compiler v${KodraSpec.SPEC_VERSION}.",
                span = rootSpan
            )
        }

        val minSdk = (androidSec["min_sdk"] ?: androidSec["minSdk"] ?: appSec["min_sdk"] ?: appSec["minSdk"])
            ?.toIntOrNullCompat() ?: 24
        val targetSdk = (androidSec["target_sdk"] ?: androidSec["targetSdk"])
            ?.toIntOrNullCompat() ?: 35
        val versionName = (appSec["version"] ?: appSec["version_name"] ?: appSec["versionName"])?.toString() ?: "1.0.0"
        val versionCode = (appSec["version_code"] ?: appSec["versionCode"])?.toIntOrNullCompat() ?: 1
        val startScreen = (appSec["start_screen"] ?: appSec["startScreen"])?.toString()?.lowercase() ?: "home"
        val entry = (appSec["entry"] ?: appSec["main"] ?: root["entry"])?.toString() ?: "src/main.kod"

        @Suppress("UNCHECKED_CAST")
        val platforms = ((appSec["platforms"] ?: root["platforms"]) as? List<*>)
            ?.mapNotNull { it?.toString()?.lowercase() }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf("android", "ios")

        val navEntries = (tableArrays["nav"] ?: tableArrays["bottom_nav"] ?: tableArrays["bottomNav"]).orEmpty()
        val bottomNav = navEntries.mapNotNull { entryMap ->
            val screenId = entryMap["screen"]?.toString()?.lowercase() ?: return@mapNotNull null
            val label = entryMap["label"]?.toString() ?: screenId.replaceFirstChar { it.uppercase() }
            val icon = entryMap["icon"]?.toString() ?: "home"
            KodraNavItem(label = label, screenId = screenId, icon = icon, span = rootSpan)
        }

        val deps = linkedMapOf<String, String>()
        depsSec.forEach { (k, v) ->
            if (v != null) deps[k] = v.toString()
        }

        val appConfig = KodraAppConfig(
            name = appName ?: "Untitled Kodra App",
            packageName = appPkg ?: "com.example.kodraapp",
            versionName = versionName,
            versionCode = versionCode,
            minSdk = minSdk,
            startScreen = startScreen,
            span = rootSpan
        )

        val themeConfig = KodraThemeConfig(
            primaryColor = themeSec["primary"]?.toString() ?: "#22D3EE",
            secondaryColor = themeSec["secondary"]?.toString() ?: "#818CF8",
            backgroundColor = themeSec["background"]?.toString() ?: "#0B0F14",
            surfaceColor = themeSec["surface"]?.toString() ?: "#151C26",
            darkMode = (themeSec["dark_mode"] ?: themeSec["darkMode"]) as? Boolean ?: true,
            span = rootSpan
        )

        return KodraTomlProjectConfig(
            specVersion = specVersion,
            app = appConfig,
            theme = themeConfig,
            platforms = platforms,
            entry = entry,
            bottomNav = bottomNav,
            dependencies = deps,
            androidMinSdk = minSdk,
            androidTargetSdk = targetSdk,
            iosMinVersion = (iosSec["min_version"] ?: iosSec["deployment_target"])?.toString() ?: "16.0",
            rawSections = sections,
            span = rootSpan
        )
    }

    /**
     * Generates a canonical `kodra.toml` file from typed project metadata.
     */
    fun serialize(
        name: String,
        packageName: String,
        version: String = "1.0.0",
        startScreen: String = "home",
        entry: String = "src/main.kod",
        primaryColor: String = "#22D3EE",
        secondaryColor: String = "#818CF8",
        backgroundColor: String = "#0B0F14",
        surfaceColor: String = "#151C26",
        darkMode: Boolean = true,
        platforms: List<String> = listOf("android", "ios"),
        bottomNav: List<Triple<String, String, String>> = emptyList(),
        minSdk: Int = 24
    ): String = buildString {
        appendLine("[kodra]")
        appendLine("version = \"${KodraSpec.SPEC_VERSION}\"")
        appendLine()
        appendLine("[app]")
        appendLine("name = \"${escape(name)}\"")
        appendLine("package = \"${escape(packageName)}\"")
        appendLine("version = \"${escape(version)}\"")
        appendLine("entry = \"${escape(entry)}\"")
        appendLine("start_screen = \"${escape(startScreen)}\"")
        appendLine("platforms = [${platforms.joinToString(", ") { "\"${escape(it)}\"" }}]")
        appendLine()
        appendLine("[theme]")
        appendLine("primary = \"${escape(primaryColor)}\"")
        appendLine("secondary = \"${escape(secondaryColor)}\"")
        appendLine("background = \"${escape(backgroundColor)}\"")
        appendLine("surface = \"${escape(surfaceColor)}\"")
        appendLine("dark_mode = $darkMode")
        appendLine()
        appendLine("[android]")
        appendLine("min_sdk = $minSdk")
        appendLine("target_sdk = 35")
        appendLine()
        appendLine("[ios]")
        appendLine("min_version = \"16.0\"")
        if (bottomNav.isNotEmpty()) {
            bottomNav.forEach { (label, screen, icon) ->
                appendLine()
                appendLine("[[nav]]")
                appendLine("label = \"${escape(label)}\"")
                appendLine("screen = \"${escape(screen)}\"")
                appendLine("icon = \"${escape(icon)}\"")
            }
        }
    }

    private fun escape(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun stripComment(line: String): String {
        var inDouble = false
        var inSingle = false
        var escaped = false
        for (i in line.indices) {
            val c = line[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && inDouble) {
                escaped = true
                continue
            }
            when (c) {
                '"' -> if (!inSingle) inDouble = !inDouble
                '\'' -> if (!inDouble) inSingle = !inSingle
                '#' -> if (!inDouble && !inSingle) return line.substring(0, i)
            }
        }
        return line
    }

    private fun parseValue(raw: String, path: String, lineNum: Int, diagnostics: DiagnosticBag): Any? {
        val v = raw.trim()
        return when {
            (v.startsWith("\"") && v.endsWith("\"") && v.length >= 2) -> {
                v.substring(1, v.length - 1)
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\")
                    .replace("\\n", "\n")
                    .replace("\\t", "\t")
            }
            (v.startsWith("'") && v.endsWith("'") && v.length >= 2) -> v.substring(1, v.length - 1)
            v == "true" -> true
            v == "false" -> false
            v.startsWith("[") && v.endsWith("]") -> {
                val inner = v.substring(1, v.length - 1).trim()
                if (inner.isEmpty()) emptyList<Any?>()
                else splitArrayItems(inner).map { parseValue(it, path, lineNum, diagnostics) }
            }
            v.toLongOrNull() != null -> v.toLong()
            v.toDoubleOrNull() != null -> v.toDouble()
            else -> {
                diagnostics.warning(
                    code = "KDR1105",
                    stage = CompilerStage.PARSER,
                    message = "Unquoted value '$v' in '$path' treated as string.",
                    span = SourceSpan(path, lineNum, 1, lineNum, raw.length.coerceAtLeast(1))
                )
                v
            }
        }
    }

    private fun splitArrayItems(inner: String): List<String> {
        val items = mutableListOf<String>()
        val cur = StringBuilder()
        var inDouble = false
        var inSingle = false
        var escaped = false
        for (c in inner) {
            if (escaped) {
                cur.append(c)
                escaped = false
                continue
            }
            if (c == '\\' && inDouble) {
                cur.append(c)
                escaped = true
                continue
            }
            when (c) {
                '"' -> { if (!inSingle) inDouble = !inDouble; cur.append(c) }
                '\'' -> { if (!inDouble) inSingle = !inSingle; cur.append(c) }
                ',' -> if (!inDouble && !inSingle) {
                    val s = cur.toString().trim()
                    if (s.isNotEmpty()) items.add(s)
                    cur.clear()
                } else cur.append(c)
                else -> cur.append(c)
            }
        }
        val tail = cur.toString().trim()
        if (tail.isNotEmpty()) items.add(tail)
        return items
    }

    private fun Any.toIntOrNullCompat(): Int? = when (this) {
        is Int -> this
        is Long -> this.toInt()
        is Double -> this.toInt()
        is String -> this.toIntOrNull()
        else -> null
    }
}
