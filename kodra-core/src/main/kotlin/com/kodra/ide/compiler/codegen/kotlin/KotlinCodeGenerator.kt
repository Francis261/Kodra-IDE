package com.kodra.ide.compiler.codegen.kotlin

import com.kodra.ide.compiler.ast.KodraType
import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.compiler.ir.IrExpr
import com.kodra.ide.compiler.ir.IrInstruction
import com.kodra.ide.compiler.ir.IrScreen
import com.kodra.ide.compiler.ir.IrWidget

/**
 * Generates clean, idiomatic, compilable Jetpack Compose Kotlin code from Kodra Typed IR v1.4.
 */
object KotlinCodeGenerator {

    fun generateFiles(ir: IrApp): Map<String, String> {
        val pkgPath = ir.packageName.replace('.', '/')
        val files = linkedMapOf<String, String>()
        files["app/src/main/java/$pkgPath/MainActivity.kt"] = generateMainActivity(ir)
        files["app/src/main/java/$pkgPath/ui/theme/Theme.kt"] = generateTheme(ir)
        files["app/src/main/java/$pkgPath/state/AppState.kt"] = generateAppState(ir)
        ir.screens.forEach { screen ->
            val cls = screenClassName(screen.id)
            files["app/src/main/java/$pkgPath/ui/screens/$cls.kt"] = generateScreen(ir, screen)
        }
        return files
    }

    fun generateCombinedPreview(ir: IrApp): String = buildString {
        generateFiles(ir).forEach { (path, content) ->
            appendLine("// ══════════════════════════════════════════════")
            appendLine("// FILE: $path")
            appendLine("// ══════════════════════════════════════════════")
            appendLine(content)
            appendLine()
        }
    }

    private fun generateMainActivity(ir: IrApp): String = buildString {
        appendLine("package ${ir.packageName}")
        appendLine()
        appendLine("import android.os.Bundle")
        appendLine("import android.widget.Toast")
        appendLine("import androidx.activity.ComponentActivity")
        appendLine("import androidx.activity.compose.setContent")
        appendLine("import androidx.activity.enableEdgeToEdge")
        appendLine("import androidx.compose.foundation.layout.fillMaxSize")
        appendLine("import androidx.compose.foundation.layout.padding")
        appendLine("import androidx.activity.compose.rememberLauncherForActivityResult")
        appendLine("import androidx.activity.result.PickVisualMediaRequest")
        appendLine("import androidx.activity.result.contract.ActivityResultContracts")
        appendLine("import androidx.compose.material3.AlertDialog")
        appendLine("import androidx.compose.material3.NavigationBar")
        appendLine("import androidx.compose.material3.NavigationBarItem")
        appendLine("import androidx.compose.material3.Scaffold")
        appendLine("import androidx.compose.material3.SnackbarHost")
        appendLine("import androidx.compose.material3.SnackbarHostState")
        appendLine("import androidx.compose.material3.Text")
        appendLine("import androidx.compose.material3.TextButton")
        appendLine("import androidx.compose.runtime.LaunchedEffect")
        appendLine("import androidx.compose.runtime.collectAsState")
        appendLine("import androidx.compose.runtime.getValue")
        appendLine("import androidx.compose.runtime.remember")
        appendLine("import androidx.compose.ui.Modifier")
        appendLine("import androidx.compose.ui.hapticfeedback.HapticFeedbackType")
        appendLine("import androidx.compose.ui.platform.LocalHapticFeedback")
        appendLine("import androidx.lifecycle.viewmodel.compose.viewModel")
        appendLine("import ${ir.packageName}.state.AppViewModel")
        ir.screens.forEach { s ->
            appendLine("import ${ir.packageName}.ui.screens.${screenClassName(s.id)}")
        }
        appendLine("import ${ir.packageName}.ui.theme.KodraGeneratedTheme")
        appendLine()
        appendLine("class MainActivity : ComponentActivity() {")
        appendLine("    override fun onCreate(savedInstanceState: Bundle?) {")
        appendLine("        super.onCreate(savedInstanceState)")
        appendLine("        enableEdgeToEdge()")
        appendLine("        setContent {")
        appendLine("            KodraGeneratedTheme {")
        appendLine("                val vm: AppViewModel = viewModel()")
        appendLine("                val state by vm.state.collectAsState()")
        appendLine("                val haptic = LocalHapticFeedback.current")
        appendLine("                val snackbarHostState = remember { SnackbarHostState() }")
        appendLine("                val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->")
        appendLine("                    vm.onMediaPicked(uri?.toString())")
        appendLine("                }")
        appendLine("                LaunchedEffect(Unit) { vm.attachContext(applicationContext); vm.onAppStart() }")
        appendLine("                LaunchedEffect(state.toastMessage) {")
        appendLine("                    state.toastMessage?.let { msg ->")
        appendLine("                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()")
        appendLine("                        vm.dismissToast()")
        appendLine("                    }")
        appendLine("                }")
        appendLine("                LaunchedEffect(state.hapticTrigger) {")
        appendLine("                    state.hapticTrigger?.let { style ->")
        appendLine("                        val type = if (style == \"heavy\" || style == \"error\") HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove")
        appendLine("                        haptic.performHapticFeedback(type)")
        appendLine("                        vm.dismissHaptic()")
        appendLine("                    }")
        appendLine("                }")
        appendLine("                LaunchedEffect(state.pickMediaRequest) {")
        appendLine("                    state.pickMediaRequest?.let { req ->")
        appendLine("                        val mediaType = when (req.mediaType.lowercase()) {")
        appendLine("                            \"video\" -> ActivityResultContracts.PickVisualMedia.VideoOnly")
        appendLine("                            \"any\" -> ActivityResultContracts.PickVisualMedia.ImageAndVideo")
        appendLine("                            else -> ActivityResultContracts.PickVisualMedia.ImageOnly")
        appendLine("                        }")
        appendLine("                        mediaPicker.launch(PickVisualMediaRequest(mediaType))")
        appendLine("                    }")
        appendLine("                }")
        appendLine("                LaunchedEffect(state.clipboardPayload) {")
        appendLine("                    state.clipboardPayload?.let { text ->")
        appendLine("                        val cm = getSystemService(android.content.ClipboardManager::class.java)")
        appendLine("                        cm?.setPrimaryClip(android.content.ClipData.newPlainText(\"Kodra\", text))")
        appendLine("                        vm.dismissClipboard()")
        appendLine("                    }")
        appendLine("                }")
        appendLine("                LaunchedEffect(state.sharePayload) {")
        appendLine("                    state.sharePayload?.let { (title, text) ->")
        appendLine("                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {")
        appendLine("                            type = \"text/plain\"")
        appendLine("                            putExtra(android.content.Intent.EXTRA_TEXT, text)")
        appendLine("                        }")
        appendLine("                        startActivity(android.content.Intent.createChooser(send, title))")
        appendLine("                        vm.dismissShare()")
        appendLine("                    }")
        appendLine("                }")
        appendLine("                Scaffold(")
        appendLine("                    modifier = Modifier.fillMaxSize(),")
        appendLine("                    snackbarHost = { SnackbarHost(snackbarHostState) },")
        if (ir.bottomNav.isNotEmpty()) {
            appendLine("                    bottomBar = {")
            appendLine("                        NavigationBar {")
            ir.bottomNav.forEach { nav ->
                appendLine("                            NavigationBarItem(")
                appendLine("                                selected = state.currentScreen == \"${nav.screenId}\",")
                appendLine("                                onClick = { vm.navigate(\"${nav.screenId}\") },")
                appendLine("                                icon = { Text(\"•\") },")
                appendLine("                                label = { Text(\"${escapeKt(nav.label)}\") }")
                appendLine("                            )")
            }
            appendLine("                        }")
            appendLine("                    }")
        }
        appendLine("                ) { innerPadding ->")
        appendLine("                    val screenModifier = Modifier.padding(innerPadding)")
        appendLine("                    when (state.currentScreen) {")
        ir.screens.forEach { s ->
            val cls = screenClassName(s.id)
            appendLine("                        \"${s.id}\" -> $cls(vm = vm, state = state, modifier = screenModifier)")
        }
        appendLine("                        else -> ${screenClassName(ir.startScreen)}(vm = vm, state = state, modifier = screenModifier)")
        appendLine("                    }")
        appendLine("                    state.alert?.let { alert ->")
        appendLine("                        AlertDialog(")
        appendLine("                            onDismissRequest = { vm.dismissAlert() },")
        appendLine("                            title = { Text(alert.title) },")
        appendLine("                            text = { Text(alert.message) },")
        appendLine("                            confirmButton = {")
        appendLine("                                TextButton(onClick = { vm.dismissAlert() }) { Text(\"OK\") }")
        appendLine("                            }")
        appendLine("                        )")
        appendLine("                    }")
        appendLine("                }")
        appendLine("            }")
        appendLine("        }")
        appendLine("    }")
        appendLine("}")
    }

