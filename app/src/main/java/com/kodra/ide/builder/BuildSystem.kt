package com.kodra.ide.builder

import android.content.Context
import com.kodra.ide.compiler.CompilationSnapshot
import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.diagnostics.Diagnostic
import com.kodra.ide.compiler.diagnostics.DiagnosticSeverity
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class BuildType(val label: String) {
    DEBUG("Debug"),
    RELEASE("Release")
}

enum class CompilerTarget(val label: String, val summary: String) {
    COMPOSE_KOTLIN("Compose Kotlin", "Emits idiomatic Jetpack Compose Kotlin + Gradle ZIP"),
    ON_DEVICE_APK("On-Device APK", "Compiles IR to signed standalone APK via aapt2 + ECJ + D8"),
    KOTLINC_EXPERIMENTAL("kotlinc (Experimental)", "Reserved for desktop/CLI JVM kotlinc toolchain")
}

data class BuildRequest(
    val projectId: String,
    val projectName: String,
    val buildType: BuildType,
    val files: Map<String, String>,
    val remoteServerUrl: String = "",
    val releaseKeystoreAlias: String = "",
    val optimize: Boolean = true
)

data class BuildProgress(
    val stepIndex: Int,
    val totalSteps: Int,
    val stageName: String,
    val logLine: String
)

data class BuildResult(
    val succeeded: Boolean,
    val cancelled: Boolean,
    val status: String, // SUCCESS, FAILED, CANCELLED
    val providerName: String,
    val durationMs: Long,
    val outputPath: String?,
    val outputSha256: String?,
    val outputKind: String, // GRADLE_ZIP, ON_DEVICE_APK, REMOTE_APK, NONE
    val snapshot: CompilationSnapshot?,
    val logs: List<String>,
    val diagnostics: List<Diagnostic>,
    val summary: String
)

interface BuildProvider {
    val name: String
    suspend fun execute(request: BuildRequest, onProgress: (BuildProgress) -> Unit): BuildResult
}

/**
 * Generates a real, importable Android Studio / Gradle project structure from a compiled Kodra IR app.
 */
object AndroidProjectGenerator {

