package com.kodra.ide.core

import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan
import com.kodra.ide.compiler.parser.JsonArray
import com.kodra.ide.compiler.parser.JsonBoolean
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser
import com.kodra.ide.compiler.parser.JsonString

/**
 * Pure-Kotlin native extension binding declarations, type conversion rules,
 * compatibility/security validation, and Kotlin wrapper code generation.
 *
 * Allows advanced Kodra packages to expose vetted Java/Kotlin (and future Swift/Obj-C)
 * libraries through a controlled, statically validated binding layer without allowing
 * arbitrary dynamic code loading or unguarded manifest contributions.
 *
 * Pure Kotlin — zero Android or Apple SDK imports.
 */
enum class KodraNativeType(
    val id: String,
    val kotlinType: String,
    val javaType: String,
    val swiftType: String
) {
    STRING("string", "String", "String", "String"),
    INT("int", "Int", "int", "Int"),
    LONG("long", "Long", "long", "Int64"),
    FLOAT("float", "Float", "float", "Float"),
    DOUBLE("double", "Double", "double", "Double"),
    BOOLEAN("boolean", "Boolean", "boolean", "Bool"),
    BYTES("bytes", "ByteArray", "byte[]", "Data"),
    ARRAY("array", "List<Any?>", "java.util.List<Object>", "[Any]"),
    OBJECT("object", "Map<String, Any?>", "java.util.Map<String, Object>", "[String: Any]"),
    ANY("any", "Any?", "Object", "Any?"),
    VOID("void", "Unit", "void", "Void");

    companion object {
        fun fromSpec(raw: String?): KodraNativeType? {
            val cleaned = raw?.trim()?.removeSuffix("?")?.lowercase() ?: return null
            return when (cleaned) {
                "string", "str", "text", "url", "color", "date" -> STRING
                "int", "integer" -> INT
                "long" -> LONG
                "float" -> FLOAT
                "double", "number", "num" -> DOUBLE
                "boolean", "bool" -> BOOLEAN
                "bytes", "bytearray" -> BYTES
                "array", "list" -> ARRAY
                "object", "map" -> OBJECT
                "any" -> ANY
                "void", "unit" -> VOID
                else -> null
            }
        }
    }
}

object KodraNativeTypeConverter {
    fun toKotlinType(type: KodraNativeType, nullable: Boolean): String {
        if (type == KodraNativeType.VOID) return "Unit"
        if (type == KodraNativeType.ANY) return "Any?"
        val base = type.kotlinType.removeSuffix("?")
        return if (nullable) "$base?" else base
    }

    fun toJavaType(type: KodraNativeType, nullable: Boolean): String {
        if (!nullable) return type.javaType
        return when (type) {
            KodraNativeType.INT -> "Integer"
            KodraNativeType.LONG -> "Long"
            KodraNativeType.FLOAT -> "Float"
            KodraNativeType.DOUBLE -> "Double"
            KodraNativeType.BOOLEAN -> "Boolean"
            else -> type.javaType
        }
    }

    fun toSwiftType(type: KodraNativeType, nullable: Boolean): String {
        if (type == KodraNativeType.VOID) return "Void"
        if (type == KodraNativeType.ANY) return "Any?"
        val base = type.swiftType.removeSuffix("?")
        return if (nullable) "$base?" else base
    }

    /**
     * Emits a Kotlin expression validating/casting an untyped bridge argument into the
     * declared native parameter type so calls fail loudly with structured errors.
     */
    fun kotlinMarshalExpr(argName: String, param: NativeBindingParam): String {
        if (param.type == KodraNativeType.ANY) return argName
        val nonNullCast = when (param.type) {
            KodraNativeType.STRING -> "$argName.toString()"
            KodraNativeType.INT -> "($argName as Number).toInt()"
            KodraNativeType.LONG -> "($argName as Number).toLong()"
            KodraNativeType.FLOAT -> "($argName as Number).toFloat()"
            KodraNativeType.DOUBLE -> "($argName as Number).toDouble()"
            KodraNativeType.BOOLEAN -> "$argName as Boolean"
            KodraNativeType.BYTES -> "$argName as ByteArray"
            KodraNativeType.ARRAY -> "$argName as List<*>"
            KodraNativeType.OBJECT -> "$argName as Map<*, *>"
            KodraNativeType.ANY -> argName
            KodraNativeType.VOID -> "Unit"
        }
        return if (param.nullable) "if ($argName == null) null else $nonNullCast" else nonNullCast
    }
}

