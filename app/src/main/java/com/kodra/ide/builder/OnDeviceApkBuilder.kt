package com.kodra.ide.builder

import android.content.Context
import android.os.Build
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.android.tools.r8.CompilationMode
import com.android.tools.r8.D8
import com.android.tools.r8.D8Command
import com.android.tools.r8.OutputMode
import com.android.tools.r8.R8
import com.android.tools.r8.R8Command
import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.core.NativeExtensionCodeGenerator
import com.kodra.ide.core.NativeExtensionManifest
import com.kodra.ide.core.NativeExtensionParser
import com.kodra.ide.core.NativeExtensionValidator
import com.kodra.ide.project.ProjectFileManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.eclipse.jdt.core.compiler.batch.BatchCompiler
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Date
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class ToolchainStatus(
    val abi: String,
    val aapt2Path: String,
    val aapt2Available: Boolean,
    val androidJarReady: Boolean,
    val ecjAvailable: Boolean,
    val d8R8Available: Boolean,
    val apkSignerAvailable: Boolean
)

data class ReleaseSigningConfig(
    val keystorePath: String,
    val storePassword: String,
    val keyAlias: String,
    val keyPassword: String
)

/**
 * Pure-Kotlin validator for release APK signing credentials.
 * Never logs or echoes secret values in error messages.
 */
object ReleaseSigningValidator {
    fun resolveFromEnv(
        env: Map<String, String> = System.getenv(),
        aliasOverride: String = ""
    ): Result<ReleaseSigningConfig> {
        val ksPath = env["KODRA_RELEASE_KEYSTORE"].orEmpty().trim()
        val storePass = env["KODRA_RELEASE_STORE_PASSWORD"].orEmpty()
        val alias = aliasOverride.trim().ifBlank { env["KODRA_RELEASE_KEY_ALIAS"].orEmpty().trim() }
        val keyPass = env["KODRA_RELEASE_KEY_PASSWORD"].orEmpty()

        val missing = buildList {
            if (ksPath.isBlank()) add("KODRA_RELEASE_KEYSTORE")
            if (storePass.isEmpty()) add("KODRA_RELEASE_STORE_PASSWORD")
            if (alias.isBlank()) add("KODRA_RELEASE_KEY_ALIAS")
            if (keyPass.isEmpty()) add("KODRA_RELEASE_KEY_PASSWORD")
        }
        if (missing.isNotEmpty()) {
            return Result.failure(
                IllegalStateException(
                    "Release signing requires configured credentials (${missing.joinToString()}). " +
                        "Refusing to sign a RELEASE build with the hardcoded debug keystore."
                )
            )
        }
        val ksFile = File(ksPath)
        if (!ksFile.exists() || !ksFile.isFile) {
            return Result.failure(
                IllegalStateException("Release keystore file not found at configured KODRA_RELEASE_KEYSTORE path.")
            )
        }
        return Result.success(ReleaseSigningConfig(ksPath, storePass, alias, keyPass))
    }
}

/**
 * CodeAssist-inspired real on-device Android APK builder:
 *   Kodra JSON -> Parser -> AST -> Semantic/TypeCheck -> IR -> Optimizer
 *   -> Native Java Runtime Generation -> aapt2 compile/link -> ECJ javac
 *   -> D8 (Debug) / R8 (Release) -> 4-byte Aligned Package -> apksig v1/v2/v3 Sign -> ApkVerifier
 */
