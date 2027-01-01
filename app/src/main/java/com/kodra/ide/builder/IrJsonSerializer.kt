package com.kodra.ide.builder

import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.compiler.ir.IrExpr
import com.kodra.ide.compiler.ir.IrFunction
import com.kodra.ide.compiler.ir.IrInstruction
import com.kodra.ide.compiler.ir.IrScreen
import com.kodra.ide.compiler.ir.IrWidget

/**
 * Pure-Kotlin RFC-8259 JSON serializer for compiled & optimized Kodra IrApp graphs.
 * Produces assets/kodra_app.json embedded inside standalone generated APKs.
 */
object IrJsonSerializer {

    fun toJson(ir: IrApp): String = buildString {
        append('{')
        kv(this, "name", ir.name, first = true)
        kv(this, "packageName", ir.packageName)
        kv(this, "startScreen", ir.startScreen)
        kv(this, "primaryColor", ir.primaryColor)
        kv(this, "secondaryColor", ir.secondaryColor)
        kv(this, "backgroundColor", ir.backgroundColor)
        kv(this, "surfaceColor", ir.surfaceColor)
        kvBool(this, "darkMode", ir.darkMode)

        append(",\"state\":[")
        ir.stateSlots.forEachIndexed { idx, slot ->
            if (idx > 0) append(',')
            append('{')
            kv(this, "name", slot.name, first = true)
            kv(this, "type", slot.type.displayName)
            append(",\"initial\":")
            writeExpr(this, slot.initial)
            append('}')
        }
        append(']')

        append(",\"functions\":{")
        ir.functions.forEachIndexed { idx, fn: IrFunction ->
            if (idx > 0) append(',')
            append(quote(fn.name)).append(":[")
            fn.instructions.forEachIndexed { iIdx, ins ->
                if (iIdx > 0) append(',')
                writeInstr(this, ins)
            }
            append(']')
        }
        append('}')

        append(",\"screens\":[")
        ir.screens.forEachIndexed { idx, screen: IrScreen ->
            if (idx > 0) append(',')
            append('{')
            kv(this, "id", screen.id, first = true)
            kv(this, "title", screen.title)
            kvBool(this, "scrollable", screen.scrollable)
            kvInt(this, "paddingDp", screen.paddingDp)
            append(",\"widgets\":[")
            screen.widgets.forEachIndexed { wIdx, w ->
                if (wIdx > 0) append(',')
                writeWidget(this, w)
            }
            append("]}")
        }
        append("]}")
    }

    private fun writeWidget(sb: StringBuilder, w: IrWidget) {
        sb.append('{')
        kv(sb, "kind", w.kind, first = true)
        w.text?.let { sb.append(",\"text\":"); writeExpr(sb, it) }
        w.value?.let { sb.append(",\"value\":"); writeExpr(sb, it) }
        w.placeholder?.let { kv(sb, "placeholder", it) }
        w.binding?.let { kv(sb, "binding", it) }
        w.variant?.let { kv(sb, "variant", it) }
        w.color?.let { kv(sb, "color", it) }
        w.sizeSp?.let { kvInt(sb, "sizeSp", it) }
        w.spacingDp?.let { kvInt(sb, "spacingDp", it) }
        w.paddingDp?.let { kvInt(sb, "paddingDp", it) }
        w.heightDp?.let { kvInt(sb, "heightDp", it) }
        w.visibleIf?.let { sb.append(",\"visibleIf\":"); writeExpr(sb, it) }
        if (w.items.isNotEmpty()) {
            sb.append(",\"items\":[")
            w.items.forEachIndexed { i, expr ->
                if (i > 0) sb.append(',')
                writeExpr(sb, expr)
            }
            sb.append(']')
        }
        if (w.onClick.isNotEmpty()) {
            sb.append(",\"onClick\":[")
            w.onClick.forEachIndexed { i, ins ->
                if (i > 0) sb.append(',')
                writeInstr(sb, ins)
            }
            sb.append(']')
        }
        if (w.children.isNotEmpty()) {
            sb.append(",\"children\":[")
            w.children.forEachIndexed { i, child ->
                if (i > 0) sb.append(',')
                writeWidget(sb, child)
            }
            sb.append(']')
        }
        sb.append('}')
    }