data class NativeBindingParam(
    val name: String,
    val type: KodraNativeType,
    val nullable: Boolean = false
)

data class NativeBindingMethod(
    val kodraName: String,
    val nativeMethod: String,
    val params: List<NativeBindingParam>,
    val returnType: KodraNativeType,
    val returnNullable: Boolean = false,
    val isAsync: Boolean = false,
    val isStatic: Boolean = false,
    val throwsErrors: Boolean = true,
    val summary: String = ""
)

data class NativeManifestMetaData(
    val name: String,
    val value: String
)

data class NativeManifestComponent(
    val kind: String, // activity, service, receiver, provider
    val className: String,
    val exported: Boolean = false,
    val permission: String? = null
)

data class NativeAndroidManifestContribution(
    val permissions: List<String> = emptyList(),
    val metaData: List<NativeManifestMetaData> = emptyList(),
    val queriesPackages: List<String> = emptyList(),
    val components: List<NativeManifestComponent> = emptyList()
)

data class NativeResourceEntry(
    val type: String, // string, color, bool, integer
    val name: String,
    val value: String
)

data class NativeExtensionManifest(
    val path: String,
    val name: String,
    val version: String,
    val platform: KodraPlatform,
    val entryClass: String,
    val minSdk: Int = 24,
    val supportedAbis: Set<String> = emptySet(),
    val capabilities: Set<PlatformCapability> = emptySet(),
    val dependencies: List<String> = emptyList(),
    val methods: List<NativeBindingMethod> = emptyList(),
    val androidManifest: NativeAndroidManifestContribution = NativeAndroidManifestContribution(),
    val resources: List<NativeResourceEntry> = emptyList()
)

/**
 * Parses and validates `.kbind` (and `extensions/<name>.json`) native extension manifests.
 */
object NativeExtensionParser {
    const val EXTENSION_FILE_EXT = ".kbind"
    const val EXTENSIONS_DIR = "extensions/"

    private val PLATFORM_BY_ID = KodraPlatform.entries.associateBy { it.id.lowercase() }
    private val CAP_BY_ID = PlatformCapability.entries.associateBy { it.id.lowercase() }

    fun isExtensionManifestPath(rawPath: String): Boolean {
        val norm = KodraFileFormats.normalizePath(rawPath).lowercase()
        return norm.endsWith(EXTENSION_FILE_EXT) ||
            (norm.startsWith(EXTENSIONS_DIR) && norm.endsWith(".json"))
    }

    fun discoverAndParse(
        files: Map<String, String>,
        diagnostics: DiagnosticBag,
        projectMinSdk: Int = 24
    ): List<NativeExtensionManifest> {
        val results = mutableListOf<NativeExtensionManifest>()
        files.keys.sorted().forEach { path ->
            if (!isExtensionManifestPath(path)) return@forEach
            val parsed = parse(path, files.getValue(path), diagnostics, projectMinSdk)
            if (parsed != null) results.add(parsed)
        }
        return results
    }