class OnDeviceApkBuildProvider(
    private val context: Context,
    private val fileManager: ProjectFileManager
) : BuildProvider {

    override val name: String = "On-Device Toolchain (aapt2 + ECJ + D8/R8 + apksig)"

    private val toolchainDir: File by lazy {
        File(context.filesDir, "kodra_toolchain").apply { mkdirs() }
    }

    private val signingDir: File by lazy {
        File(context.filesDir, "kodra_signing").apply { mkdirs() }
    }

    fun inspectToolchain(): ToolchainStatus {
        val aapt2 = File(context.applicationInfo.nativeLibraryDir, "libaapt2.so")
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val androidJarBundled = runCatching {
            context.assets.open("android.jar").use { it.available() > 0 }
        }.getOrDefault(false)
        return ToolchainStatus(
            abi = abi,
            aapt2Path = aapt2.absolutePath,
            aapt2Available = aapt2.exists(),
            androidJarReady = File(toolchainDir, "android.jar").exists() || androidJarBundled,
            ecjAvailable = runCatching { Class.forName("org.eclipse.jdt.core.compiler.batch.BatchCompiler") }.isSuccess,
            d8R8Available = runCatching { Class.forName("com.android.tools.r8.D8") }.isSuccess,
            apkSignerAvailable = runCatching { Class.forName("com.android.apksig.ApkSigner") }.isSuccess
        )
    }

    private fun ensureAndroidJar(): File {
        val dest = File(toolchainDir, "android.jar")
        if (dest.exists() && dest.length() > 100_000L) return dest
        context.assets.open("android.jar").use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        }
        return dest
    }

    private fun resolveAapt2Binary(): File {
        val libFile = File(context.applicationInfo.nativeLibraryDir, "libaapt2.so")
        if (libFile.exists()) {
            libFile.setExecutable(true, false)
            return libFile
        }
        error("libaapt2.so not found in nativeLibraryDir (${context.applicationInfo.nativeLibraryDir}) for ABI ${Build.SUPPORTED_ABIS.joinToString()}")
    }

    override suspend fun execute(
        request: BuildRequest,
        onProgress: (BuildProgress) -> Unit
    ): BuildResult = withContext(Dispatchers.IO) {
        val logs = mutableListOf<String>()
        val started = System.currentTimeMillis()
        val total = 9
        val workDir = File(context.cacheDir, "kodra_build_${System.currentTimeMillis()}").apply { mkdirs() }

        fun emit(step: Int, stage: String, msg: String) {
            logs.add("[$step/$total][$stage] $msg")
            onProgress(BuildProgress(step, total, stage, msg))
        }

        try {
            // 1. Compile Kodra IR
            currentCoroutineContext().ensureActive()
            emit(1, "Kodra Compile", "Compiling ${request.files.size} Kodra source file(s)…")
            val snapshot = KodraCompilerPipeline.compile(request.files, optimize = request.optimize)
            snapshot.timings.forEach { logs.add("  -> ${it.stage.label}: ${it.durationMs}ms (${it.detail})") }

            if (!snapshot.success || snapshot.optimizedIr == null) {
                emit(2, "Diagnostics", "Failed with ${snapshot.errorCount} compiler error(s).")
                snapshot.diagnostics.forEach { logs.add("  ${it.formatLine()}") }
                return@withContext BuildResult(
                    succeeded = false,
                    cancelled = false,
                    status = "FAILED",
                    providerName = name,
                    durationMs = System.currentTimeMillis() - started,
                    outputPath = null,
                    outputSha256 = null,
                    outputKind = "NONE",
                    snapshot = snapshot,
                    logs = logs,
                    diagnostics = snapshot.diagnostics,
                    summary = "Failed with ${snapshot.errorCount} Kodra compiler error(s)."
                )
            }
            val ir = snapshot.optimizedIr ?: return@withContext BuildResult(
                succeeded = false,
                cancelled = false,
                status = "FAILED",
                providerName = name,
                durationMs = System.currentTimeMillis() - started,
                outputPath = null,
                outputSha256 = null,
                outputKind = "NONE",
                snapshot = snapshot,
                logs = logs,
                diagnostics = snapshot.diagnostics,
                summary = "Missing compiled IR output."
            )

            // 2. Prepare toolchain binaries & android.jar
            currentCoroutineContext().ensureActive()
            emit(2, "Toolchain", "Preparing native libaapt2.so (${Build.SUPPORTED_ABIS.firstOrNull()}) & android.jar…")
            val aapt2 = resolveAapt2Binary()
            val androidJar = ensureAndroidJar()
            logs.add("  aapt2: ${aapt2.absolutePath} (exec=${aapt2.canExecute()})")
            logs.add("  android.jar: ${androidJar.length() / 1024} KB")

            // 3. Generate Android project files (Manifest, res, assets/kodra_app.json, MainActivity.java)
            currentCoroutineContext().ensureActive()
            emit(3, "Generate", "Generating Manifest, resources, compiled IR payload & native runtime…")
            val resRootDir = File(workDir, "res").apply { mkdirs() }
            val resDir = File(resRootDir, "values").apply { mkdirs() }
            val assetsDir = File(workDir, "assets").apply { mkdirs() }
            val genDir = File(workDir, "gen").apply { mkdirs() }
            val srcPkgDir = File(workDir, "src/${ir.packageName.replace('.', '/')}").apply { mkdirs() }
            val classesDir = File(workDir, "classes").apply { mkdirs() }
            val dexDir = File(workDir, "dex").apply { mkdirs() }

            val irJson = IrJsonSerializer.toJson(ir)
            val generatedRes = linkedMapOf<String, String>()
            generatedRes["res/values/strings.xml"] = "<resources><string name=\"app_name\">${escapeXml(ir.name)}</string></resources>"
            generatedRes["res/values/colors.xml"] = """
                <resources>
                    <color name="kodra_primary">${ir.primaryColor}</color>
                    <color name="kodra_secondary">${ir.secondaryColor}</color>
                    <color name="kodra_splash_bg">${ir.backgroundColor}</color>
                </resources>
            """.trimIndent()
            generatedRes["res/values/styles.xml"] = """
                <resources>
                    <style name="KodraTheme" parent="@android:style/Theme.DeviceDefault.NoActionBar">
                        <item name="android:windowBackground">@color/kodra_splash_bg</item>
                        <item name="android:statusBarColor">@color/kodra_splash_bg</item>
                    </style>
                </resources>
            """.trimIndent()
            generatedRes.putAll(AndroidIconAndSplashGenerator.generate(ir))

            val extDiag = DiagnosticBag()
            val androidExtensions = NativeExtensionParser.discoverAndParse(request.files, extDiag, ir.minSdk)
                .filter { it.platform == KodraPlatform.ANDROID }
            if (extDiag.hasErrors) {
                extDiag.all.forEach { logs.add("  ${it.formatLine()}") }
                error("Native extension validation failed with ${extDiag.errors.size} error(s).")
            }
            if (androidExtensions.isNotEmpty()) {
                generatedRes.putAll(NativeExtensionCodeGenerator.generateResourceOverrides(androidExtensions))
                logs.add("  [Extensions] Validated ${androidExtensions.size} Android native binding(s).")
            }
            val resDiag = DiagnosticBag()
            if (!AndroidResourceValidator.validate(generatedRes, resDiag)) {
                resDiag.all.forEach { logs.add("  ${it.formatLine()}") }
                error("Android resource validation failed with ${resDiag.errors.size} error(s).")
            }

            val safeName = request.projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_").lowercase().ifBlank { "kodra_app" }
            val signedApk = File(fileManager.exportsRoot, "${safeName}_${request.buildType.name.lowercase()}.apk")
            val projectCacheDir = File(context.cacheDir, "kodra_build_cache/${safeName}_${request.buildType.name.lowercase()}").apply { mkdirs() }
            val cacheIndexFile = File(projectCacheDir, AndroidBuildCache.INDEX_FILE_NAME)
            val cacheFingerprint = AndroidBuildCache.computeFingerprint(
                ir = ir,
                buildMode = request.buildType.name,
                targetSdk = 35,
                irJson = irJson,
                resources = generatedRes
            )
            val cachedState = cacheIndexFile.takeIf { it.exists() }?.let {
                runCatching { AndroidBuildCache.deserialize(it.readText(Charsets.UTF_8)) }.getOrNull()
            }
            val actualExistingSha = if (cachedState != null && signedApk.exists() && cachedState.outputPath == signedApk.absolutePath) {
                runCatching { sha256Hex(signedApk) }.getOrNull()
            } else {
                null
            }
            if (AndroidBuildCache.canReuse(cacheFingerprint, cachedState, actualExistingSha)) {
                logs.add("  [Cache] Hit! Fingerprint ${cacheFingerprint.take(12)}… matches verified ${signedApk.name}.")
                emit(9, "Cache Hit", "Reused verified ${signedApk.name} (${signedApk.length() / 1024} KB) — skipped aapt2/ECJ/D8/apksig.")
                return@withContext BuildResult(
                    succeeded = true,
                    cancelled = false,
                    status = "SUCCESS",
                    providerName = name,
                    durationMs = System.currentTimeMillis() - started,
                    outputPath = signedApk.absolutePath,
                    outputSha256 = actualExistingSha,
                    outputKind = "ON_DEVICE_APK",
                    snapshot = snapshot,
                    logs = logs,
                    diagnostics = snapshot.diagnostics,
                    summary = "Cache hit: reused ${signedApk.name} (${signedApk.length() / 1024} KB)."
                )
            }

            val manifestFile = File(workDir, "AndroidManifest.xml").apply {
                writeText(buildManifestXml(ir, androidExtensions), Charsets.UTF_8)
            }
            generatedRes.forEach { (resPath, xml) ->
                val outFile = File(workDir, resPath)
                outFile.parentFile?.mkdirs()
                outFile.writeText(xml, Charsets.UTF_8)
            }
            File(assetsDir, "kodra_app.json").writeText(irJson, Charsets.UTF_8)
            val mainActivityFile = File(srcPkgDir, "MainActivity.java").apply {
                writeText(generateStandaloneNativeActivityJava(ir), Charsets.UTF_8)
            }

            // 4. aapt2 compile
            currentCoroutineContext().ensureActive()
            val compiledResZip = File(workDir, "res.zip")
            emit(4, "aapt2 compile", "Compiling Android resources into flat archive…")
            runCommand(
                listOf(aapt2.absolutePath, "compile", "--dir", File(workDir, "res").absolutePath, "-o", compiledResZip.absolutePath),
                workDir,
                logs
            )

            // 5. aapt2 link
            currentCoroutineContext().ensureActive()
            val resourcesAp = File(workDir, "resources.ap_")
            emit(5, "aapt2 link", "Linking Manifest, resources, assets & generating R.java…")
            runCommand(
                listOf(
                    aapt2.absolutePath, "link",
                    "-I", androidJar.absolutePath,
                    "--manifest", manifestFile.absolutePath,
                    "-A", assetsDir.absolutePath,
                    "-o", resourcesAp.absolutePath,
                    "--java", genDir.absolutePath,
                    compiledResZip.absolutePath,
                    "--min-sdk-version", ir.minSdk.coerceAtLeast(24).toString(),
                    "--target-sdk-version", "35",
                    "--auto-add-overlay"
                ),
                workDir,
                logs
            )

            // 6. Compile Java sources with ECJ
            currentCoroutineContext().ensureActive()
            emit(6, "ECJ Compile", "Compiling R.java & MainActivity.java into JVM bytecode…")
            val rJavaFile = genDir.walkTopDown().firstOrNull { it.name == "R.java" }
            val javaFiles = buildList {
                add(mainActivityFile.absolutePath)
                rJavaFile?.let { add(it.absolutePath) }
            }
            val outBuf = StringWriter()
            val errBuf = StringWriter()
            val ecjArgs = mutableListOf(
                "-1.8",
                "-proc:none",
                "-nowarn",
                "-bootclasspath", androidJar.absolutePath,
                "-d", classesDir.absolutePath,
                "-encoding", "UTF-8"
            ).apply { addAll(javaFiles) }.toTypedArray()

            val ecjOk = BatchCompiler.compile(ecjArgs, PrintWriter(outBuf), PrintWriter(errBuf), null)
            if (outBuf.toString().isNotBlank()) logs.add("  [ECJ] ${outBuf.toString().trim()}")
            if (errBuf.toString().isNotBlank()) logs.add("  [ECJ] ${errBuf.toString().trim()}")
            if (!ecjOk) {
                error("ECJ compilation failed:\n${errBuf.toString().trim()}")
            }
            val classFiles = classesDir.walkTopDown().filter { it.isFile && it.extension == "class" }.map { it.toPath() }.toList()
            logs.add("  Compiled ${classFiles.size} .class file(s).")

            // 7. Dex with D8 (Debug) or R8 (Release)
            currentCoroutineContext().ensureActive()
            val isRelease = request.buildType == BuildType.RELEASE
            emit(7, if (isRelease) "R8 Shrink" else "D8 Dex", "Converting bytecode to Dalvik Executable (classes.dex)…")
            if (isRelease) {
                val proguardRules = File(workDir, "proguard.pro").apply {
                    writeText(
                        """
                        -keep public class ${ir.packageName}.MainActivity { *; }
                        -keep class ${ir.packageName}.R { *; }
                        -keep class ${ir.packageName}.R$* { *; }
                        -dontwarn **
                        -dontoptimize
                        """.trimIndent(),
                        Charsets.UTF_8
                    )
                }
                val r8Cmd = R8Command.builder()
                    .addProgramFiles(classFiles)
                    .addLibraryFiles(androidJar.toPath())
                    .addProguardConfigurationFiles(proguardRules.toPath())
                    .setMode(CompilationMode.RELEASE)
                    .setMinApiLevel(ir.minSdk.coerceAtLeast(24))
                    .setOutput(dexDir.toPath(), OutputMode.DexIndexed)
                    .build()
                R8.run(r8Cmd)
            } else {
                val d8Cmd = D8Command.builder()
                    .addProgramFiles(classFiles)
                    .addLibraryFiles(androidJar.toPath())
                    .setMode(CompilationMode.DEBUG)
                    .setMinApiLevel(ir.minSdk.coerceAtLeast(24))
                    .setOutput(dexDir.toPath(), OutputMode.DexIndexed)
                    .build()
                D8.run(d8Cmd)
            }
            val dexFiles = dexDir.listFiles()?.filter { it.name.endsWith(".dex") }.orEmpty()
            if (dexFiles.isEmpty()) error("D8/R8 produced no classes.dex output.")
            logs.add("  Dex output: ${dexFiles.joinToString { "${it.name} (${it.length() / 1024} KB)" }}")

            // 8. Package unsigned APK
            currentCoroutineContext().ensureActive()
            emit(8, "Package APK", "Merging resources.ap_ & ${dexFiles.size} DEX file(s) into unsigned APK…")
            val unsignedApk = File(workDir, "unsigned.apk")
            packageApk(resourcesAp, dexFiles, unsignedApk)

            // 9. Sign APK with apksig (v1 + v2 + v3) and verify!
            currentCoroutineContext().ensureActive()
            emit(9, "apksig Sign", "Signing APK with v1/v2/v3 signature scheme & verifying…")
            val (signerAlias, privateKey, certChain) = if (request.buildType == BuildType.RELEASE) {
                val cfg = ReleaseSigningValidator.resolveFromEnv(
                    aliasOverride = request.releaseKeystoreAlias
                ).getOrElse { err -> error(err.message ?: "Release signing configuration is incomplete.") }
                val (pk, chain) = loadReleaseKey(cfg)
                Triple(cfg.keyAlias, pk, chain)
            } else {
                val (pk, chain) = loadOrGenerateDebugKey()
                Triple("kodra_debug", pk, chain)
            }
            val signerConfig = ApkSigner.SignerConfig.Builder(signerAlias, privateKey, certChain).build()
            ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(unsignedApk)
                .setOutputApk(signedApk)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .setMinSdkVersion(ir.minSdk.coerceAtLeast(24))
                .build()
                .sign()

            val verifyResult = ApkVerifier.Builder(signedApk).build().verify()
            if (!verifyResult.isVerified) {
                error("APK signature verification failed: ${verifyResult.errors}")
            }
            val sha256 = sha256Hex(signedApk)
            runCatching {
                cacheIndexFile.writeText(
                    AndroidBuildCache.serialize(
                        AndroidBuildCacheState(
                            fingerprint = cacheFingerprint,
                            outputPath = signedApk.absolutePath,
                            outputSha256 = sha256,
                            outputSizeBytes = signedApk.length(),
                            builtAtMs = System.currentTimeMillis()
                        )
                    ),
                    Charsets.UTF_8
                )
            }
            logs.add("  Verified: v1=${verifyResult.isVerifiedUsingV1Scheme}, v2=${verifyResult.isVerifiedUsingV2Scheme}, v3=${verifyResult.isVerifiedUsingV3Scheme}")
            logs.add("  APK Output: ${signedApk.absolutePath} (${signedApk.length() / 1024} KB)")
            logs.add("  SHA-256: $sha256")

            BuildResult(
                succeeded = true,
                cancelled = false,
                status = "SUCCESS",
                providerName = name,
                durationMs = System.currentTimeMillis() - started,
                outputPath = signedApk.absolutePath,
                outputSha256 = sha256,
                outputKind = "ON_DEVICE_APK",
                snapshot = snapshot,
                logs = logs,
                diagnostics = snapshot.diagnostics,
                summary = "Built & signed ${signedApk.name} (${signedApk.length() / 1024} KB) — ready to install!"
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            logs.add("[ERROR] ${e.message ?: e::class.java.simpleName}")
            BuildResult(
                succeeded = false,
                cancelled = false,
                status = "FAILED",
                providerName = name,
                durationMs = System.currentTimeMillis() - started,
                outputPath = null,
                outputSha256 = null,
                outputKind = "NONE",
                snapshot = null,
                logs = logs,
                diagnostics = emptyList(),
                summary = "APK build failed: ${e.message?.lineSequence()?.firstOrNull() ?: e::class.java.simpleName}"
            )
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    private fun runCommand(cmd: List<String>, workDir: File, logs: MutableList<String>) {
        logs.add("  $ ${cmd.joinToString(" ")}")
        val pb = ProcessBuilder(cmd).directory(workDir).redirectErrorStream(true)
        val proc = pb.start()
        val output = proc.inputStream.bufferedReader().readText()
        val exitCode = proc.waitFor()
        if (output.isNotBlank()) {
            output.lines().take(20).forEach { if (it.isNotBlank()) logs.add("    $it") }
        }
        if (exitCode != 0) {
            error("Command failed (exit $exitCode): ${cmd.firstOrNull()} — ${output.take(400)}")
        }
    }

    private class CountingOutputStream(private val delegate: java.io.OutputStream) : java.io.OutputStream() {
        var count: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            count += len
        }

        override fun flush() = delegate.flush()
        override fun close() = delegate.close()
    }

    private fun packageApk(resourcesAp: File, dexFiles: List<File>, outputApk: File) {
        ZipFile(resourcesAp).use { resZip ->
            val counting = CountingOutputStream(FileOutputStream(outputApk))
            ZipOutputStream(counting).use { zos ->
                val entries = resZip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val data = resZip.getInputStream(entry).use { it.readBytes() }
                    val nameBytes = entry.name.toByteArray(Charsets.UTF_8)
                    val newEntry = ZipEntry(entry.name)
                    if (entry.name == "resources.arsc" || entry.method == ZipEntry.STORED) {
                        newEntry.method = ZipEntry.STORED
                        newEntry.size = data.size.toLong()
                        newEntry.compressedSize = data.size.toLong()
                        newEntry.crc = CRC32().apply { update(data) }.value
                        // Align STORED entry payload (especially resources.arsc) to 4-byte boundary for Android 11+
                        val dataOffset = counting.count + 30L + nameBytes.size
                        val rem = ((dataOffset % 4L) + 4L) % 4L
                        if (rem != 0L) {
                            val pad = (4L - rem).toInt()
                            newEntry.extra = ByteArray(pad)
                        }
                    }
                    zos.putNextEntry(newEntry)
                    zos.write(data)
                    zos.closeEntry()
                }
                dexFiles.forEach { dex ->
                    val data = dex.readBytes()
                    zos.putNextEntry(ZipEntry(dex.name))
                    zos.write(data)
                    zos.closeEntry()
                }
            }
        }
    }

    private fun loadOrGenerateDebugKey(): Pair<PrivateKey, List<X509Certificate>> {
        val ksFile = File(signingDir, "kodra_debug.p12")
        val password = "android".toCharArray()
        val alias = "kodra_debug"
        val ks = KeyStore.getInstance("PKCS12")

        if (ksFile.exists()) {
            runCatching {
                ksFile.inputStream().use { ks.load(it, password) }
                val key = ks.getKey(alias, password) as PrivateKey
                val cert = ks.getCertificate(alias) as X509Certificate
                return key to listOf(cert)
            }
        }

        val bcProvider = BouncyCastleProvider()
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val kp = kpg.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 86_400_000L)
        val notAfter = Date(now + 30L * 365L * 86_400_000L)
        val subject = X500Name("CN=Kodra IDE Debug, O=Kodra, C=US")
        val serial = BigInteger.valueOf(now)
        val certHolder = JcaX509v3CertificateBuilder(subject, serial, notBefore, notAfter, subject, kp.public)
            .build(JcaContentSignerBuilder("SHA256withRSA").setProvider(bcProvider).build(kp.private))
        val cert = JcaX509CertificateConverter().setProvider(bcProvider).getCertificate(certHolder)

        ks.load(null, password)
        ks.setKeyEntry(alias, kp.private, password, arrayOf(cert))
        FileOutputStream(ksFile).use { ks.store(it, password) }
        return kp.private to listOf(cert)
    }

    private fun loadReleaseKey(cfg: ReleaseSigningConfig): Pair<PrivateKey, List<X509Certificate>> {
        val ksFile = File(cfg.keystorePath)
        val ks = KeyStore.getInstance(
            if (ksFile.extension.equals("p12", ignoreCase = true) || ksFile.extension.equals("pfx", ignoreCase = true)) "PKCS12" else KeyStore.getDefaultType()
        )
        val storeChars = cfg.storePassword.toCharArray()
        val keyChars = cfg.keyPassword.toCharArray()
        ksFile.inputStream().use { ks.load(it, storeChars) }
        val key = ks.getKey(cfg.keyAlias, keyChars) as? PrivateKey
            ?: error("Key alias '${cfg.keyAlias}' not found or not a private key in configured release keystore.")
        val rawChain = ks.getCertificateChain(cfg.keyAlias)
            ?: arrayOf(ks.getCertificate(cfg.keyAlias) ?: error("Certificate missing for alias '${cfg.keyAlias}'."))
        val certs = rawChain.map { it as X509Certificate }
        return key to certs
    }

    private fun buildManifestXml(
        ir: IrApp,
        extensions: List<NativeExtensionManifest> = emptyList()
    ): String {
        val mergedPermissions = (ir.requiredPermissions + NativeExtensionValidator.collectAndroidPermissions(extensions))
            .distinct()
            .sorted()
        val permsXml = mergedPermissions.joinToString("\n") { perm ->
            "    <uses-permission android:name=\"$perm\" />"
        }
        val permsBlock = if (permsXml.isNotEmpty()) "$permsXml\n" else ""
        val queriesPkgs = extensions.flatMap { it.androidManifest.queriesPackages }.distinct().sorted()
        val queriesBlock = if (queriesPkgs.isNotEmpty()) {
            buildString {
                appendLine("    <queries>")
                queriesPkgs.forEach { p -> appendLine("        <package android:name=\"${escapeXml(p)}\" />") }
                appendLine("    </queries>")
            }
        } else ""
        val metaDataBlock = extensions
            .flatMap { it.androidManifest.metaData }
            .distinctBy { it.name }
            .joinToString("\n") { m ->
                "        <meta-data android:name=\"${escapeXml(m.name)}\" android:value=\"${escapeXml(m.value)}\" />"
            }
            .let { if (it.isNotEmpty()) "\n$it" else "" }
        val componentBlock = extensions
            .flatMap { it.androidManifest.components }
            .joinToString("\n") { c ->
                val permAttr = c.permission?.let { " android:permission=\"${escapeXml(it)}\"" }.orEmpty()
                "        <${c.kind} android:name=\"${escapeXml(c.className)}\" android:exported=\"${c.exported}\"$permAttr />"
            }
            .let { if (it.isNotEmpty()) "\n$it" else "" }
        return """
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="${ir.packageName}"
    android:versionCode="${ir.versionCode}"
    android:versionName="${ir.versionName}">
    <uses-sdk android:minSdkVersion="${ir.minSdk.coerceAtLeast(24)}" android:targetSdkVersion="35" />
${permsBlock}${queriesBlock}    <application
        android:icon="@mipmap/ic_launcher"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:label="@string/app_name"
        android:allowBackup="true"
        android:supportsRtl="true"
        android:theme="@style/KodraTheme">$metaDataBlock$componentBlock
        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
""".trimIndent()
    }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun sha256Hex(file: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { inp ->
            val buf = ByteArray(8192)
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun generateStandaloneNativeActivityJava(ir: IrApp): String = """
package ${ir.packageName};

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {
    private static final String TAG = "KodraApp";
    private static final int REQ_PICK_MEDIA = 4102;
    private String pendingPickTargetVar = null;
    private JSONArray pendingPickOnSuccess = null;
    private JSONObject appJson;
    private Map<String, Object> state = new HashMap<String, Object>();
    private List<String> backStack = new ArrayList<String>();
    private String currentScreenId;
    private int primaryColor = Color.parseColor("#22D3EE");
    private int bgColor = Color.parseColor("#0B0F14");
    private int surfaceColor = Color.parseColor("#151C26");
    private int textColor = Color.parseColor("#E6EDF3");
    private LinearLayout rootContainer;

    private static class RunOutcome {
        static final int NONE = 0, RETURN = 1, BREAK = 2, CONTINUE = 3;
        final int flow;
        final Object value;
        RunOutcome(int flow, Object value) {
            this.flow = flow;
            this.value = value;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rootContainer = new LinearLayout(this);
        rootContainer.setOrientation(LinearLayout.VERTICAL);
        setContentView(rootContainer);
        try {
            InputStream is = getAssets().open("kodra_app.json");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            is.close();
            appJson = new JSONObject(bos.toString("UTF-8"));
            primaryColor = parseColor(appJson.optString("primaryColor"), primaryColor);
            bgColor = parseColor(appJson.optString("backgroundColor"), bgColor);
            surfaceColor = parseColor(appJson.optString("surfaceColor"), surfaceColor);
            boolean dark = appJson.optBoolean("darkMode", true);
            textColor = dark ? Color.parseColor("#E6EDF3") : Color.parseColor("#111827");
            rootContainer.setBackgroundColor(bgColor);
            getWindow().setStatusBarColor(surfaceColor);
            getWindow().setNavigationBarColor(bgColor);
            initState();
            currentScreenId = appJson.optString("startScreen", "home");
            runInstructions(appJson.optJSONArray("onAppStart"), new HashMap<String, Object>());
            renderCurrentScreen();
        } catch (Exception e) {
            TextView err = new TextView(this);
            err.setText("Kodra runtime error: " + e.getMessage());
            err.setTextColor(Color.RED);
            err.setPadding(dp(16), dp(48), dp(16), dp(16));
            rootContainer.addView(err);
        }
    }

    private void initState() {
        state.clear();
        JSONArray arr = appJson.optJSONArray("state");
        if (arr == null) return;
        Map<String, Object> empty = new HashMap<String, Object>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject slot = arr.optJSONObject(i);
            if (slot != null) {
                state.put(slot.optString("name"), evalExpr(slot.optJSONObject("initial"), empty));
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_MEDIA && resultCode == RESULT_OK && data != null && data.getData() != null) {
            String uriStr = data.getData().toString();
            String tv = pendingPickTargetVar;
            JSONArray cb = pendingPickOnSuccess;
            pendingPickTargetVar = null;
            pendingPickOnSuccess = null;
            if (tv != null && !tv.isEmpty()) {
                state.put(tv, uriStr);
            }
            if (cb != null) {
                Map<String, Object> cbLocals = new HashMap<String, Object>();
                cbLocals.put("value", uriStr);
                cbLocals.put("uri", uriStr);
                runInstructions(cb, cbLocals);
            }
            renderCurrentScreen();
        }
    }

    private void renderCurrentScreen() {
        rootContainer.removeAllViews();
        JSONObject screen = findScreen(currentScreenId);
        if (screen == null) return;

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(surfaceColor);
        bar.setPadding(dp(12), dp(36), dp(12), dp(12));
        if (!backStack.isEmpty()) {
            Button back = new Button(this);
            back.setText("< Back");
            back.setTextColor(primaryColor);
            back.setBackgroundColor(Color.TRANSPARENT);
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { popBack(); }
            });
            bar.addView(back);
        }
        TextView title = new TextView(this);
        title.setText(screen.optString("title", appJson.optString("name", "Kodra App")));
        title.setTextColor(textColor);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(dp(8), 0, dp(8), 0);
        bar.addView(title);
        rootContainer.addView(bar);

        ScrollView scroll = new ScrollView(this);
        if (screen.has("backgroundColor")) {
            scroll.setBackgroundColor(parseColor(screen.optString("backgroundColor"), bgColor));
        }
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.max(8, Math.min(48, screen.optInt("paddingDp", 16)));
        body.setPadding(dp(pad), dp(pad), dp(pad), dp(pad + 24));
        JSONArray widgets = screen.optJSONArray("widgets");
        if (widgets != null) {
            for (int i = 0; i < widgets.length(); i++) {
                View child = buildWidget(widgets.optJSONObject(i));
                if (child != null) {
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.bottomMargin = dp(12);
                    body.addView(child, lp);
                }
            }
        }
        scroll.addView(body);
        rootContainer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        JSONArray bottomNav = appJson.optJSONArray("bottomNav");
        if (bottomNav != null && bottomNav.length() > 0) {
            LinearLayout navBar = new LinearLayout(this);
            navBar.setOrientation(LinearLayout.HORIZONTAL);
            navBar.setBackgroundColor(surfaceColor);
            navBar.setPadding(dp(4), dp(6), dp(4), dp(12));
            for (int i = 0; i < bottomNav.length(); i++) {
                final JSONObject item = bottomNav.optJSONObject(i);
                if (item == null) continue;
                final String targetId = item.optString("screen");
                boolean active = targetId.equals(currentScreenId);
                Button nb = new Button(this);
                nb.setText(item.optString("label", targetId));
                nb.setAllCaps(false);
                nb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                nb.setTextColor(active ? primaryColor : textColor);
                nb.setBackgroundColor(Color.TRANSPARENT);
                nb.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (!targetId.equals(currentScreenId) && findScreen(targetId) != null) {
                            currentScreenId = targetId;
                            renderCurrentScreen();
                        }
                    }
                });
                navBar.addView(nb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            rootContainer.addView(navBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private View buildWidget(final JSONObject w) {
        if (w == null) return null;
        Map<String, Object> empty = new HashMap<String, Object>();
        JSONObject vis = w.optJSONObject("visibleIf");
        if (vis != null && !toBool(evalExpr(vis, empty))) return null;
        String kind = w.optString("kind");

        if ("heading".equals(kind)) {
            TextView tv = new TextView(this);
            tv.setText(fmt(evalExpr(w.has("value") ? w.optJSONObject("value") : w.optJSONObject("text"), empty)));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, w.optInt("sizeSp", 24));
            tv.setTypeface(null, Typeface.BOLD);
            tv.setTextColor(w.has("color") ? parseColor(w.optString("color"), textColor) : textColor);
            return tv;
        } else if ("text".equals(kind)) {
            TextView tv = new TextView(this);
            tv.setText(fmt(evalExpr(w.has("value") ? w.optJSONObject("value") : w.optJSONObject("text"), empty)));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, w.optInt("sizeSp", 15));
            tv.setTextColor(w.has("color") ? parseColor(w.optString("color"), textColor) : textColor);
            return tv;
        } else if ("badge".equals(kind)) {
            TextView tv = new TextView(this);
            tv.setText(fmt(evalExpr(w.has("value") ? w.optJSONObject("value") : w.optJSONObject("text"), empty)));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tv.setTypeface(null, Typeface.BOLD);
            tv.setTextColor(primaryColor);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.argb(44, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)));
            bg.setCornerRadius(dp(99));
            tv.setBackground(bg);
            tv.setPadding(dp(12), dp(5), dp(12), dp(5));
            LinearLayout wrap = new LinearLayout(this);
            wrap.addView(tv);
            return wrap;
        } else if ("button".equals(kind)) {
            Button btn = new Button(this);
            btn.setText(fmt(evalExpr(w.has("text") ? w.optJSONObject("text") : w.optJSONObject("value"), empty)));
            String variant = w.optString("variant", "primary");
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            if ("outlined".equals(variant)) {
                bg.setColor(Color.TRANSPARENT);
                bg.setStroke(dp(1), primaryColor);
                btn.setTextColor(primaryColor);
            } else if ("secondary".equals(variant)) {
                bg.setColor(surfaceColor);
                btn.setTextColor(textColor);
            } else {
                bg.setColor(primaryColor);
                btn.setTextColor(Color.parseColor("#0B0F14"));
            }
            btn.setBackground(bg);
            btn.setAllCaps(false);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    runInstructions(w.optJSONArray("onClick"), new HashMap<String, Object>());
                    renderCurrentScreen();
                }
            });
            return btn;
        } else if ("input".equals(kind)) {
            final String bind = w.optString("binding");
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            TextView label = new TextView(this);
            label.setText(fmt(evalExpr(w.optJSONObject("text"), empty)));
            label.setTextColor(primaryColor);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            EditText et = new EditText(this);
            et.setText(fmt(state.get(bind)));
            et.setHint(w.optString("placeholder", ""));
            et.setTextColor(textColor);
            et.setHintTextColor(Color.GRAY);
            et.setSingleLine(true);
            et.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    state.put(bind, s.toString());
                }
            });
            box.addView(label);
            box.addView(et);
            return box;
        } else if ("toggle".equals(kind)) {
            final String bind = w.optString("binding");
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = new TextView(this);
            label.setText(fmt(evalExpr(w.optJSONObject("text"), empty)));
            label.setTextColor(textColor);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Switch sw = new Switch(this);
            sw.setChecked(toBool(state.get(bind)));
            sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    state.put(bind, isChecked);
                    runInstructions(w.optJSONArray("onClick"), new HashMap<String, Object>());
                    renderCurrentScreen();
                }
            });
            row.addView(sw);
            return row;
        } else if ("progress".equals(kind)) {
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            int val = (int) Math.max(0, Math.min(100, toDouble(evalExpr(w.optJSONObject("value"), empty))));
            pb.setProgress(val);
            return pb;
        } else if ("card".equals(kind) || "column".equals(kind)) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            int p = w.optInt("paddingDp", "card".equals(kind) ? 14 : 0);
            col.setPadding(dp(p), dp(p), dp(p), dp(p));
            if ("card".equals(kind)) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(surfaceColor);
                bg.setCornerRadius(dp(12));
                col.setBackground(bg);
            }
            int sp = w.optInt("spacingDp", 8);
            JSONArray kids = w.optJSONArray("children");
            if (kids != null) {
                for (int i = 0; i < kids.length(); i++) {
                    View kv = buildWidget(kids.optJSONObject(i));
                    if (kv != null) {
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        if (i < kids.length() - 1) lp.bottomMargin = dp(sp);
                        col.addView(kv, lp);
                    }
                }
            }
            return col;
        } else if ("row".equals(kind)) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int sp = w.optInt("spacingDp", 8);
            JSONArray kids = w.optJSONArray("children");
            if (kids != null) {
                for (int i = 0; i < kids.length(); i++) {
                    View kv = buildWidget(kids.optJSONObject(i));
                    if (kv != null) {
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                        if (i < kids.length() - 1) lp.rightMargin = dp(sp);
                        row.addView(kv, lp);
                    }
                }
            }
            return row;
        } else if ("list".equals(kind)) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            if (w.has("text")) {
                TextView hdr = new TextView(this);
                hdr.setText(fmt(evalExpr(w.optJSONObject("text"), empty)));
                hdr.setTextColor(textColor);
                hdr.setTypeface(null, Typeface.BOLD);
                hdr.setPadding(0, 0, 0, dp(6));
                col.addView(hdr);
            }
            String bind = w.optString("binding", "");
            final String tpl = w.optString("itemTemplate", "");
            final JSONArray onItemClick = w.optJSONArray("onClick");
            if (!bind.isEmpty() && state.get(bind) instanceof List) {
                List<?> bound = (List<?>) state.get(bind);
                for (int i = 0; i < bound.size(); i++) {
                    final Object rowItem = bound.get(i);
                    final int rowIdx = i;
                    String labelText = tpl.isEmpty() ? fmt(rowItem) : formatTemplate(tpl, rowItem, rowIdx);
                    TextView row = buildListRow(labelText);
                    if (onItemClick != null && onItemClick.length() > 0) {
                        row.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                Map<String, Object> loc = new HashMap<String, Object>();
                                loc.put("item", rowItem);
                                loc.put("index", rowIdx);
                                runInstructions(onItemClick, loc);
                                renderCurrentScreen();
                            }
                        });
                    }
                    col.addView(row, listRowParams());
                }
            } else {
                JSONArray items = w.optJSONArray("items");
                if (items != null) {
                    for (int i = 0; i < items.length(); i++) {
                        col.addView(buildListRow(fmt(evalExpr(items.optJSONObject(i), empty))), listRowParams());
                    }
                }
            }
            return col;
        } else if ("image".equals(kind)) {
            TextView card = new TextView(this);
            String alt = fmt(evalExpr(w.optJSONObject("text"), empty));
            String url = fmt(evalExpr(w.optJSONObject("value"), empty));
            card.setText((alt.isEmpty() ? "Image" : alt) + (url.isEmpty() ? "" : "\n" + url));
            card.setTextColor(textColor);
            card.setGravity(Gravity.CENTER);
            card.setPadding(dp(12), dp(12), dp(12), dp(12));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(surfaceColor);
            bg.setCornerRadius(dp(12));
            card.setBackground(bg);
            card.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(Math.max(64, Math.min(360, w.optInt("heightDp", 140))))));
            return card;
        } else if ("checkbox".equals(kind)) {
            final String bind = w.optString("binding", "");
            final JSONArray onChange = w.optJSONArray("onChange");
            android.widget.CheckBox cb = new android.widget.CheckBox(this);
            cb.setText(fmt(evalExpr(w.optJSONObject("text"), empty)));
            cb.setTextColor(textColor);
            cb.setChecked(toBool(state.get(bind)));
            cb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    boolean val = ((android.widget.CheckBox) v).isChecked();
                    state.put(bind, val);
                    Map<String, Object> loc = new HashMap<String, Object>();
                    loc.put("value", val);
                    runInstructions(onChange, loc);
                    renderCurrentScreen();
                }
            });
            return cb;
        } else if ("slider".equals(kind)) {
            final String bind = w.optString("binding", "");
            final double minV = w.optDouble("min", 0.0);
            final double maxV = Math.max(minV + 1.0, w.optDouble("max", 100.0));
            final JSONArray onChange = w.optJSONArray("onChange");
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            final TextView lbl = new TextView(this);
            final String base = fmt(evalExpr(w.optJSONObject("text"), empty));
            lbl.setText(base + ": " + fmt(state.get(bind)));
            lbl.setTextColor(textColor);
            col.addView(lbl);
            android.widget.SeekBar sb = new android.widget.SeekBar(this);
            sb.setMax((int) (maxV - minV));
            sb.setProgress((int) Math.max(0, Math.min(maxV - minV, toDouble(state.get(bind)) - minV)));
            sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(android.widget.SeekBar s, int p, boolean fromUser) {
                    if (fromUser) {
                        int val = (int) minV + p;
                        state.put(bind, val);
                        lbl.setText(base + ": " + val);
                    }
                }
                @Override public void onStartTrackingTouch(android.widget.SeekBar s) {}
                @Override public void onStopTrackingTouch(android.widget.SeekBar s) {
                    Map<String, Object> loc = new HashMap<String, Object>();
                    loc.put("value", state.get(bind));
                    runInstructions(onChange, loc);
                    renderCurrentScreen();
                }
            });
            col.addView(sb);
            return col;
        } else if ("radio".equals(kind) || "dropdown".equals(kind) || "tabs".equals(kind)) {
            final String bind = w.optString("binding", "");
            final JSONArray onChange = w.optJSONArray("onChange");
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation("radio".equals(kind) ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            JSONArray opts = w.optJSONArray("items");
            String cur = fmt(state.get(bind));
            if (opts != null) {
                for (int i = 0; i < opts.length(); i++) {
                    final String opt = fmt(evalExpr(opts.optJSONObject(i), empty));
                    Button b = new Button(this);
                    b.setText((opt.equals(cur) ? "● " : "") + opt);
                    b.setTextColor(opt.equals(cur) ? Color.parseColor("#0B0F14") : textColor);
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(opt.equals(cur) ? primaryColor : surfaceColor);
                    bg.setCornerRadius(dp(10));
                    b.setBackground(bg);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            state.put(bind, opt);
                            Map<String, Object> loc = new HashMap<String, Object>();
                            loc.put("value", opt);
                            runInstructions(onChange, loc);
                            renderCurrentScreen();
                        }
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            "radio".equals(kind) ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.rightMargin = dp(6);
                    lp.bottomMargin = dp(6);
                    wrap.addView(b, lp);
                }
            }
            return wrap;
        } else if ("fab".equals(kind)) {
            Button btn = new Button(this);
            btn.setText("+ " + fmt(evalExpr(w.has("text") ? w.optJSONObject("text") : w.optJSONObject("value"), empty)));
            btn.setTextColor(Color.parseColor("#0B0F14"));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(primaryColor);
            bg.setCornerRadius(dp(20));
            btn.setBackground(bg);
            final JSONArray onClick = w.optJSONArray("onClick");
            btn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    runInstructions(onClick, new HashMap<String, Object>());
                    renderCurrentScreen();
                }
            });
            return btn;
        } else if ("chip".equals(kind)) {
            Button chip = new Button(this);
            chip.setText(fmt(evalExpr(w.has("text") ? w.optJSONObject("text") : w.optJSONObject("value"), empty)));
            chip.setAllCaps(false);
            chip.setTextColor(primaryColor);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(surfaceColor);
            bg.setStroke(dp(1), primaryColor);
            bg.setCornerRadius(dp(99));
            chip.setBackground(bg);
            final JSONArray onClick = w.optJSONArray("onClick");
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    runInstructions(onClick, new HashMap<String, Object>());
                    renderCurrentScreen();
                }
            });
            LinearLayout wrap = new LinearLayout(this);
            wrap.addView(chip);
            return wrap;
        } else if ("snackbar".equals(kind)) {
            TextView tv = new TextView(this);
            tv.setText(fmt(evalExpr(w.has("text") ? w.optJSONObject("text") : w.optJSONObject("value"), empty)));
            tv.setTextColor(Color.WHITE);
            tv.setPadding(dp(14), dp(10), dp(14), dp(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#323232"));
            bg.setCornerRadius(dp(8));
            tv.setBackground(bg);
            return tv;
        } else if ("grid".equals(kind)) {
            int cols = Math.max(1, Math.min(6, w.optInt("columns", 2)));
            int sp = w.optInt("spacingDp", 8);
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.VERTICAL);
            JSONArray kids = w.optJSONArray("children");
            if (kids != null) {
                LinearLayout row = null;
                for (int i = 0; i < kids.length(); i++) {
                    if (i % cols == 0) {
                        row = new LinearLayout(this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        rlp.bottomMargin = dp(sp);
                        grid.addView(row, rlp);
                    }
                    View kv = buildWidget(kids.optJSONObject(i));
                    if (kv != null && row != null) {
                        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                        if ((i % cols) < cols - 1) clp.rightMargin = dp(sp);
                        row.addView(kv, clp);
                    }
                }
            }
            return grid;
        } else if ("modal".equals(kind) || "bottomSheet".equals(kind)) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(14), dp(14), dp(14), dp(14));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(surfaceColor);
            bg.setCornerRadius(dp("bottomSheet".equals(kind) ? 20 : 14));
            bg.setStroke(dp(1), primaryColor);
            box.setBackground(bg);
            if (w.has("text")) {
                TextView title = new TextView(this);
                title.setText(fmt(evalExpr(w.optJSONObject("text"), empty)));
                title.setTextColor(primaryColor);
                title.setTypeface(null, Typeface.BOLD);
                title.setPadding(0, 0, 0, dp(8));
                box.addView(title);
            }
            JSONArray kids = w.optJSONArray("children");
            if (kids != null) {
                for (int i = 0; i < kids.length(); i++) {
                    View kv = buildWidget(kids.optJSONObject(i));
                    if (kv != null) box.addView(kv);
                }
            }
            return box;
        } else if ("divider".equals(kind)) {
            View v = new View(this);
            v.setBackgroundColor(Color.argb(32, 255, 255, 255));
            v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
            return v;
        } else if ("spacer".equals(kind)) {
            View v = new View(this);
            v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(w.optInt("heightDp", 12))));
            return v;
        }
        return null;
    }

    private String formatTemplate(String tpl, Object item, int index) {
        String out = tpl.replace("${'$'}{index}", String.valueOf(index)).replace("${'$'}{item}", fmt(item));
        if (item instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) item;
            for (Map.Entry<?, ?> entry : m.entrySet()) {
                out = out.replace("${'$'}{item." + String.valueOf(entry.getKey()) + "}", fmt(entry.getValue()));
            }
        }
        return out;
    }

    private TextView buildListRow(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(surfaceColor);
        bg.setCornerRadius(dp(8));
        tv.setBackground(bg);
        return tv;
    }

    private LinearLayout.LayoutParams listRowParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        return lp;
    }

    private void putNumeric(String name, double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) return;
        Object cur = state.get(name);
        if (cur instanceof Integer) state.put(name, (int) val);
        else if (cur instanceof Long) state.put(name, (long) val);
        else if (cur instanceof Float) state.put(name, (float) val);
        else state.put(name, val);
    }

    @SuppressWarnings("unchecked")
    private RunOutcome runInstructions(JSONArray list, Map<String, Object> locals) {
        if (list == null) return new RunOutcome(RunOutcome.NONE, null);
        for (int i = 0; i < list.length(); i++) {
            JSONObject ins = list.optJSONObject(i);
            if (ins == null) continue;
            String op = ins.optString("op");
            if ("nav".equals(op)) {
                String target = ins.optString("screen");
                if (findScreen(target) != null) {
                    backStack.add(currentScreenId);
                    currentScreenId = target;
                }
            } else if ("back".equals(op)) {
                if (!backStack.isEmpty()) currentScreenId = backStack.remove(backStack.size() - 1);
            } else if ("store".equals(op)) {
                state.put(ins.optString("name"), evalExpr(ins.optJSONObject("val"), locals));
            } else if ("add".equals(op)) {
                String name = ins.optString("name");
                putNumeric(name, toDouble(state.get(name)) + toDouble(evalExpr(ins.optJSONObject("delta"), locals)));
            } else if ("sub".equals(op)) {
                String name = ins.optString("name");
                putNumeric(name, toDouble(state.get(name)) - toDouble(evalExpr(ins.optJSONObject("delta"), locals)));
            } else if ("mul".equals(op)) {
                String name = ins.optString("name");
                putNumeric(name, toDouble(state.get(name)) * toDouble(evalExpr(ins.optJSONObject("delta"), locals)));
            } else if ("div".equals(op)) {
                String name = ins.optString("name");
                double d = toDouble(evalExpr(ins.optJSONObject("delta"), locals));
                if (d != 0.0) putNumeric(name, toDouble(state.get(name)) / d);
            } else if ("mod".equals(op)) {
                String name = ins.optString("name");
                double d = toDouble(evalExpr(ins.optJSONObject("delta"), locals));
                if (d != 0.0) putNumeric(name, toDouble(state.get(name)) % d);
            } else if ("toggle".equals(op)) {
                String name = ins.optString("name");
                state.put(name, !toBool(state.get(name)));
            } else if ("arr_push".equals(op)) {
                String name = ins.optString("name");
                List<Object> copy = new ArrayList<Object>();
                Object cur = state.get(name);
                if (cur instanceof List) copy.addAll((List<Object>) cur);
                copy.add(evalExpr(ins.optJSONObject("val"), locals));
                state.put(name, copy);
            } else if ("arr_rm".equals(op)) {
                String name = ins.optString("name");
                Object cur = state.get(name);
                if (cur instanceof List) {
                    List<Object> copy = new ArrayList<Object>((List<Object>) cur);
                    int idx = (int) toDouble(evalExpr(ins.optJSONObject("index"), locals));
                    if (idx >= 0 && idx < copy.size()) copy.remove(idx);
                    state.put(name, copy);
                }
            } else if ("arr_clr".equals(op)) {
                state.put(ins.optString("name"), new ArrayList<Object>());
            } else if ("map_set".equals(op)) {
                String name = ins.optString("name");
                Map<String, Object> copy = new LinkedHashMap<String, Object>();
                Object cur = state.get(name);
                if (cur instanceof Map) copy.putAll((Map<String, Object>) cur);
                copy.put(fmt(evalExpr(ins.optJSONObject("key"), locals)), evalExpr(ins.optJSONObject("val"), locals));
                state.put(name, copy);
            } else if ("map_rm".equals(op)) {
                String name = ins.optString("name");
                Object cur = state.get(name);
                if (cur instanceof Map) {
                    Map<String, Object> copy = new LinkedHashMap<String, Object>((Map<String, Object>) cur);
                    copy.remove(fmt(evalExpr(ins.optJSONObject("key"), locals)));
                    state.put(name, copy);
                }
            } else if ("alert".equals(op)) {
                new AlertDialog.Builder(this)
                        .setTitle(ins.optString("title", "Alert"))
                        .setMessage(fmt(evalExpr(ins.optJSONObject("msg"), locals)))
                        .setPositiveButton("OK", null)
                        .show();
            } else if ("toast".equals(op)) {
                Toast.makeText(this, fmt(evalExpr(ins.optJSONObject("msg"), locals)), Toast.LENGTH_SHORT).show();
            } else if ("log".equals(op)) {
                String lvl = ins.optString("level", "info").toLowerCase();
                String msg = fmt(evalExpr(ins.optJSONObject("msg"), locals));
                if ("error".equals(lvl)) Log.e(TAG, msg);
                else if ("warn".equals(lvl)) Log.w(TAG, msg);
                else if ("debug".equals(lvl)) Log.d(TAG, msg);
                else Log.i(TAG, msg);
            } else if ("reset".equals(op)) {
                initState();
            } else if ("call".equals(op)) {
                JSONObject fns = appJson.optJSONObject("functions");
                if (fns != null) {
                    String fnName = ins.optString("name");
                    Object entry = fns.opt(fnName);
                    if (entry instanceof JSONObject) {
                        JSONObject fnObj = (JSONObject) entry;
                        Map<String, Object> fnLocals = new HashMap<String, Object>(locals);
                        JSONArray params = fnObj.optJSONArray("params");
                        JSONArray args = ins.optJSONArray("args");
                        if (params != null) {
                            for (int p = 0; p < params.length(); p++) {
                                JSONObject param = params.optJSONObject(p);
                                if (param != null) {
                                    Object argVal = (args != null && p < args.length()) ? evalExpr(args.optJSONObject(p), locals) : null;
                                    fnLocals.put(param.optString("name"), argVal);
                                }
                            }
                        }
                        runInstructions(fnObj.optJSONArray("body"), fnLocals);
                    } else if (entry instanceof JSONArray) {
                        runInstructions((JSONArray) entry, locals);
                    }
                }
            } else if ("br".equals(op)) {
                boolean cond = toBool(evalExpr(ins.optJSONObject("cond"), locals));
                RunOutcome res = runInstructions(ins.optJSONArray(cond ? "then" : "else"), locals);
                if (res.flow != RunOutcome.NONE) return res;
            } else if ("switch".equals(op)) {
                String target = fmt(evalExpr(ins.optJSONObject("val"), locals));
                JSONArray cases = ins.optJSONArray("cases");
                boolean matched = false;
                if (cases != null) {
                    for (int c = 0; c < cases.length(); c++) {
                        JSONObject co = cases.optJSONObject(c);
                        if (co != null && target.equals(fmt(evalExpr(co.optJSONObject("match"), locals)))) {
                            matched = true;
                            RunOutcome res = runInstructions(co.optJSONArray("do"), locals);
                            if (res.flow != RunOutcome.NONE) return res;
                            break;
                        }
                    }
                }
                if (!matched) {
                    RunOutcome res = runInstructions(ins.optJSONArray("default"), locals);
                    if (res.flow != RunOutcome.NONE) return res;
                }
            } else if ("foreach".equals(op)) {
                Object col = evalExpr(ins.optJSONObject("collection"), locals);
                String itemVar = ins.optString("itemVar", "item");
                JSONArray body = ins.optJSONArray("body");
                List<Object> items = new ArrayList<Object>();
                if (col instanceof List) items.addAll((List<Object>) col);
                else if (col instanceof Map) items.addAll(((Map<String, Object>) col).values());
                int cap = Math.min(items.size(), 10000);
                for (int k = 0; k < cap; k++) {
                    Map<String, Object> inner = new HashMap<String, Object>(locals);
                    inner.put(itemVar, items.get(k));
                    RunOutcome res = runInstructions(body, inner);
                    if (res.flow == RunOutcome.RETURN) return res;
                    if (res.flow == RunOutcome.BREAK) break;
                }
            } else if ("repeat".equals(op)) {
                int count = (int) Math.max(0, Math.min(10000, toDouble(evalExpr(ins.optJSONObject("count"), locals))));
                String idxVar = ins.optString("indexVar", "i");
                JSONArray body = ins.optJSONArray("body");
                for (int k = 0; k < count; k++) {
                    Map<String, Object> inner = new HashMap<String, Object>(locals);
                    inner.put(idxVar, k);
                    RunOutcome res = runInstructions(body, inner);
                    if (res.flow == RunOutcome.RETURN) return res;
                    if (res.flow == RunOutcome.BREAK) break;
                }
            } else if ("while".equals(op)) {
                JSONObject condObj = ins.optJSONObject("cond");
                JSONArray body = ins.optJSONArray("body");
                int cap = Math.max(1, Math.min(10000, ins.optInt("max", 1000)));
                int iter = 0;
                while (iter < cap && toBool(evalExpr(condObj, locals))) {
                    iter++;
                    RunOutcome res = runInstructions(body, locals);
                    if (res.flow == RunOutcome.RETURN) return res;
                    if (res.flow == RunOutcome.BREAK) break;
                }
            } else if ("try".equals(op)) {
                RunOutcome res;
                try {
                    res = runInstructions(ins.optJSONArray("body"), locals);
                } catch (Exception ex) {
                    Map<String, Object> errLocals = new HashMap<String, Object>(locals);
                    errLocals.put(ins.optString("errorVar", "error"), ex.getMessage() != null ? ex.getMessage() : "Error");
                    res = runInstructions(ins.optJSONArray("onError"), errLocals);
                }
                if (res.flow != RunOutcome.NONE) return res;
            } else if ("break".equals(op)) {
                return new RunOutcome(RunOutcome.BREAK, null);
            } else if ("continue".equals(op)) {
                return new RunOutcome(RunOutcome.CONTINUE, null);
            } else if ("ret".equals(op)) {
                return new RunOutcome(RunOutcome.RETURN, evalExpr(ins.optJSONObject("val"), locals));
            } else if ("clip".equals(op)) {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Kodra", fmt(evalExpr(ins.optJSONObject("val"), locals))));
                }
            } else if ("share".equals(op)) {
                android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(android.content.Intent.EXTRA_TEXT, fmt(evalExpr(ins.optJSONObject("text"), locals)));
                startActivity(android.content.Intent.createChooser(send, ins.optString("title", "Share")));
            } else if ("delay".equals(op)) {
                long ms = Math.max(0L, Math.min(60000L, (long) toDouble(evalExpr(ins.optJSONObject("ms"), locals))));
                final JSONArray delayed = ins.optJSONArray("actions");
                final Map<String, Object> capLocals = new HashMap<String, Object>(locals);
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override public void run() {
                        runInstructions(delayed, capLocals);
                        renderCurrentScreen();
                    }
                }, ms);
            } else if ("haptic".equals(op)) {
                if (rootContainer != null) {
                    String st = ins.optString("style", "light");
                    int code = ("heavy".equals(st) || "error".equals(st))
                            ? android.view.HapticFeedbackConstants.LONG_PRESS
                            : android.view.HapticFeedbackConstants.KEYBOARD_TAP;
                    rootContainer.performHapticFeedback(code);
                }
            } else if ("store_write".equals(op)) {
                String k = fmt(evalExpr(ins.optJSONObject("key"), locals));
                String v = fmt(evalExpr(ins.optJSONObject("val"), locals));
                getSharedPreferences("kodra_kv", MODE_PRIVATE).edit().putString(k, v).apply();
            } else if ("store_read".equals(op)) {
                String k = fmt(evalExpr(ins.optJSONObject("key"), locals));
                String def = ins.has("default") ? fmt(evalExpr(ins.optJSONObject("default"), locals)) : "";
                String tv = ins.optString("targetVar", "");
                if (!tv.isEmpty()) {
                    state.put(tv, getSharedPreferences("kodra_kv", MODE_PRIVATE).getString(k, def));
                }
            } else if ("pick_media".equals(op)) {
                String mediaType = ins.optString("mediaType", "image");
                String mime = "video".equals(mediaType) ? "video/*" : ("any".equals(mediaType) ? "*/*" : "image/*");
                pendingPickTargetVar = ins.optString("targetVar", "");
                pendingPickOnSuccess = ins.optJSONArray("onSuccess");
                try {
                    android.content.Intent pickIntent = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
                    pickIntent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                    pickIntent.setType(mime);
                    startActivityForResult(pickIntent, REQ_PICK_MEDIA);
                } catch (Exception ex) {
                    Toast.makeText(this, "No system picker available for " + mime, Toast.LENGTH_SHORT).show();
                }
            } else if ("http".equals(op)) {
                final String method = ins.optString("method", "GET");
                final String urlStr = fmt(evalExpr(ins.optJSONObject("url"), locals));
                final String reqBody = ins.has("body") ? fmt(evalExpr(ins.optJSONObject("body"), locals)) : null;
                final String targetVar = ins.optString("targetVar", "");
                final String errVar = ins.optString("errorVar", "error");
                final JSONArray onOk = ins.optJSONArray("onSuccess");
                final JSONArray onErr = ins.optJSONArray("onError");
                final Map<String, Object> capLocals = new HashMap<String, Object>(locals);
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(urlStr).openConnection();
                            conn.setRequestMethod(method);
                            conn.setConnectTimeout(8000);
                            conn.setReadTimeout(8000);
                            if (reqBody != null && "POST".equals(method)) {
                                conn.setDoOutput(true);
                                conn.setRequestProperty("Content-Type", "application/json");
                                java.io.OutputStream os = conn.getOutputStream();
                                os.write(reqBody.getBytes("UTF-8"));
                                os.close();
                            }
                            java.io.InputStream is = conn.getResponseCode() >= 200 && conn.getResponseCode() < 300 ? conn.getInputStream() : conn.getErrorStream();
                            final StringBuilder sb = new StringBuilder();
                            if (is != null) {
                                java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(is, "UTF-8"));
                                String line;
                                while ((line = br.readLine()) != null) sb.append(line);
                                br.close();
                            }
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    String resp = sb.toString();
                                    if (!targetVar.isEmpty()) state.put(targetVar, resp);
                                    capLocals.put("response", resp);
                                    runInstructions(onOk, capLocals);
                                    renderCurrentScreen();
                                }
                            });
                        } catch (final Exception ex) {
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    capLocals.put(errVar, ex.getMessage() != null ? ex.getMessage() : "Network error");
                                    runInstructions(onErr, capLocals);
                                    renderCurrentScreen();
                                }
                            });
                        }
                    }
                }).start();
            }
        }
        return new RunOutcome(RunOutcome.NONE, null);
    }

    private void popBack() {
        if (!backStack.isEmpty()) {
            currentScreenId = backStack.remove(backStack.size() - 1);
            renderCurrentScreen();
        }
    }

    @Override
    public void onBackPressed() {
        if (!backStack.isEmpty()) popBack();
        else super.onBackPressed();
    }

    private JSONObject findScreen(String id) {
        JSONArray screens = appJson.optJSONArray("screens");
        if (screens == null) return null;
        for (int i = 0; i < screens.length(); i++) {
            JSONObject s = screens.optJSONObject(i);
            if (s != null && id.equals(s.optString("id"))) return s;
        }
        return null;
    }

    private Object evalExpr(JSONObject e, Map<String, Object> locals) {
        if (e == null) return null;
        String k = e.optString("k");
        if ("str".equals(k)) return e.optString("v", "");
        if ("num".equals(k)) return e.optBoolean("int", false) ? e.optInt("v", 0) : e.optDouble("v", 0.0);
        if ("bool".equals(k)) return e.optBoolean("v", false);
        if ("null".equals(k)) return null;
        if ("load".equals(k)) {
            String n = e.optString("name");
            return locals.containsKey(n) ? locals.get(n) : state.get(n);
        }
        if ("concat".equals(k)) {
            StringBuilder sb = new StringBuilder();
            JSONArray parts = e.optJSONArray("parts");
            if (parts != null) for (int i = 0; i < parts.length(); i++) sb.append(fmt(evalExpr(parts.optJSONObject(i), locals)));
            return sb.toString();
        }
        if ("list".equals(k)) {
            List<Object> out = new ArrayList<Object>();
            JSONArray items = e.optJSONArray("items");
            if (items != null) for (int i = 0; i < items.length(); i++) out.add(evalExpr(items.optJSONObject(i), locals));
            return out;
        }
        if ("map".equals(k)) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            JSONObject entries = e.optJSONObject("entries");
            if (entries != null) {
                Iterator<String> keys = entries.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    out.put(key, evalExpr(entries.optJSONObject(key), locals));
                }
            }
            return out;
        }
        if ("index".equals(k)) {
            Object t = evalExpr(e.optJSONObject("target"), locals);
            Object idx = evalExpr(e.optJSONObject("index"), locals);
            if (t instanceof List) {
                List<?> list = (List<?>) t;
                int i = (int) toDouble(idx);
                return (i >= 0 && i < list.size()) ? list.get(i) : null;
            }
            if (t instanceof Map) return ((Map<?, ?>) t).get(fmt(idx));
            if (t instanceof String) {
                String s = (String) t;
                int i = (int) toDouble(idx);
                return (i >= 0 && i < s.length()) ? String.valueOf(s.charAt(i)) : null;
            }
            return null;
        }
        if ("member".equals(k)) {
            Object t = evalExpr(e.optJSONObject("target"), locals);
            String m = e.optString("name");
            if ("length".equals(m) || "size".equals(m)) return collectionLen(t);
            if ("isEmpty".equals(m)) return collectionLen(t) == 0;
            if (t instanceof Map) return ((Map<?, ?>) t).get(m);
            return null;
        }
        if ("ternary".equals(k)) {
            return toBool(evalExpr(e.optJSONObject("cond"), locals))
                    ? evalExpr(e.optJSONObject("then"), locals)
                    : evalExpr(e.optJSONObject("else"), locals);
        }
        if ("call".equals(k)) {
            String fn = e.optString("name");
            JSONArray argArr = e.optJSONArray("args");
            List<Object> args = new ArrayList<Object>();
            if (argArr != null) for (int i = 0; i < argArr.length(); i++) args.add(evalExpr(argArr.optJSONObject(i), locals));
            JSONObject fns = appJson.optJSONObject("functions");
            if (fns != null && fns.has(fn)) {
                JSONObject fnObj = fns.optJSONObject(fn);
                if (fnObj != null) {
                    Map<String, Object> fnLocals = new HashMap<String, Object>(locals);
                    JSONArray params = fnObj.optJSONArray("params");
                    if (params != null) {
                        for (int p = 0; p < params.length(); p++) {
                            JSONObject po = params.optJSONObject(p);
                            if (po != null) fnLocals.put(po.optString("name"), p < args.size() ? args.get(p) : null);
                        }
                    }
                    return runInstructions(fnObj.optJSONArray("body"), fnLocals).value;
                }
            }
            return evalBuiltin(fn, args);
        }
        if ("un".equals(k)) {
            String op = e.optString("op");
            Object inner = evalExpr(e.optJSONObject("e"), locals);
            if ("!".equals(op)) return !toBool(inner);
            if ("-".equals(op)) return -toDouble(inner);
            return inner;
        }
        if ("bin".equals(k)) {
            String op = e.optString("op");
            Object l = evalExpr(e.optJSONObject("l"), locals);
            Object r = evalExpr(e.optJSONObject("r"), locals);
            if ("+".equals(op)) return (l instanceof String || r instanceof String) ? (fmt(l) + fmt(r)) : (toDouble(l) + toDouble(r));
            if ("-".equals(op)) return toDouble(l) - toDouble(r);
            if ("*".equals(op)) return toDouble(l) * toDouble(r);
            if ("/".equals(op)) { double d = toDouble(r); return d == 0 ? 0.0 : toDouble(l) / d; }
            if ("%".equals(op)) { double d = toDouble(r); return d == 0 ? 0.0 : toDouble(l) % d; }
            if ("==".equals(op)) return fmt(l).equals(fmt(r));
            if ("!=".equals(op)) return !fmt(l).equals(fmt(r));
            if (">".equals(op)) return toDouble(l) > toDouble(r);
            if ("<".equals(op)) return toDouble(l) < toDouble(r);
            if (">=".equals(op)) return toDouble(l) >= toDouble(r);
            if ("<=".equals(op)) return toDouble(l) <= toDouble(r);
            if ("&&".equals(op)) return toBool(l) && toBool(r);
            if ("||".equals(op)) return toBool(l) || toBool(r);
        }
        return null;
    }

    private Object evalBuiltin(String name, List<Object> args) {
        Object a0 = args.size() > 0 ? args.get(0) : null;
        Object a1 = args.size() > 1 ? args.get(1) : null;
        Object a2 = args.size() > 2 ? args.get(2) : null;
        if ("abs".equals(name)) return Math.abs(toDouble(a0));
        if ("min".equals(name)) return Math.min(toDouble(a0), toDouble(a1));
        if ("max".equals(name)) return Math.max(toDouble(a0), toDouble(a1));
        if ("pow".equals(name)) { double r = Math.pow(toDouble(a0), toDouble(a1)); return (!Double.isNaN(r) && !Double.isInfinite(r)) ? r : 0.0; }
        if ("round".equals(name)) return (int) Math.round(toDouble(a0));
        if ("floor".equals(name)) return Math.floor(toDouble(a0));
        if ("ceil".equals(name)) return Math.ceil(toDouble(a0));
        if ("sqrt".equals(name)) { double v = toDouble(a0); return v < 0 ? 0.0 : Math.sqrt(v); }
        if ("clamp".equals(name)) {
            double v = toDouble(a0), lo = Math.min(toDouble(a1), toDouble(a2)), hi = Math.max(toDouble(a1), toDouble(a2));
            return Math.max(lo, Math.min(hi, v));
        }
        if ("len".equals(name)) return collectionLen(a0);
        if ("isEmpty".equals(name)) return collectionLen(a0) == 0;
        if ("upper".equals(name)) return fmt(a0).toUpperCase();
        if ("lower".equals(name)) return fmt(a0).toLowerCase();
        if ("trim".equals(name)) return fmt(a0).trim();
        if ("contains".equals(name)) {
            if (a0 instanceof String) return ((String) a0).contains(fmt(a1));
            if (a0 instanceof List) return ((List<?>) a0).contains(a1);
            return false;
        }
        if ("startsWith".equals(name)) return fmt(a0).startsWith(fmt(a1));
        if ("endsWith".equals(name)) return fmt(a0).endsWith(fmt(a1));
        if ("replace".equals(name)) return fmt(a0).replace(fmt(a1), fmt(a2));
        if ("split".equals(name)) {
            String[] parts = fmt(a0).split(java.util.regex.Pattern.quote(fmt(a1)));
            List<Object> out = new ArrayList<Object>();
            for (String p : parts) out.add(p);
            return out;
        }
        if ("join".equals(name)) {
            String sep = fmt(a1);
            if (a0 instanceof List) {
                List<?> list = (List<?>) a0;
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < list.size(); i++) {
                    if (i > 0) sb.append(sep);
                    sb.append(fmt(list.get(i)));
                }
                return sb.toString();
            }
            return fmt(a0);
        }
        if ("first".equals(name)) {
            if (a0 instanceof List && !((List<?>) a0).isEmpty()) return ((List<?>) a0).get(0);
            return null;
        }
        if ("last".equals(name)) {
            if (a0 instanceof List && !((List<?>) a0).isEmpty()) {
                List<?> l = (List<?>) a0;
                return l.get(l.size() - 1);
            }
            return null;
        }
        if ("containsKey".equals(name)) return (a0 instanceof Map) && ((Map<?, ?>) a0).containsKey(fmt(a1));
        if ("toInt".equals(name)) return (int) toDouble(a0);
        if ("toNumber".equals(name)) return toDouble(a0);
        if ("toString".equals(name)) return fmt(a0);
        if ("toBool".equals(name)) return toBool(a0);
        if ("distinct".equals(name)) {
            if (a0 instanceof List) {
                List<Object> out = new ArrayList<Object>();
                for (Object el : (List<?>) a0) if (!out.contains(el)) out.add(el);
                return out;
            }
            return new ArrayList<Object>();
        }
        if ("reverse".equals(name)) {
            if (a0 instanceof List) {
                List<Object> out = new ArrayList<Object>((List<?>) a0);
                java.util.Collections.reverse(out);
                return out;
            }
            return new ArrayList<Object>();
        }
        if ("slice".equals(name)) {
            if (a0 instanceof List) {
                List<?> src = (List<?>) a0;
                int lo = Math.max(0, Math.min(src.size(), (int) toDouble(a1)));
                int hi = Math.max(lo, Math.min(src.size(), (int) toDouble(a2)));
                return new ArrayList<Object>(src.subList(lo, hi));
            }
            return new ArrayList<Object>();
        }
        if ("map".equals(name)) {
            List<Object> out = new ArrayList<Object>();
            if (a0 instanceof List) {
                String op = fmt(a1);
                for (Object item : (List<?>) a0) {
                    if ("upper".equals(op)) out.add(fmt(item).toUpperCase());
                    else if ("lower".equals(op)) out.add(fmt(item).toLowerCase());
                    else if ("trim".equals(op)) out.add(fmt(item).trim());
                    else if ("double".equals(op)) out.add(toDouble(item) * 2.0);
                    else if ("square".equals(op)) out.add(toDouble(item) * toDouble(item));
                    else if ("len".equals(op)) out.add(collectionLen(item));
                    else if ("toString".equals(op)) out.add(fmt(item));
                    else if ("toInt".equals(op)) out.add((int) toDouble(item));
                    else if (item instanceof Map) out.add(((Map<?, ?>) item).get(op));
                    else out.add(item);
                }
            }
            return out;
        }
        if ("filter".equals(name) || "find".equals(name)) {
            List<Object> out = new ArrayList<Object>();
            if (a0 instanceof List) {
                String pred = fmt(a1);
                for (Object item : (List<?>) a0) {
                    boolean match = evalPred(item, pred);
                    if (match) {
                        if ("find".equals(name)) return item;
                        out.add(item);
                    }
                }
            }
            return "find".equals(name) ? null : out;
        }
        if ("sortBy".equals(name)) {
            List<Object> out = new ArrayList<Object>();
            if (a0 instanceof List) {
                out.addAll((List<?>) a0);
                final boolean desc = "desc".equalsIgnoreCase(fmt(a1));
                java.util.Collections.sort(out, new java.util.Comparator<Object>() {
                    @Override public int compare(Object x, Object y) {
                        int c = fmt(x).compareToIgnoreCase(fmt(y));
                        return desc ? -c : c;
                    }
                });
            }
            return out;
        }
        if ("reduce".equals(name)) {
            if (!(a0 instanceof List)) return a1;
            List<?> src = (List<?>) a0;
            String op = fmt(a2);
            if ("sum".equals(op) || "+".equals(op)) {
                double acc = toDouble(a1);
                for (Object el : src) acc += toDouble(el);
                return acc;
            }
            if ("product".equals(op) || "*".equals(op)) {
                double acc = toDouble(a1);
                for (Object el : src) acc *= toDouble(el);
                return acc;
            }
            if ("join".equals(op) || "concat".equals(op)) {
                StringBuilder sb = new StringBuilder(fmt(a1));
                for (Object el : src) sb.append(fmt(el));
                return sb.toString();
            }
            return a1;
        }
        return null;
    }

    private boolean evalPred(Object item, String pred) {
        if ("nonEmpty".equals(pred)) return collectionLen(item) > 0;
        if ("positive".equals(pred)) return toDouble(item) > 0.0;
        if ("even".equals(pred)) return ((int) toDouble(item)) % 2 == 0;
        if ("odd".equals(pred)) return ((int) toDouble(item)) % 2 != 0;
        if (pred.startsWith(">")) return toDouble(item) > toDouble(pred.substring(1).trim());
        if (pred.startsWith("<")) return toDouble(item) < toDouble(pred.substring(1).trim());
        if (pred.startsWith("contains:")) return fmt(item).toLowerCase().contains(pred.substring(9).toLowerCase());
        return fmt(item).equalsIgnoreCase(pred);
    }

    private int collectionLen(Object o) {
        if (o instanceof String) return ((String) o).length();
        if (o instanceof List) return ((List<?>) o).size();
        if (o instanceof Map) return ((Map<?, ?>) o).size();
        return 0;
    }

    private double toDouble(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        try { return o == null ? 0.0 : Double.parseDouble(o.toString()); } catch (Exception e) { return 0.0; }
    }

    private boolean toBool(Object o) {
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof Number) return ((Number) o).doubleValue() != 0.0;
        return o != null && "true".equalsIgnoreCase(o.toString());
    }

    private String fmt(Object o) {
        if (o == null) return "";
        if (o instanceof Double) {
            double d = (Double) o;
            if (Double.isNaN(d) || Double.isInfinite(d)) return "0";
            return (d == Math.rint(d)) ? String.valueOf((int) d) : String.format("%.2f", d);
        }
        return o.toString();
    }

    private int parseColor(String hex, int fallback) {
        try { return Color.parseColor(hex.trim()); } catch (Exception e) { return fallback; }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
""".trimIndent()
}
