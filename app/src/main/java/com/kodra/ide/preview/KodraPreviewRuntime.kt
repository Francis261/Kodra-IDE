package com.kodra.ide.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.compiler.ir.IrExpr
import com.kodra.ide.compiler.ir.IrInstruction
import com.kodra.ide.compiler.ir.IrWidget

private data class PreviewAlert(val title: String, val message: String)

/**
 * Real live Jetpack Compose runtime interpreter for compiled Kodra Typed IR (IrApp).
 * Executes state slots, expressions, conditionals, functions, alerts, and navigation natively.
 */
@Composable
fun KodraLivePreviewCanvas(
    ir: IrApp,
    resetToken: Int,
    tabletFrame: Boolean,
    modifier: Modifier = Modifier,
    onStateSnapshot: (Map<String, Any?>, String) -> Unit = { _, _ -> }
) {
    val state = remember(ir.packageName, ir.stateSlots, resetToken) {
        mutableStateMapOf<String, Any?>().apply {
            ir.stateSlots.forEach { slot -> put(slot.name, evalExpr(slot.initial, emptyMap())) }
        }
    }
    var currentScreenId by remember(ir.packageName, ir.startScreen, resetToken) { mutableStateOf(ir.startScreen) }
    val backStack = remember(ir.packageName, resetToken) { mutableStateListOf<String>() }
    var activeAlert by remember(resetToken) { mutableStateOf<PreviewAlert?>(null) }

    val primaryColor = parseHexColor(ir.primaryColor, MaterialTheme.colorScheme.primary)
    val bgColor = parseHexColor(ir.backgroundColor, MaterialTheme.colorScheme.background)
    val surfaceColor = parseHexColor(ir.surfaceColor, MaterialTheme.colorScheme.surface)
    val contentColor = if (ir.darkMode) Color(0xFFE6EDF3) else Color(0xFF111827)

    fun notifySnapshot() {
        onStateSnapshot(state.toMap(), currentScreenId)
    }

    fun runInstructions(instructions: List<IrInstruction>) {
        instructions.forEach { ins ->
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
                is IrInstruction.StoreState -> state[ins.name] = evalExpr(ins.value, state)
                is IrInstruction.AddState -> {
                    val cur = (state[ins.name] as? Number)?.toDouble() ?: 0.0
                    val delta = (evalExpr(ins.delta, state) as? Number)?.toDouble() ?: 0.0
                    val res = cur + delta
                    state[ins.name] = if (state[ins.name] is Int) res.toInt() else res
                }
                is IrInstruction.SubState -> {
                    val cur = (state[ins.name] as? Number)?.toDouble() ?: 0.0
                    val delta = (evalExpr(ins.delta, state) as? Number)?.toDouble() ?: 0.0
                    val res = cur - delta
                    state[ins.name] = if (state[ins.name] is Int) res.toInt() else res
                }
                is IrInstruction.ToggleState -> {
                    val cur = (state[ins.name] as? Boolean) ?: false
                    state[ins.name] = !cur
                }
                is IrInstruction.Alert -> {
                    activeAlert = PreviewAlert(
                        title = ins.title,
                        message = formatValue(evalExpr(ins.message, state))
                    )
                }
                is IrInstruction.ResetAllState -> {
                    ir.stateSlots.forEach { slot -> state[slot.name] = evalExpr(slot.initial, emptyMap()) }
                }
                is IrInstruction.InvokeFn -> {
                    ir.functions.firstOrNull { it.name == ins.name }?.let { fn ->
                        runInstructions(fn.instructions)
                    }
                }
                is IrInstruction.Branch -> {
                    val cond = evalBool(ins.condition, state)
                    runInstructions(if (cond) ins.thenBlock else ins.elseBlock)
                }
            }
        }
        notifySnapshot()
    }

    val screen = ir.screens.firstOrNull { it.id == currentScreenId } ?: ir.screens.firstOrNull()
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
                        IconButton(onClick = { runInstructions(listOf(IrInstruction.NavigateBack)) }) {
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
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(safePadding.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        screen.widgets.forEach { w ->
                            RenderIrWidget(
                                w = w,
                                state = state,
                                primary = primaryColor,
                                surface = surfaceColor,
                                contentColor = contentColor,
                                onAction = ::runInstructions,
                                onStateEdit = { key, value ->
                                    state[key] = value
                                    notifySnapshot()
                                }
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

@Composable
private fun RenderIrWidget(
    w: IrWidget,
    state: Map<String, Any?>,
    primary: Color,
    surface: Color,
    contentColor: Color,
    onAction: (List<IrInstruction>) -> Unit,
    onStateEdit: (String, Any?) -> Unit
) {
    if (w.visibleIf != null && !evalBool(w.visibleIf, state)) return

    when (w.kind) {
        "heading" -> {
            val txt = formatValue(evalExpr(w.value ?: w.text, state))
            Text(
                text = txt,
                color = w.color?.let { parseHexColor(it, contentColor) } ?: contentColor,
                fontSize = (w.sizeSp ?: 22).coerceIn(10, 64).sp,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.headlineMedium
            )
        }
        "text" -> {
            val txt = formatValue(evalExpr(w.value ?: w.text, state))
            Text(
                text = txt,
                color = w.color?.let { parseHexColor(it, contentColor) } ?: contentColor.copy(alpha = 0.88f),
                fontSize = (w.sizeSp ?: 14).coerceIn(8, 48).sp,
                style = MaterialTheme.typography.bodyLarge
            )
        }
        "button" -> {
            val label = formatValue(evalExpr(w.text ?: w.value, state)).ifEmpty { "Button" }
            when (w.variant?.lowercase()) {
                "outlined" -> OutlinedButton(
                    onClick = { onAction(w.onClick) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(label, color = primary)
                }
                "secondary" -> Button(
                    onClick = { onAction(w.onClick) },
                    colors = ButtonDefaults.buttonColors(containerColor = surface, contentColor = contentColor)
                ) {
                    Text(label)
                }
                "text" -> TextButton(onClick = { onAction(w.onClick) }) {
                    Text(label, color = primary)
                }
                else -> Button(
                    onClick = { onAction(w.onClick) },
                    colors = ButtonDefaults.buttonColors(containerColor = primary, contentColor = Color(0xFF0B0F14))
                ) {
                    Text(label, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        "input" -> {
            val key = w.binding ?: return
            val label = formatValue(evalExpr(w.text, state)).ifEmpty { key }
            val currentVal = state[key]?.toString() ?: ""
            OutlinedTextField(
                value = currentVal,
                onValueChange = { onStateEdit(key, it) },
                label = { Text(label) },
                placeholder = w.placeholder?.let { ph -> { Text(ph) } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        "toggle" -> {
            val key = w.binding ?: return
            val label = formatValue(evalExpr(w.text, state)).ifEmpty { key }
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
                        if (w.onClick.isNotEmpty()) onAction(w.onClick)
                    }
                )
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
                        RenderIrWidget(child, state, primary, surface, contentColor, onAction, onStateEdit)
                    }
                }
            }
        }
        "column" -> {
            Column(verticalArrangement = Arrangement.spacedBy((w.spacingDp ?: 8).coerceIn(0, 48).dp)) {
                w.children.forEach { child ->
                    RenderIrWidget(child, state, primary, surface, contentColor, onAction, onStateEdit)
                }
            }
        }
        "row" -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy((w.spacingDp ?: 8).coerceIn(0, 48).dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                w.children.forEach { child ->
                    RenderIrWidget(child, state, primary, surface, contentColor, onAction, onStateEdit)
                }
            }
        }
        "badge" -> {
            val txt = formatValue(evalExpr(w.value ?: w.text, state))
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
            val rawNum = (evalExpr(w.value, state) as? Number)?.toFloat() ?: 0f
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
                        text = formatValue(evalExpr(it, state)),
                        color = contentColor,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                w.items.forEach { itemExpr ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = surface,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = formatValue(evalExpr(itemExpr, state)),
                            color = contentColor,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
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

private fun evalExpr(expr: IrExpr?, state: Map<String, Any?>): Any? = when (expr) {
    null, IrExpr.ConstNull -> null
    is IrExpr.ConstString -> expr.value
    is IrExpr.ConstNumber -> if (expr.isInt) expr.value.toInt() else expr.value
    is IrExpr.ConstBool -> expr.value
    is IrExpr.LoadState -> state[expr.name]
    is IrExpr.Concat -> expr.parts.joinToString("") { formatValue(evalExpr(it, state)) }
    is IrExpr.ListLiteral -> expr.elements.map { evalExpr(it, state) }
    is IrExpr.UnOp -> {
        val inner = evalExpr(expr.operand, state)
        when (expr.op) {
            "!" -> !(inner as? Boolean ?: false)
            "-" -> -((inner as? Number)?.toDouble() ?: 0.0)
            else -> inner
        }
    }
    is IrExpr.BinOp -> {
        val l = evalExpr(expr.left, state)
        val r = evalExpr(expr.right, state)
        when (expr.op) {
            "+" -> if (l is String || r is String) "${formatValue(l)}${formatValue(r)}"
            else ((l as? Number)?.toDouble() ?: 0.0) + ((r as? Number)?.toDouble() ?: 0.0)
            "-" -> ((l as? Number)?.toDouble() ?: 0.0) - ((r as? Number)?.toDouble() ?: 0.0)
            "*" -> ((l as? Number)?.toDouble() ?: 0.0) * ((r as? Number)?.toDouble() ?: 0.0)
            "/" -> {
                val denom = (r as? Number)?.toDouble() ?: 1.0
                if (denom == 0.0) 0.0 else ((l as? Number)?.toDouble() ?: 0.0) / denom
            }
            "==" -> formatValue(l) == formatValue(r)
            "!=" -> formatValue(l) != formatValue(r)
            ">" -> ((l as? Number)?.toDouble() ?: 0.0) > ((r as? Number)?.toDouble() ?: 0.0)
            "<" -> ((l as? Number)?.toDouble() ?: 0.0) < ((r as? Number)?.toDouble() ?: 0.0)
            ">=" -> ((l as? Number)?.toDouble() ?: 0.0) >= ((r as? Number)?.toDouble() ?: 0.0)
            "<=" -> ((l as? Number)?.toDouble() ?: 0.0) <= ((r as? Number)?.toDouble() ?: 0.0)
            "&&" -> (l as? Boolean ?: false) && (r as? Boolean ?: false)
            "||" -> (l as? Boolean ?: false) || (r as? Boolean ?: false)
            else -> null
        }
    }
}

private fun evalBool(expr: IrExpr, state: Map<String, Any?>): Boolean =
    when (val v = evalExpr(expr, state)) {
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        is String -> v.equals("true", ignoreCase = true)
        else -> false
    }

private fun formatValue(value: Any?): String = when (value) {
    null -> ""
    is Double -> if (value % 1.0 == 0.0) value.toInt().toString() else "%.2f".format(value)
    else -> value.toString()
}

private fun parseHexColor(hex: String, fallback: Color): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex.trim()))
    }.getOrDefault(fallback)
}