    fun parse(
        path: String,
        content: String,
        diagnostics: DiagnosticBag,
        projectMinSdk: Int = 24
    ): NativeExtensionManifest? {
        val normPath = KodraFileFormats.normalizePath(path)
        val root = JsonParser(normPath, content, diagnostics).parse() as? JsonObject ?: return null

        val name = root.string("name")?.trim().orEmpty()
        val version = root.string("version")?.trim().orEmpty()
        val rawPlatform = root.string("platform")?.trim()?.lowercase() ?: "android"
        val platform = PLATFORM_BY_ID[rawPlatform]
        if (platform == null) {
            diagnostics.error(
                code = "KDR1401",
                stage = CompilerStage.PARSER,
                message = "Unknown extension platform '$rawPlatform' in '$normPath'.",
                span = root.span,
                hint = "Supported platforms: ${KodraPlatform.entries.joinToString { it.id }}."
            )
            return null
        }

        val entryClass = root.string("entryClass")?.trim().orEmpty()
        val minSdk = root.int("minSdk") ?: 24
        val supportedAbis = root.arr("supportedAbis")
            ?.elements
            ?.mapNotNull { (it as? JsonString)?.value?.trim()?.lowercase() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()

        val capabilities = linkedSetOf<PlatformCapability>()
        root.arr("capabilities")?.elements?.forEach { elem ->
            val id = (elem as? JsonString)?.value?.trim()?.lowercase() ?: return@forEach
            val cap = CAP_BY_ID[id]
            if (cap != null) capabilities.add(cap)
            else diagnostics.warning(
                code = "KDR1412",
                stage = CompilerStage.PARSER,
                message = "Unknown capability '$id' declared in extension '$normPath'.",
                span = elem.span
            )
        }

        val dependencies = root.arr("dependencies")
            ?.elements
            ?.mapNotNull { (it as? JsonString)?.value?.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

        val methods = mutableListOf<NativeBindingMethod>()
        val seenMethods = mutableSetOf<String>()
        root.arr("methods")?.elements?.forEach { elem ->
            val mObj = elem as? JsonObject ?: return@forEach
            val kodraName = mObj.string("name")?.trim().orEmpty()
            val nativeMethod = mObj.string("nativeMethod")?.trim().orEmpty().ifEmpty { kodraName }
            if (kodraName.isEmpty()) {
                diagnostics.error(
                    code = "KDR1411",
                    stage = CompilerStage.PARSER,
                    message = "Native binding method missing 'name' in '$normPath'.",
                    span = mObj.span
                )
                return@forEach
            }
            if (!seenMethods.add(kodraName)) {
                diagnostics.error(
                    code = "KDR1411",
                    stage = CompilerStage.PARSER,
                    message = "Duplicate native binding method '$kodraName' in '$normPath'.",
                    span = mObj.span
                )
                return@forEach
            }

            val params = mutableListOf<NativeBindingParam>()
            mObj.arr("params")?.elements?.forEach { pElem ->
                val pObj = pElem as? JsonObject ?: return@forEach
                val pName = pObj.string("name")?.trim().orEmpty()
                val rawType = pObj.string("type")?.trim()
                val pType = KodraNativeType.fromSpec(rawType)
                if (pName.isEmpty() || pType == null) {
                    diagnostics.error(
                        code = "KDR1412",
                        stage = CompilerStage.PARSER,
                        message = "Invalid parameter '$pName: ${rawType ?: "?"}' in native method '$kodraName'.",
                        span = pObj.span
                    )
                    return@forEach
                }
                val nullable = pObj.boolean("nullable") ?: (rawType?.endsWith("?") == true)
                params.add(NativeBindingParam(pName, pType, nullable))
            }

            val rawReturn = mObj.string("returns")?.trim() ?: "void"
            val retType = KodraNativeType.fromSpec(rawReturn)
            if (retType == null) {
                diagnostics.error(
                    code = "KDR1412",
                    stage = CompilerStage.PARSER,
                    message = "Unknown return type '$rawReturn' in native method '$kodraName'.",
                    span = mObj.span
                )
                return@forEach
            }

            methods.add(
                NativeBindingMethod(
                    kodraName = kodraName,
                    nativeMethod = nativeMethod,
                    params = params,
                    returnType = retType,
                    returnNullable = mObj.boolean("returnNullable") ?: rawReturn.endsWith("?"),
                    isAsync = mObj.boolean("async") ?: false,
                    isStatic = mObj.boolean("static") ?: false,
                    throwsErrors = mObj.boolean("throws") ?: true,
                    summary = mObj.string("summary").orEmpty()
                )
            )
        }

        val manifestContribObj = root.obj("androidManifest")
        val manifestContrib = if (manifestContribObj != null) {
            val perms = manifestContribObj.arr("permissions")
                ?.elements
                ?.mapNotNull { (it as? JsonString)?.value?.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
            val meta = manifestContribObj.arr("metaData")
                ?.elements
                ?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val k = o.string("name")?.trim().orEmpty()
                    val v = o.string("value").orEmpty()
                    if (k.isEmpty()) null else NativeManifestMetaData(k, v)
                } ?: emptyList()
            val queries = manifestContribObj.arr("queriesPackages")
                ?.elements
                ?.mapNotNull { (it as? JsonString)?.value?.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
            val components = manifestContribObj.arr("components")
                ?.elements
                ?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val kind = o.string("kind")?.trim()?.lowercase().orEmpty()
                    val cls = o.string("className")?.trim().orEmpty()
                    if (kind.isEmpty() || cls.isEmpty()) null
                    else NativeManifestComponent(
                        kind = kind,
                        className = cls,
                        exported = o.boolean("exported") ?: false,
                        permission = o.string("permission")?.trim()?.ifEmpty { null }
                    )
                } ?: emptyList()
            NativeAndroidManifestContribution(perms, meta, queries, components)
        } else {
            NativeAndroidManifestContribution()
        }

        val resources = root.arr("resources")?.elements?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val t = o.string("type")?.trim()?.lowercase().orEmpty()
            val n = o.string("name")?.trim().orEmpty()
            val v = o.string("value").orEmpty()
            if (t.isEmpty() || n.isEmpty()) null else NativeResourceEntry(t, n, v)
        } ?: emptyList()

        val manifest = NativeExtensionManifest(
            path = normPath,
            name = name,
            version = version,
            platform = platform,
            entryClass = entryClass,
            minSdk = minSdk,
            supportedAbis = supportedAbis,
            capabilities = capabilities,
            dependencies = dependencies,
            methods = methods,
            androidManifest = manifestContrib,
            resources = resources
        )
        NativeExtensionValidator.validate(manifest, diagnostics, projectMinSdk, root.span)
        return manifest
    }
}

/**
 * Security, compatibility, and Google Play policy validator for native extensions.
 */
object NativeExtensionValidator {
    val VALID_ANDROID_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
    val VALID_RESOURCE_TYPES = setOf("string", "color", "bool", "integer")
    val VALID_COMPONENT_KINDS = setOf("activity", "service", "receiver", "provider")