    private fun generateTheme(ir: IrApp): String = buildString {
        appendLine("package ${ir.packageName}.ui.theme")
        appendLine()
        appendLine("import androidx.compose.material3.MaterialTheme")
        appendLine("import androidx.compose.material3.darkColorScheme")
        appendLine("import androidx.compose.material3.lightColorScheme")
        appendLine("import androidx.compose.runtime.Composable")
        appendLine("import androidx.compose.ui.graphics.Color")
        appendLine()
        val schemeBuilder = if (ir.darkMode) "darkColorScheme" else "lightColorScheme"
        appendLine("private val AppColors = $schemeBuilder(")
        appendLine("    primary = Color(${toArgbLong(ir.primaryColor)}),")
        appendLine("    secondary = Color(${toArgbLong(ir.secondaryColor)}),")
        appendLine("    background = Color(${toArgbLong(ir.backgroundColor)}),")
        appendLine("    surface = Color(${toArgbLong(ir.surfaceColor)})")
        appendLine(")")
        appendLine()
        appendLine("@Composable")
        appendLine("fun KodraGeneratedTheme(content: @Composable () -> Unit) {")
        appendLine("    MaterialTheme(colorScheme = AppColors, content = content)")
        appendLine("}")
    }

    private fun generateAppState(ir: IrApp): String = buildString {
        appendLine("package ${ir.packageName}.state")
        appendLine()
        appendLine("import android.content.Context")
        appendLine("import android.util.Log")
        appendLine("import androidx.lifecycle.ViewModel")
        appendLine("import androidx.lifecycle.viewModelScope")
        appendLine("import kotlinx.coroutines.Dispatchers")
        appendLine("import kotlinx.coroutines.delay")
        appendLine("import kotlinx.coroutines.launch")
        appendLine("import kotlinx.coroutines.flow.MutableStateFlow")
        appendLine("import kotlinx.coroutines.flow.StateFlow")
        appendLine("import kotlinx.coroutines.flow.asStateFlow")
        appendLine("import kotlinx.coroutines.flow.update")
        appendLine("import java.net.HttpURLConnection")
        appendLine("import java.net.URL")
        appendLine("import kotlin.math.*")
        appendLine()
        appendLine("data class AlertPayload(val title: String, val message: String)")
        appendLine("data class MediaPickRequest(val targetVar: String, val mediaType: String, val onPicked: (String) -> Unit)")
        ir.enums.forEach { e ->
            val vals = e.values.joinToString(", ") { it.replace(Regex("[^a-zA-Z0-9_]"), "_").uppercase() }
            appendLine("enum class ${sanitizeId(e.name).replaceFirstChar { it.uppercase() }} { $vals }")
        }
        ir.models.forEach { m ->
            val fields = m.fields.joinToString(", ") { "val ${sanitizeId(it.name)}: ${kotlinTypeFor(it.type, it.nullable)}" }
            appendLine("data class ${sanitizeId(m.name).replaceFirstChar { it.uppercase() }}($fields)")
        }
        appendLine()
        appendLine("object KodraStdLib {")
        appendLine("    fun abs(v: Number): Double = kotlin.math.abs(v.toDouble())")
        appendLine("    fun min(a: Number, b: Number): Double = kotlin.math.min(a.toDouble(), b.toDouble())")
        appendLine("    fun max(a: Number, b: Number): Double = kotlin.math.max(a.toDouble(), b.toDouble())")
        appendLine("    fun pow(a: Number, b: Number): Double = a.toDouble().pow(b.toDouble())")
        appendLine("    fun round(v: Number): Int = v.toDouble().roundToInt()")
        appendLine("    fun floor(v: Number): Double = kotlin.math.floor(v.toDouble())")
        appendLine("    fun ceil(v: Number): Double = kotlin.math.ceil(v.toDouble())")
        appendLine("    fun sqrt(v: Number): Double = kotlin.math.sqrt(v.toDouble())")
        appendLine("    fun clamp(v: Number, lo: Number, hi: Number): Double = v.toDouble().coerceIn(lo.toDouble(), hi.toDouble())")
        appendLine("    fun len(v: Any?): Int = when (v) {")
        appendLine("        is String -> v.length")
        appendLine("        is Collection<*> -> v.size")
        appendLine("        is Map<*, *> -> v.size")
        appendLine("        else -> 0")
        appendLine("    }")
        appendLine("    fun isEmpty(v: Any?): Boolean = len(v) == 0")
        appendLine("    fun upper(v: Any?): String = v?.toString()?.uppercase().orEmpty()")
        appendLine("    fun lower(v: Any?): String = v?.toString()?.lowercase().orEmpty()")
        appendLine("    fun trim(v: Any?): String = v?.toString()?.trim().orEmpty()")
        appendLine("    fun contains(target: Any?, q: Any?): Boolean = when (target) {")
        appendLine("        is String -> target.contains(q?.toString().orEmpty())")
        appendLine("        is Collection<*> -> target.contains(q)")
        appendLine("        else -> false")
        appendLine("    }")
        appendLine("    fun startsWith(s: Any?, p: Any?): Boolean = s?.toString()?.startsWith(p?.toString().orEmpty()) == true")
        appendLine("    fun endsWith(s: Any?, p: Any?): Boolean = s?.toString()?.endsWith(p?.toString().orEmpty()) == true")
        appendLine("    fun replace(s: Any?, old: Any?, new: Any?): String = s?.toString()?.replace(old?.toString().orEmpty(), new?.toString().orEmpty()).orEmpty()")
        appendLine("    fun split(s: Any?, d: Any?): List<String> = s?.toString()?.split(d?.toString().orEmpty()).orEmpty()")
        appendLine("    fun join(list: Any?, sep: Any?): String = (list as? Collection<*>)?.joinToString(sep?.toString().orEmpty()) ?: list?.toString().orEmpty()")
        appendLine("    fun first(list: Any?): Any? = (list as? List<*>)?.firstOrNull()")
        appendLine("    fun last(list: Any?): Any? = (list as? List<*>)?.lastOrNull()")
        appendLine("    fun containsKey(map: Any?, key: Any?): Boolean = (map as? Map<*, *>)?.containsKey(key?.toString()) == true")
        appendLine("    fun toInt(v: Any?): Int = (v as? Number)?.toInt() ?: v?.toString()?.toIntOrNull() ?: 0")
        appendLine("    fun toNumber(v: Any?): Double = (v as? Number)?.toDouble() ?: v?.toString()?.toDoubleOrNull() ?: 0.0")
        appendLine("    fun toStringVal(v: Any?): String = v?.toString().orEmpty()")
        appendLine("    fun toBool(v: Any?): Boolean = when (v) {")
        appendLine("        is Boolean -> v")
        appendLine("        is Number -> v.toDouble() != 0.0")
        appendLine("        else -> v?.toString().equals(\"true\", ignoreCase = true)")
        appendLine("    }")
        appendLine("    fun indexGet(target: Any?, index: Any?): Any? = when (target) {")
        appendLine("        is List<*> -> target.getOrNull((index as? Number)?.toInt() ?: -1)")
        appendLine("        is Map<*, *> -> target[index?.toString()]")
        appendLine("        is String -> (index as? Number)?.toInt()?.let { if (it in target.indices) target[it].toString() else null }")
        appendLine("        else -> null")
        appendLine("    }")
        appendLine("    fun memberGet(target: Any?, member: String): Any? = when (member) {")
        appendLine("        \"length\", \"size\" -> len(target)")
        appendLine("        \"isEmpty\" -> isEmpty(target)")
        appendLine("        else -> (target as? Map<*, *>)?.get(member)")
        appendLine("    }")
        appendLine("    fun distinct(list: Any?): List<Any?> = (list as? List<*>)?.distinct().orEmpty()")
        appendLine("    fun reverse(list: Any?): List<Any?> = (list as? List<*>)?.reversed().orEmpty()")
        appendLine("    fun slice(list: Any?, from: Any?, to: Any?): List<Any?> {")
        appendLine("        val src = list as? List<*> ?: return emptyList()")
        appendLine("        val lo = ((from as? Number)?.toInt() ?: 0).coerceIn(0, src.size)")
        appendLine("        val hi = ((to as? Number)?.toInt() ?: src.size).coerceIn(lo, src.size)")
        appendLine("        return src.subList(lo, hi)")
        appendLine("    }")
        appendLine("    fun map(list: Any?, op: Any?): List<Any?> {")
        appendLine("        val src = list as? List<*> ?: return emptyList()")
        appendLine("        val name = op?.toString().orEmpty()")
        appendLine("        return src.map { item -> when (name) { \"upper\" -> upper(item); \"lower\" -> lower(item); \"trim\" -> trim(item); \"double\" -> (toNumber(item) * 2.0); \"square\" -> (toNumber(item) * toNumber(item)); \"len\" -> len(item); \"toString\" -> toStringVal(item); \"toInt\" -> toInt(item); else -> (item as? Map<*, *>)?.get(name) ?: item } }")
        appendLine("    }")
        appendLine("    fun filter(list: Any?, pred: Any?): List<Any?> {")
        appendLine("        val src = list as? List<*> ?: return emptyList()")
        appendLine("        val name = pred?.toString().orEmpty()")
        appendLine("        return src.filter { item -> evalPred(item, name) }")
        appendLine("    }")
        appendLine("    fun find(list: Any?, pred: Any?): Any? {")
        appendLine("        val src = list as? List<*> ?: return null")
        appendLine("        val name = pred?.toString().orEmpty()")
        appendLine("        return src.firstOrNull { item -> evalPred(item, name) }")
        appendLine("    }")
        appendLine("    fun sortBy(list: Any?, key: Any?): List<Any?> {")
        appendLine("        val src = list as? List<*> ?: return emptyList()")
        appendLine("        val desc = key?.toString()?.equals(\"desc\", true) == true")
        appendLine("        val sorted = src.sortedWith(compareBy<Any?> { it?.toString().orEmpty() })")
        appendLine("        return if (desc) sorted.reversed() else sorted")
        appendLine("    }")
        appendLine("    fun reduce(list: Any?, initial: Any?, op: Any?): Any? {")
        appendLine("        val src = list as? List<*> ?: return initial")
        appendLine("        return when (op?.toString().orEmpty()) {")
        appendLine("            \"sum\", \"+\" -> src.fold(toNumber(initial)) { acc, el -> acc + toNumber(el) }")
        appendLine("            \"product\", \"*\" -> src.fold(toNumber(initial)) { acc, el -> acc * toNumber(el) }")
        appendLine("            \"join\", \"concat\" -> src.fold(initial?.toString().orEmpty()) { acc, el -> acc + el?.toString().orEmpty() }")
        appendLine("            \"max\" -> src.map { toNumber(it) }.maxOrNull() ?: toNumber(initial)")
        appendLine("            \"min\" -> src.map { toNumber(it) }.minOrNull() ?: toNumber(initial)")
        appendLine("            else -> initial")
        appendLine("        }")
        appendLine("    }")
        appendLine("    private fun evalPred(item: Any?, pred: String): Boolean = when {")
        appendLine("        pred == \"nonEmpty\" -> !isEmpty(item)")
        appendLine("        pred == \"positive\" -> toNumber(item) > 0.0")
        appendLine("        pred == \"even\" -> toInt(item) % 2 == 0")
        appendLine("        pred == \"odd\" -> toInt(item) % 2 != 0")
        appendLine("        pred.startsWith(\">\") -> toNumber(item) > (pred.drop(1).trim().toDoubleOrNull() ?: 0.0)")
        appendLine("        pred.startsWith(\"<\") -> toNumber(item) < (pred.drop(1).trim().toDoubleOrNull() ?: 0.0)")
        appendLine("        pred.startsWith(\"contains:\") -> item?.toString()?.contains(pred.removePrefix(\"contains:\"), true) == true")
        appendLine("        else -> item?.toString().equals(pred, true)")
        appendLine("    }")
        appendLine("}")
        appendLine()
        val mutableSlots = ir.stateSlots.filter { !it.isComputed }
        val computedSlots = ir.stateSlots.filter { it.isComputed }
        val computedNames = computedSlots.map { it.name }.toSet()
        val asyncFnNames = ir.functions.filter { it.isAsync }.map { it.name }.toSet()
        appendLine("data class AppUiState(")
        appendLine("    val currentScreen: String = \"${ir.startScreen}\",")
        appendLine("    val backStack: List<String> = emptyList(),")
        appendLine("    val alert: AlertPayload? = null,")
        appendLine("    val toastMessage: String? = null,")
        appendLine("    val hapticTrigger: String? = null,")
        appendLine("    val pickMediaRequest: MediaPickRequest? = null,")
        appendLine("    val clipboardPayload: String? = null,")
        val shareComma = if (mutableSlots.isNotEmpty()) "," else ""
        appendLine("    val sharePayload: Pair<String, String>? = null$shareComma")
        mutableSlots.forEachIndexed { idx, slot ->
            val comma = if (idx < mutableSlots.lastIndex) "," else ""
            val ktType = kotlinTypeFor(slot.type, slot.nullable)
            val initExpr = emitInitialForType(slot.initial, slot.type)
            appendLine("    val ${slot.name}: $ktType = $initExpr$comma")
        }
        if (computedSlots.isEmpty()) {
            appendLine(")")
        } else {
            appendLine(") {")
            computedSlots.forEach { slot ->
                val ktType = kotlinTypeFor(slot.type, slot.nullable)
                val bodyExpr = emitExpr(slot.initial, prefix = "this.", locals = emptySet())
                appendLine("    val ${slot.name}: $ktType get() = $bodyExpr")
            }
            appendLine("}")
        }
        appendLine()
        val userFnNames = ir.functions.map { it.name }.toSet()
        appendLine("class AppViewModel : ViewModel() {")
        appendLine("    private val _state = MutableStateFlow(AppUiState())")
        appendLine("    val state: StateFlow<AppUiState> = _state.asStateFlow()")
        appendLine("    private var appContext: Context? = null")
        appendLine("    fun attachContext(ctx: Context) { appContext = ctx.applicationContext }")
        appendLine("    fun triggerHaptic(style: String) { _state.update { it.copy(hapticTrigger = style) } }")
        appendLine("    fun dismissHaptic() { _state.update { it.copy(hapticTrigger = null) } }")
        appendLine("    fun requestPickMedia(targetVar: String, mediaType: String, onPicked: (String) -> Unit) { _state.update { it.copy(pickMediaRequest = MediaPickRequest(targetVar, mediaType, onPicked)) } }")
        appendLine("    fun onMediaPicked(uri: String?) {")
        appendLine("        val req = _state.value.pickMediaRequest ?: return")
        appendLine("        _state.update { it.copy(pickMediaRequest = null) }")
        appendLine("        if (uri != null) req.onPicked(uri)")
        appendLine("    }")
        appendLine("    fun storageWrite(key: String, value: String) {")
        appendLine("        appContext?.getSharedPreferences(\"kodra_kv\", Context.MODE_PRIVATE)?.edit()?.putString(key, value)?.apply()")
        appendLine("    }")
        appendLine("    fun storageRead(key: String, defaultVal: String): String =")
        appendLine("        appContext?.getSharedPreferences(\"kodra_kv\", Context.MODE_PRIVATE)?.getString(key, defaultVal) ?: defaultVal")
        appendLine()
        appendLine("    fun onAppStart() {")
        ir.onAppStart.forEach { emitInstruction(it, "        ", this, prefix = "_state.value.", locals = emptySet(), inFunction = true, userFnNames = userFnNames, asyncFnNames = asyncFnNames, computedNames = computedNames) }
        appendLine("    }")
        appendLine()
        appendLine("    fun navigate(screenId: String) {")
        appendLine("        _state.update { it.copy(backStack = it.backStack + it.currentScreen, currentScreen = screenId) }")
        appendLine("    }")
        appendLine()
        appendLine("    fun popBack() {")
        appendLine("        _state.update {")
        appendLine("            val prev = it.backStack.lastOrNull() ?: return@update it")
        appendLine("            it.copy(currentScreen = prev, backStack = it.backStack.dropLast(1))")
        appendLine("        }")
        appendLine("    }")
        appendLine()
        appendLine("    fun showAlert(title: String, message: String) {")
        appendLine("        _state.update { it.copy(alert = AlertPayload(title, message)) }")
        appendLine("    }")
        appendLine()
        appendLine("    fun dismissAlert() { _state.update { it.copy(alert = null) } }")
        appendLine()
        appendLine("    fun showToast(message: String) {")
        appendLine("        _state.update { it.copy(toastMessage = message) }")
        appendLine("    }")
        appendLine()
        appendLine("    fun dismissToast() { _state.update { it.copy(toastMessage = null) } }")
        appendLine()
        appendLine("    fun copyToClipboard(text: String) { _state.update { it.copy(clipboardPayload = text) } }")
        appendLine("    fun dismissClipboard() { _state.update { it.copy(clipboardPayload = null) } }")
        appendLine()
        appendLine("    fun shareText(title: String, text: String) { _state.update { it.copy(sharePayload = title to text) } }")
        appendLine("    fun dismissShare() { _state.update { it.copy(sharePayload = null) } }")
        appendLine()
        appendLine("    fun performHttp(method: String, urlStr: String, body: String?, onOk: (String) -> Unit, onErr: (String) -> Unit) {")
        appendLine("        viewModelScope.launch(Dispatchers.IO) {")
        appendLine("            try {")
        appendLine("                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {")
        appendLine("                    requestMethod = method")
        appendLine("                    connectTimeout = 8000")
        appendLine("                    readTimeout = 8000")
        appendLine("                    if (body != null && method == \"POST\") {")
        appendLine("                        doOutput = true")
        appendLine("                        setRequestProperty(\"Content-Type\", \"application/json\")")
        appendLine("                        outputStream.use { it.write(body.toByteArray()) }")
        appendLine("                    }")
        appendLine("                }")
        appendLine("                val resp = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()")
        appendLine("                launch(Dispatchers.Main) { onOk(resp) }")
        appendLine("            } catch (e: Exception) {")
        appendLine("                launch(Dispatchers.Main) { onErr(e.message ?: \"Network error\") }")
        appendLine("            }")
        appendLine("        }")
        appendLine("    }")
        appendLine()
        appendLine("    fun runDelayed(ms: Long, block: () -> Unit) {")
        appendLine("        viewModelScope.launch { delay(ms.coerceIn(0L, 60_000L)); block() }")
        appendLine("    }")
        appendLine()
        appendLine("    fun logMessage(level: String, message: String) {")
        appendLine("        when (level.lowercase()) {")
        appendLine("            \"error\" -> Log.e(\"KodraApp\", message)")
        appendLine("            \"warn\" -> Log.w(\"KodraApp\", message)")
        appendLine("            \"debug\" -> Log.d(\"KodraApp\", message)")
        appendLine("            else -> Log.i(\"KodraApp\", message)")
        appendLine("        }")
        appendLine("    }")
        appendLine()
        appendLine("    fun resetState() { _state.value = AppUiState(currentScreen = _state.value.currentScreen) }")
        appendLine()
        appendLine("    fun launchAsync(block: suspend () -> Unit) { viewModelScope.launch { block() } }")
        appendLine()
        appendLine("    fun update(transform: (AppUiState) -> AppUiState) { _state.update(transform) }")
        ir.functions.forEach { fn ->
            val paramsStr = fn.params.joinToString(", ") { p ->
                "${p.name}: ${kotlinTypeFor(p.type, p.nullable)}"
            }
            val retSuffix = if (fn.returnType != KodraType.VOID && fn.returnType != KodraType.UNKNOWN) ": ${kotlinTypeFor(fn.returnType, false)}" else ""
            val locals = fn.params.map { it.name }.toSet()
            val suspendKw = if (fn.isAsync) "suspend " else ""
            appendLine()
            appendLine("    ${suspendKw}fun ${sanitizeId(fn.name)}($paramsStr)$retSuffix {")
            fn.instructions.forEach { emitInstruction(it, "        ", this, prefix = "_state.value.", locals = locals, inFunction = true, userFnNames = userFnNames, asyncFnNames = asyncFnNames, computedNames = computedNames, inSuspend = fn.isAsync) }
            if (fn.returnType != KodraType.VOID && fn.returnType != KodraType.UNKNOWN && fn.instructions.lastOrNull() !is IrInstruction.Return) {
                val fallback = when (fn.returnType) {
                    KodraType.STRING -> "\"\""
                    KodraType.INT -> "0"
                    KodraType.LONG -> "0L"
                    KodraType.FLOAT -> "0f"
                    KodraType.NUMBER -> "0.0"
                    KodraType.BOOLEAN -> "false"
                    KodraType.ARRAY -> "emptyList()"
                    KodraType.OBJECT -> "emptyMap()"
                    else -> "null"
                }
                appendLine("        return $fallback")
            }
            appendLine("    }")
        }
        appendLine("}")
    }

