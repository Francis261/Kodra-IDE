package com.kodra.ide.compiler.ir

import com.kodra.ide.compiler.ast.KodraAction
import com.kodra.ide.compiler.ast.KodraComponent
import com.kodra.ide.compiler.ast.KodraExpr
import com.kodra.ide.compiler.ast.KodraProgram
import com.kodra.ide.compiler.ast.KodraType

/**
 * Typed Intermediate Representation (IR) produced from a validated Kodra AST.
 * Decouples frontend language syntax from optimizer passes and code generators.
 */
data class IrApp(
    val name: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val minSdk: Int,
    val startScreen: String,
    val primaryColor: String,
    val secondaryColor: String,
    val backgroundColor: String,
    val surfaceColor: String,
    val darkMode: Boolean,
    val stateSlots: List<IrStateSlot>,
    val functions: List<IrFunction>,
    val screens: List<IrScreen>
)

data class IrStateSlot(
    val name: String,
    val type: KodraType,
    val initial: IrExpr
)

data class IrFunction(
    val name: String,
    val instructions: List<IrInstruction>
)

data class IrScreen(
    val id: String,
    val title: String,
    val scrollable: Boolean,
    val paddingDp: Int,
    val widgets: List<IrWidget>
)

data class IrWidget(
    val kind: String,
    val id: String?,
    val text: IrExpr?,
    val value: IrExpr?,
    val placeholder: String?,
    val binding: String?,
    val variant: String?,
    val color: String?,
    val icon: String?,
    val sizeSp: Int?,
    val spacingDp: Int?,
    val paddingDp: Int?,
    val heightDp: Int?,
    val visibleIf: IrExpr?,
    val items: List<IrExpr>,
    val onClick: List<IrInstruction>,
    val children: List<IrWidget>
)

sealed class IrExpr(open val type: KodraType) {
    data class ConstString(val value: String) : IrExpr(KodraType.STRING)
    data class ConstNumber(val value: Double, val isInt: Boolean) : IrExpr(if (isInt) KodraType.INT else KodraType.NUMBER)
    data class ConstBool(val value: Boolean) : IrExpr(KodraType.BOOLEAN)
    data object ConstNull : IrExpr(KodraType.UNKNOWN)
    data class LoadState(val name: String, override val type: KodraType) : IrExpr(type)
    data class Concat(val parts: List<IrExpr>) : IrExpr(KodraType.STRING)
    data class BinOp(val op: String, val left: IrExpr, val right: IrExpr, override val type: KodraType) : IrExpr(type)
    data class UnOp(val op: String, val operand: IrExpr, override val type: KodraType) : IrExpr(type)
    data class ListLiteral(val elements: List<IrExpr>) : IrExpr(KodraType.ARRAY)
}

sealed class IrInstruction {
    data class Navigate(val screenId: String) : IrInstruction()
    data object NavigateBack : IrInstruction()
    data class StoreState(val name: String, val value: IrExpr) : IrInstruction()
    data class AddState(val name: String, val delta: IrExpr) : IrInstruction()
    data class SubState(val name: String, val delta: IrExpr) : IrInstruction()
    data class ToggleState(val name: String) : IrInstruction()
    data class Alert(val title: String, val message: IrExpr) : IrInstruction()
    data object ResetAllState : IrInstruction()
    data class InvokeFn(val name: String) : IrInstruction()
    data class Branch(
        val condition: IrExpr,
        val thenBlock: List<IrInstruction>,
        val elseBlock: List<IrInstruction>
    ) : IrInstruction()
}

object IrBuilder {
    fun build(program: KodraProgram): IrApp {
        val stateTypeMap = program.state.associate { it.name to it.type }
        val slots = program.state.map {
            IrStateSlot(it.name, it.type, lowerExpr(it.initialValue, stateTypeMap))
        }
        val functions = program.functions.map { fn ->
            IrFunction(fn.name, fn.actions.flatMap { lowerAction(it, stateTypeMap) })
        }
        val screens = program.screens.map { screen ->
            IrScreen(
                id = screen.id,
                title = screen.title,
                scrollable = screen.scrollable,
                paddingDp = screen.paddingDp,
                widgets = screen.components.map { lowerWidget(it, stateTypeMap) }
            )
        }
        return IrApp(
            name = program.app.name,
            packageName = program.app.packageName,
            versionName = program.app.versionName,
            versionCode = program.app.versionCode,
            minSdk = program.app.minSdk,
            startScreen = program.app.startScreen,
            primaryColor = program.theme.primaryColor,
            secondaryColor = program.theme.secondaryColor,
            backgroundColor = program.theme.backgroundColor,
            surfaceColor = program.theme.surfaceColor,
            darkMode = program.theme.darkMode,
            stateSlots = slots,
            functions = functions,
            screens = screens
        )
    }