    private val NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_.-]{1,63}$")
    private val SEMVER_REGEX = Regex("^\\d+\\.\\d+\\.\\d+(?:[-+][A-Za-z0-9.-]+)?$")
    private val CLASS_REGEX = Regex("^[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+$")
    private val MAVEN_COORD_REGEX = Regex("^[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:([^:+\\s]+)$")
    private val RESOURCE_NAME_REGEX = Regex("^[a-z][a-z0-9_]*$")
    private val DYNAMIC_EXT_REGEX = Regex(".*\\.(dex|jar|so)(\\?.*)?$", RegexOption.IGNORE_CASE)

    fun validate(
        ext: NativeExtensionManifest,
        diagnostics: DiagnosticBag,
        projectMinSdk: Int = 24,
        span: SourceSpan = SourceSpan.unknown(ext.path)
    ): Boolean {
        val before = diagnostics.errors.size

        if (!NAME_REGEX.matches(ext.name)) {
            diagnostics.error(
                code = "KDR1401",
                stage = CompilerStage.SEMANTIC,
                message = "Invalid native extension name '${ext.name}' in '${ext.path}'.",
                span = span,
                hint = "Use 2-64 alphanumeric characters, underscores, hyphens, or dots."
            )
        }
        if (!SEMVER_REGEX.matches(ext.version)) {
            diagnostics.error(
                code = "KDR1402",
                stage = CompilerStage.SEMANTIC,
                message = "Invalid semantic version '${ext.version}' in extension '${ext.name}'.",
                span = span,
                hint = "Use semver format like '1.0.0'."
            )
        }
        if (ext.platform == KodraPlatform.ANDROID && !CLASS_REGEX.matches(ext.entryClass)) {
            diagnostics.error(
                code = "KDR1403",
                stage = CompilerStage.SEMANTIC,
                message = "Invalid Android entryClass '${ext.entryClass}' in extension '${ext.name}'.",
                span = span,
                hint = "Provide a fully qualified Java/Kotlin class name (e.g., com.example.ext.Bridge)."
            )
        }
        val badAbis = ext.supportedAbis.filter { it !in VALID_ANDROID_ABIS }.sorted()
        if (ext.platform == KodraPlatform.ANDROID && badAbis.isNotEmpty()) {
            diagnostics.error(
                code = "KDR1404",
                stage = CompilerStage.SEMANTIC,
                message = "Unsupported Android ABI(s) ${badAbis.joinToString()} in extension '${ext.name}'.",
                span = span,
                hint = "Valid ABIs: ${VALID_ANDROID_ABIS.joinToString()}."
            )
        }
        if (ext.platform == KodraPlatform.ANDROID && ext.minSdk > projectMinSdk) {
            diagnostics.error(
                code = "KDR1410",
                stage = CompilerStage.SEMANTIC,
                message = "Extension '${ext.name}' requires minSdk ${ext.minSdk}, but project minSdk is $projectMinSdk.",
                span = span,
                hint = "Raise app.minSdk to at least ${ext.minSdk} or use a compatible extension version."
            )
        }

        // Dependencies: enforce pinned Maven coordinates and forbid remote DCL binaries
        ext.dependencies.forEach { dep ->
            val lower = dep.lowercase()
            if ((lower.startsWith("http://") || lower.startsWith("https://")) && DYNAMIC_EXT_REGEX.matches(lower)) {
                diagnostics.error(
                    code = "KDR1409",
                    stage = CompilerStage.SEMANTIC,
                    message = "Dynamic code loading dependency '$dep' is prohibited in extension '${ext.name}'.",
                    span = span,
                    hint = "Use vetted, pinned Maven coordinates compiled at build time (no remote .dex/.jar/.so)."
                )
            } else if (ext.platform == KodraPlatform.ANDROID) {
                val m = MAVEN_COORD_REGEX.matchEntire(dep)
                val ver = m?.groupValues?.get(1).orEmpty()
                if (m == null || ver.equals("latest.release", true) || ver.equals("latest.integration", true)) {
                    diagnostics.error(
                        code = "KDR1405",
                        stage = CompilerStage.SEMANTIC,
                        message = "Unpinned or malformed Maven dependency '$dep' in extension '${ext.name}'.",
                        span = span,
                        hint = "Use exact pinned coordinates: 'group:artifact:1.2.3'."
                    )
                }
            }
        }

        // Prohibited Creator Program permissions audit
        val allPerms = (ext.androidManifest.permissions +
            PlatformCapabilityMapper.androidPermissionsFor(ext.capabilities)).distinct()
        val prohibited = PlatformCapabilityMapper.findProhibitedCreatorProgramPermissions(allPerms)
        if (prohibited.isNotEmpty()) {
            diagnostics.error(
                code = "KDR1406",
                stage = CompilerStage.SEMANTIC,
                message = "Extension '${ext.name}' requests Google Play Creator Program prohibited permission(s): ${prohibited.joinToString()}.",
                span = span,
                hint = "Remove prohibited permissions or switch to zero-permission Android system intents/pickers."
            )
        }

        // Manifest component security checks
        ext.androidManifest.components.forEach { comp ->
            if (comp.kind !in VALID_COMPONENT_KINDS) {
                diagnostics.error(
                    code = "KDR1407",
                    stage = CompilerStage.SEMANTIC,
                    message = "Unknown Android manifest component kind '${comp.kind}' in extension '${ext.name}'.",
                    span = span
                )
            }
            if (comp.exported && comp.permission.isNullOrBlank()) {
                diagnostics.warning(
                    code = "KDR1407",
                    stage = CompilerStage.SEMANTIC,
                    message = "Exported ${comp.kind} '${comp.className}' in extension '${ext.name}' has no permission guard.",
                    span = span,
                    hint = "Set exported=false or restrict access with an explicit android:permission."
                )
            }
        }

        // Resource contribution validation
        ext.resources.forEach { res ->
            if (res.type !in VALID_RESOURCE_TYPES || !RESOURCE_NAME_REGEX.matches(res.name)) {
                diagnostics.error(
                    code = "KDR1408",
                    stage = CompilerStage.SEMANTIC,
                    message = "Invalid resource entry '${res.type}/${res.name}' in extension '${ext.name}'.",
                    span = span,
                    hint = "Resource types: ${VALID_RESOURCE_TYPES.joinToString()}; names must be lowercase_snake_case."
                )
            }
        }

        return diagnostics.errors.size == before
    }

