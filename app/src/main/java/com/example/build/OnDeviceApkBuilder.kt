package com.example.build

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
import com.example.compiler.KodraCompilerPipeline
import com.example.compiler.ir.IrApp
import com.example.project.ProjectFileManager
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
import java.io.ByteArrayOutputStream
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

/**
 * CodeAssist-inspired real on-device Android APK builder:
 *   Kodra JSON -> Parser -> AST -> Semantic/TypeCheck -> IR -> Optimizer
 *   -> Native Java Runtime Generation -> aapt2 compile/link -> ECJ javac
 *   -> D8 (Debug) / R8 (Release) -> Zip Align/Package -> apksig v1/v2/v3 Sign -> ApkVerifier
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
            val ir = snapshot.optimizedIr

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
            val resDir = File(workDir, "res/values").apply { mkdirs() }
            val assetsDir = File(workDir, "assets").apply { mkdirs() }
            val genDir = File(workDir, "gen").apply { mkdirs() }
            val srcPkgDir = File(workDir, "src/${ir.packageName.replace('.', '/')}").apply { mkdirs() }
            val classesDir = File(workDir, "classes").apply { mkdirs() }
            val dexDir = File(workDir, "dex").apply { mkdirs() }

            val manifestFile = File(workDir, "AndroidManifest.xml").apply {
                writeText(buildManifestXml(ir), Charsets.UTF_8)
            }
            File(resDir, "strings.xml").writeText(
                "<resources><string name=\"app_name\">${escapeXml(ir.name)}</string></resources>",
                Charsets.UTF_8
            )
            File(resDir, "styles.xml").writeText(
                """
                <resources>
                    <style name="KodraTheme" parent="@android:style/Theme.DeviceDefault.NoActionBar">
                        <item name="android:windowBackground">${ir.backgroundColor}</item>
                    </style>
                </resources>
                """.trimIndent(),
                Charsets.UTF_8
            )
            File(assetsDir, "kodra_app.json").writeText(IrJsonSerializer.toJson(ir), Charsets.UTF_8)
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
            val safeName = request.projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_").lowercase().ifBlank { "kodra_app" }
            val signedApk = File(fileManager.exportsRoot, "${safeName}_${request.buildType.name.lowercase()}.apk")
            val (privateKey, certChain) = loadOrGenerateDebugKey()
            val signerConfig = ApkSigner.SignerConfig.Builder("kodra_debug", privateKey, certChain).build()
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

    private fun buildManifestXml(ir: IrApp): String = """
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="${ir.packageName}"
    android:versionCode="${ir.versionCode}"
    android:versionName="${ir.versionName}">
    <uses-sdk android:minSdkVersion="${ir.minSdk.coerceAtLeast(24)}" android:targetSdkVersion="35" />
    <application
        android:label="@string/app_name"
        android:allowBackup="true"
        android:supportsRtl="true"
        android:theme="@style/KodraTheme">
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
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {
    private JSONObject appJson;
    private Map<String, Object> state = new HashMap<String, Object>();
    private List<String> backStack = new ArrayList<String>();
    private String currentScreenId;
    private int primaryColor = Color.parseColor("#22D3EE");
    private int bgColor = Color.parseColor("#0B0F14");
    private int surfaceColor = Color.parseColor("#151C26");
    private int textColor = Color.parseColor("#E6EDF3");
    private LinearLayout rootContainer;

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
        for (int i = 0; i < arr.length(); i++) {
            JSONObject slot = arr.optJSONObject(i);
            if (slot != null) {
                state.put(slot.optString("name"), evalExpr(slot.optJSONObject("initial")));
            }
        }
    }

    private void renderCurrentScreen() {
        rootContainer.removeAllViews();
        JSONObject screen = findScreen(currentScreenId);
        if (screen == null) return;

        // Top Bar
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
    }

    private View buildWidget(final JSONObject w) {
        if (w == null) return null;
        JSONObject vis = w.optJSONObject("visibleIf");
        if (vis != null && !toBool(evalExpr(vis))) return null;
        String kind = w.optString("kind");

        if ("heading".equals(kind)) {
            TextView tv = new TextView(this);
            tv.setText(fmt(evalExpr(w.has("value") ? w.optJSONObject("value") : w.optJSONObject("text"))));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, w.optInt("sizeSp", 24));
            tv.setTypeface(null, Typeface.BOLD);
            tv.setTextColor(w.has("color") ? parseColor(w.optString("color"), textColor) : textColor);
            return tv;
        } else if ("text".equals(kind)) {
            TextView tv = new TextView(this);
            tv.setText(fmt(evalExpr(w.has("value") ? w.optJSONObject("value") : w.optJSONObject("text"))));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, w.optInt("sizeSp", 15));
            tv.setTextColor(w.has("color") ? parseColor(w.optString("color"), textColor) : textColor);
            return tv;
        } else if ("badge".equals(kind)) {
            TextView tv = new TextView(this);
            tv.setText(fmt(evalExpr(w.has("value") ? w.optJSONObject("value") : w.optJSONObject("text"))));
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
            btn.setText(fmt(evalExpr(w.has("text") ? w.optJSONObject("text") : w.optJSONObject("value"))));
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
                    runInstructions(w.optJSONArray("onClick"));
                }
            });
            return btn;
        } else if ("input".equals(kind)) {
            final String bind = w.optString("binding");
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            TextView label = new TextView(this);
            label.setText(fmt(evalExpr(w.optJSONObject("text"))));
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
            label.setText(fmt(evalExpr(w.optJSONObject("text"))));
            label.setTextColor(textColor);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Switch sw = new Switch(this);
            sw.setChecked(toBool(state.get(bind)));
            sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    state.put(bind, isChecked);
                    runInstructions(w.optJSONArray("onClick"));
                    renderCurrentScreen();
                }
            });
            row.addView(sw);
            return row;
        } else if ("progress".equals(kind)) {
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            int val = (int) Math.max(0, Math.min(100, toDouble(evalExpr(w.optJSONObject("value")))));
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
                hdr.setText(fmt(evalExpr(w.optJSONObject("text"))));
                hdr.setTextColor(textColor);
                hdr.setTypeface(null, Typeface.BOLD);
                hdr.setPadding(0, 0, 0, dp(6));
                col.addView(hdr);
            }
            JSONArray items = w.optJSONArray("items");
            if (items != null) {
                for (int i = 0; i < items.length(); i++) {
                    TextView tv = new TextView(this);
                    tv.setText(fmt(evalExpr(items.optJSONObject(i))));
                    tv.setTextColor(textColor);
                    tv.setPadding(dp(12), dp(10), dp(12), dp(10));
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(surfaceColor);
                    bg.setCornerRadius(dp(8));
                    tv.setBackground(bg);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.bottomMargin = dp(6);
                    col.addView(tv, lp);
                }
            }
            return col;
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

    private void runInstructions(JSONArray list) {
        if (list == null) return;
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
                popBack();
            } else if ("store".equals(op)) {
                state.put(ins.optString("name"), evalExpr(ins.optJSONObject("val")));
            } else if ("add".equals(op)) {
                String name = ins.optString("name");
                double cur = toDouble(state.get(name));
                double d = toDouble(evalExpr(ins.optJSONObject("delta")));
                state.put(name, (state.get(name) instanceof Integer) ? (int)(cur + d) : (cur + d));
            } else if ("sub".equals(op)) {
                String name = ins.optString("name");
                double cur = toDouble(state.get(name));
                double d = toDouble(evalExpr(ins.optJSONObject("delta")));
                state.put(name, (state.get(name) instanceof Integer) ? (int)(cur - d) : (cur - d));
            } else if ("toggle".equals(op)) {
                String name = ins.optString("name");
                state.put(name, !toBool(state.get(name)));
            } else if ("alert".equals(op)) {
                new AlertDialog.Builder(this)
                        .setTitle(ins.optString("title", "Alert"))
                        .setMessage(fmt(evalExpr(ins.optJSONObject("msg"))))
                        .setPositiveButton("OK", null)
                        .show();
            } else if ("reset".equals(op)) {
                initState();
            } else if ("call".equals(op)) {
                JSONObject fns = appJson.optJSONObject("functions");
                if (fns != null) runInstructions(fns.optJSONArray(ins.optString("name")));
            } else if ("br".equals(op)) {
                boolean cond = toBool(evalExpr(ins.optJSONObject("cond")));
                runInstructions(ins.optJSONArray(cond ? "then" : "else"));
            }
        }
        renderCurrentScreen();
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

    private Object evalExpr(JSONObject e) {
        if (e == null) return null;
        String k = e.optString("k");
        if ("str".equals(k)) return e.optString("v", "");
        if ("num".equals(k)) return e.optBoolean("int", false) ? e.optInt("v", 0) : e.optDouble("v", 0.0);
        if ("bool".equals(k)) return e.optBoolean("v", false);
        if ("load".equals(k)) return state.get(e.optString("name"));
        if ("concat".equals(k)) {
            StringBuilder sb = new StringBuilder();
            JSONArray parts = e.optJSONArray("parts");
            if (parts != null) for (int i = 0; i < parts.length(); i++) sb.append(fmt(evalExpr(parts.optJSONObject(i))));
            return sb.toString();
        }
        if ("un".equals(k)) {
            String op = e.optString("op");
            Object inner = evalExpr(e.optJSONObject("e"));
            if ("!".equals(op)) return !toBool(inner);
            if ("-".equals(op)) return -toDouble(inner);
            return inner;
        }
        if ("bin".equals(k)) {
            String op = e.optString("op");
            Object l = evalExpr(e.optJSONObject("l"));
            Object r = evalExpr(e.optJSONObject("r"));
            if ("+".equals(op)) return (l instanceof String || r instanceof String) ? (fmt(l) + fmt(r)) : (toDouble(l) + toDouble(r));
            if ("-".equals(op)) return toDouble(l) - toDouble(r);
            if ("*".equals(op)) return toDouble(l) * toDouble(r);
            if ("/".equals(op)) { double d = toDouble(r); return d == 0 ? 0.0 : toDouble(l) / d; }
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
