package com.kodra.cli

import com.kodra.ide.builder.AndroidIconAndSplashGenerator
import com.kodra.ide.builder.AndroidResourceValidator
import com.kodra.ide.builder.AndroidStdLibGenerator
import com.kodra.ide.builder.ios.IosHostToolchainDetector
import com.kodra.ide.builder.ios.IosSwiftUiGenerator
import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.DiagnosticSeverity
import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.core.NativeExtensionCodeGenerator
import com.kodra.ide.core.NativeExtensionParser
import com.kodra.ide.core.NativeExtensionValidator
import com.kodra.ide.core.PlatformCapabilityMapper
import com.kodra.ide.devtools.KodraBuildReport
import com.kodra.ide.devtools.KodraSourceMapBuilder
import com.kodra.ide.devtools.KodraTestRunner
import com.kodra.ide.language.KodraSpec
import com.kodra.ide.packages.DependencyResolver
import com.kodra.ide.packages.KodraLockfileCodec
import com.kodra.ide.packages.KodraPackageCache
import com.kodra.ide.packages.KodraPackageManifestParser
import com.kodra.ide.packages.LocalPackageDirectoryProvider
import com.kodra.ide.packages.PackageSecurityAuditor
import com.kodra.ide.packages.PackageSource
import com.kodra.ide.packages.RegistryHttpClient
import com.kodra.ide.packages.RegistryPublishRequest
import com.kodra.ide.packages.RemoteRegistryPackageProvider
import com.kodra.ide.packages.ResolvedPackage
import com.kodra.ide.packages.SemVer
import com.kodra.ide.project.KodraModuleGraphBuilder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Standalone cross-platform Kodra CLI reusing `:kodra-core` directly.
 *
 * Exit codes:
 * - 0: success
 * - 1: compilation, validation, resolution, or build error
 * - 2: invalid CLI usage
 * - 3: unsupported host toolchain (e.g., native iOS .ipa signing on Linux/Windows)
 */