    /**
     * Validates a call targeting a declared extension method (arity check).
     */
    fun validateInvocation(
        extensions: List<NativeExtensionManifest>,
        extensionName: String,
        methodName: String,
        argCount: Int,
        span: SourceSpan,
        diagnostics: DiagnosticBag
    ): NativeBindingMethod? {
        val ext = extensions.firstOrNull { it.name == extensionName }
        if (ext == null) {
            diagnostics.error(
                code = "KDR1413",
                stage = CompilerStage.SEMANTIC,
                message = "Native extension '$extensionName' is not declared in this project.",
                span = span,
                hint = "Add 'extensions/$extensionName.kbind' declaring the native binding."
            )
            return null
        }
        val method = ext.methods.firstOrNull { it.kodraName == methodName }
        if (method == null) {
            diagnostics.error(
                code = "KDR1413",
                stage = CompilerStage.SEMANTIC,
                message = "Method '$methodName' is not exported by native extension '$extensionName'.",
                span = span
            )
            return null
        }
        if (argCount != method.params.size) {
            diagnostics.error(
                code = "KDR1414",
                stage = CompilerStage.TYPE_CHECK,
                message = "Native method '$extensionName.$methodName' expects ${method.params.size} argument(s), got $argCount.",
                span = span
            )
        }
        return method
    }