    private fun writeExpr(sb: StringBuilder, e: IrExpr) {
        sb.append('{')
        when (e) {
            is IrExpr.ConstString -> {
                kv(sb, "k", "str", first = true)
                kv(sb, "v", e.value)
            }
            is IrExpr.ConstNumber -> {
                kv(sb, "k", "num", first = true)
                val numStr = if (e.value.isFinite()) e.value.toString() else "0.0"
                sb.append(",\"v\":").append(numStr)
                kvBool(sb, "int", e.isInt)
            }
            is IrExpr.ConstBool -> {
                kv(sb, "k", "bool", first = true)
                kvBool(sb, "v", e.value)
            }
            is IrExpr.ConstNull -> kv(sb, "k", "null", first = true)
            is IrExpr.LoadState -> {
                kv(sb, "k", "load", first = true)
                kv(sb, "name", e.name)
            }
            is IrExpr.Concat -> {
                kv(sb, "k", "concat", first = true)
                sb.append(",\"parts\":[")
                e.parts.forEachIndexed { i, part ->
                    if (i > 0) sb.append(',')
                    writeExpr(sb, part)
                }
                sb.append(']')
            }
            is IrExpr.BinOp -> {
                kv(sb, "k", "bin", first = true)
                kv(sb, "op", e.op)
                sb.append(",\"l\":")
                writeExpr(sb, e.left)
                sb.append(",\"r\":")
                writeExpr(sb, e.right)
            }
            is IrExpr.UnOp -> {
                kv(sb, "k", "un", first = true)
                kv(sb, "op", e.op)
                sb.append(",\"e\":")
                writeExpr(sb, e.operand)
            }
            is IrExpr.ListLiteral -> {
                kv(sb, "k", "list", first = true)
                sb.append(",\"items\":[")
                e.elements.forEachIndexed { i, el ->
                    if (i > 0) sb.append(',')
                    writeExpr(sb, el)
                }
                sb.append(']')
            }
        }
        sb.append('}')
    }

    private fun writeInstr(sb: StringBuilder, ins: IrInstruction) {
        sb.append('{')
        when (ins) {
            is IrInstruction.Navigate -> {
                kv(sb, "op", "nav", first = true)
                kv(sb, "screen", ins.screenId)
            }
            is IrInstruction.NavigateBack -> kv(sb, "op", "back", first = true)
            is IrInstruction.StoreState -> {
                kv(sb, "op", "store", first = true)
                kv(sb, "name", ins.name)
                sb.append(",\"val\":")
                writeExpr(sb, ins.value)
            }
            is IrInstruction.AddState -> {
                kv(sb, "op", "add", first = true)
                kv(sb, "name", ins.name)
                sb.append(",\"delta\":")
                writeExpr(sb, ins.delta)
            }
            is IrInstruction.SubState -> {
                kv(sb, "op", "sub", first = true)
                kv(sb, "name", ins.name)
                sb.append(",\"delta\":")
                writeExpr(sb, ins.delta)
            }
            is IrInstruction.ToggleState -> {
                kv(sb, "op", "toggle", first = true)
                kv(sb, "name", ins.name)
            }
            is IrInstruction.Alert -> {
                kv(sb, "op", "alert", first = true)
                kv(sb, "title", ins.title)
                sb.append(",\"msg\":")
                writeExpr(sb, ins.message)
            }
            is IrInstruction.ResetAllState -> kv(sb, "op", "reset", first = true)
            is IrInstruction.InvokeFn -> {
                kv(sb, "op", "call", first = true)
                kv(sb, "name", ins.name)
            }
            is IrInstruction.Branch -> {
                kv(sb, "op", "br", first = true)
                sb.append(",\"cond\":")
                writeExpr(sb, ins.condition)
                sb.append(",\"then\":[")
                ins.thenBlock.forEachIndexed { i, b ->
                    if (i > 0) sb.append(',')
                    writeInstr(sb, b)
                }
                sb.append("],\"else\":[")
                ins.elseBlock.forEachIndexed { i, b ->
                    if (i > 0) sb.append(',')
                    writeInstr(sb, b)
                }
                sb.append(']')
            }
        }
        sb.append('}')
    }

    private fun kv(sb: StringBuilder, key: String, value: String, first: Boolean = false) {
        if (!first) sb.append(',')
        sb.append(quote(key)).append(':').append(quote(value))
    }

    private fun kvBool(sb: StringBuilder, key: String, value: Boolean, first: Boolean = false) {
        if (!first) sb.append(',')
        sb.append(quote(key)).append(':').append(if (value) "true" else "false")
    }

    private fun kvInt(sb: StringBuilder, key: String, value: Int, first: Boolean = false) {
        if (!first) sb.append(',')
        sb.append(quote(key)).append(':').append(value)
    }

    private fun quote(s: String): String = buildString(s.length + 2) {
        append('"')
        for (ch in s) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }
}