    private fun generateScreen(ir: IrApp, screen: IrScreen): String = buildString {
        val cls = screenClassName(screen.id)
        appendLine("package ${ir.packageName}.ui.screens")
        appendLine()
        val userFnNames = ir.functions.map { it.name }.toSet()
        val asyncFnNames = ir.functions.filter { it.isAsync }.map { it.name }.toSet()
        val computedNames = ir.stateSlots.filter { it.isComputed }.map { it.name }.toSet()
        val hasCanvas = screen.widgets.any { containsWidgetKind(it, "canvas") }
        appendLine("import androidx.compose.foundation.background")
        if (hasCanvas) appendLine("import androidx.compose.foundation.Canvas")
        appendLine("import androidx.compose.foundation.clickable")
        appendLine("import androidx.compose.foundation.layout.*")
        appendLine("import androidx.compose.foundation.rememberScrollState")
        appendLine("import androidx.compose.foundation.verticalScroll")
        appendLine("import androidx.compose.material3.*")
        appendLine("import androidx.compose.runtime.*")
        appendLine("import androidx.compose.ui.Alignment")
        appendLine("import androidx.compose.ui.Modifier")
        if (hasCanvas) {
            appendLine("import androidx.compose.ui.geometry.Offset")
            appendLine("import androidx.compose.ui.geometry.Size")
            appendLine("import androidx.compose.ui.graphics.Path")
            appendLine("import androidx.compose.ui.graphics.drawscope.Stroke")
            appendLine("import kotlin.math.cos")
            appendLine("import kotlin.math.sin")
            appendLine("import kotlin.math.tan")
        }
        appendLine("import androidx.compose.ui.graphics.Color")
        appendLine("import androidx.compose.ui.unit.dp")
        appendLine("import androidx.compose.ui.unit.sp")
        appendLine("import ${ir.packageName}.state.AppUiState")
        appendLine("import ${ir.packageName}.state.AppViewModel")
        appendLine("import ${ir.packageName}.state.KodraStdLib")
        appendLine()
        appendLine("@Composable")
        appendLine("fun $cls(")
        appendLine("    vm: AppViewModel,")
        appendLine("    state: AppUiState,")
        appendLine("    modifier: Modifier = Modifier")
        appendLine(") {")
        if (screen.onScreenEnter.isNotEmpty()) {
            appendLine("    LaunchedEffect(Unit) {")
            screen.onScreenEnter.forEach { emitInstruction(it, "        ", this, prefix = "state.", locals = emptySet(), inFunction = false, userFnNames = userFnNames, asyncFnNames = asyncFnNames, computedNames = computedNames) }
            appendLine("    }")
        }
        if (screen.onScreenExit.isNotEmpty()) {
            appendLine("    DisposableEffect(Unit) {")
            appendLine("        onDispose {")
            screen.onScreenExit.forEach { emitInstruction(it, "            ", this, prefix = "state.", locals = emptySet(), inFunction = false, userFnNames = userFnNames, asyncFnNames = asyncFnNames, computedNames = computedNames) }
            appendLine("        }")
            appendLine("    }")
        }
        val bgMod = screen.backgroundColor?.let { ".background(Color(${toArgbLong(it)}))" } ?: ""
        val scrollMod = if (screen.scrollable) ".verticalScroll(rememberScrollState())" else ""
        appendLine("    Column(")
        appendLine("        modifier = modifier")
        appendLine("            .fillMaxSize()")
        if (bgMod.isNotEmpty()) appendLine("            $bgMod")
        appendLine("            $scrollMod")
        appendLine("            .padding(${screen.paddingDp}.dp),")
        appendLine("        verticalArrangement = Arrangement.spacedBy(12.dp)")
        appendLine("    ) {")
        screen.widgets.forEach { w -> emitWidget(w, "        ", this, userFnNames, asyncFnNames, computedNames) }
        appendLine("    }")
        appendLine("}")
    }