    /**
     * Collects deduplicated Android manifest permissions contributed by validated extensions.
     */
    fun collectAndroidPermissions(extensions: List<NativeExtensionManifest>): List<String> =
        extensions
            .filter { it.platform == KodraPlatform.ANDROID }
            .flatMap { it.androidManifest.permissions + PlatformCapabilityMapper.androidPermissionsFor(it.capabilities) }
            .distinct()
            .sorted()
}

/**
 * Generates type-safe Kotlin bridge wrappers for validated Android native extensions.
 * Uses direct static/instance calls against the declared `entryClass` — zero arbitrary reflection.
 */
object NativeExtensionCodeGenerator {

    fun generateErrorSupportFile(packageName: String): Pair<String, String> {
        val pkgPath = packageName.replace('.', '/')
        val path = "app/src/main/java/$pkgPath/nativeext/KodraNativeError.kt"
        val code = """
package $packageName.nativeext

/**
 * Structured error propagated from a Kodra native extension binding call.
 */
class KodraNativeError(
    val extension: String,
    val method: String,
    val code: String,
    override val message: String,
    cause: Throwable? = null
) : RuntimeException("[${'$'}extension.${'$'}method] ${'$'}code: ${'$'}message", cause)
""".trimIndent()
        return path to code
    }

    fun generateBridgeFile(
        packageName: String,
        extension: NativeExtensionManifest
    ): Pair<String, String> {
        val pkgPath = packageName.replace('.', '/')
        val bridgeClass = toPascalCase(extension.name) + "Bridge"
        val path = "app/src/main/java/$pkgPath/nativeext/$bridgeClass.kt"

        val code = buildString {
            appendLine("package $packageName.nativeext")
            appendLine()
            appendLine("import android.content.Context")
            appendLine("import kotlinx.coroutines.Dispatchers")
            appendLine("import kotlinx.coroutines.withContext")
            appendLine()
            appendLine("/**")
            appendLine(" * Generated type-safe bridge for Kodra native extension '${extension.name}' v${extension.version}.")
            appendLine(" * Delegates directly to `${extension.entryClass}`.")
            appendLine(" */")
            appendLine("class $bridgeClass(")
            appendLine("    private val context: Context,")
            appendLine("    private val instance: ${extension.entryClass}? = null")
            appendLine(") {")
            extension.methods.forEach { m ->
                val paramsSig = m.params.joinToString(", ") { p ->
                    "${sanitizeId(p.name)}: ${KodraNativeTypeConverter.toKotlinType(p.type, p.nullable)}"
                }
                val retType = KodraNativeTypeConverter.toKotlinType(m.returnType, m.returnNullable)
                val suspendPrefix = if (m.isAsync) "suspend " else ""
                val callArgs = buildList {
                    if (m.params.any { it.name == "context" }) {
                        // Do not shadow explicit context param
                    }
                    m.params.forEach { add(sanitizeId(it.name)) }
                }.joinToString(", ")
                val targetExpr = if (m.isStatic) {
                    "${extension.entryClass}.${m.nativeMethod}($callArgs)"
                } else {
                    "requireNotNull(instance) { \"Native extension '${extension.name}' requires an instance.\" }.${m.nativeMethod}($callArgs)"
                }

                appendLine()
                if (m.summary.isNotBlank()) {
                    val safeSummary = m.summary.replace("*/", "* /")
                    appendLine("    /** $safeSummary */")
                }
                val fnName = sanitizeId(m.kodraName)
                appendLine("    ${suspendPrefix}fun $fnName($paramsSig): Result<$retType> {")
                val bodyInvoke = if (m.isAsync) "withContext(Dispatchers.IO) { $targetExpr }" else targetExpr
                if (m.throwsErrors) {
                    appendLine("        return try {")
                    appendLine("            val out: $retType = $bodyInvoke")
                    appendLine("            Result.success(out)")
                    appendLine("        } catch (se: SecurityException) {")
                    appendLine("            Result.failure(KodraNativeError(\"${extension.name}\", \"${m.kodraName}\", \"PERMISSION_DENIED\", se.message ?: \"Missing native permission\", se))")
                    appendLine("        } catch (t: Throwable) {")
                    appendLine("            Result.failure(KodraNativeError(\"${extension.name}\", \"${m.kodraName}\", \"NATIVE_FAILURE\", t.message ?: t::class.java.simpleName, t))")
                    appendLine("        }")
                } else {
                    appendLine("        return Result.success($bodyInvoke)")
                }
                appendLine("    }")
            }
            appendLine("}")
        }
        return path to code
    }

