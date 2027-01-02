package com.kodra.ide.preview

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.compiler.ir.IrExpr
import com.kodra.ide.compiler.ir.IrInstruction
import com.kodra.ide.compiler.ir.IrWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class PreviewLogEntry(
    val id: Long,
    val level: String,
    val message: String,
    val timeText: String
)

private data class PreviewAlert(val title: String, val message: String)

private enum class ControlFlow { NONE, RETURN, BREAK, CONTINUE }

private data class RunOutcome(
    val flow: ControlFlow = ControlFlow.NONE,
    val returnValue: Any? = null
) {
    val stopsBlock: Boolean get() = flow != ControlFlow.NONE
}

private typealias UserFnEvaluator = (name: String, args: List<Any?>, depth: Int) -> Any?

private val BUILTIN_NAMES = setOf(
    "abs", "min", "max", "pow", "round", "floor", "ceil", "sqrt", "clamp",
    "len", "isEmpty", "upper", "lower", "trim", "contains", "startsWith", "endsWith",
    "replace", "split", "join", "first", "last", "containsKey",
    "toInt", "toNumber", "toString", "toBool",
    "map", "filter", "find", "sortBy", "reduce", "distinct", "reverse", "slice"
)

private const val MAX_CALL_DEPTH = 16

/**
 * Real live Jetpack Compose runtime interpreter for compiled Kodra Typed IR v1.4 (IrApp).
 * Executes state slots, lifecycle hooks, recursive-descent expressions, 35 built-ins,
 * value-returning user functions, loops with break/continue, clipboard/share/HTTP/delay/
 * haptic/pickMedia/KV storage, bottomNav, and rich Material 3 widgets.
 */