    private fun containsWidgetKind(w: IrWidget, kind: String): Boolean =
        w.kind.equals(kind, ignoreCase = true) || w.children.any { containsWidgetKind(it, kind) }

    private fun emitWidget(
        w: IrWidget,
        indent: String,
        sb: StringBuilder,
        userFnNames: Set<String> = emptySet(),
        asyncFnNames: Set<String> = emptySet(),
        computedNames: Set<String> = emptySet()
    ) {
        val wrapped = w.visibleIf != null
        val innerIndent = if (wrapped) "$indent    " else indent
        if (wrapped) {
            sb.appendLine("${indent}if (${emitExpr(w.visibleIf!!)}) {")
        }
        when (w.kind) {
            "heading" -> {
                val txt = w.value ?: w.text ?: IrExpr.ConstString("")
                val sp = w.sizeSp ?: 24
                sb.appendLine("${innerIndent}Text(text = ${emitAsString(txt)}, style = MaterialTheme.typography.headlineMedium, fontSize = $sp.sp)")
            }
            "text" -> {
                val txt = w.value ?: w.text ?: IrExpr.ConstString("")
                val sp = w.sizeSp
                val sizeArg = if (sp != null) ", fontSize = $sp.sp" else ""
                sb.appendLine("${innerIndent}Text(text = ${emitAsString(txt)}, style = MaterialTheme.typography.bodyLarge$sizeArg)")
            }
            "button" -> {
                val label = w.text ?: w.value ?: IrExpr.ConstString("Button")
                val composable = when (w.variant?.lowercase()) {
                    "outlined", "secondary" -> "OutlinedButton"
                    "text" -> "TextButton"
                    else -> "Button"
                }
                sb.appendLine("${innerIndent}$composable(onClick = {")
                w.onClick.forEach { emitInstruction(it, "$innerIndent    ", sb, prefix = "state.", locals = emptySet(), inFunction = false, userFnNames = userFnNames, asyncFnNames = asyncFnNames, computedNames = computedNames) }
                sb.appendLine("${innerIndent}}) {")
                sb.appendLine("${innerIndent}    Text(text = ${emitAsString(label)})")
                sb.appendLine("${innerIndent}}")
            }
            "input" -> {
                val bind = w.binding ?: "input"
                val label = w.text ?: IrExpr.ConstString(bind)
                sb.appendLine("${innerIndent}OutlinedTextField(")
                sb.appendLine("${innerIndent}    value = state.$bind.toString(),")
                sb.appendLine("${innerIndent}    onValueChange = { value -> vm.update { it.copy($bind = value) } },")
                sb.appendLine("${innerIndent}    label = { Text(${emitAsString(label)}) },")
                sb.appendLine("${innerIndent}    modifier = Modifier.fillMaxWidth()")
                sb.appendLine("${innerIndent})")
            }
            "toggle" -> {
                val bind = w.binding ?: "enabled"
                val label = w.text ?: IrExpr.ConstString(bind)
                sb.appendLine("${innerIndent}Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {")
                sb.appendLine("${innerIndent}    Text(${emitAsString(label)})")
                sb.appendLine("${innerIndent}    Switch(checked = state.$bind, onCheckedChange = { checked -> vm.update { it.copy($bind = checked) } })")
                sb.appendLine("${innerIndent}}")
            }
            "card" -> {
                sb.appendLine("${innerIndent}Card(modifier = Modifier.fillMaxWidth()) {")
                sb.appendLine("${innerIndent}    Column(modifier = Modifier.padding(${w.paddingDp ?: 16}.dp), verticalArrangement = Arrangement.spacedBy(${w.spacingDp ?: 8}.dp)) {")
                w.children.forEach { emitWidget(it, "$innerIndent        ", sb, userFnNames, asyncFnNames, computedNames) }
                sb.appendLine("${innerIndent}    }")
                sb.appendLine("${innerIndent}}")
            }
            "column" -> {
                sb.appendLine("${innerIndent}Column(verticalArrangement = Arrangement.spacedBy(${w.spacingDp ?: 8}.dp)) {")
                w.children.forEach { emitWidget(it, "$innerIndent    ", sb, userFnNames, asyncFnNames, computedNames) }
                sb.appendLine("${innerIndent}}")
            }
            "row" -> {
                sb.appendLine("${innerIndent}Row(horizontalArrangement = Arrangement.spacedBy(${w.spacingDp ?: 8}.dp), verticalAlignment = Alignment.CenterVertically) {")
                w.children.forEach { emitWidget(it, "$innerIndent    ", sb, userFnNames, asyncFnNames, computedNames) }
                sb.appendLine("${innerIndent}}")
            }
            "badge" -> {
                val label = w.value ?: w.text ?: IrExpr.ConstString("BADGE")
                sb.appendLine("${innerIndent}AssistChip(onClick = {}, label = { Text(${emitAsString(label)}) })")
            }
            "progress" -> {
                val pExpr = w.value ?: IrExpr.ConstNumber(0.5, false)
                sb.appendLine("${innerIndent}LinearProgressIndicator(progress = { (${emitExpr(pExpr)}.toFloat() / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())")
            }
            "list" -> {
                w.text?.let {
                    sb.appendLine("${innerIndent}Text(text = ${emitAsString(it, userFnNames = userFnNames)}, style = MaterialTheme.typography.titleSmall)")
                }
                if (w.binding != null) {
                    val bind = w.binding
                    sb.appendLine("${innerIndent}state.$bind.forEachIndexed { index, item ->")
                    val rowText = if (w.itemTemplate != null) "\"${escapeKt(w.itemTemplate)}\"" else "item.toString()"
                    if (w.onClick.isNotEmpty()) {
                        sb.appendLine("${innerIndent}    Surface(modifier = Modifier.fillMaxWidth().clickable {")
                        w.onClick.forEach { emitInstruction(it, "$innerIndent        ", sb, prefix = "state.", locals = setOf("item", "index"), inFunction = false, userFnNames = userFnNames) }
                        sb.appendLine("${innerIndent}    }, tonalElevation = 2.dp) { Text(text = $rowText, modifier = Modifier.padding(12.dp)) }")
                    } else {
                        sb.appendLine("${innerIndent}    Surface(modifier = Modifier.fillMaxWidth(), tonalElevation = 2.dp) { Text(text = $rowText, modifier = Modifier.padding(12.dp)) }")
                    }
                    sb.appendLine("${innerIndent}}")
                } else {
                    w.items.forEach { item ->
                        sb.appendLine("${innerIndent}Surface(modifier = Modifier.fillMaxWidth(), tonalElevation = 2.dp) { Text(text = ${emitAsString(item, userFnNames = userFnNames)}, modifier = Modifier.padding(12.dp)) }")
                    }
                }
            }
            "image" -> {
                val url = w.value ?: IrExpr.ConstString("")
                val alt = w.text ?: IrExpr.ConstString("Image")
                val h = (w.heightDp ?: 160).coerceIn(48, 480)
                sb.appendLine("${innerIndent}Card(modifier = Modifier.fillMaxWidth().height($h.dp)) {")
                sb.appendLine("${innerIndent}    Box(modifier = Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {")
                sb.appendLine("${innerIndent}        Text(text = ${emitAsString(alt, userFnNames = userFnNames)} + \"\\n\" + ${emitAsString(url, userFnNames = userFnNames)})")
                sb.appendLine("${innerIndent}    }")
                sb.appendLine("${innerIndent}}")
            }
            "slider" -> {
                val bind = w.binding ?: "value"
                val minF = (w.minValue ?: 0.0).toFloat()
                val maxF = (w.maxValue ?: 100.0).toFloat()
                val label = w.text ?: IrExpr.ConstString(bind)
                sb.appendLine("${innerIndent}Text(text = ${emitAsString(label, userFnNames = userFnNames)} + \": \" + state.$bind)")
                sb.appendLine("${innerIndent}Slider(value = state.$bind.toFloat().coerceIn(${minF}f, ${maxF}f), valueRange = ${minF}f..${maxF}f, onValueChange = { value ->")
                sb.appendLine("${innerIndent}    vm.update { it.copy($bind = value.toInt()) }")
                w.onChange.forEach { emitInstruction(it, "$innerIndent    ", sb, prefix = "state.", locals = setOf("value"), inFunction = false, userFnNames = userFnNames) }
                sb.appendLine("${innerIndent}})")
            }
            "checkbox" -> {
                val bind = w.binding ?: "checked"
                val label = w.text ?: IrExpr.ConstString(bind)
                sb.appendLine("${innerIndent}Row(verticalAlignment = Alignment.CenterVertically) {")
                sb.appendLine("${innerIndent}    Checkbox(checked = state.$bind, onCheckedChange = { value ->")
                sb.appendLine("${innerIndent}        vm.update { it.copy($bind = value) }")
                w.onChange.forEach { emitInstruction(it, "$innerIndent        ", sb, prefix = "state.", locals = setOf("value"), inFunction = false, userFnNames = userFnNames) }
                sb.appendLine("${innerIndent}    })")
                sb.appendLine("${innerIndent}    Text(${emitAsString(label, userFnNames = userFnNames)})")
                sb.appendLine("${innerIndent}}")
            }
            "radio" -> {
                val bind = w.binding ?: "choice"
                w.text?.let { sb.appendLine("${innerIndent}Text(${emitAsString(it, userFnNames = userFnNames)}, style = MaterialTheme.typography.titleSmall)") }
                w.items.forEach { opt ->
                    val optStr = emitAsString(opt, userFnNames = userFnNames)
                    sb.appendLine("${innerIndent}Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable {")
                    sb.appendLine("${innerIndent}    val value = $optStr")
                    sb.appendLine("${innerIndent}    vm.update { it.copy($bind = value) }")
                    w.onChange.forEach { emitInstruction(it, "$innerIndent    ", sb, prefix = "state.", locals = setOf("value"), inFunction = false, userFnNames = userFnNames) }
                    sb.appendLine("${innerIndent}}) {")
                    sb.appendLine("${innerIndent}    RadioButton(selected = state.$bind == $optStr, onClick = null)")
                    sb.appendLine("${innerIndent}    Text($optStr)")
                    sb.appendLine("${innerIndent}}")
                }
            }
            "dropdown" -> {
                val bind = w.binding ?: "selected"
                val opts = w.items.joinToString(", ") { emitAsString(it, userFnNames = userFnNames) }
                sb.appendLine("${innerIndent}Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {")
                sb.appendLine("${innerIndent}    listOf($opts).forEach { opt ->")
                sb.appendLine("${innerIndent}        FilterChip(selected = state.$bind == opt, onClick = {")
                sb.appendLine("${innerIndent}            val value = opt")
                sb.appendLine("${innerIndent}            vm.update { it.copy($bind = value) }")
                w.onChange.forEach { emitInstruction(it, "$innerIndent            ", sb, prefix = "state.", locals = setOf("value"), inFunction = false, userFnNames = userFnNames) }
                sb.appendLine("${innerIndent}        }, label = { Text(opt) })")
                sb.appendLine("${innerIndent}    }")
                sb.appendLine("${innerIndent}}")
            }
            "tabs" -> {
                val bind = w.binding ?: "activeTab"
                val opts = w.items.joinToString(", ") { emitAsString(it, userFnNames = userFnNames) }
                sb.appendLine("${innerIndent}SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {")
                sb.appendLine("${innerIndent}    val tabItems = listOf($opts)")
                sb.appendLine("${innerIndent}    tabItems.forEachIndexed { idx, opt ->")
                sb.appendLine("${innerIndent}        SegmentedButton(selected = state.$bind == opt, onClick = {")
                sb.appendLine("${innerIndent}            val value = opt")
                sb.appendLine("${innerIndent}            vm.update { it.copy($bind = value) }")
                w.onChange.forEach { emitInstruction(it, "$innerIndent            ", sb, prefix = "state.", locals = setOf("value"), inFunction = false, userFnNames = userFnNames) }
                sb.appendLine("${innerIndent}        }, shape = SegmentedButtonDefaults.itemShape(idx, tabItems.size)) { Text(opt) }")
                sb.appendLine("${innerIndent}    }")
                sb.appendLine("${innerIndent}}")
            }
            "fab" -> {
                val label = w.text ?: w.value ?: IrExpr.ConstString("Action")
                sb.appendLine("${innerIndent}ExtendedFloatingActionButton(onClick = {")
                w.onClick.forEach { emitInstruction(it, "$innerIndent    ", sb, prefix = "state.", locals = emptySet(), inFunction = false, userFnNames = userFnNames) }
                sb.appendLine("${innerIndent}}) { Text(${emitAsString(label, userFnNames = userFnNames)}) }")
            }
            "chip" -> {
                val label = w.text ?: w.value ?: IrExpr.ConstString("Chip")
                sb.appendLine("${innerIndent}AssistChip(onClick = {")
                w.onClick.forEach { emitInstruction(it, "$innerIndent    ", sb, prefix = "state.", locals = emptySet(), inFunction = false, userFnNames = userFnNames) }
                sb.appendLine("${innerIndent}}, label = { Text(${emitAsString(label, userFnNames = userFnNames)}) })")
            }
            "snackbar" -> {
                val msg = w.text ?: w.value ?: IrExpr.ConstString("")
                sb.appendLine("${innerIndent}Snackbar { Text(${emitAsString(msg, userFnNames = userFnNames)}) }")
            }
            "grid" -> {
                val cols = (w.columns ?: 2).coerceIn(1, 6)
                sb.appendLine("${innerIndent}Column(verticalArrangement = Arrangement.spacedBy(${w.spacingDp ?: 8}.dp)) {")
                w.children.chunked(cols).forEach { rowChildren ->
                    sb.appendLine("${innerIndent}    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(${w.spacingDp ?: 8}.dp)) {")
                    rowChildren.forEach { child ->
                        sb.appendLine("${innerIndent}        Box(modifier = Modifier.weight(1f)) {")
                        emitWidget(child, "$innerIndent            ", sb, userFnNames)
                        sb.appendLine("${innerIndent}        }")
                    }
                    sb.appendLine("${innerIndent}    }")
                }
                sb.appendLine("${innerIndent}}")
            }
            "modal" -> {
                val title = w.text ?: IrExpr.ConstString("Dialog")
                sb.appendLine("${innerIndent}AlertDialog(onDismissRequest = {}, title = { Text(${emitAsString(title, userFnNames = userFnNames)}) }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {")
                w.children.forEach { emitWidget(it, "$innerIndent    ", sb, userFnNames) }
                sb.appendLine("${innerIndent}} }, confirmButton = { TextButton(onClick = {")
                w.onClick.forEach { emitInstruction(it, "$innerIndent    ", sb, prefix = "state.", locals = emptySet(), inFunction = false, userFnNames = userFnNames) }
                sb.appendLine("${innerIndent}}) { Text(\"OK\") } })")
            }
            "bottomSheet" -> {
                sb.appendLine("${innerIndent}ElevatedCard(modifier = Modifier.fillMaxWidth()) {")
                sb.appendLine("${innerIndent}    Column(modifier = Modifier.padding(${w.paddingDp ?: 16}.dp), verticalArrangement = Arrangement.spacedBy(${w.spacingDp ?: 8}.dp)) {")
                w.text?.let { sb.appendLine("${innerIndent}        Text(${emitAsString(it, userFnNames = userFnNames)}, style = MaterialTheme.typography.titleMedium)") }
                w.children.forEach { emitWidget(it, "$innerIndent        ", sb, userFnNames) }
                sb.appendLine("${innerIndent}    }")
                sb.appendLine("${innerIndent}}")
            }
            "canvas" -> {
                val h = (w.heightDp ?: 220).coerceIn(80, 520)
                when (w.id) {
                    "game2d_canvas" -> {
                        sb.appendLine("${innerIndent}Canvas(modifier = Modifier.fillMaxWidth().height($h.dp).background(Color(0xFF0A0612))) {")
                        sb.appendLine("${innerIndent}    val wPx = size.width; val hPx = size.height")
                        sb.appendLine("${innerIndent}    val shipX = ((state.playerX.toFloat().coerceIn(5f, 95f)) / 100f) * wPx")
                        sb.appendLine("${innerIndent}    val shipY = hPx * 0.76f")
                        sb.appendLine("${innerIndent}    for (i in 1..2) { val lx = wPx * (i / 3f); drawLine(Color(0x33FFFFFF), Offset(lx, 0f), Offset(lx, hPx), 1.5f) }")
                        sb.appendLine("${innerIndent}    val shift = (state.score % 120).toFloat() / 120f")
                        sb.appendLine("${innerIndent}    for (i in 0..14) {")
                        sb.appendLine("${innerIndent}        val sx = ((i * 73) % 100) / 100f * wPx")
                        sb.appendLine("${innerIndent}        val sy = (((i * 37) % 100) / 100f + shift) % 1f * hPx")
                        sb.appendLine("${innerIndent}        drawCircle(Color(0xAAFFFFFF), radius = if (i % 3 == 0) 3f else 1.8f, center = Offset(sx, sy))")
                        sb.appendLine("${innerIndent}    }")
                        sb.appendLine("${innerIndent}    val ship = Path().apply { moveTo(shipX, shipY - 26f); lineTo(shipX - 18f, shipY + 18f); lineTo(shipX, shipY + 8f); lineTo(shipX + 18f, shipY + 18f); close() }")
                        sb.appendLine("${innerIndent}    drawPath(ship, color = Color(0xFF22D3EE))")
                        sb.appendLine("${innerIndent}    drawCircle(Color(0xFFEC4899), radius = (10f + state.combo * 2.5f).coerceAtMost(28f), center = Offset(shipX, shipY + 22f))")
                        sb.appendLine("${innerIndent}    val fuelFrac = (state.fuel.toFloat() / 100f).coerceIn(0f, 1f)")
                        sb.appendLine("${innerIndent}    drawRect(Color(0xFF1E293B), topLeft = Offset(16f, 16f), size = Size(wPx - 32f, 10f))")
                        sb.appendLine("${innerIndent}    drawRect(Color(0xFFEC4899), topLeft = Offset(16f, 16f), size = Size((wPx - 32f) * fuelFrac, 10f))")
                        sb.appendLine("${innerIndent}}")
                    }
                    "scene3d_canvas" -> {
                        sb.appendLine("${innerIndent}Canvas(modifier = Modifier.fillMaxWidth().height($h.dp).background(Color(0xFF070712))) {")
                        sb.appendLine("${innerIndent}    val cx = size.width / 2f; val cy = size.height / 2f")
                        sb.appendLine("${innerIndent}    val yaw = state.yawDeg * (Math.PI / 180.0); val pitch = state.pitchDeg * (Math.PI / 180.0)")
                        sb.appendLine("${innerIndent}    val fovRad = (state.fov.coerceIn(30.0, 110.0)) * (Math.PI / 180.0)")
                        sb.appendLine("${innerIndent}    val focal = (minOf(size.width, size.height) * 0.42 / tan(fovRad / 2.0)).toFloat() * state.zoom.toFloat().coerceIn(0.4f, 4f)")
                        sb.appendLine("${innerIndent}    val verts = arrayOf(floatArrayOf(-1f,-1f,-1f), floatArrayOf(1f,-1f,-1f), floatArrayOf(1f,1f,-1f), floatArrayOf(-1f,1f,-1f), floatArrayOf(-1f,-1f,1f), floatArrayOf(1f,-1f,1f), floatArrayOf(1f,1f,1f), floatArrayOf(-1f,1f,1f))")
                        sb.appendLine("${innerIndent}    val proj = verts.map { v ->")
                        sb.appendLine("${innerIndent}        val x1 = v[0] * cos(yaw) - v[2] * sin(yaw)")
                        sb.appendLine("${innerIndent}        val z1 = v[0] * sin(yaw) + v[2] * cos(yaw)")
                        sb.appendLine("${innerIndent}        val y2 = v[1] * cos(pitch) - z1 * sin(pitch)")
                        sb.appendLine("${innerIndent}        val z2 = v[1] * sin(pitch) + z1 * cos(pitch) + 4.5")
                        sb.appendLine("${innerIndent}        Offset(cx + (x1 / z2 * focal).toFloat(), cy + (y2 / z2 * focal).toFloat())")
                        sb.appendLine("${innerIndent}    }")
                        sb.appendLine("${innerIndent}    val alpha = (0.35f + (state.lightIntensity.toFloat() / 100f) * 0.65f).coerceIn(0.25f, 1f)")
                        sb.appendLine("${innerIndent}    val edges = arrayOf(0 to 1, 1 to 2, 2 to 3, 3 to 0, 4 to 5, 5 to 6, 6 to 7, 7 to 4, 0 to 4, 1 to 5, 2 to 6, 3 to 7)")
                        sb.appendLine("${innerIndent}    edges.forEach { (a, b) -> drawLine(Color(0xFF8B5CF6).copy(alpha = alpha), proj[a], proj[b], strokeWidth = 3f) }")
                        sb.appendLine("${innerIndent}    proj.forEach { p -> drawCircle(Color(0xFF22D3EE).copy(alpha = alpha), radius = 5f, center = p) }")
                        sb.appendLine("${innerIndent}}")
                    }
                    else -> {
                        sb.appendLine("${innerIndent}Canvas(modifier = Modifier.fillMaxWidth().height($h.dp).background(Color(0xFF0F172A))) {")
                        sb.appendLine("${innerIndent}    val step = 32f")
                        sb.appendLine("${innerIndent}    var x = 0f; while (x <= size.width) { drawLine(Color(0x22FFFFFF), Offset(x, 0f), Offset(x, size.height), 1f); x += step }")
                        sb.appendLine("${innerIndent}    var y = 0f; while (y <= size.height) { drawLine(Color(0x22FFFFFF), Offset(0f, y), Offset(size.width, y), 1f); y += step }")
                        sb.appendLine("${innerIndent}    drawCircle(Color(0xFF22D3EE), radius = minOf(size.width, size.height) * 0.28f, style = Stroke(width = 4f))")
                        sb.appendLine("${innerIndent}}")
                    }
                }
            }
            "divider" -> sb.appendLine("${innerIndent}HorizontalDivider()")
            "spacer" -> sb.appendLine("${innerIndent}Spacer(modifier = Modifier.height(${w.heightDp ?: 12}.dp))")
            else -> sb.appendLine("${innerIndent}// Unsupported widget '${w.kind}'")
        }
        if (wrapped) {
            sb.appendLine("${indent}}")
        }
    }