    private fun lowerWidget(c: KodraComponent, types: Map<String, KodraType>): IrWidget = IrWidget(
        kind = c.type,
        id = c.id,
        text = c.text?.let { lowerExpr(it, types) },
        value = c.value?.let { lowerExpr(it, types) },
        placeholder = c.placeholder,
        binding = c.binding,
        variant = c.variant,
        color = c.color,
        icon = c.icon,
        sizeSp = c.sizeSp,
        spacingDp = c.spacingDp,
        paddingDp = c.paddingDp,
        heightDp = c.heightDp,
        visibleIf = c.visibleIf?.let { lowerExpr(it, types) },
        items = c.items.map { lowerExpr(it, types) },
        onClick = c.action?.let { lowerAction(it, types) } ?: emptyList(),
        children = c.children.map { lowerWidget(it, types) }
    )

    private fun lowerExpr(e: KodraExpr, types: Map<String, KodraType>): IrExpr = when (e) {
        is KodraExpr.StringLit -> IrExpr.ConstString(e.value)
        is KodraExpr.NumberLit -> IrExpr.ConstNumber(e.value, e.isInt)
        is KodraExpr.BoolLit -> IrExpr.ConstBool(e.value)
        is KodraExpr.NullLit -> IrExpr.ConstNull
        is KodraExpr.StateRef -> IrExpr.LoadState(e.name, types[e.name] ?: KodraType.UNKNOWN)
        is KodraExpr.Template -> IrExpr.Concat(e.parts.map { lowerExpr(it, types) })
        is KodraExpr.ArrayLit -> IrExpr.ListLiteral(e.elements.map { lowerExpr(it, types) })
        is KodraExpr.Unary -> {
            val inner = lowerExpr(e.operand, types)
            val t = if (e.op == "!") KodraType.BOOLEAN else inner.type
            IrExpr.UnOp(e.op, inner, t)
        }
        is KodraExpr.Binary -> {
            val l = lowerExpr(e.left, types)
            val r = lowerExpr(e.right, types)
            val t = when (e.op) {
                "==", "!=", ">", "<", ">=", "<=", "&&", "||" -> KodraType.BOOLEAN
                "+" -> if (l.type == KodraType.STRING || r.type == KodraType.STRING) KodraType.STRING else if (l.type == KodraType.INT && r.type == KodraType.INT) KodraType.INT else KodraType.NUMBER
                else -> if (l.type == KodraType.INT && r.type == KodraType.INT) KodraType.INT else KodraType.NUMBER
            }
            IrExpr.BinOp(e.op, l, r, t)
        }
    }

    private fun lowerAction(a: KodraAction, types: Map<String, KodraType>): List<IrInstruction> = when (a) {
        is KodraAction.Navigate -> listOf(IrInstruction.Navigate(a.targetScreen))
        is KodraAction.Back -> listOf(IrInstruction.NavigateBack)
        is KodraAction.SetState -> listOf(IrInstruction.StoreState(a.variable, lowerExpr(a.value, types)))
        is KodraAction.Increment -> listOf(IrInstruction.AddState(a.variable, lowerExpr(a.by, types)))
        is KodraAction.Decrement -> listOf(IrInstruction.SubState(a.variable, lowerExpr(a.by, types)))
        is KodraAction.Toggle -> listOf(IrInstruction.ToggleState(a.variable))
        is KodraAction.ShowAlert -> listOf(IrInstruction.Alert(a.title, lowerExpr(a.message, types)))
        is KodraAction.ResetState -> listOf(IrInstruction.ResetAllState)
        is KodraAction.CallFunction -> listOf(IrInstruction.InvokeFn(a.name))
        is KodraAction.Conditional -> listOf(
            IrInstruction.Branch(
                condition = lowerExpr(a.condition, types),
                thenBlock = a.thenActions.flatMap { lowerAction(it, types) },
                elseBlock = a.elseActions.flatMap { lowerAction(it, types) }
            )
        )
        is KodraAction.Sequence -> a.actions.flatMap { lowerAction(it, types) }
        is KodraAction.NoOp -> emptyList()
    }
}