    fun assembleGradleProject(
        snapshot: CompilationSnapshot,
        buildType: BuildType,
        releaseAlias: String,
        projectFiles: Map<String, String> = emptyMap()
    ): Map<String, String> {
        val ir = snapshot.optimizedIr ?: return emptyMap()
        val files = linkedMapOf<String, String>()

        // Validate optional native extension bindings (.kbind / extensions/*.json)
        val extDiag = DiagnosticBag()
        val extensions = NativeExtensionParser.discoverAndParse(projectFiles, extDiag, ir.minSdk)
            .filter { it.platform == KodraPlatform.ANDROID }
        val validExtensions: List<NativeExtensionManifest> = if (extDiag.hasErrors) {
            emptyList()
        } else {
            extensions
        }
        val extraCaps = validExtensions.flatMap { it.capabilities }.toSet()

        // Generated Compose Kotlin sources + capability-scoped native Android stdlib
        files.putAll(snapshot.generatedKotlinFiles)
        files.putAll(AndroidStdLibGenerator.generate(ir, extraCaps))

        // Generated type-safe native extension bridge wrappers
        if (validExtensions.isNotEmpty()) {
            val (errPath, errCode) = NativeExtensionCodeGenerator.generateErrorSupportFile(ir.packageName)
            files[errPath] = errCode
            validExtensions.forEach { ext ->
                val (bridgePath, bridgeCode) = NativeExtensionCodeGenerator.generateBridgeFile(ir.packageName, ext)
                files[bridgePath] = bridgeCode
            }
        }

        files["settings.gradle.kts"] = """
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "${ir.name}"
include(":app")
""".trimIndent()

        files["build.gradle.kts"] = """
plugins {
    id("com.android.application") version "8.9.1" apply false
    id("org.jetbrains.kotlin.android") version "2.1.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.0" apply false
}
""".trimIndent()

        files["gradle.properties"] = """
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
kotlin.code.style=official
""".trimIndent()

        val releaseSigningComment = if (releaseAlias.isNotBlank()) {
            "// Configure keystore credentials via environment variables for alias '$releaseAlias'."
        } else {
            "// Configure release signingConfig securely via environment variables before publishing."
        }

        val extDeps = validExtensions
            .flatMap { it.dependencies }
            .distinct()
            .sorted()
            .joinToString("\n") { coord -> "    implementation(\"$coord\")" }
        val extDepsBlock = if (extDeps.isNotEmpty()) "\n$extDeps" else ""

        files["app/build.gradle.kts"] = """
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "${ir.packageName}"
    compileSdk = 35

    defaultConfig {
        applicationId = "${ir.packageName}"
        minSdk = ${ir.minSdk}
        targetSdk = 35
        versionCode = ${ir.versionCode}
        versionName = "${ir.versionName}"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            $releaseSigningComment
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")$extDepsBlock
}
""".trimIndent()

        files["app/proguard-rules.pro"] = "# Generated by Kodra IDE\n"

        val mergedPermissions = (ir.requiredPermissions + NativeExtensionValidator.collectAndroidPermissions(validExtensions))
            .distinct()
            .sorted()
        val permissionsXml = mergedPermissions.joinToString("\n") { perm ->
            "    <uses-permission android:name=\"$perm\" />"
        }
        val permsBlock = if (permissionsXml.isNotEmpty()) "$permissionsXml\n" else ""

        val queriesPkgs = validExtensions.flatMap { it.androidManifest.queriesPackages }.distinct().sorted()
        val queriesBlock = if (queriesPkgs.isNotEmpty()) {
            buildString {
                appendLine("    <queries>")
                queriesPkgs.forEach { p -> appendLine("        <package android:name=\"${escapeXml(p)}\" />") }
                appendLine("    </queries>")
            }
        } else ""

        val metaDataBlock = validExtensions
            .flatMap { it.androidManifest.metaData }
            .distinctBy { it.name }
            .joinToString("\n") { m ->
                "        <meta-data android:name=\"${escapeXml(m.name)}\" android:value=\"${escapeXml(m.value)}\" />"
            }
            .let { if (it.isNotEmpty()) "\n$it" else "" }

        val componentBlock = validExtensions
            .flatMap { it.androidManifest.components }
            .joinToString("\n") { c ->
                val permAttr = c.permission?.let { " android:permission=\"${escapeXml(it)}\"" }.orEmpty()
                "        <${c.kind} android:name=\"${escapeXml(c.className)}\" android:exported=\"${c.exported}\"$permAttr />"
            }
            .let { if (it.isNotEmpty()) "\n$it" else "" }

        files["app/src/main/AndroidManifest.xml"] = """
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
${permsBlock}${queriesBlock}    <application
        android:allowBackup="true"
        android:icon="@mipmap/ic_launcher"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.KodraApp">$metaDataBlock$componentBlock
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

        files["app/src/main/res/values/strings.xml"] = """
<resources>
    <string name="app_name">${escapeXml(ir.name)}</string>
</resources>
""".trimIndent()

        files["app/src/main/res/values/colors.xml"] = """
<resources>
    <color name="kodra_primary">${ir.primaryColor}</color>
    <color name="kodra_secondary">${ir.secondaryColor}</color>
    <color name="kodra_splash_bg">${ir.backgroundColor}</color>
    <color name="kodra_surface">${ir.surfaceColor}</color>
</resources>
""".trimIndent()

        files["app/src/main/res/values/themes.xml"] = """
<resources>
    <style name="Theme.KodraApp" parent="android:Theme.DeviceDefault.NoActionBar">
        <item name="android:windowBackground">@color/kodra_splash_bg</item>
    </style>
</resources>
""".trimIndent()

        AndroidIconAndSplashGenerator.generate(ir, styleName = "Theme.KodraApp").forEach { (resPath, xml) ->
            files["app/src/main/$resPath"] = xml
        }
        NativeExtensionCodeGenerator.generateResourceOverrides(validExtensions).forEach { (resPath, xml) ->
            files["app/src/main/$resPath"] = xml
        }
        val resDiag = DiagnosticBag()
        val resEntries = files.filterKeys { it.startsWith("app/src/main/res/") }
            .mapKeys { (k, _) -> k.removePrefix("app/src/main/") }
        if (!AndroidResourceValidator.validate(resEntries, resDiag)) {
            error("Android resource validation failed: ${resDiag.errors.joinToString("; ") { it.formatLine() }}")
        }

        files["README.md"] = """
# ${ir.name} (Generated by Kodra IDE)

Build Type: ${buildType.label}
Package: `${ir.packageName}`
Version: `${ir.versionName}` (${ir.versionCode})

## Build APK or AAB Locally
Open this directory in Android Studio or run:
```bash
./gradlew assemble${buildType.label}
./gradlew bundle${buildType.label}   # Android App Bundle (.aab) for Play Console
```
Note: You can also build signed standalone APKs directly inside Kodra IDE using the bundled on-device toolchain (aapt2 + ECJ + D8/R8 + apksig).
""".trimIndent()

        files["kodra_ir_dump.txt"] = snapshot.optimizedIrDump
        return files
    }

    fun writeZip(targetFile: File, files: Map<String, String>): String {
        targetFile.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(targetFile)).use { zos ->
            files.forEach { (path, content) ->
                val entry = ZipEntry(path.trimStart('/'))
                zos.putNextEntry(entry)
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return sha256(targetFile)
    }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { inp ->
            val buf = ByteArray(8192)
            while (true) {
                val read = inp.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * Local in-process build provider. Runs the real Kodra compiler pipeline (parse, AST,
 * semantic/type check, IR, optimizer, Kotlin codegen) and packages a real buildable
 * Android Studio Gradle project archive (.zip).
 */
class LocalProjectBundleProvider(
    private val fileManager: ProjectFileManager
) : BuildProvider {

    override val name: String = "Local Kodra Compiler + Gradle Packager"

    override suspend fun execute(
        request: BuildRequest,
        onProgress: (BuildProgress) -> Unit
    ): BuildResult = withContext(Dispatchers.Default) {
        val logs = mutableListOf<String>()
        val started = System.currentTimeMillis()
        val total = 8

        fun emit(step: Int, stage: String, msg: String) {
            logs.add("[${step}/$total][$stage] $msg")
            onProgress(BuildProgress(step, total, stage, msg))
        }

        try {
            currentCoroutineContext().ensureActive()
            emit(1, "Validate", "Validating ${request.files.size} project file(s) for ${request.projectName}...")

            currentCoroutineContext().ensureActive()
            emit(2, "Compile", "Running Kodra Parser -> AST -> Semantic -> TypeChecker -> IR -> Optimizer -> Codegen...")
            val snapshot = KodraCompilerPipeline.compile(request.files, optimize = request.optimize)
            snapshot.timings.forEach { t ->
                logs.add("  -> ${t.stage.label}: ${t.durationMs} ms (${t.detail})")
            }

            if (!snapshot.success) {
                val errCount = snapshot.errorCount
                emit(3, "Diagnostics", "Compilation failed with $errCount error(s) and ${snapshot.warningCount} warning(s).")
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
                    summary = "Failed with $errCount compiler error(s)."
                )
            }

            currentCoroutineContext().ensureActive()
            emit(4, "Optimizer", snapshot.optimizationStats?.summary() ?: "Optimizer completed.")

            currentCoroutineContext().ensureActive()
            emit(5, "Kotlin Codegen", "Emitted ${snapshot.generatedKotlinFiles.size} Compose Kotlin source file(s).")

            currentCoroutineContext().ensureActive()
            emit(6, "Android Project", "Assembling Gradle DSL, Manifest, strings, themes, and ProGuard files...")
            val gradleProject = AndroidProjectGenerator.assembleGradleProject(
                snapshot = snapshot,
                buildType = request.buildType,
                releaseAlias = request.releaseKeystoreAlias,
                projectFiles = request.files
            )

            currentCoroutineContext().ensureActive()
            val safeName = request.projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_").lowercase().ifBlank { "kodra_app" }
            val zipFile = File(fileManager.exportsRoot, "${safeName}_${request.buildType.name.lowercase()}_android_project.zip")
            emit(7, "Package ZIP", "Writing genuine Gradle project archive (${gradleProject.size} files)...")
            val digest = AndroidProjectGenerator.writeZip(zipFile, gradleProject)

            currentCoroutineContext().ensureActive()
            emit(8, "Complete", "Gradle ZIP ready: ${zipFile.name} (${zipFile.length()} bytes) | SHA-256 ${digest.take(12)}…")
            logs.add("NOTE: Open this ZIP in Android Studio to run './gradlew assemble${request.buildType.label}',")
            logs.add("      or use the default on-device APK builder (aapt2 + ECJ + D8/R8 + apksig).")

            BuildResult(
                succeeded = true,
                cancelled = false,
                status = "SUCCESS",
                providerName = name,
                durationMs = System.currentTimeMillis() - started,
                outputPath = zipFile.absolutePath,
                outputSha256 = digest,
                outputKind = "GRADLE_ZIP",
                snapshot = snapshot,
                logs = logs,
                diagnostics = snapshot.diagnostics,
                summary = "Compiled ${snapshot.generatedKotlinFiles.size} Kotlin file(s) & packaged Gradle ZIP (${zipFile.length() / 1024} KB)."
            )
        } catch (ce: CancellationException) {
            logs.add("[CANCELLED] Build cancelled by developer.")
            BuildResult(
                succeeded = false,
                cancelled = true,
                status = "CANCELLED",
                providerName = name,
                durationMs = System.currentTimeMillis() - started,
                outputPath = null,
                outputSha256 = null,
                outputKind = "NONE",
                snapshot = null,
                logs = logs,
                diagnostics = emptyList(),
                summary = "Build cancelled."
            )
        }
    }
}

/**
 * Remote Gradle build provider for user-hosted build servers capable of running
 * AAPT2, Kotlin/Gradle, D8, R8, and APK signing.
 */
class RemoteGradleBuildProvider(
    private val localPackager: LocalProjectBundleProvider
) : BuildProvider {

    override val name: String = "Remote Gradle Build Server"
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    override suspend fun execute(
        request: BuildRequest,
        onProgress: (BuildProgress) -> Unit
    ): BuildResult = withContext(Dispatchers.IO) {
        val url = request.remoteServerUrl.trim().trimEnd('/')
        if (url.isBlank()) {
            return@withContext localPackager.execute(request, onProgress)
        }

        val localResult = localPackager.execute(request, onProgress)
        if (!localResult.succeeded || localResult.outputPath == null) {
            return@withContext localResult
        }

        val logs = localResult.logs.toMutableList()
        val zipFile = File(localResult.outputPath)
        val started = System.currentTimeMillis() - localResult.durationMs

        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            logs.add("[ERROR] Remote build server URL must start with https:// or http://.")
            return@withContext localResult.copy(
                succeeded = false,
                status = "FAILED",
                providerName = name,
                logs = logs,
                summary = "Invalid remote build server URL."
            )
        }

        return@withContext try {
            onProgress(BuildProgress(8, 8, "Remote Upload", "Uploading project archive to $url/build..."))
            logs.add("[Remote] POST $url/build (${zipFile.length()} bytes, type=${request.buildType.name})")

            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("buildType", request.buildType.name.lowercase())
                .addFormDataPart("projectZip", zipFile.name, zipFile.asRequestBody("application/zip".toMediaType()))
                .build()

            val httpReq = Request.Builder()
                .url("$url/build")
                .post(body)
                .build()

            client.newCall(httpReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    logs.add("[Remote] Server returned HTTP ${resp.code}: ${resp.message}")
                    localResult.copy(
                        succeeded = false,
                        status = "FAILED",
                        providerName = name,
                        durationMs = System.currentTimeMillis() - started,
                        logs = logs,
                        summary = "Remote Gradle server returned HTTP ${resp.code}. Local Gradle ZIP is saved."
                    )
                } else {
                    val apkOut = File(zipFile.parentFile, zipFile.nameWithoutExtension + ".apk")
                    val bytes = resp.body?.bytes() ?: ByteArray(0)
                    apkOut.writeBytes(bytes)
                    logs.add("[Remote] Received APK artifact (${bytes.size} bytes): ${apkOut.name}")
                    localResult.copy(
                        succeeded = true,
                        status = "SUCCESS",
                        providerName = name,
                        durationMs = System.currentTimeMillis() - started,
                        outputPath = apkOut.absolutePath,
                        outputKind = "REMOTE_APK",
                        logs = logs,
                        summary = "Remote APK received (${bytes.size / 1024} KB)."
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            logs.add("[Remote] Connection failed: ${e.message ?: e::class.java.simpleName}")
            localResult.copy(
                succeeded = false,
                status = "FAILED",
                providerName = name,
                durationMs = System.currentTimeMillis() - started,
                logs = logs,
                summary = "Remote build unreachable; local Gradle ZIP preserved."
            )
        }
    }
}

class BuildOrchestrator(
    context: Context,
    private val fileManager: ProjectFileManager
) {
    private val onDeviceApkProvider = OnDeviceApkBuildProvider(context, fileManager)
    private val gradleBundleProvider = LocalProjectBundleProvider(fileManager)
    private val remoteProvider = RemoteGradleBuildProvider(gradleBundleProvider)

    suspend fun runBuild(
        request: BuildRequest,
        useRemoteIfConfigured: Boolean,
        onProgress: (BuildProgress) -> Unit
    ): BuildResult {
        val provider: BuildProvider = if (useRemoteIfConfigured && request.remoteServerUrl.isNotBlank()) {
            remoteProvider
        } else {
            onDeviceApkProvider
        }
        return provider.execute(request, onProgress)
    }

    suspend fun exportGradleZip(
        request: BuildRequest,
        onProgress: (BuildProgress) -> Unit
    ): BuildResult = gradleBundleProvider.execute(request, onProgress)

    fun inspectToolchain(): ToolchainStatus = onDeviceApkProvider.inspectToolchain()

    fun countErrors(diags: List<Diagnostic>): Int = diags.count { it.severity == DiagnosticSeverity.ERROR }
}