    private fun emitInstruction(
        ins: IrInstruction,
        indent: String,
        sb: StringBuilder,
        prefix: String,
        locals: Set<String>,
        inFunction: Boolean,
        userFnNames: Set<String> = emptySet(),
        asyncFnNames: Set<String> = emptySet(),
        computedNames: Set<String> = emptySet(),
        inSuspend: Boolean = false
    ) {
        val target = if (inFunction) "" else "vm."
        val upd = if (inFunction) "update" else "vm.update"
        when (ins) {
            is IrInstruction.Navigate -> sb.appendLine("${indent}${target}navigate(\"${ins.screenId}\")")
            is IrInstruction.NavigateBack -> sb.appendLine("${indent}${target}popBack()")
            is IrInstruction.StoreState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}' updates automatically") else sb.appendLine("${indent}$upd { it.copy(${ins.name} = ${emitExpr(ins.value, prefix, locals)}) }")
            is IrInstruction.AddState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}$upd { it.copy(${ins.name} = it.${ins.name} + ${emitExpr(ins.delta, prefix, locals)}) }")
            is IrInstruction.SubState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}$upd { it.copy(${ins.name} = it.${ins.name} - ${emitExpr(ins.delta, prefix, locals)}) }")
            is IrInstruction.MulState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}$upd { it.copy(${ins.name} = it.${ins.name} * ${emitExpr(ins.factor, prefix, locals)}) }")
            is IrInstruction.DivState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}$upd { val d = (${emitExpr(ins.divisor, prefix, locals)}).toDouble(); it.copy(${ins.name} = if (d == 0.0) it.${ins.name} else (it.${ins.name} / d).let { r -> if (it.${ins.name} is Int) r.toInt() else r }) }")
            is IrInstruction.ModState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}$upd { val d = (${emitExpr(ins.divisor, prefix, locals)}).toDouble(); it.copy(${ins.name} = if (d == 0.0) it.${ins.name} else (it.${ins.name} % d).let { r -> if (it.${ins.name} is Int) r.toInt() else r }) }")
            is IrInstruction.ToggleState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}$upd { it.copy(${ins.name} = !it.${ins.name}) }")
            is IrInstruction.ArrayPush -> sb.appendLine("${indent}$upd { it.copy(${ins.name} = it.${ins.name} + (${emitExpr(ins.value, prefix, locals)})) }")
            is IrInstruction.ArrayRemoveAt -> sb.appendLine("${indent}$upd { val idx = (${emitExpr(ins.index, prefix, locals)}).toInt(); it.copy(${ins.name} = it.${ins.name}.filterIndexed { i, _ -> i != idx }) }")
            is IrInstruction.ArrayClear -> sb.appendLine("${indent}$upd { it.copy(${ins.name} = emptyList()) }")
            is IrInstruction.MapSet -> sb.appendLine("${indent}$upd { it.copy(${ins.name} = it.${ins.name} + ((${emitExpr(ins.key, prefix, locals)}).toString() to (${emitExpr(ins.value, prefix, locals)}))) }")
            is IrInstruction.MapRemove -> sb.appendLine("${indent}$upd { it.copy(${ins.name} = it.${ins.name} - (${emitExpr(ins.key, prefix, locals)}).toString()) }")
            is IrInstruction.Alert -> sb.appendLine("${indent}${target}showAlert(\"${escapeKt(ins.title)}\", ${emitAsString(ins.message, prefix, locals)})")
            is IrInstruction.Toast -> sb.appendLine("${indent}${target}showToast(${emitAsString(ins.message, prefix, locals)})")
            is IrInstruction.Log -> sb.appendLine("${indent}${target}logMessage(\"${escapeKt(ins.level)}\", ${emitAsString(ins.message, prefix, locals)})")
            is IrInstruction.ResetAllState -> sb.appendLine("${indent}${target}resetState()")
            is IrInstruction.InvokeFn -> {
                val args = ins.args.joinToString(", ") { emitExpr(it, prefix, locals) }
                val callStr = "${target}${sanitizeId(ins.name)}($args)"
                if (ins.name in asyncFnNames && !inSuspend) {
                    sb.appendLine("${indent}${target}launchAsync { $callStr }")
                } else {
                    sb.appendLine("${indent}$callStr")
                }
            }
            is IrInstruction.Branch -> {
                sb.appendLine("${indent}if (${emitExpr(ins.condition, prefix, locals)}) {")
                ins.thenBlock.forEach { emitInstruction(it, "$indent    ", sb, prefix, locals, inFunction, userFnNames, asyncFnNames, computedNames, inSuspend) }
                sb.appendLine("${indent}}")
                if (ins.elseBlock.isNotEmpty()) {
                    sb.appendLine("${indent}else {")
                    ins.elseBlock.forEach { emitInstruction(it, "$indent    ", sb, prefix, locals, inFunction, userFnNames, asyncFnNames, computedNames, inSuspend) }
                    sb.appendLine("${indent}}")
                }
            }
            is IrInstruction.Switch -> {
                sb.appendLine("${indent}when (${emitExpr(ins.value, prefix, locals)}) {")
                ins.cases.forEach { c ->
                    sb.appendLine("${indent}    ${emitExpr(c.matchValue, prefix, locals)} -> {")
                    c.instructions.forEach { emitInstruction(it, "$indent        ", sb, prefix, locals, inFunction) }
                    sb.appendLine("${indent}    }")
                }
                if (ins.defaultBlock.isNotEmpty()) {
                    sb.appendLine("${indent}    else -> {")
                    ins.defaultBlock.forEach { emitInstruction(it, "$indent        ", sb, prefix, locals, inFunction) }
                    sb.appendLine("${indent}    }")
                }
                sb.appendLine("${indent}}")
            }
            is IrInstruction.ForEach -> {
                val innerLocals = locals + ins.itemVar
                sb.appendLine("${indent}for (${ins.itemVar} in ${emitExpr(ins.collection, prefix, locals)}) {")
                ins.body.forEach { emitInstruction(it, "$indent    ", sb, prefix, innerLocals, inFunction) }
                sb.appendLine("${indent}}")
            }
            is IrInstruction.Repeat -> {
                val innerLocals = locals + ins.indexVar
                sb.appendLine("${indent}for (${ins.indexVar} in 0 until (${emitExpr(ins.count, prefix, locals)}).toInt().coerceIn(0, 10000)) {")
                ins.body.forEach { emitInstruction(it, "$indent    ", sb, prefix, innerLocals, inFunction) }
                sb.appendLine("${indent}}")
            }
            is IrInstruction.WhileLoop -> {
                val guardVar = "_guard${ins.hashCode().and(0xFFF)}"
                sb.appendLine("${indent}var $guardVar = 0")
                sb.appendLine("${indent}while (${emitExpr(ins.condition, prefix, locals)} && $guardVar++ < ${ins.maxIterations}) {")
                ins.body.forEach { emitInstruction(it, "$indent    ", sb, prefix, locals, inFunction) }
                sb.appendLine("${indent}}")
            }
            is IrInstruction.TryCatch -> {
                val errLocals = locals + ins.errorVar
                sb.appendLine("${indent}try {")
                ins.body.forEach { emitInstruction(it, "$indent    ", sb, prefix, locals, inFunction) }
                sb.appendLine("${indent}} catch (_e: Exception) {")
                sb.appendLine("${indent}    val ${ins.errorVar} = _e.message ?: \"Error\"")
                ins.onError.forEach { emitInstruction(it, "$indent    ", sb, prefix, errLocals, inFunction) }
                sb.appendLine("${indent}}")
            }
            is IrInstruction.Break -> sb.appendLine("${indent}break")
            is IrInstruction.Continue -> sb.appendLine("${indent}continue")
            is IrInstruction.Return -> {
                if (inFunction) {
                    val v = ins.value?.let { " ${emitExpr(it, prefix, locals, userFnNames)}" } ?: ""
                    sb.appendLine("${indent}return$v")
                } else {
                    sb.appendLine("${indent}// return")
                }
            }
            is IrInstruction.ClipboardCopy -> {
                sb.appendLine("${indent}${target}copyToClipboard(${emitAsString(ins.value, prefix, locals, userFnNames)})")
            }
            is IrInstruction.Share -> {
                sb.appendLine("${indent}${target}shareText(\"${escapeKt(ins.title)}\", ${emitAsString(ins.text, prefix, locals, userFnNames)})")
            }
            is IrInstruction.HttpRequest -> {
                val bodyExpr = ins.body?.let { emitAsString(it, prefix, locals, userFnNames) } ?: "null"
                sb.appendLine("${indent}${target}performHttp(\"${ins.method}\", ${emitAsString(ins.url, prefix, locals, userFnNames)}, $bodyExpr,")
                sb.appendLine("${indent}    onOk = { response ->")
                if (ins.targetVar != null) {
                    sb.appendLine("${indent}        $upd { it.copy(${ins.targetVar} = response) }")
                }
                ins.onSuccess.forEach { emitInstruction(it, "$indent        ", sb, prefix, locals + "response", inFunction, userFnNames) }
                sb.appendLine("${indent}    },")
                sb.appendLine("${indent}    onErr = { ${ins.errorVar} ->")
                ins.onError.forEach { emitInstruction(it, "$indent        ", sb, prefix, locals + ins.errorVar, inFunction, userFnNames) }
                sb.appendLine("${indent}    }")
                sb.appendLine("${indent})")
            }
            is IrInstruction.Delay -> {
                sb.appendLine("${indent}${target}runDelayed((${emitExpr(ins.ms, prefix, locals, userFnNames)}).toLong()) {")
                ins.actions.forEach { emitInstruction(it, "$indent    ", sb, prefix, locals, inFunction, userFnNames) }
                sb.appendLine("${indent}}")
            }
            is IrInstruction.Haptic -> sb.appendLine("${indent}${target}triggerHaptic(\"${escapeKt(ins.style)}\")")
            is IrInstruction.PickMedia -> {
                sb.appendLine("${indent}${target}requestPickMedia(\"${ins.targetVar}\", \"${escapeKt(ins.mediaType)}\") { uri ->")
                sb.appendLine("${indent}    $upd { it.copy(${ins.targetVar} = uri) }")
                ins.onSuccess.forEach { emitInstruction(it, "$indent    ", sb, prefix, locals + "uri", inFunction, userFnNames) }
                sb.appendLine("${indent}}")
            }
            is IrInstruction.StorageWrite -> {
                sb.appendLine("${indent}${target}storageWrite(${emitAsString(ins.key, prefix, locals, userFnNames)}, ${emitAsString(ins.value, prefix, locals, userFnNames)})")
            }
            is IrInstruction.StorageRead -> {
                val def = ins.defaultValue?.let { emitAsString(it, prefix, locals, userFnNames) } ?: "\"\""
                sb.appendLine("${indent}$upd { it.copy(${ins.targetVar} = ${target}storageRead(${emitAsString(ins.key, prefix, locals, userFnNames)}, $def)) }")
            }
            is IrInstruction.NativeCall -> {
                val bridgeClass = ins.extension
                    .split(Regex("[^A-Za-z0-9]+"))
                    .filter { it.isNotBlank() }
                    .joinToString("") { part -> part.replaceFirstChar { it.uppercaseChar() } }
                    .ifBlank { "Extension" } + "Bridge"
                val methodFn = ins.method.replace(Regex("[^A-Za-z0-9_]"), "_").ifBlank { "invoke" }
                val argsCode = ins.args.joinToString(", ") { emitExpr(it, prefix, locals, userFnNames) }
                val varName = "nativeRes_${ins.extension.replace(Regex("[^A-Za-z0-9_]"), "_")}"
                sb.appendLine("${indent}val $varName = nativeext.$bridgeClass(context).$methodFn($argsCode)")
                sb.appendLine("${indent}$varName.onSuccess { result ->")
                ins.targetVar?.let { tv ->
                    sb.appendLine("${indent}    $upd { it.copy($tv = result.toString()) }")
                }
                ins.onSuccess.forEach { emitInstruction(it, "$indent    ", sb, prefix, locals + "result", inFunction, userFnNames) }
                sb.appendLine("${indent}}.onFailure { err ->")
                sb.appendLine("${indent}    val ${ins.errorVar} = err.message ?: \"Native extension call failed\"")
                ins.onError.forEach { emitInstruction(it, "$indent    ", sb, prefix, locals + ins.errorVar, inFunction, userFnNames) }
                sb.appendLine("${indent}}")
            }
        }
    }

    private fun emitAsString(
        expr: IrExpr,
        prefix: String = "state.",
        locals: Set<String> = emptySet(),
        userFnNames: Set<String> = emptySet()
    ): String = when {
        expr.type == KodraType.STRING -> emitExpr(expr, prefix, locals, userFnNames)
        else -> "(${emitExpr(expr, prefix, locals, userFnNames)}).toString()"
    }

    private fun emitInitialForType(expr: IrExpr, type: KodraType): String = when {
        expr is IrExpr.ConstNull -> "null"
        type == KodraType.LONG && expr is IrExpr.ConstNumber -> "${expr.value.toLong()}L"
        type == KodraType.FLOAT && expr is IrExpr.ConstNumber -> "${expr.value.toFloat()}f"
        type == KodraType.CHAR && expr is IrExpr.ConstString -> "'${expr.value.firstOrNull() ?: ' '}'"
        else -> emitExpr(expr, prefix = "", locals = emptySet())
    }

    private fun emitExpr(
        expr: IrExpr,
        prefix: String = "state.",
        locals: Set<String> = emptySet(),
        userFnNames: Set<String> = emptySet()
    ): String = when (expr) {
        is IrExpr.ConstString -> "\"${escapeKt(expr.value)}\""
        is IrExpr.ConstNumber -> if (expr.isInt) expr.value.toInt().toString() else expr.value.toString()
        is IrExpr.ConstBool -> expr.value.toString()
        is IrExpr.ConstNull -> "null"
        is IrExpr.LoadState -> if (expr.name in locals) expr.name else "$prefix${expr.name}"
        is IrExpr.Concat -> {
            if (expr.parts.isEmpty()) "\"\""
            else buildString {
                append("\"")
                expr.parts.forEach { part ->
                    when (part) {
                        is IrExpr.ConstString -> append(escapeKt(part.value))
                        is IrExpr.LoadState -> {
                            val ref = if (part.name in locals) part.name else "$prefix${part.name}"
                            append("\${$ref}")
                        }
                        else -> append("\${${emitExpr(part, prefix, locals, userFnNames)}}")
                    }
                }
                append("\"")
            }
        }
        is IrExpr.BinOp -> "(${emitExpr(expr.left, prefix, locals, userFnNames)} ${expr.op} ${emitExpr(expr.right, prefix, locals, userFnNames)})"
        is IrExpr.UnOp -> "${expr.op}(${emitExpr(expr.operand, prefix, locals, userFnNames)})"
        is IrExpr.ListLiteral -> "listOf(${expr.elements.joinToString(", ") { emitExpr(it, prefix, locals, userFnNames) }})"
        is IrExpr.MapLiteral -> {
            if (expr.entries.isEmpty()) "emptyMap<String, Any?>()"
            else "mapOf(${expr.entries.entries.joinToString(", ") { (k, v) -> "\"${escapeKt(k)}\" to ${emitExpr(v, prefix, locals, userFnNames)}" }})"
        }
        is IrExpr.IndexGet -> "KodraStdLib.indexGet(${emitExpr(expr.target, prefix, locals, userFnNames)}, ${emitExpr(expr.index, prefix, locals, userFnNames)})"
        is IrExpr.MemberGet -> "KodraStdLib.memberGet(${emitExpr(expr.target, prefix, locals, userFnNames)}, \"${escapeKt(expr.member)}\")"
        is IrExpr.Ternary -> "(if (${emitExpr(expr.condition, prefix, locals, userFnNames)}) ${emitExpr(expr.thenExpr, prefix, locals, userFnNames)} else ${emitExpr(expr.elseExpr, prefix, locals, userFnNames)})"
        is IrExpr.Call -> {
            val args = expr.args.joinToString(", ") { emitExpr(it, prefix, locals, userFnNames) }
            if (expr.name in userFnNames) {
                val qualifier = if (prefix.startsWith("_state")) "" else "vm."
                "$qualifier${sanitizeId(expr.name)}($args)"
            } else {
                val fnName = if (expr.name == "toString") "toStringVal" else expr.name
                "KodraStdLib.$fnName($args)"
            }
        }
    }

    private fun kotlinTypeFor(type: KodraType, nullable: Boolean): String {
        val base = type.kotlinType
        return if (nullable && !base.endsWith("?")) "$base?" else base
    }

    fun screenClassName(screenId: String): String =
        screenId.split('_', '-', ' ')
            .filter { it.isNotBlank() }
            .joinToString("") { it.replaceFirstChar { c -> c.uppercase() } } + "Screen"

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_]"), "_").ifBlank { "action" }

    private fun escapeKt(raw: String): String =
        raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")

    private fun toArgbLong(hex: String): String {
        val clean = hex.trim().removePrefix("#")
        return when (clean.length) {
            6 -> "0xFF${clean.uppercase()}"
            8 -> "0x${clean.uppercase()}"
            else -> "0xFF22D3EE"
        }
    }
}