object IrPrinter {
    fun print(app: IrApp): String = buildString {
        appendLine("; Kodra Typed IR v1.0")
        appendLine("module @${app.packageName} \"${app.name}\"")
        appendLine("entry  %screen_${app.startScreen}")
        appendLine()
        appendLine("state_slots (${app.stateSlots.size}):")
        app.stateSlots.forEach { slot ->
            appendLine("  slot %${slot.name} : ${slot.type.displayName} = ${fmtExpr(slot.initial)}")
        }
        appendLine()
        if (app.functions.isNotEmpty()) {
            appendLine("functions (${app.functions.size}):")
            app.functions.forEach { fn ->
                appendLine("  fn @${fn.name}() {")
                fn.instructions.forEach { printInstr(it, 4, this) }
                appendLine("  }")
            }
            appendLine()
        }
        appendLine("screens (${app.screens.size}):")
        app.screens.forEach { s ->
            appendLine("  screen %${s.id} (title=\"${s.title}\", pad=${s.paddingDp}) {")
            s.widgets.forEach { printWidget(it, 4, this) }
            appendLine("  }")
        }
    }

    private fun printWidget(w: IrWidget, indent: Int, sb: StringBuilder) {
        val pad = " ".repeat(indent)
        val props = buildList {
            w.text?.let { add("text=${fmtExpr(it)}") }
            w.value?.let { add("val=${fmtExpr(it)}") }
            w.binding?.let { add("bind=%$it") }
            w.visibleIf?.let { add("if=${fmtExpr(it)}") }
        }.joinToString(" ")
        sb.appendLine("${pad}emit.${w.kind}${if (props.isNotEmpty()) " $props" else ""}")
        if (w.onClick.isNotEmpty()) {
            sb.appendLine("$pad  on_click:")
            w.onClick.forEach { printInstr(it, indent + 4, sb) }
        }
        w.children.forEach { printWidget(it, indent + 2, sb) }
    }

    private fun printInstr(ins: IrInstruction, indent: Int, sb: StringBuilder) {
        val pad = " ".repeat(indent)
        when (ins) {
            is IrInstruction.Navigate -> sb.appendLine("${pad}nav %${ins.screenId}")
            is IrInstruction.NavigateBack -> sb.appendLine("${pad}nav.pop")
            is IrInstruction.StoreState -> sb.appendLine("${pad}store %${ins.name}, ${fmtExpr(ins.value)}")
            is IrInstruction.AddState -> sb.appendLine("${pad}add.state %${ins.name}, ${fmtExpr(ins.delta)}")
            is IrInstruction.SubState -> sb.appendLine("${pad}sub.state %${ins.name}, ${fmtExpr(ins.delta)}")
            is IrInstruction.ToggleState -> sb.appendLine("${pad}not.state %${ins.name}")
            is IrInstruction.Alert -> sb.appendLine("${pad}call.alert \"${ins.title}\", ${fmtExpr(ins.message)}")
            is IrInstruction.ResetAllState -> sb.appendLine("${pad}state.reset_all")
            is IrInstruction.InvokeFn -> sb.appendLine("${pad}call @${ins.name}()")
            is IrInstruction.Branch -> {
                sb.appendLine("${pad}br ${fmtExpr(ins.condition)}")
                sb.appendLine("$pad  then:")
                ins.thenBlock.forEach { printInstr(it, indent + 4, sb) }
                if (ins.elseBlock.isNotEmpty()) {
                    sb.appendLine("$pad  else:")
                    ins.elseBlock.forEach { printInstr(it, indent + 4, sb) }
                }
            }
        }
    }

    private fun fmtExpr(e: IrExpr): String = when (e) {
        is IrExpr.ConstString -> "\"${e.value}\""
        is IrExpr.ConstNumber -> if (e.isInt) "${e.value.toInt()}" else "${e.value}"
        is IrExpr.ConstBool -> "${e.value}"
        is IrExpr.ConstNull -> "null"
        is IrExpr.LoadState -> "load(%${e.name})"
        is IrExpr.Concat -> "concat(${e.parts.joinToString(", ") { fmtExpr(it) }})"
        is IrExpr.BinOp -> "(${e.op} ${fmtExpr(e.left)} ${fmtExpr(e.right)})"
        is IrExpr.UnOp -> "(${e.op} ${fmtExpr(e.operand)})"
        is IrExpr.ListLiteral -> "[${e.elements.joinToString(", ") { fmtExpr(it) }}]"
    }
}
