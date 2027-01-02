package com.kodra.ide.builder

import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.compiler.ir.IrExpr
import com.kodra.ide.compiler.ir.IrFunction
import com.kodra.ide.compiler.ir.IrInstruction
import com.kodra.ide.compiler.ir.IrScreen
import com.kodra.ide.compiler.ir.IrWidget

/**
 * Pure-Kotlin RFC-8259 JSON serializer for compiled & optimized Kodra IrApp v1.4 graphs.
 * Produces assets/kodra_app.json embedded inside standalone generated APKs.
 */
object IrJsonSerializer {

    const val IR_SCHEMA_VERSION = "1.4"

    fun toJson(ir: IrApp): String = buildString {
        append('{')
        kv(this, "irVersion", IR_SCHEMA_VERSION, first = true)
        kv(this, "compilerVersion", com.kodra.ide.language.KodraSpec.SPEC_VERSION)
        kv(this, "name", ir.name)
        kv(this, "packageName", ir.packageName)
        kv(this, "startScreen", ir.startScreen)
        kv(this, "primaryColor", ir.primaryColor)
        kv(this, "secondaryColor", ir.secondaryColor)
        kv(this, "backgroundColor", ir.backgroundColor)
        kv(this, "surfaceColor", ir.surfaceColor)
        kvBool(this, "darkMode", ir.darkMode)
        if (ir.requiredPermissions.isNotEmpty()) {
            append(",\"requiredPermissions\":[")
            ir.requiredPermissions.forEachIndexed { idx, p ->
                if (idx > 0) append(',')
                append(quote(p))
            }
            append(']')
        }
        if (ir.requiredCapabilities.isNotEmpty()) {
            append(",\"requiredCapabilities\":[")
            ir.requiredCapabilities.forEachIndexed { idx, c ->
                if (idx > 0) append(',')
                append(quote(c.id))
            }
            append(']')
        }

        if (ir.models.isNotEmpty()) {
            append(",\"models\":[")
            ir.models.forEachIndexed { idx, m ->
                if (idx > 0) append(',')
                append('{')
                kv(this, "name", m.name, first = true)
                append(",\"fields\":[")
                m.fields.forEachIndexed { fIdx, f ->
                    if (fIdx > 0) append(',')
                    append('{')
                    kv(this, "name", f.name, first = true)
                    kv(this, "type", f.type.displayName)
                    if (f.nullable) kvBool(this, "nullable", true)
                    append('}')
                }
                append("]}")
            }
            append(']')
        }

        if (ir.enums.isNotEmpty()) {
            append(",\"enums\":[")
            ir.enums.forEachIndexed { idx, e ->
                if (idx > 0) append(',')
                append('{')
                kv(this, "name", e.name, first = true)
                append(",\"values\":[")
                e.values.forEachIndexed { vIdx, v ->
                    if (vIdx > 0) append(',')
                    append(quote(v))
                }
                append("]}")
            }
            append(']')
        }

        if (ir.bottomNav.isNotEmpty()) {
            append(",\"bottomNav\":[")
            ir.bottomNav.forEachIndexed { idx, n ->
                if (idx > 0) append(',')
                append('{')
                kv(this, "label", n.label, first = true)
                kv(this, "screen", n.screenId)
                kv(this, "icon", n.icon)
                append('}')
            }
            append(']')
        }

        append(",\"state\":[")
        ir.stateSlots.forEachIndexed { idx, slot ->
            if (idx > 0) append(',')
            append('{')
            kv(this, "name", slot.name, first = true)
            kv(this, "type", slot.type.displayName)
            slot.genericArg?.let { kv(this, "genericArg", it) }
            if (slot.nullable) kvBool(this, "nullable", true)
            if (slot.persist) kvBool(this, "persist", true)
            if (slot.isComputed) kvBool(this, "computed", true)
            append(",\"initial\":")
            writeExpr(this, slot.initial)
            append('}')
        }
        append(']')

        append(",\"functions\":{")
        ir.functions.forEachIndexed { idx, fn: IrFunction ->
            if (idx > 0) append(',')
            append(quote(fn.name)).append(":{")
            append("\"params\":[")
            fn.params.forEachIndexed { pIdx, p ->
                if (pIdx > 0) append(',')
                append('{')
                kv(this, "name", p.name, first = true)
                kv(this, "type", p.type.displayName)
                if (p.nullable) kvBool(this, "nullable", true)
                append('}')
            }
            append(']')
            if (fn.isAsync) kvBool(this, "async", true)
            kv(this, "returnType", fn.returnType.displayName)
            append(",\"body\":[")
            fn.instructions.forEachIndexed { iIdx, ins ->
                if (iIdx > 0) append(',')
                writeInstr(this, ins)
            }
            append("]}")
        }
        append('}')

        if (ir.onAppStart.isNotEmpty()) {
            append(",\"onAppStart\":[")
            ir.onAppStart.forEachIndexed { idx, ins ->
                if (idx > 0) append(',')
                writeInstr(this, ins)
            }
            append(']')
        }

        append(",\"screens\":[")
        ir.screens.forEachIndexed { idx, screen: IrScreen ->
            if (idx > 0) append(',')
            append('{')
            kv(this, "id", screen.id, first = true)
            kv(this, "title", screen.title)
            kvBool(this, "scrollable", screen.scrollable)
            kvInt(this, "paddingDp", screen.paddingDp)
            screen.backgroundColor?.let { kv(this, "backgroundColor", it) }
            if (screen.onScreenEnter.isNotEmpty()) {
                append(",\"onScreenEnter\":[")
                screen.onScreenEnter.forEachIndexed { i, ins ->
                    if (i > 0) append(',')
                    writeInstr(this, ins)
                }
                append(']')
            }
            if (screen.onScreenExit.isNotEmpty()) {
                append(",\"onScreenExit\":[")
                screen.onScreenExit.forEachIndexed { i, ins ->
                    if (i > 0) append(',')
                    writeInstr(this, ins)
                }
                append(']')
            }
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
        w.minValue?.let { sb.append(",\"min\":").append(if (it.isFinite()) it.toString() else "0.0") }
        w.maxValue?.let { sb.append(",\"max\":").append(if (it.isFinite()) it.toString() else "100.0") }
        w.stepValue?.let { sb.append(",\"step\":").append(if (it.isFinite()) it.toString() else "1.0") }
        w.itemTemplate?.let { kv(sb, "itemTemplate", it) }
        w.columns?.let { kvInt(sb, "columns", it) }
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
        if (w.onChange.isNotEmpty()) {
            sb.append(",\"onChange\":[")
            w.onChange.forEachIndexed { i, ins ->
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
            is IrExpr.MapLiteral -> {
                kv(sb, "k", "map", first = true)
                sb.append(",\"entries\":{")
                var first = true
                e.entries.forEach { (key, value) ->
                    if (!first) sb.append(',')
                    first = false
                    sb.append(quote(key)).append(':')
                    writeExpr(sb, value)
                }
                sb.append('}')
            }
            is IrExpr.IndexGet -> {
                kv(sb, "k", "index", first = true)
                sb.append(",\"target\":")
                writeExpr(sb, e.target)
                sb.append(",\"index\":")
                writeExpr(sb, e.index)
            }
            is IrExpr.MemberGet -> {
                kv(sb, "k", "member", first = true)
                sb.append(",\"target\":")
                writeExpr(sb, e.target)
                kv(sb, "name", e.member)
            }
            is IrExpr.Call -> {
                kv(sb, "k", "call", first = true)
                kv(sb, "name", e.name)
                sb.append(",\"args\":[")
                e.args.forEachIndexed { i, arg ->
                    if (i > 0) sb.append(',')
                    writeExpr(sb, arg)
                }
                sb.append(']')
            }
            is IrExpr.Ternary -> {
                kv(sb, "k", "ternary", first = true)
                sb.append(",\"cond\":")
                writeExpr(sb, e.condition)
                sb.append(",\"then\":")
                writeExpr(sb, e.thenExpr)
                sb.append(",\"else\":")
                writeExpr(sb, e.elseExpr)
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
            is IrInstruction.MulState -> {
                kv(sb, "op", "mul", first = true)
                kv(sb, "name", ins.name)
                sb.append(",\"delta\":")
                writeExpr(sb, ins.factor)
            }
            is IrInstruction.DivState -> {
                kv(sb, "op", "div", first = true)
                kv(sb, "name", ins.name)
                sb.append(",\"delta\":")
                writeExpr(sb, ins.divisor)
            }
            is IrInstruction.ModState -> {
                kv(sb, "op", "mod", first = true)
                kv(sb, "name", ins.name)
                sb.append(",\"delta\":")
                writeExpr(sb, ins.divisor)
            }
            is IrInstruction.ToggleState -> {
                kv(sb, "op", "toggle", first = true)
                kv(sb, "name", ins.name)
            }
            is IrInstruction.ArrayPush -> {
                kv(sb, "op", "arr_push", first = true)
                kv(sb, "name", ins.name)
                sb.append(",\"val\":")
                writeExpr(sb, ins.value)
            }
            is IrInstruction.ArrayRemoveAt -> {
                kv(sb, "op", "arr_rm", first = true)
                kv(sb, "name", ins.name)
                sb.append(",\"index\":")
                writeExpr(sb, ins.index)
            }
            is IrInstruction.ArrayClear -> {
                kv(sb, "op", "arr_clr", first = true)
                kv(sb, "name", ins.name)
            }
            is IrInstruction.MapSet -> {
                kv(sb, "op", "map_set", first = true)
                kv(sb, "name", ins.name)
                sb.append(",\"key\":")
                writeExpr(sb, ins.key)
                sb.append(",\"val\":")
                writeExpr(sb, ins.value)
            }
            is IrInstruction.MapRemove -> {
                kv(sb, "op", "map_rm", first = true)
                kv(sb, "name", ins.name)
                sb.append(",\"key\":")
                writeExpr(sb, ins.key)
            }
            is IrInstruction.Alert -> {
                kv(sb, "op", "alert", first = true)
                kv(sb, "title", ins.title)
                sb.append(",\"msg\":")
                writeExpr(sb, ins.message)
            }
            is IrInstruction.Toast -> {
                kv(sb, "op", "toast", first = true)
                sb.append(",\"msg\":")
                writeExpr(sb, ins.message)
            }
            is IrInstruction.Log -> {
                kv(sb, "op", "log", first = true)
                kv(sb, "level", ins.level)
                sb.append(",\"msg\":")
                writeExpr(sb, ins.message)
            }
            is IrInstruction.ResetAllState -> kv(sb, "op", "reset", first = true)
            is IrInstruction.InvokeFn -> {
                kv(sb, "op", "call", first = true)
                kv(sb, "name", ins.name)
                if (ins.args.isNotEmpty()) {
                    sb.append(",\"args\":[")
                    ins.args.forEachIndexed { i, arg ->
                        if (i > 0) sb.append(',')
                        writeExpr(sb, arg)
                    }
                    sb.append(']')
                }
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
            is IrInstruction.Switch -> {
                kv(sb, "op", "switch", first = true)
                sb.append(",\"val\":")
                writeExpr(sb, ins.value)
                sb.append(",\"cases\":[")
                ins.cases.forEachIndexed { i, c ->
                    if (i > 0) sb.append(',')
                    sb.append("{\"match\":")
                    writeExpr(sb, c.matchValue)
                    sb.append(",\"do\":[")
                    c.instructions.forEachIndexed { j, ci ->
                        if (j > 0) sb.append(',')
                        writeInstr(sb, ci)
                    }
                    sb.append("]}")
                }
                sb.append("],\"default\":[")
                ins.defaultBlock.forEachIndexed { i, b ->
                    if (i > 0) sb.append(',')
                    writeInstr(sb, b)
                }
                sb.append(']')
            }
            is IrInstruction.ForEach -> {
                kv(sb, "op", "foreach", first = true)
                sb.append(",\"collection\":")
                writeExpr(sb, ins.collection)
                kv(sb, "itemVar", ins.itemVar)
                sb.append(",\"body\":[")
                ins.body.forEachIndexed { i, b ->
                    if (i > 0) sb.append(',')
                    writeInstr(sb, b)
                }
                sb.append(']')
            }
            is IrInstruction.Repeat -> {
                kv(sb, "op", "repeat", first = true)
                sb.append(",\"count\":")
                writeExpr(sb, ins.count)
                kv(sb, "indexVar", ins.indexVar)
                sb.append(",\"body\":[")
                ins.body.forEachIndexed { i, b ->
                    if (i > 0) sb.append(',')
                    writeInstr(sb, b)
                }
                sb.append(']')
            }
            is IrInstruction.WhileLoop -> {
                kv(sb, "op", "while", first = true)
                sb.append(",\"cond\":")
                writeExpr(sb, ins.condition)
                kvInt(sb, "max", ins.maxIterations)
                sb.append(",\"body\":[")
                ins.body.forEachIndexed { i, b ->
                    if (i > 0) sb.append(',')
                    writeInstr(sb, b)
                }
                sb.append(']')
            }
            is IrInstruction.TryCatch -> {
                kv(sb, "op", "try", first = true)
                kv(sb, "errorVar", ins.errorVar)
                sb.append(",\"body\":[")
                ins.body.forEachIndexed { i, b ->
                    if (i > 0) sb.append(',')
                    writeInstr(sb, b)
                }
                sb.append("],\"onError\":[")
                ins.onError.forEachIndexed { i, b ->
                    if (i > 0) sb.append(',')
                    writeInstr(sb, b)
                }
                sb.append(']')
            }
            is IrInstruction.Break -> kv(sb, "op", "break", first = true)
            is IrInstruction.Continue -> kv(sb, "op", "continue", first = true)
            is IrInstruction.Return -> {
                kv(sb, "op", "ret", first = true)
                ins.value?.let {
                    sb.append(",\"val\":")
                    writeExpr(sb, it)
                }
            }
            is IrInstruction.ClipboardCopy -> {
                kv(sb, "op", "clip", first = true)
                sb.append(",\"val\":")
                writeExpr(sb, ins.value)
            }
            is IrInstruction.Share -> {
                kv(sb, "op", "share", first = true)
                kv(sb, "title", ins.title)
                sb.append(",\"text\":")
                writeExpr(sb, ins.text)
            }
            is IrInstruction.HttpRequest -> {
                kv(sb, "op", "http", first = true)
                kv(sb, "method", ins.method)
                sb.append(",\"url\":")
                writeExpr(sb, ins.url)
                ins.body?.let {
                    sb.append(",\"body\":")
                    writeExpr(sb, it)
                }
                ins.targetVar?.let { kv(sb, "targetVar", it) }
                kv(sb, "errorVar", ins.errorVar)
                sb.append(",\"onSuccess\":[")
                ins.onSuccess.forEachIndexed { i, b ->
                    if (i > 0) sb.append(',')
                    writeInstr(sb, b)
                }
                sb.append("],\"onError\":[")
                ins.onError.forEachIndexed { i, b ->
                    if (i > 0) sb.append(',')
                    writeInstr(sb, b)
                }
                sb.append(']')
            }
            is IrInstruction.Delay -> {
                kv(sb, "op", "delay", first = true)
                sb.append(",\"ms\":")
                writeExpr(sb, ins.ms)
                sb.append(",\"actions\":[")
                ins.actions.forEachIndexed { i, b ->
                    if (i > 0) sb.append(',')
                    writeInstr(sb, b)
                }
                sb.append(']')
            }
            is IrInstruction.Haptic -> {
                kv(sb, "op", "haptic", first = true)
                kv(sb, "style", ins.style)
            }
            is IrInstruction.PickMedia -> {
                kv(sb, "op", "pick_media", first = true)
                kv(sb, "targetVar", ins.targetVar)
                kv(sb, "mediaType", ins.mediaType)
                if (ins.onSuccess.isNotEmpty()) {
                    sb.append(",\"onSuccess\":[")
                    ins.onSuccess.forEachIndexed { i, b ->
                        if (i > 0) sb.append(',')
                        writeInstr(sb, b)
                    }
                    sb.append(']')
                }
            }
            is IrInstruction.StorageWrite -> {
                kv(sb, "op", "store_write", first = true)
                sb.append(",\"key\":")
                writeExpr(sb, ins.key)
                sb.append(",\"val\":")
                writeExpr(sb, ins.value)
            }
            is IrInstruction.StorageRead -> {
                kv(sb, "op", "store_read", first = true)
                sb.append(",\"key\":")
                writeExpr(sb, ins.key)
                kv(sb, "targetVar", ins.targetVar)
                ins.defaultValue?.let {
                    sb.append(",\"default\":")
                    writeExpr(sb, it)
                }
            }
            is IrInstruction.NativeCall -> {
                kv(sb, "op", "native_call", first = true)
                kv(sb, "extension", ins.extension)
                kv(sb, "method", ins.method)
                sb.append(",\"args\":[")
                ins.args.forEachIndexed { i, a ->
                    if (i > 0) sb.append(',')
                    writeExpr(sb, a)
                }
                sb.append(']')
                ins.targetVar?.let { kv(sb, "targetVar", it) }
                kv(sb, "errorVar", ins.errorVar)
                if (ins.onSuccess.isNotEmpty()) {
                    sb.append(",\"onSuccess\":[")
                    ins.onSuccess.forEachIndexed { i, b ->
                        if (i > 0) sb.append(',')
                        writeInstr(sb, b)
                    }
                    sb.append(']')
                }
                if (ins.onError.isNotEmpty()) {
                    sb.append(",\"onError\":[")
                    ins.onError.forEachIndexed { i, b ->
                        if (i > 0) sb.append(',')
                        writeInstr(sb, b)
                    }
                    sb.append(']')
                }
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