class KodraCli(
    private val workingDir: File = File(System.getProperty("user.dir")).canonicalFile,
    private val stdout: PrintStream = System.out,
    private val stderr: PrintStream = System.err,
    private val osNameOverride: String? = null,
    private val probeXcode: Boolean = true,
    private val registryUrlOverride: String? = null,
    private val authTokenOverride: String? = null
) {

    companion object {
        const val EXIT_OK = 0
        const val EXIT_ERROR = 1
        const val EXIT_USAGE = 2
        const val EXIT_UNSUPPORTED_HOST = 3
    }

    fun run(rawArgs: List<String>): Int {
        if (rawArgs.isEmpty()) {
            printHelp()
            return EXIT_OK
        }
        val jsonMode = "--json" in rawArgs
        val args = rawArgs.filter { it != "--json" }
        val cmd = args.firstOrNull()?.lowercase() ?: return EXIT_USAGE
        val rest = args.drop(1)

        return try {
            when (cmd) {
                "version", "-v", "--version" -> {
                    if (jsonMode) stdout.println("""{"kodra":"${KodraSpec.SPEC_VERSION}","cli":"1.0.0"}""")
                    else stdout.println("Kodra CLI v1.0.0 (Language & IR spec v${KodraSpec.SPEC_VERSION})")
                    EXIT_OK
                }
                "help", "-h", "--help" -> {
                    printHelp()
                    EXIT_OK
                }
                "create" -> cmdCreate(rest)
                "init" -> cmdInit()
                "check" -> cmdCheck(jsonMode)
                "ast" -> cmdDump("ast")
                "ir" -> cmdDump("ir")
                "optimize" -> cmdDump("optimize")
                "modules" -> cmdModules(jsonMode)
                "extensions", "bindings" -> cmdExtensions()
                "capabilities", "caps" -> cmdCapabilities()
                "pkg", "packages" -> cmdPkg(rest)
                "search" -> cmdSearch(rest, jsonMode)
                "publish" -> cmdPublish(rest, jsonMode)
                "test" -> cmdTest(jsonMode)
                "report" -> cmdReport(jsonMode)
                "sourcemap" -> cmdSourceMap(rest, jsonMode)
                "build" -> cmdBuild(rest, jsonMode)
                "dev" -> cmdDev(rest)
                "clean" -> cmdClean()
                "doctor" -> cmdDoctor(rest, jsonMode)
                else -> {
                    stderr.println("Unknown command '$cmd'. Run 'kodra help' for available commands.")
                    EXIT_USAGE
                }
            }
        } catch (se: SecurityException) {
            stderr.println("Security error: ${se.message}")
            EXIT_ERROR
        } catch (t: Throwable) {
            stderr.println("Error: ${t.message ?: t::class.java.simpleName}")
            EXIT_ERROR
        }
    }

    private fun cmdCreate(args: List<String>): Int {
        val name = args.firstOrNull()?.trim()
        if (name.isNullOrBlank()) {
            stderr.println("Usage: kodra create <app_name>")
            return EXIT_USAGE
        }
        val dir = CliProjectIo.resolveSafe(workingDir, name)
        if (dir.exists() && !dir.list().isNullOrEmpty()) {
            stderr.println("Directory '${dir.name}' already exists and is not empty.")
            return EXIT_ERROR
        }
        CliProjectIo.scaffoldProject(dir, name)
        stdout.println("Created Kodra project '$name' at ${dir.path}")
        return EXIT_OK
    }

    private fun cmdInit(): Int {
        if (File(workingDir, "kodra.json").exists()) {
            stderr.println("Project already initialized (kodra.json exists).")
            return EXIT_ERROR
        }
        CliProjectIo.scaffoldProject(workingDir, workingDir.name.ifBlank { "KodraApp" })
        stdout.println("Initialized Kodra project in ${workingDir.path}")
        return EXIT_OK
    }

    private fun cmdCheck(jsonMode: Boolean): Int {
        val files = CliProjectIo.readProjectFiles(workingDir)
        if (files.isEmpty()) {
            stderr.println("No Kodra project files found in ${workingDir.path}.")
            return EXIT_ERROR
        }
        val snap = KodraCompilerPipeline.compile(files)
        if (jsonMode) {
            val diags = snap.diagnostics.joinToString(",") { d ->
                """{"code":"${esc(d.code)}","severity":"${d.severity.name}","stage":"${d.stage.label}","file":"${esc(d.span.file)}","line":${d.span.line},"col":${d.span.column},"message":"${esc(d.message)}"}"""
            }
            stdout.println("""{"success":${snap.success},"errors":${snap.errorCount},"warnings":${snap.warningCount},"durationMs":${snap.totalDurationMs},"diagnostics":[$diags]}""")
        } else {
            snap.diagnostics.forEach { d ->
                if (d.severity == DiagnosticSeverity.ERROR) stderr.println(d.formatLine())
                else stdout.println(d.formatLine())
            }
            if (snap.success) stdout.println("Check succeeded (${snap.warningCount} warning(s), ${snap.totalDurationMs}ms).")
            else stderr.println("Check failed with ${snap.errorCount} error(s).")
        }
        return if (snap.success) EXIT_OK else EXIT_ERROR
    }

    private fun cmdDump(mode: String): Int {
        val files = CliProjectIo.readProjectFiles(workingDir)
        val snap = KodraCompilerPipeline.compile(files)
        when (mode) {
            "ast" -> stdout.println(snap.astDump)
            "ir" -> stdout.println(snap.irDump)
            "optimize" -> {
                stdout.println(snap.optimizedIrDump)
                snap.optimizationStats?.let { stdout.println("\n; Optimization stats: ${it.summary()}") }
            }
        }
        return if (snap.success) EXIT_OK else EXIT_ERROR
    }

    private fun cmdModules(jsonMode: Boolean): Int {
        val files = CliProjectIo.readProjectFiles(workingDir)
        val diag = DiagnosticBag()
        val manifestContent = files["kodra.json"]
        val manifest = manifestContent?.let {
            com.kodra.ide.project.KodraProjectManifestParser.parse("kodra.json", it, diag)
        }
        val lockContent = files["kodra.lock"]
        val lockfile = lockContent?.let {
            com.kodra.ide.core.KodraFormatValidator.validateLockfile("kodra.lock", it, diag)
        }
        val graph = KodraModuleGraphBuilder.build(
            files = files,
            manifest = manifest,
            lockfile = lockfile,
            diagnostics = diag
        )
        if (jsonMode) {
            val orderJson = graph.buildOrder.joinToString(",") { "\"${esc(it)}\"" }
            stdout.println("""{"success":${!diag.hasErrors},"moduleCount":${graph.modules.size},"buildOrder":[$orderJson]}""")
        } else {
            stdout.println("Modules (${graph.modules.size}), build order: ${graph.buildOrder.joinToString(" -> ").ifEmpty { "(none)" }}")
            diag.all.forEach { d ->
                if (d.severity == DiagnosticSeverity.ERROR) stderr.println(d.formatLine()) else stdout.println(d.formatLine())
            }
        }
        return if (diag.hasErrors) EXIT_ERROR else EXIT_OK
    }

    private fun cmdExtensions(): Int {
        val files = CliProjectIo.readProjectFiles(workingDir)
        val snap = KodraCompilerPipeline.compile(files)
        val minSdk = snap.optimizedIr?.minSdk ?: 24
        val diag = DiagnosticBag()
        val exts = NativeExtensionParser.discoverAndParse(files, diag, minSdk)
        if (exts.isEmpty() && !diag.hasErrors) {
            stdout.println("No native extension manifests (.kbind / extensions/*.json) found.")
            return EXIT_OK
        }
        exts.forEach { e -> stdout.println("  ${e.name}@${e.version} [${e.platform.id}] -> ${e.entryClass} (${e.methods.size} method(s))") }
        diag.all.forEach { d -> if (d.severity == DiagnosticSeverity.ERROR) stderr.println(d.formatLine()) else stdout.println(d.formatLine()) }
        return if (diag.hasErrors) EXIT_ERROR else EXIT_OK
    }

    private fun cmdCapabilities(): Int {
        val files = CliProjectIo.readProjectFiles(workingDir)
        val snap = KodraCompilerPipeline.compile(files)
        val ir = snap.optimizedIr ?: snap.rawIr ?: run {
            stderr.println("Cannot analyze capabilities: project failed to parse.")
            return EXIT_ERROR
        }
        val caps = ir.requiredCapabilities
        val perms = ir.requiredPermissions
        val prohibited = PlatformCapabilityMapper.findProhibitedCreatorProgramPermissions(perms)
        val iosMeta = PlatformCapabilityMapper.iosMetadataFor(caps)
        stdout.println("Capabilities (${caps.size}): ${caps.joinToString { it.id }.ifEmpty { "(none)" }}")
        stdout.println("Android permissions (${perms.size}): ${perms.joinToString().ifEmpty { "(zero-permission)" }}")
        stdout.println("iOS frameworks: ${iosMeta.frameworks.joinToString().ifEmpty { "(none)" }}")
        if (prohibited.isNotEmpty()) {
            stderr.println("Prohibited Creator Program permissions: ${prohibited.joinToString()}")
            return EXIT_ERROR
        }
        return EXIT_OK
    }

    private fun cmdPkg(args: List<String>): Int {
        val sub = args.firstOrNull()?.lowercase() ?: "list"
        val files = CliProjectIo.readProjectFiles(workingDir)
        val diag = DiagnosticBag()
        val localProvider = LocalPackageDirectoryProvider.fromProjectFiles(files, diag)
        val existingLock = files["kodra.lock"]?.let { KodraLockfileCodec.parse(it, diag) }

        return when (sub) {
            "list", "ls" -> {
                val manifest = files["kodra.json"]?.let { KodraPackageManifestParser.parse("kodra.json", it, diag) }
                val deps = manifest?.dependencies.orEmpty()
                if (deps.isEmpty()) stdout.println("No dependencies declared.")
                deps.forEach { d ->
                    stdout.println("  ${d.name} ${d.versionConstraint} [${d.source.formatSpec()}] -> ${existingLock?.packages?.get(d.name)?.version ?: "unlocked"}")
                }
                EXIT_OK
            }
            "lock", "install" -> {
                val rawManifest = files["kodra.json"] ?: run {
                    stderr.println("No kodra.json found.")
                    return EXIT_ERROR
                }
                val manifest = KodraPackageManifestParser.parse("kodra.json", rawManifest, diag) ?: return EXIT_ERROR
                val providers = buildList {
                    add(localProvider)
                    val explicitUrl = registryUrlOverride ?: System.getenv("KODRA_REGISTRY_URL")?.takeIf { it.isNotBlank() }
                    if (explicitUrl != null || "--remote" in args) {
                        add(RemoteRegistryPackageProvider(RegistryHttpClient(explicitUrl ?: PackageSource.DEFAULT_REGISTRY_URL)))
                    }
                }
                val res = DependencyResolver.resolve(
                    rootDependencies = manifest.dependencies,
                    providers = providers,
                    diagnostics = diag,
                    targetPlatforms = manifest.platforms,
                    existingLockfile = existingLock
                )
                diag.all.forEach { d -> if (d.severity == DiagnosticSeverity.ERROR) stderr.println(d.formatLine()) else stdout.println(d.formatLine()) }
                val lock = res.lockfile
                if (!res.success || lock == null) {
                    stderr.println("Package resolution failed.")
                    return EXIT_ERROR
                }
                CliProjectIo.writeAtomic(workingDir, "kodra.lock", KodraLockfileCodec.toJson(lock))
                stdout.println("Locked ${res.resolved.size} package(s) in kodra.lock.")
                EXIT_OK
            }
            "audit" -> {
                if (existingLock == null || existingLock.packages.isEmpty()) {
                    stdout.println("No locked packages to audit.")
                    return EXIT_OK
                }
                val pkgs = existingLock.packages.values.map { r ->
                    ResolvedPackage(
                        name = r.name,
                        version = SemVer.parse(r.version) ?: SemVer(0, 0, 0),
                        source = r.source,
                        integrity = r.integrity,
                        resolvedFrom = r.resolvedFrom,
                        capabilities = emptySet(),
                        platforms = setOf(KodraPlatform.ANDROID),
                        dependencies = emptyList(),
                        deprecatedNotice = null,
                        publisherVerified = r.name.startsWith("kodra:")
                    )
                }
                PackageSecurityAuditor.audit(pkgs, diag)
                diag.all.forEach { d -> if (d.severity == DiagnosticSeverity.ERROR) stderr.println(d.formatLine()) else stdout.println(d.formatLine()) }
                if (diag.hasErrors) EXIT_ERROR else EXIT_OK
            }
            "cache" -> {
                val cache = KodraPackageCache(File(workingDir, ".kodra-cache/packages"))
                val entries = cache.listCached()
                stdout.println("Cached packages (${entries.size}):")
                entries.forEach { (n, v) -> stdout.println("  $n@$v -> ${cache.checkIntegrity(n, v).status}") }
                EXIT_OK
            }
            "add" -> {
                val spec = args.getOrNull(1) ?: run {
                    stderr.println("Usage: kodra pkg add <spec>")
                    return EXIT_USAGE
                }
                val parsed = PackageSource.parse(spec) ?: run {
                    stderr.println("Invalid or unsafe package source '$spec'.")
                    return EXIT_ERROR
                }
                stdout.println("Parsed package source: ${parsed.formatSpec()} (use 'kodra pkg lock' or 'kodra search <query>' to resolve against a registry).")
                EXIT_OK
            }
            else -> {
                stderr.println("Unknown pkg command '$sub'. Try: list, lock, audit, cache, add.")
                EXIT_USAGE
            }
        }
    }

    private fun cmdBuild(args: List<String>, jsonMode: Boolean): Int {
        val target = args.firstOrNull { !it.startsWith("-") }?.lowercase() ?: "android"
        val wantIpa = "--ipa" in args
        val files = CliProjectIo.readProjectFiles(workingDir)
        val snap = KodraCompilerPipeline.compile(files)
        if (!snap.success || snap.optimizedIr == null) {
            snap.diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }.forEach { stderr.println(it.formatLine()) }
            stderr.println("Build aborted due to ${snap.errorCount} compiler error(s).")
            return EXIT_ERROR
        }
        val ir = snap.optimizedIr!!

        return when (target) {
            "android", "apk", "aab" -> {
                val extDiag = DiagnosticBag()
                val androidExts = NativeExtensionParser.discoverAndParse(files, extDiag, ir.minSdk)
                    .filter { it.platform == KodraPlatform.ANDROID }
                if (extDiag.hasErrors) {
                    extDiag.errors.forEach { stderr.println(it.formatLine()) }
                    return EXIT_ERROR
                }
                val outRoot = File(workingDir, "build/android")
                val generated = linkedMapOf<String, String>()
                generated.putAll(snap.generatedKotlinFiles)
                val extraCaps = androidExts.flatMap { it.capabilities }.toSet()
                generated.putAll(AndroidStdLibGenerator.generate(ir, extraCaps))
                if (androidExts.isNotEmpty()) {
                    val (ep, ec) = NativeExtensionCodeGenerator.generateErrorSupportFile(ir.packageName)
                    generated[ep] = ec
                    androidExts.forEach { ext ->
                        val (bp, bc) = NativeExtensionCodeGenerator.generateBridgeFile(ir.packageName, ext)
                        generated[bp] = bc
                    }
                }
                val resMap = linkedMapOf<String, String>()
                resMap.putAll(AndroidIconAndSplashGenerator.generate(ir))
                resMap.putAll(NativeExtensionCodeGenerator.generateResourceOverrides(androidExts))
                val resDiag = DiagnosticBag()
                if (!AndroidResourceValidator.validate(resMap, resDiag)) {
                    resDiag.errors.forEach { stderr.println(it.formatLine()) }
                    return EXIT_ERROR
                }
                resMap.forEach { (k, v) -> generated["app/src/main/$k"] = v }
                generated.forEach { (rel, content) -> CliProjectIo.writeAtomic(outRoot, rel, content) }

                val hasAndroidSdk = !System.getenv("ANDROID_SDK_ROOT").isNullOrBlank() ||
                    !System.getenv("ANDROID_HOME").isNullOrBlank()
                if (jsonMode) {
                    stdout.println("""{"target":"$target","success":true,"filesGenerated":${generated.size},"androidSdkPresent":$hasAndroidSdk,"outDir":"build/android"}""")
                } else {
                    stdout.println("Generated ${generated.size} Android file(s) in build/android/.")
                    if (target == "apk" || target == "aab") {
                        if (!hasAndroidSdk) {
                            stdout.println("Note: ANDROID_SDK_ROOT/ANDROID_HOME not set; run Gradle './gradlew ${if (target == "aab") "bundleDebug" else "assembleDebug"}' where the Android SDK is installed.")
                        }
                    }
                }
                EXIT_OK
            }
            "ios" -> {
                val status = IosHostToolchainDetector.detect(osNameOverride = osNameOverride, probeXcode = probeXcode)
                if (wantIpa && !status.canCompileAndSignIpa) {
                    stderr.println(status.summary)
                    return EXIT_UNSUPPORTED_HOST
                }
                val extDiag = DiagnosticBag()
                val iosExts = NativeExtensionParser.discoverAndParse(files, extDiag, ir.minSdk)
                    .filter { it.platform == KodraPlatform.IOS }
                val iosFiles = IosSwiftUiGenerator.generateProject(ir, extensions = iosExts)
                val outRoot = File(workingDir, "build/ios")
                iosFiles.forEach { (rel, content) -> CliProjectIo.writeAtomic(outRoot, rel, content) }
                if (jsonMode) {
                    stdout.println("""{"target":"ios","success":true,"filesGenerated":${iosFiles.size},"canCompileIpa":${status.canCompileAndSignIpa},"outDir":"build/ios"}""")
                } else {
                    stdout.println("Generated ${iosFiles.size} Swift/SwiftUI file(s) in build/ios/.")
                    if (!status.canCompileAndSignIpa) stdout.println("Note: ${status.summary}")
                }
                EXIT_OK
            }
            else -> {
                stderr.println("Unknown build target '$target'. Try: android, apk, aab, ios.")
                EXIT_USAGE
            }
        }
    }

    private fun cmdDev(args: List<String>): Int {
        val once = "--once" in args
        var lastDigest = ""
        stdout.println("Kodra dev incremental checker started (note: live device hot reload is not supported).")
        do {
            val files = CliProjectIo.readProjectFiles(workingDir)
            val digest = CliProjectIo.computeTreeDigest(files)
            if (digest != lastDigest) {
                lastDigest = digest
                val snap = KodraCompilerPipeline.compile(files)
                if (snap.success) {
                    stdout.println("[dev] OK (${snap.warningCount} warning(s), ${snap.totalDurationMs}ms)")
                } else {
                    stderr.println("[dev] ${snap.errorCount} error(s):")
                    snap.diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }.forEach { stderr.println("  ${it.formatLine()}") }
                }
                if (once) return if (snap.success) EXIT_OK else EXIT_ERROR
            }
            if (!once) Thread.sleep(1000L)
        } while (!once)
        return EXIT_OK
    }

    private fun cmdClean(): Int {
        val buildDir = File(workingDir, "build")
        if (buildDir.exists()) {
            buildDir.deleteRecursively()
            stdout.println("Cleaned build/.")
        } else {
            stdout.println("Nothing to clean.")
        }
        return EXIT_OK
    }

    private fun cmdDoctor(args: List<String>, jsonMode: Boolean): Int {
        val target = args.firstOrNull()?.lowercase() ?: "all"
        val ios = IosHostToolchainDetector.detect(osNameOverride = osNameOverride, probeXcode = probeXcode)
        val hasAndroidSdk = !System.getenv("ANDROID_SDK_ROOT").isNullOrBlank() || !System.getenv("ANDROID_HOME").isNullOrBlank()
        val javaVer = System.getProperty("java.version").orEmpty()
        if (jsonMode) {
            stdout.println("""{"os":"${esc(ios.hostOs)}","java":"${esc(javaVer)}","androidSdk":$hasAndroidSdk,"iosXcode":${ios.canCompileAndSignIpa},"iosExport":true}""")
        } else {
            stdout.println("Host OS: ${ios.hostOs}")
            stdout.println("Java: $javaVer")
            if (target == "all" || target == "android") {
                stdout.println("Android SDK: ${if (hasAndroidSdk) "DETECTED" else "NOT SET (set ANDROID_SDK_ROOT)"}")
            }
            if (target == "all" || target == "ios") {
                stdout.println("iOS XcodeGen/SwiftUI export: READY")
                stdout.println("iOS native .app/.ipa signing: ${if (ios.canCompileAndSignIpa) "READY (${ios.xcodeVersion})" else "UNAVAILABLE"}")
                if (!ios.canCompileAndSignIpa) stderr.println("  ${ios.summary}")
            }
        }
        return if (target == "ios" && !ios.canCompileAndSignIpa) EXIT_UNSUPPORTED_HOST else EXIT_OK
    }

    private fun printHelp() {
        stdout.println(
            """
            Kodra CLI v1.0.0 (spec v${KodraSpec.SPEC_VERSION})
            Usage: kodra <command> [args] [--json]

            Commands:
              create <name>          Scaffold a new Kodra project
              init                   Initialize Kodra in current directory
              check                  Parse, type-check, and validate extensions
              ast | ir | optimize    Dump AST, raw IR, or optimized IR
              modules                Show module dependency graph & build order
              extensions             Validate .kbind native extension bindings
              capabilities           Show derived capabilities & permission audit
              pkg <cmd>              list | lock [--remote] | install | audit | cache | add
              search <query>         Search packages on the configured Kodra registry
              publish [--dry-run]    Validate, pack .kpkg, and publish to registry (KODRA_TOKEN)
              test                   Run project unit tests (tests/*.kod or *_test.kod)
              report                 Generate build, profiling & capability report
              sourcemap [--lookup f:l] Export or query Kodra <-> Kotlin source maps
              build <target>         android | apk | aab | ios [--ipa]
              dev [--once]           Incremental file-watching check loop
              clean                  Remove build/ directory
              doctor [ios|android]   Check local host toolchains
              version | help         Show version or help
            """.trimIndent()
        )
    }

    private fun resolveRegistryClient(): RegistryHttpClient {
        val url = registryUrlOverride
            ?: System.getenv("KODRA_REGISTRY_URL")?.takeIf { it.isNotBlank() }
            ?: PackageSource.DEFAULT_REGISTRY_URL
        return RegistryHttpClient(url)
    }

    private fun cmdSearch(args: List<String>, jsonMode: Boolean): Int {
        val query = args.filterNot { it.startsWith("-") }.joinToString(" ")
        val client = resolveRegistryClient()
        val hits = client.search(query = query)
        if (jsonMode) {
            val items = hits.joinToString(",", "[", "]") { h ->
                """{"name":"${esc(h.name)}","latestVersion":"${esc(h.latestVersion)}","publisher":"${esc(h.publisher)}","downloads":${h.downloads}}"""
            }
            stdout.println("""{"registry":"${esc(client.baseUrl)}","packages":$items}""")
        } else {
            if (hits.isEmpty()) {
                stdout.println("No packages found on ${client.baseUrl}.")
            } else {
                hits.forEach { h ->
                    val verBadge = if (h.publisherVerified) " [verified]" else ""
                    stdout.println("  ${h.name}@${h.latestVersion}$verBadge — ${h.description} (${h.downloads} downloads)")
                }
            }
        }
        return EXIT_OK
    }

    private fun cmdPublish(args: List<String>, jsonMode: Boolean): Int {
        val dryRun = "--dry-run" in args
        val catIdx = args.indexOf("--category")
        val category = if (catIdx >= 0 && catIdx + 1 < args.size) args[catIdx + 1].trim().lowercase() else "other"

        val files = CliProjectIo.readProjectFiles(workingDir)
        val manifestJson = files["kodra.json"] ?: run {
            stderr.println("No kodra.json found in current directory.")
            return EXIT_ERROR
        }
        val diag = DiagnosticBag()
        val manifest = KodraPackageManifestParser.parse("kodra.json", manifestJson, diag) ?: return EXIT_ERROR
        if (diag.hasErrors) {
            diag.errors.forEach { stderr.println(it.formatLine()) }
            return EXIT_ERROR
        }

        val archiveBytes = packProjectZip(files)
        val sha256 = PackageSecurityAuditor.sha256Hex(archiveBytes)
        if (dryRun) {
            if (jsonMode) {
                stdout.println("""{"dryRun":true,"name":"${esc(manifest.name)}","version":"${esc(manifest.version.toString())}","sizeBytes":${archiveBytes.size},"integritySha256":"$sha256"}""")
            } else {
                stdout.println("Dry-run valid: ${manifest.name}@${manifest.version} (${archiveBytes.size} bytes, sha256-$sha256).")
            }
            return EXIT_OK
        }

        val token = authTokenOverride ?: System.getenv("KODRA_TOKEN").orEmpty()
        if (token.isBlank()) {
            stderr.println("Missing publishing token. Set KODRA_TOKEN environment variable before publishing.")
            return EXIT_ERROR
        }

        val readme = files["README.md"] ?: files["readme.md"].orEmpty()
        val client = resolveRegistryClient()
        val resp = client.publish(
            RegistryPublishRequest(
                manifestJson = manifestJson,
                readmeMarkdown = readme,
                category = category,
                archiveBytes = archiveBytes
            ),
            bearerToken = token
        )
        if (resp.statusCode !in 200..299) {
            stderr.println("Publish failed (HTTP ${resp.statusCode}): ${resp.bodyText}")
            return EXIT_ERROR
        }
        if (jsonMode) stdout.println(resp.bodyText)
        else stdout.println("Published ${manifest.name}@${manifest.version} to ${client.baseUrl} (sha256-$sha256).")
        return EXIT_OK
    }

    private fun packProjectZip(files: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            files.entries.sortedBy { it.key }.forEach { (rel, content) ->
                val norm = rel.replace('\\', '/')
                if (norm.startsWith("build/") || norm.startsWith(".kodra-cache/") || norm.startsWith(".git/")) return@forEach
                if (norm.contains("..") || norm.startsWith("/")) return@forEach
                zos.putNextEntry(ZipEntry(norm))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun cmdTest(jsonMode: Boolean): Int {
        val files = CliProjectIo.readProjectFiles(workingDir)
        val result = KodraTestRunner.runProjectTests(files)
        if (jsonMode) {
            stdout.println(result.toJson())
        } else {
            val text = result.formatText()
            if (result.success) stdout.println(text) else stderr.println(text)
        }
        return if (result.success) EXIT_OK else EXIT_ERROR
    }

    private fun cmdReport(jsonMode: Boolean): Int {
        val files = CliProjectIo.readProjectFiles(workingDir)
        val snap = KodraCompilerPipeline.compile(files)
        val sm = KodraSourceMapBuilder.build(files, snap)
        val report = KodraBuildReport.fromSnapshot(snap, sm)
        if (jsonMode) stdout.println(report.toJson()) else stdout.println(report.formatText())
        return if (report.success) EXIT_OK else EXIT_ERROR
    }

    private fun cmdSourceMap(args: List<String>, jsonMode: Boolean): Int {
        val files = CliProjectIo.readProjectFiles(workingDir)
        val snap = KodraCompilerPipeline.compile(files)
        val sm = KodraSourceMapBuilder.build(files, snap)
        val lookupIdx = args.indexOf("--lookup")
        if (lookupIdx >= 0 && lookupIdx + 1 < args.size) {
            val ref = args[lookupIdx + 1]
            val colon = ref.lastIndexOf(':')
            if (colon <= 0) {
                stderr.println("Usage: kodra sourcemap --lookup <file:line>")
                return EXIT_USAGE
            }
            val file = ref.substring(0, colon)
            val line = ref.substring(colon + 1).toIntOrNull() ?: return EXIT_USAGE
            val hit = sm.lookupGeneratedLine(file, line)
            if (hit == null) {
                stderr.println("No mapping found for $file:$line.")
                return EXIT_ERROR
            }
            if (jsonMode) {
                stdout.println("""{"generatedFile":"${esc(hit.generatedFile)}","generatedLine":${hit.generatedLine},"sourceFile":"${esc(hit.sourceFile)}","sourceLine":${hit.sourceLine},"sourceColumn":${hit.sourceColumn},"symbol":"${esc(hit.symbol)}"}""")
            } else {
                stdout.println("${hit.generatedFile}:${hit.generatedLine} -> ${hit.sourceFile}:${hit.sourceLine}:${hit.sourceColumn} (${hit.symbol})")
            }
            return EXIT_OK
        }
        val json = sm.toJson()
        if (jsonMode) {
            stdout.println(json)
        } else {
            CliProjectIo.writeAtomic(workingDir, "build/sourcemap.json", json)
            stdout.println("Wrote ${sm.entries.size} source mapping(s) to build/sourcemap.json.")
        }
        return EXIT_OK
    }

    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
}