@Composable
fun KodraLivePreviewCanvas(
    ir: IrApp,
    resetToken: Int,
    tabletFrame: Boolean,
    modifier: Modifier = Modifier,
    onStateSnapshot: (Map<String, Any?>, String) -> Unit = { _, _ -> },
    onLog: (level: String, message: String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val computedSlots = remember(ir.stateSlots) { ir.stateSlots.filter { it.isComputed } }
    val computedNames = remember(computedSlots) { computedSlots.map { it.name }.toSet() }
    val state = remember(ir.packageName, ir.stateSlots, resetToken) {
        mutableStateMapOf<String, Any?>().apply {
            ir.stateSlots.filter { !it.isComputed }.forEach { slot -> put(slot.name, evalExpr(slot.initial, this, emptyMap())) }
            repeat(2) {
                ir.stateSlots.filter { it.isComputed }.forEach { slot -> put(slot.name, evalExpr(slot.initial, this, emptyMap())) }
            }
        }
    }
    fun recomputeDerived() {
        if (computedSlots.isEmpty()) return
        repeat(2) {
            computedSlots.forEach { slot ->
                state[slot.name] = evalExpr(slot.initial, state, emptyMap())
            }
        }
    }
    var currentScreenId by remember(ir.packageName, ir.startScreen, resetToken) { mutableStateOf(ir.startScreen) }
    val backStack = remember(ir.packageName, resetToken) { mutableStateListOf<String>() }
    var activeAlert by remember(resetToken) { mutableStateOf<PreviewAlert?>(null) }
    var toastMessage by remember(resetToken) { mutableStateOf<String?>(null) }
    var toastTick by remember(resetToken) { mutableStateOf(0) }
    var pendingMediaPick by remember(resetToken) { mutableStateOf<Pair<String, List<IrInstruction>>?>(null) }

    LaunchedEffect(toastTick) {
        if (toastMessage != null) {
            delay(2500L)
            toastMessage = null
        }
    }

    val primaryColor = parseHexColor(ir.primaryColor, MaterialTheme.colorScheme.primary)
    val bgColor = parseHexColor(ir.backgroundColor, MaterialTheme.colorScheme.background)
    val surfaceColor = parseHexColor(ir.surfaceColor, MaterialTheme.colorScheme.surface)
    val contentColor = if (ir.darkMode) Color(0xFFE6EDF3) else Color(0xFF111827)

    fun notifySnapshot() {
        onStateSnapshot(state.toMap(), currentScreenId)
    }

    fun emitLog(level: String, msg: String) {
        val norm = level.lowercase()
        onLog(norm, msg)
        runCatching {
            when (norm) {
                "error" -> android.util.Log.e("KodraPreview", msg)
                "warn" -> android.util.Log.w("KodraPreview", msg)
                "debug" -> android.util.Log.d("KodraPreview", msg)
                else -> android.util.Log.i("KodraPreview", msg)
            }
        }
    }

    fun assignNumeric(name: String, transform: (Double) -> Double) {
        val curObj = state[name]
        val cur = (curObj as? Number)?.toDouble() ?: 0.0
        val res = transform(cur)
        val safe = if (res.isNaN() || res.isInfinite()) cur else res
        state[name] = when (curObj) {
            is Int -> safe.toInt()
            is Long -> safe.toLong()
            is Float -> safe.toFloat()
            else -> safe
        }
    }

    lateinit var runInstructions: (List<IrInstruction>, Map<String, Any?>, Int) -> RunOutcome

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val pending = pendingMediaPick
        pendingMediaPick = null
        if (pending != null && uri != null) {
            val uriStr = uri.toString()
            state[pending.first] = uriStr
            emitLog("info", "Media picked -> ${pending.first}: $uriStr")
            if (pending.second.isNotEmpty()) {
                runInstructions(pending.second, mapOf("uri" to uriStr), 0)
            }
            notifySnapshot()
        }
    }

    val userFnEval: UserFnEvaluator = { fnName, args, depth ->
        if (depth > MAX_CALL_DEPTH) {
            emitLog("error", "Max recursion depth ($MAX_CALL_DEPTH) exceeded calling '$fnName'")
            null
        } else {
            val fn = ir.functions.firstOrNull { it.name == fnName }
            if (fn == null) {
                null
            } else {
                val fnLocals = mutableMapOf<String, Any?>()
                fn.params.forEachIndexed { idx, p ->
                    fnLocals[p.name] = args.getOrNull(idx)
                }
                val out = runInstructions(fn.instructions, fnLocals, depth)
                out.returnValue
            }
        }
    }

    runInstructions = { instructions, locals, depth ->
        var outcome = RunOutcome()
        for (ins in instructions) {
            when (ins) {
                is IrInstruction.Navigate -> {
                    if (ir.screens.any { it.id == ins.screenId }) {
                        backStack.add(currentScreenId)
                        currentScreenId = ins.screenId
                    }
                }
                is IrInstruction.NavigateBack -> {
                    if (backStack.isNotEmpty()) {
                        currentScreenId = backStack.removeAt(backStack.lastIndex)
                    }
                }
                is IrInstruction.StoreState -> {
                    if (ins.name !in computedNames) {
                        state[ins.name] = evalExpr(ins.value, state, locals, userFnEval, depth)
                    }
                }
                is IrInstruction.AddState -> {
                    if (ins.name !in computedNames) {
                        val delta = (evalExpr(ins.delta, state, locals, userFnEval, depth) as? Number)?.toDouble() ?: 0.0
                        assignNumeric(ins.name) { it + delta }
                    }
                }
                is IrInstruction.SubState -> {
                    if (ins.name !in computedNames) {
                        val delta = (evalExpr(ins.delta, state, locals, userFnEval, depth) as? Number)?.toDouble() ?: 0.0
                        assignNumeric(ins.name) { it - delta }
                    }
                }
                is IrInstruction.MulState -> {
                    if (ins.name !in computedNames) {
                        val factor = (evalExpr(ins.factor, state, locals, userFnEval, depth) as? Number)?.toDouble() ?: 1.0
                        assignNumeric(ins.name) { it * factor }
                    }
                }
                is IrInstruction.DivState -> {
                    if (ins.name !in computedNames) {
                        val divisor = (evalExpr(ins.divisor, state, locals, userFnEval, depth) as? Number)?.toDouble() ?: 0.0
                        if (divisor != 0.0) assignNumeric(ins.name) { it / divisor }
                    }
                }
                is IrInstruction.ModState -> {
                    if (ins.name !in computedNames) {
                        val divisor = (evalExpr(ins.divisor, state, locals, userFnEval, depth) as? Number)?.toDouble() ?: 0.0
                        if (divisor != 0.0) assignNumeric(ins.name) { it % divisor }
                    }
                }
                is IrInstruction.ToggleState -> {
                    if (ins.name !in computedNames) {
                        val cur = (state[ins.name] as? Boolean) ?: false
                        state[ins.name] = !cur
                    }
                }
                is IrInstruction.ArrayPush -> {
                    val cur = (state[ins.name] as? List<*>) ?: emptyList<Any?>()
                    state[ins.name] = cur + evalExpr(ins.value, state, locals, userFnEval, depth)
                }
                is IrInstruction.ArrayRemoveAt -> {
                    val cur = (state[ins.name] as? List<*>) ?: emptyList<Any?>()
                    val idx = (evalExpr(ins.index, state, locals, userFnEval, depth) as? Number)?.toInt() ?: -1
                    if (idx in cur.indices) {
                        state[ins.name] = cur.filterIndexed { i, _ -> i != idx }
                    }
                }
                is IrInstruction.ArrayClear -> {
                    state[ins.name] = emptyList<Any?>()
                }
                is IrInstruction.MapSet -> {
                    val cur = ((state[ins.name] as? Map<*, *>)?.entries
                        ?.associate { it.key.toString() to it.value } ?: emptyMap())
                        .toMutableMap()
                    val key = formatValue(evalExpr(ins.key, state, locals, userFnEval, depth))
                    cur[key] = evalExpr(ins.value, state, locals, userFnEval, depth)
                    state[ins.name] = cur
                }
                is IrInstruction.MapRemove -> {
                    val cur = ((state[ins.name] as? Map<*, *>)?.entries
                        ?.associate { it.key.toString() to it.value } ?: emptyMap())
                        .toMutableMap()
                    cur.remove(formatValue(evalExpr(ins.key, state, locals, userFnEval, depth)))
                    state[ins.name] = cur
                }
                is IrInstruction.Alert -> {
                    activeAlert = PreviewAlert(
                        title = ins.title,
                        message = formatValue(evalExpr(ins.message, state, locals, userFnEval, depth))
                    )
                }
                is IrInstruction.Toast -> {
                    toastMessage = formatValue(evalExpr(ins.message, state, locals, userFnEval, depth))
                    toastTick++
                }
                is IrInstruction.Log -> {
                    val msg = formatValue(evalExpr(ins.message, state, locals, userFnEval, depth))
                    emitLog(ins.level, msg)
                }
                is IrInstruction.ResetAllState -> {
                    ir.stateSlots.filter { !it.isComputed }.forEach { slot -> state[slot.name] = evalExpr(slot.initial, state, emptyMap()) }
                    recomputeDerived()
                }
                is IrInstruction.InvokeFn -> {
                    if (depth > MAX_CALL_DEPTH) {
                        emitLog("error", "Max recursion depth ($MAX_CALL_DEPTH) exceeded calling '${ins.name}'")
                    } else {
                        ir.functions.firstOrNull { it.name == ins.name }?.let { fn ->
                            val fnLocals = locals.toMutableMap()
                            fn.params.forEachIndexed { idx, p ->
                                val argExpr = ins.args.getOrNull(idx)
                                fnLocals[p.name] = evalExpr(argExpr, state, locals, userFnEval, depth)
                            }
                            runInstructions(fn.instructions, fnLocals, depth + 1)
                        }
                    }
                }
                is IrInstruction.Branch -> {
                    val cond = evalBool(ins.condition, state, locals, userFnEval, depth)
                    val res = runInstructions(if (cond) ins.thenBlock else ins.elseBlock, locals, depth)
                    if (res.stopsBlock) {
                        outcome = res
                        break
                    }
                }
                is IrInstruction.Switch -> {
                    val target = formatValue(evalExpr(ins.value, state, locals, userFnEval, depth))
                    val matched = ins.cases.firstOrNull {
                        formatValue(evalExpr(it.matchValue, state, locals, userFnEval, depth)) == target
                    }
                    val res = if (matched != null) {
                        runInstructions(matched.instructions, locals, depth)
                    } else {
                        runInstructions(ins.defaultBlock, locals, depth)
                    }
                    if (res.stopsBlock) {
                        outcome = res
                        break
                    }
                }
                is IrInstruction.ForEach -> {
                    val col = evalExpr(ins.collection, state, locals, userFnEval, depth)
                    val items = when (col) {
                        is List<*> -> col
                        is Map<*, *> -> col.values.toList()
                        else -> emptyList<Any?>()
                    }
                    for (item in items.take(10_000)) {
                        val inner = locals.toMutableMap().apply { put(ins.itemVar, item) }
                        val res = runInstructions(ins.body, inner, depth)
                        if (res.flow == ControlFlow.RETURN) {
                            outcome = res
                            break
                        } else if (res.flow == ControlFlow.BREAK) {
                            break
                        }
                    }
                    if (outcome.stopsBlock) break
                }
                is IrInstruction.Repeat -> {
                    val count = ((evalExpr(ins.count, state, locals, userFnEval, depth) as? Number)?.toInt() ?: 0)
                        .coerceIn(0, 10_000)
                    for (i in 0 until count) {
                        val inner = locals.toMutableMap().apply { put(ins.indexVar, i) }
                        val res = runInstructions(ins.body, inner, depth)
                        if (res.flow == ControlFlow.RETURN) {
                            outcome = res
                            break
                        } else if (res.flow == ControlFlow.BREAK) {
                            break
                        }
                    }
                    if (outcome.stopsBlock) break
                }
                is IrInstruction.WhileLoop -> {
                    var iter = 0
                    val cap = ins.maxIterations.coerceIn(1, 10_000)
                    while (iter < cap && evalBool(ins.condition, state, locals, userFnEval, depth)) {
                        iter++
                        val res = runInstructions(ins.body, locals, depth)
                        if (res.flow == ControlFlow.RETURN) {
                            outcome = res
                            break
                        } else if (res.flow == ControlFlow.BREAK) {
                            break
                        }
                    }
                    if (outcome.stopsBlock) break
                }
                is IrInstruction.TryCatch -> {
                    val res = try {
                        runInstructions(ins.body, locals, depth)
                    } catch (e: Exception) {
                        val errLocals = locals.toMutableMap().apply { put(ins.errorVar, e.message ?: "Error") }
                        runInstructions(ins.onError, errLocals, depth)
                    }
                    if (res.stopsBlock) {
                        outcome = res
                        break
                    }
                }
                is IrInstruction.Break -> {
                    outcome = RunOutcome(flow = ControlFlow.BREAK)
                    break
                }
                is IrInstruction.Continue -> {
                    outcome = RunOutcome(flow = ControlFlow.CONTINUE)
                    break
                }
                is IrInstruction.Return -> {
                    outcome = RunOutcome(
                        flow = ControlFlow.RETURN,
                        returnValue = evalExpr(ins.value, state, locals, userFnEval, depth)
                    )
                    break
                }
                is IrInstruction.ClipboardCopy -> {
                    val text = formatValue(evalExpr(ins.value, state, locals, userFnEval, depth))
                    runCatching {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Kodra", text))
                    }
                    toastMessage = "Copied to clipboard"
                    toastTick++
                    emitLog("debug", "Clipboard copied (${text.length} chars)")
                }
                is IrInstruction.Share -> {
                    val text = formatValue(evalExpr(ins.text, state, locals, userFnEval, depth))
                    runCatching {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, ins.title))
                    }.onFailure { err ->
                        emitLog("warn", "Share failed: ${err.message}")
                    }
                    emitLog("info", "Share sheet invoked: ${ins.title}")
                }
                is IrInstruction.Delay -> {
                    val msVal = ((evalExpr(ins.ms, state, locals, userFnEval, depth) as? Number)?.toLong() ?: 0L)
                        .coerceIn(0L, 60_000L)
                    val captured = locals.toMap()
                    emitLog("debug", "Delay scheduled: ${msVal}ms")
                    scope.launch {
                        delay(msVal)
                        runInstructions(ins.actions, captured, 0)
                        notifySnapshot()
                    }
                }
                is IrInstruction.HttpRequest -> {
                    val urlStr = formatValue(evalExpr(ins.url, state, locals, userFnEval, depth)).trim()
                    val bodyStr = ins.body?.let { formatValue(evalExpr(it, state, locals, userFnEval, depth)) }
                    val captured = locals.toMap()
                    emitLog("info", "HTTP ${ins.method} $urlStr")
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                                    requestMethod = ins.method.uppercase()
                                    connectTimeout = 8000
                                    readTimeout = 8000
                                    if (ins.method.equals("POST", ignoreCase = true) && bodyStr != null) {
                                        doOutput = true
                                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                                        outputStream.use { os -> os.write(bodyStr.toByteArray(Charsets.UTF_8)) }
                                    }
                                }
                                try {
                                    val code = conn.responseCode
                                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                                    val resp = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                                    if (code in 200..299) resp else throw RuntimeException("HTTP $code: $resp")
                                } finally {
                                    conn.disconnect()
                                }
                            }
                        }
                        result.onSuccess { resp ->
                            emitLog("info", "HTTP ${ins.method} OK (${resp.length} chars)")
                            val targetVar = ins.targetVar
                            if (!targetVar.isNullOrBlank()) state[targetVar] = resp
                            val nextLocals = captured.toMutableMap().apply { put("response", resp) }
                            runInstructions(ins.onSuccess, nextLocals, 0)
                            notifySnapshot()
                        }.onFailure { err ->
                            val msg = err.message ?: "Network error"
                            emitLog("error", "HTTP ${ins.method} failed: $msg")
                            val errLocals = captured.toMutableMap().apply { put(ins.errorVar, msg) }
                            runInstructions(ins.onError, errLocals, 0)
                            notifySnapshot()
                        }
                    }
                }
                is IrInstruction.Haptic -> {
                    val type = if (ins.style == "heavy" || ins.style == "error") {
                        HapticFeedbackType.LongPress
                    } else {
                        HapticFeedbackType.TextHandleMove
                    }
                    runCatching { haptic.performHapticFeedback(type) }
                    emitLog("debug", "Haptic: ${ins.style}")
                }
                is IrInstruction.PickMedia -> {
                    pendingMediaPick = ins.targetVar to ins.onSuccess
                    val mt = when (ins.mediaType.lowercase()) {
                        "video" -> ActivityResultContracts.PickVisualMedia.VideoOnly
                        "any" -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
                        else -> ActivityResultContracts.PickVisualMedia.ImageOnly
                    }
                    runCatching {
                        mediaPickerLauncher.launch(PickVisualMediaRequest(mt))
                    }.onFailure { err ->
                        pendingMediaPick = null
                        emitLog("warn", "Photo picker unavailable: ${err.message}")
                    }
                }
                is IrInstruction.StorageWrite -> {
                    val k = formatValue(evalExpr(ins.key, state, locals, userFnEval, depth))
                    val v = formatValue(evalExpr(ins.value, state, locals, userFnEval, depth))
                    runCatching {
                        context.getSharedPreferences("kodra_preview_kv", Context.MODE_PRIVATE)
                            .edit().putString(k, v).apply()
                    }
                    emitLog("debug", "KV write: $k")
                }
                is IrInstruction.StorageRead -> {
                    val k = formatValue(evalExpr(ins.key, state, locals, userFnEval, depth))
                    val def = ins.defaultValue?.let { formatValue(evalExpr(it, state, locals, userFnEval, depth)) }.orEmpty()
                    val loaded = runCatching {
                        context.getSharedPreferences("kodra_preview_kv", Context.MODE_PRIVATE)
                            .getString(k, def) ?: def
                    }.getOrDefault(def)
                    state[ins.targetVar] = loaded
                    emitLog("debug", "KV read: $k -> ${ins.targetVar}")
                }
                is IrInstruction.NativeCall -> {
                    val msg = "Native extension '${ins.extension}.${ins.method}' requires a compiled Android build (not available in live preview)."
                    emitLog("warn", msg)
                    val errLocals = locals.toMutableMap().apply { put(ins.errorVar, msg) }
                    runInstructions(ins.onError, errLocals, depth + 1)
                }
            }
        }
        outcome
    }

    fun dispatchActions(instructions: List<IrInstruction>, locals: Map<String, Any?> = emptyMap()) {
        runInstructions(instructions, locals, 0)
        recomputeDerived()
        notifySnapshot()
    }

    val screen = ir.screens.firstOrNull { it.id == currentScreenId } ?: ir.screens.firstOrNull()

    // Lifecycle hooks: onAppStart, onScreenEnter, onScreenExit
    LaunchedEffect(ir.packageName, resetToken) {
        notifySnapshot()
        if (ir.onAppStart.isNotEmpty()) {
            emitLog("debug", "Lifecycle: onAppStart")
            dispatchActions(ir.onAppStart)
        }
    }

    LaunchedEffect(currentScreenId, resetToken) {
        if (screen != null && screen.onScreenEnter.isNotEmpty()) {
            emitLog("debug", "Lifecycle: onScreenEnter(${screen.id})")
            dispatchActions(screen.onScreenEnter)
        }
    }

    DisposableEffect(currentScreenId, resetToken) {
        onDispose {
            if (screen != null && screen.onScreenExit.isNotEmpty()) {
                runCatching {
                    emitLog("debug", "Lifecycle: onScreenExit(${screen.id})")
                    runInstructions(screen.onScreenExit, emptyMap(), 0)
                }
            }
        }
    }

    val maxWidth = if (tabletFrame) 640.dp else 380.dp

    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Surface(
            modifier = Modifier
                .widthIn(max = maxWidth)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(24.dp)),
            color = bgColor
        ) {
            Column {
                // Simulated native app top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surfaceColor)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (backStack.isNotEmpty()) {
                        IconButton(onClick = { dispatchActions(listOf(IrInstruction.NavigateBack)) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = contentColor
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.padding(start = 10.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = screen?.title ?: ir.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = contentColor
                        )
                        Text(
                            text = "${ir.packageName} • /${screen?.id ?: ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor.copy(alpha = 0.6f)
                        )
                    }
                }
                HorizontalDivider(color = contentColor.copy(alpha = 0.08f))

                if (screen == null) {
                    Box(modifier = Modifier.padding(24.dp)) {
                        Text("No screen defined in compiled IR.", color = contentColor.copy(alpha = 0.7f))
                    }
                } else {
                    val safePadding = screen.paddingDp.coerceIn(0, 64)
                    val screenBg = screen.backgroundColor?.let { parseHexColor(it, bgColor) } ?: bgColor
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(screenBg)
                            .padding(safePadding.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        screen.widgets.forEach { w ->
                            RenderIrWidget(
                                w = w,
                                state = state,
                                fnEval = userFnEval,
                                primary = primaryColor,
                                surface = surfaceColor,
                                contentColor = contentColor,
                                onAction = { insList, locals -> dispatchActions(insList, locals) },
                                onStateEdit = { key, value ->
                                    if (key !in computedNames) {
                                        state[key] = value
                                        recomputeDerived()
                                        notifySnapshot()
                                    }
                                }
                            )
                        }
                    }
                }

                toastMessage?.let { msg ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = Color(0xE621262D),
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = msg,
                                color = Color(0xFFF0F6FC),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                if (ir.bottomNav.isNotEmpty()) {
                    HorizontalDivider(color = contentColor.copy(alpha = 0.08f))
                    NavigationBar(containerColor = surfaceColor) {
                        ir.bottomNav.forEach { item ->
                            NavigationBarItem(
                                selected = currentScreenId == item.screenId,
                                onClick = {
                                    if (ir.screens.any { it.id == item.screenId }) {
                                        currentScreenId = item.screenId
                                        notifySnapshot()
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Default.Circle,
                                        contentDescription = item.label,
                                        modifier = Modifier.size(12.dp)
                                    )
                                },
                                label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            }
        }
    }

    activeAlert?.let { alert ->
        AlertDialog(
            onDismissRequest = { activeAlert = null },
            title = { Text(alert.title) },
            text = { Text(alert.message) },
            confirmButton = {
                TextButton(onClick = { activeAlert = null }) { Text("OK") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RenderIrWidget(
    w: IrWidget,
    state: Map<String, Any?>,
    fnEval: UserFnEvaluator,
    primary: Color,
    surface: Color,
    contentColor: Color,
    onAction: (List<IrInstruction>, Map<String, Any?>) -> Unit,
    onStateEdit: (String, Any?) -> Unit
) {
    val visibleExpr = w.visibleIf
    if (visibleExpr != null && !evalBool(visibleExpr, state, emptyMap(), fnEval, 0)) return

    when (w.kind) {
        "heading" -> {
            val txt = formatValue(evalExpr(w.value ?: w.text, state, emptyMap(), fnEval, 0))
            Text(
                text = txt,
                color = w.color?.let { parseHexColor(it, contentColor) } ?: contentColor,
                fontSize = (w.sizeSp ?: 22).coerceIn(10, 64).sp,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.headlineMedium
            )
        }
        "text" -> {
            val txt = formatValue(evalExpr(w.value ?: w.text, state, emptyMap(), fnEval, 0))
            Text(
                text = txt,
                color = w.color?.let { parseHexColor(it, contentColor) } ?: contentColor.copy(alpha = 0.88f),
                fontSize = (w.sizeSp ?: 14).coerceIn(8, 48).sp,
                style = MaterialTheme.typography.bodyLarge
            )
        }
        "button" -> {
            val label = formatValue(evalExpr(w.text ?: w.value, state, emptyMap(), fnEval, 0)).ifEmpty { "Button" }
            when (w.variant?.lowercase()) {
                "outlined" -> OutlinedButton(
                    onClick = { onAction(w.onClick, emptyMap()) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(label, color = primary)
                }
                "secondary" -> Button(
                    onClick = { onAction(w.onClick, emptyMap()) },
                    colors = ButtonDefaults.buttonColors(containerColor = surface, contentColor = contentColor)
                ) {
                    Text(label)
                }
                "text" -> TextButton(onClick = { onAction(w.onClick, emptyMap()) }) {
                    Text(label, color = primary)
                }
                else -> Button(
                    onClick = { onAction(w.onClick, emptyMap()) },
                    colors = ButtonDefaults.buttonColors(containerColor = primary, contentColor = Color(0xFF0B0F14))
                ) {
                    Text(label, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        "fab" -> {
            val label = formatValue(evalExpr(w.text ?: w.value, state, emptyMap(), fnEval, 0)).ifEmpty { "Action" }
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                ExtendedFloatingActionButton(
                    onClick = { onAction(w.onClick, emptyMap()) },
                    containerColor = w.color?.let { parseHexColor(it, primary) } ?: primary,
                    contentColor = Color(0xFF0B0F14),
                    icon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    text = { Text(label, fontWeight = FontWeight.SemiBold) }
                )
            }
        }
        "input" -> {
            val key = w.binding ?: return
            val label = formatValue(evalExpr(w.text, state, emptyMap(), fnEval, 0)).ifEmpty { key }
            val currentVal = state[key]?.toString() ?: ""
            OutlinedTextField(
                value = currentVal,
                onValueChange = {
                    onStateEdit(key, it)
                    if (w.onChange.isNotEmpty()) onAction(w.onChange, mapOf("value" to it))
                },
                label = { Text(label) },
                placeholder = w.placeholder?.let { ph -> { Text(ph) } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        "toggle" -> {
            val key = w.binding ?: return
            val label = formatValue(evalExpr(w.text, state, emptyMap(), fnEval, 0)).ifEmpty { key }
            val checked = state[key] as? Boolean ?: false
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, color = contentColor, modifier = Modifier.weight(1f))
                Switch(
                    checked = checked,
                    onCheckedChange = {
                        onStateEdit(key, it)
                        if (w.onChange.isNotEmpty()) onAction(w.onChange, mapOf("value" to it))
                        if (w.onClick.isNotEmpty()) onAction(w.onClick, mapOf("value" to it))
                    }
                )
            }
        }
        "checkbox" -> {
            val key = w.binding ?: return
            val label = formatValue(evalExpr(w.text, state, emptyMap(), fnEval, 0)).ifEmpty { key }
            val checked = state[key] as? Boolean ?: false
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val next = !checked
                        onStateEdit(key, next)
                        if (w.onChange.isNotEmpty()) onAction(w.onChange, mapOf("value" to next))
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = {
                        onStateEdit(key, it)
                        if (w.onChange.isNotEmpty()) onAction(w.onChange, mapOf("value" to it))
                    },
                    colors = CheckboxDefaults.colors(checkedColor = primary, uncheckedColor = contentColor.copy(alpha = 0.6f))
                )
                Text(label, color = contentColor, modifier = Modifier.weight(1f))
            }
        }
        "slider" -> {
            val key = w.binding ?: return
            val label = formatValue(evalExpr(w.text, state, emptyMap(), fnEval, 0)).ifEmpty { key }
            val minV = (w.minValue ?: 0.0).toFloat()
            val maxV = (w.maxValue ?: 100.0).toFloat().let { if (it <= minV) minV + 1f else it }
            val rawCur = (state[key] as? Number)?.toFloat() ?: minV
            val clamped = if (rawCur.isNaN() || rawCur.isInfinite()) minV else rawCur.coerceIn(minV, maxV)
            val steps = w.stepValue?.let { st ->
                if (st > 0.0) (((maxV - minV) / st.toFloat()).roundToInt() - 1).coerceIn(0, 100) else 0
            } ?: 0
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, color = contentColor, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = if (state[key] is Int || state[key] is Long) clamped.roundToInt().toString()
                        else "%.1f".format(clamped),
                        color = primary,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = clamped,
                    onValueChange = { nv ->
                        val nextVal: Any = if (state[key] is Int || state[key] is Long) nv.roundToInt() else nv.toDouble()
                        onStateEdit(key, nextVal)
                        if (w.onChange.isNotEmpty()) onAction(w.onChange, mapOf("value" to nextVal))
                    },
                    valueRange = minV..maxV,
                    steps = steps,
                    colors = SliderDefaults.colors(thumbColor = primary, activeTrackColor = primary)
                )
            }
        }
        "radio" -> {
            val key = w.binding ?: return
            val options = w.items.map { formatValue(evalExpr(it, state, emptyMap(), fnEval, 0)) }
            val current = state[key]?.toString() ?: ""
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                w.text?.let {
                    Text(
                        text = formatValue(evalExpr(it, state, emptyMap(), fnEval, 0)),
                        color = contentColor,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                options.forEach { opt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onStateEdit(key, opt)
                                if (w.onChange.isNotEmpty()) onAction(w.onChange, mapOf("value" to opt))
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = current == opt,
                            onClick = {
                                onStateEdit(key, opt)
                                if (w.onChange.isNotEmpty()) onAction(w.onChange, mapOf("value" to opt))
                            },
                            colors = RadioButtonDefaults.colors(selectedColor = primary, unselectedColor = contentColor.copy(alpha = 0.6f))
                        )
                        Text(opt, color = contentColor, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        "dropdown" -> {
            val key = w.binding ?: return
            val label = formatValue(evalExpr(w.text, state, emptyMap(), fnEval, 0)).ifEmpty { key }
            val options = w.items.map { formatValue(evalExpr(it, state, emptyMap(), fnEval, 0)) }
            val current = state[key]?.toString().orEmpty()
            var expanded by remember(w.id, key) { mutableStateOf(false) }

            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = current,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(label) },
                    placeholder = w.placeholder?.let { ph -> { Text(ph) } },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    options.forEach { opt ->
                        DropdownMenuItem(
                            text = { Text(opt) },
                            onClick = {
                                expanded = false
                                onStateEdit(key, opt)
                                if (w.onChange.isNotEmpty()) onAction(w.onChange, mapOf("value" to opt))
                            }
                        )
                    }
                }
            }
        }
        "tabs" -> {
            val key = w.binding ?: return
            val options = w.items.map { formatValue(evalExpr(it, state, emptyMap(), fnEval, 0)) }
            if (options.isEmpty()) return
            val current = state[key]?.toString().orEmpty()
            val selectedIdx = options.indexOfFirst { it == current }.coerceAtLeast(0)
            if (options.size <= 4) {
                TabRow(selectedTabIndex = selectedIdx, containerColor = surface, contentColor = primary) {
                    options.forEachIndexed { idx, opt ->
                        Tab(
                            selected = idx == selectedIdx,
                            onClick = {
                                onStateEdit(key, opt)
                                if (w.onChange.isNotEmpty()) onAction(w.onChange, mapOf("value" to opt))
                            },
                            text = { Text(opt, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            } else {
                ScrollableTabRow(selectedTabIndex = selectedIdx, containerColor = surface, contentColor = primary, edgePadding = 4.dp) {
                    options.forEachIndexed { idx, opt ->
                        Tab(
                            selected = idx == selectedIdx,
                            onClick = {
                                onStateEdit(key, opt)
                                if (w.onChange.isNotEmpty()) onAction(w.onChange, mapOf("value" to opt))
                            },
                            text = { Text(opt, maxLines = 1) }
                        )
                    }
                }
            }
        }
        "image" -> {
            val src = formatValue(evalExpr(w.value ?: w.text, state, emptyMap(), fnEval, 0))
            val caption = w.text?.let { formatValue(evalExpr(it, state, emptyMap(), fnEval, 0)) }.orEmpty()
            val heightDp = (w.heightDp ?: 140).coerceIn(48, 420).dp
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = w.color?.let { parseHexColor(it, surface) } ?: surface,
                border = BorderStroke(1.dp, contentColor.copy(alpha = 0.12f)),
                modifier = Modifier.fillMaxWidth().height(heightDp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (src.startsWith("http://") || src.startsWith("https://")) {
                        AsyncImage(
                            model = src,
                            contentDescription = caption.ifEmpty { "Image" },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(heightDp)
                        )
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, tint = primary, modifier = Modifier.size(28.dp))
                            Text(
                                text = caption.ifEmpty { src.ifEmpty { "Image" } },
                                style = MaterialTheme.typography.labelMedium,
                                color = contentColor.copy(alpha = 0.8f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        "card" -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = surface)
            ) {
                Column(
                    modifier = Modifier.padding((w.paddingDp ?: 14).coerceIn(0, 64).dp),
                    verticalArrangement = Arrangement.spacedBy((w.spacingDp ?: 8).coerceIn(0, 48).dp)
                ) {
                    w.children.forEach { child ->
                        RenderIrWidget(child, state, fnEval, primary, surface, contentColor, onAction, onStateEdit)
                    }
                }
            }
        }
        "column" -> {
            Column(verticalArrangement = Arrangement.spacedBy((w.spacingDp ?: 8).coerceIn(0, 48).dp)) {
                w.children.forEach { child ->
                    RenderIrWidget(child, state, fnEval, primary, surface, contentColor, onAction, onStateEdit)
                }
            }
        }
        "row" -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy((w.spacingDp ?: 8).coerceIn(0, 48).dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                w.children.forEach { child ->
                    RenderIrWidget(child, state, fnEval, primary, surface, contentColor, onAction, onStateEdit)
                }
            }
        }
        "badge" -> {
            val txt = formatValue(evalExpr(w.value ?: w.text, state, emptyMap(), fnEval, 0))
            Surface(
                color = primary.copy(alpha = 0.16f),
                shape = RoundedCornerShape(99.dp)
            ) {
                Text(
                    text = txt,
                    color = primary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        "progress" -> {
            val rawNum = (evalExpr(w.value, state, emptyMap(), fnEval, 0) as? Number)?.toFloat() ?: 0f
            val safeProgress = if (rawNum.isNaN() || rawNum.isInfinite()) 0f else (rawNum / 100f).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { safeProgress },
                color = primary,
                trackColor = contentColor.copy(alpha = 0.12f),
                modifier = Modifier.fillMaxWidth()
            )
        }
        "list" -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                w.text?.let {
                    Text(
                        text = formatValue(evalExpr(it, state, emptyMap(), fnEval, 0)),
                        color = contentColor,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                val boundItems = w.binding?.let { state[it] as? List<*> }
                val renderValues: List<Any?> = boundItems ?: w.items.map { evalExpr(it, state, emptyMap(), fnEval, 0) }
                renderValues.forEachIndexed { idx, itemVal ->
                    val tpl = w.itemTemplate
                    val displayText = if (!tpl.isNullOrBlank()) {
                        interpolateItemTemplate(tpl, itemVal, idx)
                    } else {
                        formatValue(itemVal)
                    }
                    val rowMod = if (w.onClick.isNotEmpty()) {
                        Modifier
                            .fillMaxWidth()
                            .clickable { onAction(w.onClick, mapOf("item" to itemVal, "index" to idx)) }
                    } else {
                        Modifier.fillMaxWidth()
                    }
                    Surface(
                        modifier = rowMod,
                        color = surface,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = displayText,
                            color = contentColor,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }
        "chip" -> {
            val label = formatValue(evalExpr(w.text ?: w.value, state, emptyMap(), fnEval, 0)).ifEmpty { "Chip" }
            AssistChip(
                onClick = { onAction(w.onClick, emptyMap()) },
                label = { Text(label, color = contentColor) },
                colors = AssistChipDefaults.assistChipColors(containerColor = surface)
            )
        }
        "snackbar" -> {
            val msg = formatValue(evalExpr(w.text ?: w.value, state, emptyMap(), fnEval, 0))
            Snackbar(containerColor = Color(0xFF323232), contentColor = Color.White) {
                Text(msg)
            }
        }
        "grid" -> {
            val cols = (w.columns ?: 2).coerceIn(1, 6)
            val gap = (w.spacingDp ?: 8).coerceIn(0, 32).dp
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                w.children.chunked(cols).forEach { rowKids ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        rowKids.forEach { child ->
                            Box(modifier = Modifier.weight(1f)) {
                                RenderIrWidget(child, state, fnEval, primary, surface, contentColor, onAction, onStateEdit)
                            }
                        }
                    }
                }
            }
        }
        "modal" -> {
            val title = formatValue(evalExpr(w.text, state, emptyMap(), fnEval, 0)).ifEmpty { "Modal" }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = surface,
                border = BorderStroke(1.dp, primary.copy(alpha = 0.6f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(title, color = primary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    w.children.forEach { child ->
                        RenderIrWidget(child, state, fnEval, primary, surface, contentColor, onAction, onStateEdit)
                    }
                    if (w.onClick.isNotEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            TextButton(onClick = { onAction(w.onClick, emptyMap()) }) {
                                Text("Confirm", color = primary)
                            }
                        }
                    }
                }
            }
        }
        "bottomSheet" -> {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 10.dp, bottomEnd = 10.dp),
                colors = CardDefaults.elevatedCardColors(containerColor = surface)
            ) {
                Column(
                    modifier = Modifier.padding((w.paddingDp ?: 14).coerceIn(4, 48).dp),
                    verticalArrangement = Arrangement.spacedBy((w.spacingDp ?: 8).coerceIn(0, 32).dp),
                    horizontalAlignment = Alignment.Start
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 36.dp, height = 4.dp)
                                .background(contentColor.copy(alpha = 0.25f), RoundedCornerShape(99.dp))
                        )
                    }
                    w.text?.let {
                        Text(
                            text = formatValue(evalExpr(it, state, emptyMap(), fnEval, 0)),
                            color = contentColor,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    w.children.forEach { child ->
                        RenderIrWidget(child, state, fnEval, primary, surface, contentColor, onAction, onStateEdit)
                    }
                }
            }
        }
        "canvas" -> {
            val h = (w.heightDp ?: 220).coerceIn(80, 480).dp
            when (w.id) {
                "game2d_canvas" -> {
                    val playerX = (state["playerX"] as? Number)?.toFloat() ?: 50f
                    val score = (state["score"] as? Number)?.toInt() ?: 0
                    val combo = (state["combo"] as? Number)?.toInt() ?: 1
                    val fuel = (state["fuel"] as? Number)?.toFloat() ?: 100f
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(h)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0A0612))
                            .border(1.dp, primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    ) {
                        val wPx = size.width
                        val hPx = size.height
                        for (i in 1..2) {
                            val lx = wPx * (i / 3f)
                            drawLine(Color.White.copy(alpha = 0.14f), Offset(lx, 0f), Offset(lx, hPx), 1.5f)
                        }
                        val shift = (score % 120).toFloat() / 120f
                        for (i in 0..18) {
                            val sx = ((i * 73) % 100) / 100f * wPx
                            val sy = ((((i * 37) % 100) / 100f) + shift) % 1f * hPx
                            drawCircle(Color.White.copy(alpha = if (i % 3 == 0) 0.78f else 0.4f), radius = if (i % 3 == 0) 3.2f else 1.8f, center = Offset(sx, sy))
                        }
                        val orbX = (((score / 25) % 3) * 0.33f + 0.165f) * wPx
                        val orbY = (0.18f + shift * 0.55f) * hPx
                        drawCircle(Color(0xFF22D3EE).copy(alpha = 0.28f), radius = 22f, center = Offset(orbX, orbY))
                        drawCircle(Color(0xFF22D3EE), radius = 10f, center = Offset(orbX, orbY))
                        val shipX = (playerX.coerceIn(8f, 92f) / 100f) * wPx
                        val shipY = hPx * 0.76f
                        val thrustR = (10f + combo * 2.5f).coerceAtMost(28f)
                        drawCircle(Color(0xFFEC4899).copy(alpha = 0.45f), radius = thrustR, center = Offset(shipX, shipY + 22f))
                        val ship = Path().apply {
                            moveTo(shipX, shipY - 26f)
                            lineTo(shipX - 18f, shipY + 18f)
                            lineTo(shipX, shipY + 8f)
                            lineTo(shipX + 18f, shipY + 18f)
                            close()
                        }
                        drawPath(ship, color = Color(0xFF22D3EE))
                        drawPath(ship, color = Color.White.copy(alpha = 0.65f), style = Stroke(width = 1.5f))
                        val fuelFrac = (fuel / 100f).coerceIn(0f, 1f)
                        drawRect(Color(0xFF1E293B), topLeft = Offset(16f, 14f), size = Size(wPx - 32f, 9f))
                        drawRect(if (fuelFrac > 0.3f) Color(0xFFEC4899) else Color(0xFFEF4444), topLeft = Offset(16f, 14f), size = Size((wPx - 32f) * fuelFrac, 9f))
                    }
                }
                "scene3d_canvas" -> {
                    val yawDeg = (state["yawDeg"] as? Number)?.toDouble() ?: 35.0
                    val pitchDeg = (state["pitchDeg"] as? Number)?.toDouble() ?: 22.0
                    val zoom = (state["zoom"] as? Number)?.toDouble() ?: 1.4
                    val fov = (state["fov"] as? Number)?.toDouble() ?: 60.0
                    val light = (state["lightIntensity"] as? Number)?.toFloat() ?: 85f
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(h)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF070712))
                            .border(1.dp, primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    ) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val gridStep = 28f
                        var gx = 0f
                        while (gx <= size.width) {
                            drawLine(Color.White.copy(alpha = 0.05f), Offset(gx, 0f), Offset(gx, size.height), 1f)
                            gx += gridStep
                        }
                        var gy = 0f
                        while (gy <= size.height) {
                            drawLine(Color.White.copy(alpha = 0.05f), Offset(0f, gy), Offset(size.width, gy), 1f)
                            gy += gridStep
                        }
                        val yaw = yawDeg * (Math.PI / 180.0)
                        val pitch = pitchDeg * (Math.PI / 180.0)
                        val fovRad = fov.coerceIn(30.0, 110.0) * (Math.PI / 180.0)
                        val focal = (minOf(size.width, size.height) * 0.44 / tan(fovRad / 2.0)).toFloat() * zoom.toFloat().coerceIn(0.4f, 4f)
                        val verts = arrayOf(
                            floatArrayOf(-1f, -1f, -1f), floatArrayOf(1f, -1f, -1f),
                            floatArrayOf(1f, 1f, -1f), floatArrayOf(-1f, 1f, -1f),
                            floatArrayOf(-1f, -1f, 1f), floatArrayOf(1f, -1f, 1f),
                            floatArrayOf(1f, 1f, 1f), floatArrayOf(-1f, 1f, 1f)
                        )
                        val proj = verts.map { v ->
                            val x1 = v[0] * cos(yaw) - v[2] * sin(yaw)
                            val z1 = v[0] * sin(yaw) + v[2] * cos(yaw)
                            val y2 = v[1] * cos(pitch) - z1 * sin(pitch)
                            val z2 = v[1] * sin(pitch) + z1 * cos(pitch) + 4.5
                            Offset(cx + (x1 / z2 * focal).toFloat(), cy + (y2 / z2 * focal).toFloat())
                        }
                        val alpha = (0.35f + (light / 100f) * 0.65f).coerceIn(0.25f, 1f)
                        val edges = arrayOf(0 to 1, 1 to 2, 2 to 3, 3 to 0, 4 to 5, 5 to 6, 6 to 7, 7 to 4, 0 to 4, 1 to 5, 2 to 6, 3 to 7)
                        edges.forEachIndexed { idx, (a, b) ->
                            val edgeColor = if (idx < 4) Color(0xFF8B5CF6) else if (idx < 8) Color(0xFF22D3EE) else Color(0xFFC084FC)
                            drawLine(edgeColor.copy(alpha = alpha), proj[a], proj[b], strokeWidth = 3f)
                        }
                        proj.forEach { p ->
                            drawCircle(Color(0xFF22D3EE).copy(alpha = alpha), radius = 5f, center = p)
                        }
                    }
                }
                else -> {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(h)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0F172A))
                            .border(1.dp, primary.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    ) {
                        val step = 32f
                        var x = 0f
                        while (x <= size.width) {
                            drawLine(Color.White.copy(alpha = 0.1f), Offset(x, 0f), Offset(x, size.height), 1f)
                            x += step
                        }
                        var y = 0f
                        while (y <= size.height) {
                            drawLine(Color.White.copy(alpha = 0.1f), Offset(0f, y), Offset(size.width, y), 1f)
                            y += step
                        }
                        drawCircle(primary, radius = minOf(size.width, size.height) * 0.28f, style = Stroke(width = 4f))
                    }
                }
            }
        }
        "divider" -> HorizontalDivider(color = contentColor.copy(alpha = 0.12f))
        "spacer" -> Spacer(modifier = Modifier.height((w.heightDp ?: 12).coerceIn(0, 200).dp))
        else -> {
            Text(
                text = "[Unsupported widget: ${w.kind}]",
                color = Color(0xFFFBBF24),
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

private fun interpolateItemTemplate(template: String, item: Any?, index: Int): String {
    val pattern = Regex("""\$\{([^}]+)\}""")
    return pattern.replace(template) { m ->
        val token = m.groupValues[1].trim()
        when {
            token == "item" -> formatValue(item)
            token == "index" -> index.toString()
            token.startsWith("item.") -> {
                val prop = token.removePrefix("item.")
                val map = item as? Map<*, *>
                formatValue(map?.get(prop))
            }
            else -> ""
        }
    }
}

private fun evalExpr(
    expr: IrExpr?,
    state: Map<String, Any?>,
    locals: Map<String, Any?>,
    fnEval: UserFnEvaluator? = null,
    depth: Int = 0
): Any? = when (expr) {
    null, IrExpr.ConstNull -> null
    is IrExpr.ConstString -> expr.value
    is IrExpr.ConstNumber -> if (expr.isInt) expr.value.toInt() else expr.value
    is IrExpr.ConstBool -> expr.value
    is IrExpr.LoadState -> if (locals.containsKey(expr.name)) locals[expr.name] else state[expr.name]
    is IrExpr.Concat -> expr.parts.joinToString("") { formatValue(evalExpr(it, state, locals, fnEval, depth)) }
    is IrExpr.ListLiteral -> expr.elements.map { evalExpr(it, state, locals, fnEval, depth) }
    is IrExpr.MapLiteral -> expr.entries.mapValues { (_, v) -> evalExpr(v, state, locals, fnEval, depth) }
    is IrExpr.IndexGet -> {
        val target = evalExpr(expr.target, state, locals, fnEval, depth)
        val idx = evalExpr(expr.index, state, locals, fnEval, depth)
        when (target) {
            is List<*> -> target.getOrNull((idx as? Number)?.toInt() ?: -1)
            is Map<*, *> -> target[formatValue(idx)]
            is String -> (idx as? Number)?.toInt()?.let { if (it in target.indices) target[it].toString() else null }
            else -> null
        }
    }
    is IrExpr.MemberGet -> {
        val target = evalExpr(expr.target, state, locals, fnEval, depth)
        when (expr.member) {
            "length", "size" -> collectionLen(target)
            "isEmpty" -> collectionLen(target) == 0
            else -> (target as? Map<*, *>)?.get(expr.member)
        }
    }
    is IrExpr.Ternary -> {
        if (evalBool(expr.condition, state, locals, fnEval, depth)) evalExpr(expr.thenExpr, state, locals, fnEval, depth)
        else evalExpr(expr.elseExpr, state, locals, fnEval, depth)
    }
    is IrExpr.Call -> {
        val args = expr.args.map { evalExpr(it, state, locals, fnEval, depth) }
        if (expr.name in BUILTIN_NAMES) evalBuiltin(expr.name, args)
        else fnEval?.invoke(expr.name, args, depth + 1)
    }
    is IrExpr.UnOp -> {
        val inner = evalExpr(expr.operand, state, locals, fnEval, depth)
        when (expr.op) {
            "!" -> !asBool(inner)
            "-" -> -((inner as? Number)?.toDouble() ?: 0.0)
            else -> inner
        }
    }
    is IrExpr.BinOp -> {
        val l = evalExpr(expr.left, state, locals, fnEval, depth)
        val r = evalExpr(expr.right, state, locals, fnEval, depth)
        when (expr.op) {
            "+" -> if (l is String || r is String) "${formatValue(l)}${formatValue(r)}"
            else ((l as? Number)?.toDouble() ?: 0.0) + ((r as? Number)?.toDouble() ?: 0.0)
            "-" -> ((l as? Number)?.toDouble() ?: 0.0) - ((r as? Number)?.toDouble() ?: 0.0)
            "*" -> ((l as? Number)?.toDouble() ?: 0.0) * ((r as? Number)?.toDouble() ?: 0.0)
            "/" -> {
                val denom = (r as? Number)?.toDouble() ?: 0.0
                if (denom == 0.0) 0.0 else ((l as? Number)?.toDouble() ?: 0.0) / denom
            }
            "%" -> {
                val denom = (r as? Number)?.toDouble() ?: 0.0
                if (denom == 0.0) 0.0 else ((l as? Number)?.toDouble() ?: 0.0) % denom
            }
            "==" -> formatValue(l) == formatValue(r)
            "!=" -> formatValue(l) != formatValue(r)
            ">" -> ((l as? Number)?.toDouble() ?: 0.0) > ((r as? Number)?.toDouble() ?: 0.0)
            "<" -> ((l as? Number)?.toDouble() ?: 0.0) < ((r as? Number)?.toDouble() ?: 0.0)
            ">=" -> ((l as? Number)?.toDouble() ?: 0.0) >= ((r as? Number)?.toDouble() ?: 0.0)
            "<=" -> ((l as? Number)?.toDouble() ?: 0.0) <= ((r as? Number)?.toDouble() ?: 0.0)
            "&&" -> asBool(l) && asBool(r)
            "||" -> asBool(l) || asBool(r)
            else -> null
        }
    }
}

private fun evalBuiltin(name: String, args: List<Any?>): Any? = when (name) {
    "abs" -> abs((args.getOrNull(0) as? Number)?.toDouble() ?: 0.0)
    "min" -> min(
        (args.getOrNull(0) as? Number)?.toDouble() ?: 0.0,
        (args.getOrNull(1) as? Number)?.toDouble() ?: 0.0
    )
    "max" -> max(
        (args.getOrNull(0) as? Number)?.toDouble() ?: 0.0,
        (args.getOrNull(1) as? Number)?.toDouble() ?: 0.0
    )
    "pow" -> {
        val a = (args.getOrNull(0) as? Number)?.toDouble() ?: 0.0
        val b = (args.getOrNull(1) as? Number)?.toDouble() ?: 0.0
        a.pow(b).let { if (it.isFinite()) it else 0.0 }
    }
    "round" -> {
        val v = (args.getOrNull(0) as? Number)?.toDouble() ?: 0.0
        if (v.isFinite()) v.roundToInt() else 0
    }
    "floor" -> floor((args.getOrNull(0) as? Number)?.toDouble() ?: 0.0)
    "ceil" -> ceil((args.getOrNull(0) as? Number)?.toDouble() ?: 0.0)
    "sqrt" -> {
        val v = (args.getOrNull(0) as? Number)?.toDouble() ?: 0.0
        if (v < 0.0) 0.0 else sqrt(v)
    }
    "clamp" -> {
        val v = (args.getOrNull(0) as? Number)?.toDouble() ?: 0.0
        val lo = (args.getOrNull(1) as? Number)?.toDouble() ?: 0.0
        val hi = (args.getOrNull(2) as? Number)?.toDouble() ?: 0.0
        v.coerceIn(min(lo, hi), max(lo, hi))
    }
    "len" -> collectionLen(args.getOrNull(0))
    "isEmpty" -> collectionLen(args.getOrNull(0)) == 0
    "upper" -> formatValue(args.getOrNull(0)).uppercase()
    "lower" -> formatValue(args.getOrNull(0)).lowercase()
    "trim" -> formatValue(args.getOrNull(0)).trim()
    "contains" -> when (val t = args.getOrNull(0)) {
        is String -> t.contains(formatValue(args.getOrNull(1)))
        is Collection<*> -> t.contains(args.getOrNull(1))
        else -> false
    }
    "startsWith" -> formatValue(args.getOrNull(0)).startsWith(formatValue(args.getOrNull(1)))
    "endsWith" -> formatValue(args.getOrNull(0)).endsWith(formatValue(args.getOrNull(1)))
    "replace" -> formatValue(args.getOrNull(0)).replace(
        formatValue(args.getOrNull(1)),
        formatValue(args.getOrNull(2))
    )
    "split" -> formatValue(args.getOrNull(0)).split(formatValue(args.getOrNull(1)))
    "join" -> {
        val col = args.getOrNull(0)
        val sep = formatValue(args.getOrNull(1))
        (col as? Collection<*>)?.joinToString(sep) { formatValue(it) } ?: formatValue(col)
    }
    "first" -> (args.getOrNull(0) as? List<*>)?.firstOrNull()
    "last" -> (args.getOrNull(0) as? List<*>)?.lastOrNull()
    "containsKey" -> (args.getOrNull(0) as? Map<*, *>)?.containsKey(formatValue(args.getOrNull(1))) == true
    "toInt" -> {
        val v = args.getOrNull(0)
        (v as? Number)?.toInt() ?: v?.toString()?.toDoubleOrNull()?.toInt() ?: 0
    }
    "toNumber" -> {
        val v = args.getOrNull(0)
        (v as? Number)?.toDouble() ?: v?.toString()?.toDoubleOrNull() ?: 0.0
    }
    "toString" -> formatValue(args.getOrNull(0))
    "toBool" -> asBool(args.getOrNull(0))
    "distinct" -> (args.getOrNull(0) as? List<*>)?.distinct().orEmpty()
    "reverse" -> (args.getOrNull(0) as? List<*>)?.reversed().orEmpty()
    "slice" -> {
        val src = args.getOrNull(0) as? List<*> ?: return emptyList<Any?>()
        val lo = ((args.getOrNull(1) as? Number)?.toInt() ?: 0).coerceIn(0, src.size)
        val hi = ((args.getOrNull(2) as? Number)?.toInt() ?: src.size).coerceIn(lo, src.size)
        src.subList(lo, hi)
    }
    "map" -> {
        val src = args.getOrNull(0) as? List<*> ?: return emptyList<Any?>()
        val op = formatValue(args.getOrNull(1))
        src.map { item ->
            when (op) {
                "upper" -> formatValue(item).uppercase()
                "lower" -> formatValue(item).lowercase()
                "trim" -> formatValue(item).trim()
                "double" -> ((item as? Number)?.toDouble() ?: formatValue(item).toDoubleOrNull() ?: 0.0) * 2.0
                "square" -> {
                    val v = (item as? Number)?.toDouble() ?: formatValue(item).toDoubleOrNull() ?: 0.0
                    v * v
                }
                "len" -> collectionLen(item)
                "toString" -> formatValue(item)
                "toInt" -> (item as? Number)?.toInt() ?: formatValue(item).toDoubleOrNull()?.toInt() ?: 0
                else -> (item as? Map<*, *>)?.get(op) ?: item
            }
        }
    }
    "filter" -> {
        val src = args.getOrNull(0) as? List<*> ?: return emptyList<Any?>()
        val pred = formatValue(args.getOrNull(1))
        src.filter { evalPreviewPred(it, pred) }
    }
    "find" -> {
        val src = args.getOrNull(0) as? List<*> ?: return null
        val pred = formatValue(args.getOrNull(1))
        src.firstOrNull { evalPreviewPred(it, pred) }
    }
    "sortBy" -> {
        val src = args.getOrNull(0) as? List<*> ?: return emptyList<Any?>()
        val desc = formatValue(args.getOrNull(1)).equals("desc", ignoreCase = true)
        val sorted = src.sortedWith(compareBy { formatValue(it).lowercase() })
        if (desc) sorted.reversed() else sorted
    }
    "reduce" -> {
        val src = args.getOrNull(0) as? List<*> ?: return args.getOrNull(1)
        val initial = args.getOrNull(1)
        when (formatValue(args.getOrNull(2))) {
            "sum", "+" -> src.fold((initial as? Number)?.toDouble() ?: 0.0) { acc, el ->
                acc + ((el as? Number)?.toDouble() ?: formatValue(el).toDoubleOrNull() ?: 0.0)
            }
            "product", "*" -> src.fold((initial as? Number)?.toDouble() ?: 1.0) { acc, el ->
                acc * ((el as? Number)?.toDouble() ?: formatValue(el).toDoubleOrNull() ?: 1.0)
            }
            "join", "concat" -> src.fold(formatValue(initial)) { acc, el -> acc + formatValue(el) }
            "max" -> src.mapNotNull { (it as? Number)?.toDouble() ?: formatValue(it).toDoubleOrNull() }.maxOrNull() ?: initial
            "min" -> src.mapNotNull { (it as? Number)?.toDouble() ?: formatValue(it).toDoubleOrNull() }.minOrNull() ?: initial
            else -> initial
        }
    }
    else -> null
}

private fun evalPreviewPred(item: Any?, pred: String): Boolean = when {
    pred == "nonEmpty" -> collectionLen(item) > 0
    pred == "positive" -> ((item as? Number)?.toDouble() ?: formatValue(item).toDoubleOrNull() ?: 0.0) > 0.0
    pred == "even" -> ((item as? Number)?.toInt() ?: formatValue(item).toIntOrNull() ?: 1) % 2 == 0
    pred == "odd" -> ((item as? Number)?.toInt() ?: formatValue(item).toIntOrNull() ?: 0) % 2 != 0
    pred.startsWith(">") -> {
        val th = pred.drop(1).trim().toDoubleOrNull() ?: 0.0
        ((item as? Number)?.toDouble() ?: formatValue(item).toDoubleOrNull() ?: 0.0) > th
    }
    pred.startsWith("<") -> {
        val th = pred.drop(1).trim().toDoubleOrNull() ?: 0.0
        ((item as? Number)?.toDouble() ?: formatValue(item).toDoubleOrNull() ?: 0.0) < th
    }
    pred.startsWith("contains:") -> formatValue(item).contains(pred.removePrefix("contains:"), ignoreCase = true)
    else -> formatValue(item).equals(pred, ignoreCase = true)
}

private fun collectionLen(target: Any?): Int = when (target) {
    is String -> target.length
    is Collection<*> -> target.size
    is Map<*, *> -> target.size
    else -> 0
}

private fun asBool(v: Any?): Boolean = when (v) {
    is Boolean -> v
    is Number -> v.toDouble() != 0.0
    is String -> v.equals("true", ignoreCase = true)
    else -> false
}

private fun evalBool(
    expr: IrExpr,
    state: Map<String, Any?>,
    locals: Map<String, Any?>,
    fnEval: UserFnEvaluator? = null,
    depth: Int = 0
): Boolean = asBool(evalExpr(expr, state, locals, fnEval, depth))

private fun formatValue(value: Any?): String = when (value) {
    null -> ""
    is Double -> if (value.isNaN() || value.isInfinite()) "0" else if (value % 1.0 == 0.0) value.toInt().toString() else "%.2f".format(value)
    else -> value.toString()
}

private fun parseHexColor(hex: String, fallback: Color): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex.trim()))
    }.getOrDefault(fallback)
}

fun currentPreviewTimeText(): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
