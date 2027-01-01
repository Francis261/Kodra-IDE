package com.kodra.ide.packages

import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan
import com.kodra.ide.compiler.parser.JsonObject
import com.kodra.ide.compiler.parser.JsonParser
import com.kodra.ide.compiler.parser.JsonString
import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.core.PlatformCapability

/**
 * Supported Kodra package sources.
 * Official registry is the default; GitHub is supported via a pluggable source abstraction
 * so the ecosystem is never permanently coupled to GitHub.
 */
sealed class PackageSource {
    abstract fun formatSpec(): String

    data class Registry(
        val packageName: String,
        val registryUrl: String = DEFAULT_REGISTRY_URL
    ) : PackageSource() {
        override fun formatSpec(): String = "registry:$packageName"
    }

    data class GitHub(
        val owner: String,
        val repo: String,
        val ref: String? = null
    ) : PackageSource() {
        override fun formatSpec(): String =
            if (ref.isNullOrBlank()) "github:$owner/$repo" else "github:$owner/$repo@$ref"
    }

    data class Local(
        val path: String
    ) : PackageSource() {
        override fun formatSpec(): String = "local:${path.replace('\\', '/')}"
    }

    companion object {
        const val DEFAULT_REGISTRY_URL = "https://packages.kodra.dev"
        private val GITHUB_SEGMENT = Regex("^[A-Za-z0-9_.-]+$")

        fun parse(raw: String): PackageSource? {
            val s = raw.trim()
            if (s.isEmpty()) return null
            return when {
                s.startsWith("github:", ignoreCase = true) -> {
                    val rest = s.substringAfter(':')
                    val repoPart = rest.substringBefore('@').trim()
                    val ref = rest.substringAfter('@', "").trim().ifEmpty { null }
                    val segs = repoPart.split('/')
                    if (segs.size != 2 || segs.any { it.isBlank() || it == "." || it == ".." || !GITHUB_SEGMENT.matches(it) }) {
                        null
                    } else {
                        GitHub(owner = segs[0], repo = segs[1], ref = ref)
                    }
                }
                s.startsWith("local:", ignoreCase = true) -> {
                    val p = s.substringAfter(':').trim()
                    if (p.isEmpty() || containsUnsafeTraversal(p)) null else Local(p)
                }
                s.startsWith("./") || s.startsWith("/") || s.startsWith("file://", ignoreCase = true) -> {
                    val p = s.removePrefix("file://").trim()
                    if (p.isEmpty() || containsUnsafeTraversal(p)) null else Local(p)
                }
                s.startsWith("registry:", ignoreCase = true) -> {
                    val name = s.substringAfter(':').trim()
                    if (name.isEmpty()) null else Registry(name)
                }
                else -> Registry(s)
            }
        }

        private fun containsUnsafeTraversal(path: String): Boolean =
            path.replace('\\', '/').split('/').any { it == ".." }
    }
}

data class KodraPackageDependency(
    val name: String,
    val versionConstraint: String,
    val source: PackageSource = PackageSource.Registry(name)
)

data class KodraPackageManifest(
    val name: String,
    val version: SemVer,
    val description: String = "",
    val author: String = "",
    val license: String = "UNLICENSED",
    val kodraEngine: String = ">=1.0.0",
    val entryPoint: String = "src/main.kod",
    val platforms: Set<KodraPlatform> = setOf(KodraPlatform.ANDROID),
    val exports: List<String> = emptyList(),
    val capabilities: Set<PlatformCapability> = emptySet(),
    val resources: List<String> = emptyList(),
    val dependencies: List<KodraPackageDependency> = emptyList(),
    val source: PackageSource = PackageSource.Registry(name),
    val deprecatedNotice: String? = null,
    val publisherVerified: Boolean = false
)

/**
 * Parses and validates package manifests (`package.json` / `kodra-package.json` / `kodra.json` inside packages).
 */
object KodraPackageManifestParser {

    private val PACKAGE_NAME_REGEX = Regex("^(?:[a-z][a-z0-9_-]*:)?[a-z][a-z0-9._-]{1,63}(?:/[a-z0-9._-]{1,63})?$")
    private val PLATFORM_BY_ID = KodraPlatform.entries.associateBy { it.id.lowercase() }
    private val CAP_BY_ID = PlatformCapability.entries.associateBy { it.id.lowercase() }

