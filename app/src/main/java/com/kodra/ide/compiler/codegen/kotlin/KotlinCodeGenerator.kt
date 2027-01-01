package com.kodra.ide.compiler.codegen.kotlin

import com.kodra.ide.compiler.ast.KodraType
import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.compiler.ir.IrExpr
import com.kodra.ide.compiler.ir.IrInstruction
import com.kodra.ide.compiler.ir.IrScreen
import com.kodra.ide.compiler.ir.IrWidget

/**
 * Generates clean, idiomatic, compilable Jetpack Compose Kotlin code from Kodra Typed IR.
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
        appendLine("import androidx.activity.ComponentActivity")
        appendLine("import androidx.activity.compose.setContent")
        appendLine("import androidx.activity.enableEdgeToEdge")
        appendLine("import androidx.compose.foundation.layout.fillMaxSize")
        appendLine("import androidx.compose.foundation.layout.padding")
        appendLine("import androidx.compose.material3.AlertDialog")
        appendLine("import androidx.compose.material3.Scaffold")
        appendLine("import androidx.compose.material3.Text")
        appendLine("import androidx.compose.material3.TextButton")
        appendLine("import androidx.compose.runtime.collectAsState")
        appendLine("import androidx.compose.runtime.getValue")
        appendLine("import androidx.compose.ui.Modifier")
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
        appendLine("                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->")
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
        appendLine("import androidx.lifecycle.ViewModel")
        appendLine("import kotlinx.coroutines.flow.MutableStateFlow")
        appendLine("import kotlinx.coroutines.flow.StateFlow")
        appendLine("import kotlinx.coroutines.flow.asStateFlow")
        appendLine("import kotlinx.coroutines.flow.update")
        appendLine()
        appendLine("data class AlertPayload(val title: String, val message: String)")
        appendLine()
        appendLine("data class AppUiState(")
        appendLine("    val currentScreen: String = \"${ir.startScreen}\",")
        appendLine("    val backStack: List<String> = emptyList(),")
        appendLine("    val alert: AlertPayload? = null,")
        ir.stateSlots.forEachIndexed { idx, slot ->
            val comma = if (idx < ir.stateSlots.lastIndex) "," else ""
            appendLine("    val ${slot.name}: ${slot.type.kotlinType} = ${emitExpr(slot.initial, prefix = "")}$comma")
        }
        appendLine(")")
        appendLine()
        appendLine("class AppViewModel : ViewModel() {")
        appendLine("    private val _state = MutableStateFlow(AppUiState())")
        appendLine("    val state: StateFlow<AppUiState> = _state.asStateFlow()")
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
        appendLine("    fun resetState() { _state.value = AppUiState(currentScreen = _state.value.currentScreen) }")
        appendLine()
        appendLine("    fun update(transform: (AppUiState) -> AppUiState) { _state.update(transform) }")
        ir.functions.forEach { fn ->
            appendLine()
            appendLine("    fun ${sanitizeId(fn.name)}() {")
            fn.instructions.forEach { emitInstruction(it, "        ", this) }
            appendLine("    }")
        }
        appendLine("}")
    }

    private fun generateScreen(ir: IrApp, screen: IrScreen): String = buildString {
        val cls = screenClassName(screen.id)
        appendLine("package ${ir.packageName}.ui.screens")
        appendLine()
        appendLine("import androidx.compose.foundation.layout.*")
        appendLine("import androidx.compose.foundation.rememberScrollState")
        appendLine("import androidx.compose.foundation.verticalScroll")
        appendLine("import androidx.compose.material3.*")
        appendLine("import androidx.compose.runtime.Composable")
        appendLine("import androidx.compose.ui.Alignment")
        appendLine("import androidx.compose.ui.Modifier")
        appendLine("import androidx.compose.ui.unit.dp")
        appendLine("import androidx.compose.ui.unit.sp")
        appendLine("import ${ir.packageName}.state.AppUiState")
        appendLine("import ${ir.packageName}.state.AppViewModel")
        appendLine()
        appendLine("@Composable")
        appendLine("fun $cls(")
        appendLine("    vm: AppViewModel,")
        appendLine("    state: AppUiState,")
        appendLine("    modifier: Modifier = Modifier")
        appendLine(") {")
        val scrollMod = if (screen.scrollable) ".verticalScroll(rememberScrollState())" else ""
        appendLine("    Column(")
        appendLine("        modifier = modifier")
        appendLine("            .fillMaxSize()")
        appendLine("            $scrollMod")
        appendLine("            .padding(${screen.paddingDp}.dp),")
        appendLine("        verticalArrangement = Arrangement.spacedBy(12.dp)")
        appendLine("    ) {")
        screen.widgets.forEach { w -> emitWidget(w, "        ", this) }
        appendLine("    }")
        appendLine("}")
    }

    private fun emitWidget(w: IrWidget, indent: String, sb: StringBuilder) {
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
                w.onClick.forEach { emitInstruction(it, "$innerIndent    ", sb) }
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
                w.children.forEach { emitWidget(it, "$innerIndent        ", sb) }
                sb.appendLine("${innerIndent}    }")
                sb.appendLine("${innerIndent}}")
            }
            "column" -> {
                sb.appendLine("${innerIndent}Column(verticalArrangement = Arrangement.spacedBy(${w.spacingDp ?: 8}.dp)) {")
                w.children.forEach { emitWidget(it, "$innerIndent    ", sb) }
                sb.appendLine("${innerIndent}}")
            }
            "row" -> {
                sb.appendLine("${innerIndent}Row(horizontalArrangement = Arrangement.spacedBy(${w.spacingDp ?: 8}.dp), verticalAlignment = Alignment.CenterVertically) {")
                w.children.forEach { emitWidget(it, "$innerIndent    ", sb) }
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
                    sb.appendLine("${innerIndent}Text(text = ${emitAsString(it)}, style = MaterialTheme.typography.titleSmall)")
                }
                w.items.forEach { item ->
                    sb.appendLine("${innerIndent}Surface(modifier = Modifier.fillMaxWidth(), tonalElevation = 2.dp) { Text(text = ${emitAsString(item)}, modifier = Modifier.padding(12.dp)) }")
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

    private fun emitInstruction(ins: IrInstruction, indent: String, sb: StringBuilder) {
        when (ins) {
            is IrInstruction.Navigate -> sb.appendLine("${indent}vm.navigate(\"${ins.screenId}\")")
            is IrInstruction.NavigateBack -> sb.appendLine("${indent}vm.popBack()")
            is IrInstruction.StoreState -> sb.appendLine("${indent}vm.update { it.copy(${ins.name} = ${emitExpr(ins.value)}) }")
            is IrInstruction.AddState -> sb.appendLine("${indent}vm.update { it.copy(${ins.name} = it.${ins.name} + ${emitExpr(ins.delta)}) }")
            is IrInstruction.SubState -> sb.appendLine("${indent}vm.update { it.copy(${ins.name} = it.${ins.name} - ${emitExpr(ins.delta)}) }")
            is IrInstruction.ToggleState -> sb.appendLine("${indent}vm.update { it.copy(${ins.name} = !it.${ins.name}) }")
            is IrInstruction.Alert -> sb.appendLine("${indent}vm.showAlert(\"${escapeKt(ins.title)}\", ${emitAsString(ins.message)})")
            is IrInstruction.ResetAllState -> sb.appendLine("${indent}vm.resetState()")
            is IrInstruction.InvokeFn -> sb.appendLine("${indent}vm.${sanitizeId(ins.name)}()")
            is IrInstruction.Branch -> {
                sb.appendLine("${indent}if (${emitExpr(ins.condition)}) {")
                ins.thenBlock.forEach { emitInstruction(it, "$indent    ", sb) }
                sb.appendLine("${indent}}")
                if (ins.elseBlock.isNotEmpty()) {
                    sb.appendLine("${indent}else {")
                    ins.elseBlock.forEach { emitInstruction(it, "$indent    ", sb) }
                    sb.appendLine("${indent}}")
                }
            }
        }
    }

    private fun emitAsString(expr: IrExpr): String = when {
        expr.type == KodraType.STRING -> emitExpr(expr)
        else -> "(${emitExpr(expr)}).toString()"
    }

    private fun emitExpr(expr: IrExpr, prefix: String = "state."): String = when (expr) {
        is IrExpr.ConstString -> "\"${escapeKt(expr.value)}\""
        is IrExpr.ConstNumber -> if (expr.isInt) expr.value.toInt().toString() else expr.value.toString()
        is IrExpr.ConstBool -> expr.value.toString()
        is IrExpr.ConstNull -> "null"
        is IrExpr.LoadState -> "$prefix${expr.name}"
        is IrExpr.Concat -> {
            if (expr.parts.isEmpty()) "\"\""
            else buildString {
                append("\"")
                expr.parts.forEach { part ->
                    when (part) {
                        is IrExpr.ConstString -> append(escapeKt(part.value))
                        is IrExpr.LoadState -> append("\${$prefix${part.name}}")
                        else -> append("\${${emitExpr(part, prefix)}}")
                    }
                }
                append("\"")
            }
        }
        is IrExpr.BinOp -> "(${emitExpr(expr.left, prefix)} ${expr.op} ${emitExpr(expr.right, prefix)})"
        is IrExpr.UnOp -> "${expr.op}(${emitExpr(expr.operand, prefix)})"
        is IrExpr.ListLiteral -> "listOf(${expr.elements.joinToString(", ") { emitExpr(it, prefix) }})"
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