    fun generateResourceOverrides(extensions: List<NativeExtensionManifest>): Map<String, String> {
        val grouped = extensions
            .filter { it.platform == KodraPlatform.ANDROID }
            .flatMap { it.resources }
            .groupBy { it.type }
        if (grouped.isEmpty()) return emptyMap()
        val files = linkedMapOf<String, String>()
        grouped.forEach { (type, entries) ->
            val fileName = when (type) {
                "string" -> "strings_extensions.xml"
                "color" -> "colors_extensions.xml"
                "bool" -> "bools_extensions.xml"
                "integer" -> "integers_extensions.xml"
                else -> return@forEach
            }
            val xml = buildString {
                appendLine("<resources>")
                entries.distinctBy { it.name }.forEach { e ->
                    appendLine("    <${e.type} name=\"${escapeXml(e.name)}\">${escapeXml(e.value)}</${e.type}>")
                }
                append("</resources>")
            }
            files["res/values/$fileName"] = xml
        }
        return files
    }

    private fun toPascalCase(raw: String): String =
        raw.split(Regex("[^A-Za-z0-9]+"))
            .filter { it.isNotBlank() }
            .joinToString("") { part -> part.replaceFirstChar { it.uppercaseChar() } }
            .ifBlank { "Extension" }

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9_]"), "_").ifBlank { "arg" }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