    fun parse(
        path: String,
        content: String,
        diagnostics: DiagnosticBag,
        sourceOverride: PackageSource? = null
    ): KodraPackageManifest? {
        val parsed = JsonParser(path, content, diagnostics).parse() ?: return null
        val root = parsed as? JsonObject ?: run {
            diagnostics.error(
                code = "KDR1601",
                stage = CompilerStage.PARSER,
                message = "Package manifest '$path' must be a JSON object.",
                span = parsed.span
            )
            return null
        }

        val name = root.string("name")?.trim().orEmpty()
        if (!PACKAGE_NAME_REGEX.matches(name)) {
            diagnostics.error(
                code = "KDR1602",
                stage = CompilerStage.SEMANTIC,
                message = "Invalid package name '$name' in '$path'.",
                span = root.span,
                hint = "Use lowercase names like 'kodra:http' or 'acme/charts'."
            )
        }

        val rawVersion = root.string("version")?.trim().orEmpty()
        val version = SemVer.parse(rawVersion)
        if (version == null) {
            diagnostics.error(
                code = "KDR1603",
                stage = CompilerStage.SEMANTIC,
                message = "Invalid semver version '$rawVersion' in package manifest '$path'.",
                span = root.span,
                hint = "Use Semantic Versioning like '1.0.0' or '2.1.0-beta.1'."
            )
            return null
        }

        val kodraEngine = root.string("kodraEngine")?.trim()
            ?: root.string("engine")?.trim()
            ?: ">=1.0.0"
        if (SemVerRange.parse(kodraEngine) == null) {
            diagnostics.error(
                code = "KDR1604",
                stage = CompilerStage.SEMANTIC,
                message = "Invalid kodraEngine range '$kodraEngine' in '$path'.",
                span = root.span
            )
        }

        val platforms = linkedSetOf<KodraPlatform>()
        root.arr("platforms")?.elements?.forEach { el ->
            val id = (el as? JsonString)?.value?.trim()?.lowercase() ?: return@forEach
            val p = PLATFORM_BY_ID[id]
            if (p != null) platforms.add(p)
            else diagnostics.error(
                code = "KDR1605",
                stage = CompilerStage.SEMANTIC,
                message = "Unknown platform '$id' in package '$name'.",
                span = el.span
            )
        }
        if (platforms.isEmpty()) platforms.add(KodraPlatform.ANDROID)

        val capabilities = linkedSetOf<PlatformCapability>()
        root.arr("capabilities")?.elements?.forEach { el ->
            val id = (el as? JsonString)?.value?.trim()?.lowercase() ?: return@forEach
            val cap = CAP_BY_ID[id]
            if (cap != null) capabilities.add(cap)
            else diagnostics.warning(
                code = "KDR1606",
                stage = CompilerStage.SEMANTIC,
                message = "Unknown capability '$id' declared by package '$name'.",
                span = el.span
            )
        }

        val deps = mutableListOf<KodraPackageDependency>()
        root.obj("dependencies")?.properties?.forEach { prop ->
            val depName = prop.key.trim()
            when (val v = prop.value) {
                is JsonString -> {
                    val constraint = v.value.trim()
                    if (SemVerRange.parse(constraint) == null) {
                        diagnostics.error(
                            code = "KDR1607",
                            stage = CompilerStage.SEMANTIC,
                            message = "Invalid version range '$constraint' for dependency '$depName' in '$name'.",
                            span = v.span
                        )
                    } else {
                        deps.add(KodraPackageDependency(depName, constraint, PackageSource.Registry(depName)))
                    }
                }
                is JsonObject -> {
                    val constraint = v.string("version")?.trim() ?: "*"
                    val rawSrc = v.string("source")?.trim()
                    val src = if (rawSrc != null) PackageSource.parse(rawSrc) else PackageSource.Registry(depName)
                    if (src == null) {
                        diagnostics.error(
                            code = "KDR1608",
                            stage = CompilerStage.SEMANTIC,
                            message = "Invalid or unsafe dependency source '$rawSrc' for '$depName'.",
                            span = v.span
                        )
                    } else if (SemVerRange.parse(constraint) == null) {
                        diagnostics.error(
                            code = "KDR1607",
                            stage = CompilerStage.SEMANTIC,
                            message = "Invalid version range '$constraint' for dependency '$depName' in '$name'.",
                            span = v.span
                        )
                    } else {
                        deps.add(KodraPackageDependency(depName, constraint, src))
                    }
                }
                else -> diagnostics.error(
                    code = "KDR1607",
                    stage = CompilerStage.SEMANTIC,
                    message = "Dependency '$depName' in '$path' must be a version range string or object.",
                    span = prop.value.span
                )
            }
        }

        val exports = root.arr("exports")?.elements?.mapNotNull { (it as? JsonString)?.value?.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val resources = root.arr("resources")?.elements?.mapNotNull { (it as? JsonString)?.value?.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

        val manifestSource = sourceOverride
            ?: root.string("source")?.let { PackageSource.parse(it) }
            ?: PackageSource.Registry(name)

        return KodraPackageManifest(
            name = name,
            version = version,
            description = root.string("description").orEmpty(),
            author = root.string("author").orEmpty(),
            license = root.string("license")?.ifBlank { "UNLICENSED" } ?: "UNLICENSED",
            kodraEngine = kodraEngine,
            entryPoint = root.string("entryPoint")?.ifBlank { "src/main.kod" } ?: "src/main.kod",
            platforms = platforms,
            exports = exports,
            capabilities = capabilities,
            resources = resources,
            dependencies = deps,
            source = manifestSource,
            deprecatedNotice = root.string("deprecated")?.ifBlank { null },
            publisherVerified = root.boolean("publisherVerified") ?: false
        )
    }
}
