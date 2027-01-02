package com.kodra.ide.compiler.ir

import com.kodra.ide.compiler.ast.KodraAction
import com.kodra.ide.compiler.ast.KodraComponent
import com.kodra.ide.compiler.ast.KodraExpr
import com.kodra.ide.compiler.ast.KodraProgram
import com.kodra.ide.compiler.ast.KodraType
import com.kodra.ide.core.PlatformCapability
import com.kodra.ide.core.PlatformCapabilityMapper

/**
 * Typed Intermediate Representation (IR) v1.4 produced from a validated Kodra AST.
 * Decouples frontend language syntax from optimizer passes and code generators.
 */
data class IrModelField(
    val name: String,
    val type: KodraType,
    val nullable: Boolean = false
)

data class IrModel(
    val name: String,
    val fields: List<IrModelField>
)

data class IrEnum(
    val name: String,
    val values: List<String>
)

data class IrNavItem(
    val label: String,
    val screenId: String,
    val icon: String = "home"
)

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
    val screens: List<IrScreen>,
    val onAppStart: List<IrInstruction> = emptyList(),
    val models: List<IrModel> = emptyList(),
    val enums: List<IrEnum> = emptyList(),
    val bottomNav: List<IrNavItem> = emptyList(),
    val requiredPermissions: List<String> = emptyList(),
    val requiredCapabilities: List<PlatformCapability> = emptyList()
)

data class IrStateSlot(
    val name: String,
    val type: KodraType,
    val initial: IrExpr,
    val nullable: Boolean = false,
    val persist: Boolean = false,
    val genericArg: String? = null,
    val isComputed: Boolean = false
)

data class IrParam(
    val name: String,
    val type: KodraType,
    val nullable: Boolean = false,
    val genericArg: String? = null
)

data class IrFunction(
    val name: String,
    val instructions: List<IrInstruction>,
    val params: List<IrParam> = emptyList(),
    val returnType: KodraType = KodraType.VOID,
    val isAsync: Boolean = false
)

data class IrScreen(
    val id: String,
    val title: String,
    val scrollable: Boolean,
    val paddingDp: Int,
    val widgets: List<IrWidget>,
    val onScreenEnter: List<IrInstruction> = emptyList(),
    val onScreenExit: List<IrInstruction> = emptyList(),
    val backgroundColor: String? = null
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
    val children: List<IrWidget>,
    val minValue: Double? = null,
    val maxValue: Double? = null,
    val stepValue: Double? = null,
    val itemTemplate: String? = null,
    val columns: Int? = null,
    val onChange: List<IrInstruction> = emptyList()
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
    data class MapLiteral(val entries: Map<String, IrExpr>) : IrExpr(KodraType.OBJECT)
    data class IndexGet(val target: IrExpr, val index: IrExpr, override val type: KodraType = KodraType.ANY) : IrExpr(type)
    data class MemberGet(val target: IrExpr, val member: String, override val type: KodraType = KodraType.ANY) : IrExpr(type)
    data class Call(val name: String, val args: List<IrExpr>, override val type: KodraType = KodraType.ANY) : IrExpr(type)
    data class Ternary(
        val condition: IrExpr,
        val thenExpr: IrExpr,
        val elseExpr: IrExpr,
        override val type: KodraType = KodraType.ANY
    ) : IrExpr(type)
}

data class IrSwitchCase(
    val matchValue: IrExpr,
    val instructions: List<IrInstruction>
)

sealed class IrInstruction {
    data class Navigate(val screenId: String) : IrInstruction()
    data object NavigateBack : IrInstruction()
    data class StoreState(val name: String, val value: IrExpr) : IrInstruction()
    data class AddState(val name: String, val delta: IrExpr) : IrInstruction()
    data class SubState(val name: String, val delta: IrExpr) : IrInstruction()
    data class MulState(val name: String, val factor: IrExpr) : IrInstruction()
    data class DivState(val name: String, val divisor: IrExpr) : IrInstruction()
    data class ModState(val name: String, val divisor: IrExpr) : IrInstruction()
    data class ToggleState(val name: String) : IrInstruction()
    data class ArrayPush(val name: String, val value: IrExpr) : IrInstruction()
    data class ArrayRemoveAt(val name: String, val index: IrExpr) : IrInstruction()
    data class ArrayClear(val name: String) : IrInstruction()
    data class MapSet(val name: String, val key: IrExpr, val value: IrExpr) : IrInstruction()
    data class MapRemove(val name: String, val key: IrExpr) : IrInstruction()
    data class Alert(val title: String, val message: IrExpr) : IrInstruction()
    data class Toast(val message: IrExpr) : IrInstruction()
    data class Log(val level: String, val message: IrExpr) : IrInstruction()
    data object ResetAllState : IrInstruction()
    data class InvokeFn(val name: String, val args: List<IrExpr> = emptyList()) : IrInstruction()
    data class Branch(
        val condition: IrExpr,
        val thenBlock: List<IrInstruction>,
        val elseBlock: List<IrInstruction>
    ) : IrInstruction()
    data class Switch(
        val value: IrExpr,
        val cases: List<IrSwitchCase>,
        val defaultBlock: List<IrInstruction>
    ) : IrInstruction()
    data class ForEach(
        val collection: IrExpr,
        val itemVar: String,
        val body: List<IrInstruction>
    ) : IrInstruction()
    data class Repeat(
        val count: IrExpr,
        val indexVar: String,
        val body: List<IrInstruction>
    ) : IrInstruction()
    data class WhileLoop(
        val condition: IrExpr,
        val maxIterations: Int,
        val body: List<IrInstruction>
    ) : IrInstruction()
    data class TryCatch(
        val body: List<IrInstruction>,
        val errorVar: String,
        val onError: List<IrInstruction>
    ) : IrInstruction()
    data object Break : IrInstruction()
    data object Continue : IrInstruction()
    data class Return(val value: IrExpr?) : IrInstruction()
    data class ClipboardCopy(val value: IrExpr) : IrInstruction()
    data class Share(val text: IrExpr, val title: String = "Share") : IrInstruction()
    data class HttpRequest(
        val method: String,
        val url: IrExpr,
        val body: IrExpr? = null,
        val targetVar: String? = null,
        val errorVar: String = "error",
        val onSuccess: List<IrInstruction> = emptyList(),
        val onError: List<IrInstruction> = emptyList()
    ) : IrInstruction()
    data class Delay(val ms: IrExpr, val actions: List<IrInstruction>) : IrInstruction()
    data class Haptic(val style: String = "light") : IrInstruction()
    data class PickMedia(val targetVar: String, val mediaType: String = "image", val onSuccess: List<IrInstruction> = emptyList()) : IrInstruction()
    data class StorageWrite(val key: IrExpr, val value: IrExpr) : IrInstruction()
    data class StorageRead(val key: IrExpr, val targetVar: String, val defaultValue: IrExpr? = null) : IrInstruction()
    data class NativeCall(
        val extension: String,
        val method: String,
        val args: List<IrExpr> = emptyList(),
        val targetVar: String? = null,
        val errorVar: String = "error",
        val onSuccess: List<IrInstruction> = emptyList(),
        val onError: List<IrInstruction> = emptyList()
    ) : IrInstruction()
}

/**
 * Pure-Kotlin least-privilege capability & permission analyzer.
 * Derives platform-neutral [PlatformCapability] entries solely from live IR instructions
 * and widgets, then maps them to Android permissions via [PlatformCapabilityMapper].
 */
object IrPermissionAnalyzer {
    const val PERM_INTERNET = "android.permission.INTERNET"

    fun deriveCapabilities(app: IrApp): List<PlatformCapability> {
        val caps = linkedSetOf<PlatformCapability>()
        var needsInternet = false

        fun scanExprForUrl(expr: IrExpr?) {
            if (needsInternet || expr == null) return
            when (expr) {
                is IrExpr.ConstString -> {
                    val v = expr.value.trim().lowercase()
                    if (v.startsWith("http://") || v.startsWith("https://")) {
                        needsInternet = true
                    }
                }
                is IrExpr.Concat, is IrExpr.LoadState, is IrExpr.Call,
                is IrExpr.MemberGet, is IrExpr.IndexGet, is IrExpr.Ternary -> {
                    needsInternet = true
                }
                else -> {}
            }
        }

        fun scanInstructions(list: List<IrInstruction>) {
            for (ins in list) {
                when (ins) {
                    is IrInstruction.HttpRequest -> {
                        needsInternet = true
                        scanInstructions(ins.onSuccess)
                        scanInstructions(ins.onError)
                    }
                    is IrInstruction.ClipboardCopy -> caps.add(PlatformCapability.CLIPBOARD)
                    is IrInstruction.Share -> caps.add(PlatformCapability.SHARE)
                    is IrInstruction.Haptic -> caps.add(PlatformCapability.HAPTICS)
                    is IrInstruction.PickMedia -> {
                        caps.add(PlatformCapability.MEDIA_PICKER)
                        scanInstructions(ins.onSuccess)
                    }
                    is IrInstruction.StorageWrite,
                    is IrInstruction.StorageRead -> caps.add(PlatformCapability.STORAGE)
                    is IrInstruction.NativeCall -> {
                        scanInstructions(ins.onSuccess)
                        scanInstructions(ins.onError)
                    }
                    is IrInstruction.Navigate,
                    is IrInstruction.NavigateBack -> caps.add(PlatformCapability.NAVIGATION)
                    is IrInstruction.Branch -> {
                        scanInstructions(ins.thenBlock)
                        scanInstructions(ins.elseBlock)
                    }
                    is IrInstruction.Switch -> {
                        ins.cases.forEach { scanInstructions(it.instructions) }
                        scanInstructions(ins.defaultBlock)
                    }
                    is IrInstruction.ForEach -> scanInstructions(ins.body)
                    is IrInstruction.Repeat -> scanInstructions(ins.body)
                    is IrInstruction.WhileLoop -> scanInstructions(ins.body)
                    is IrInstruction.TryCatch -> {
                        scanInstructions(ins.body)
                        scanInstructions(ins.onError)
                    }
                    is IrInstruction.Delay -> scanInstructions(ins.actions)
                    else -> {}
                }
            }
        }

        fun scanWidget(w: IrWidget) {
            if (w.kind == "image") {
                scanExprForUrl(w.value ?: w.text)
            }
            scanInstructions(w.onClick)
            scanInstructions(w.onChange)
            w.children.forEach { scanWidget(it) }
        }

        if (app.screens.isNotEmpty()) {
            caps.add(PlatformCapability.UI)
        }
        if (app.bottomNav.isNotEmpty()) {
            caps.add(PlatformCapability.NAVIGATION)
        }
        if (app.stateSlots.any { it.persist }) {
            caps.add(PlatformCapability.STORAGE)
        }

        scanInstructions(app.onAppStart)
        app.functions.forEach { scanInstructions(it.instructions) }
        app.screens.forEach { s ->
            scanInstructions(s.onScreenEnter)
            scanInstructions(s.onScreenExit)
            s.widgets.forEach { scanWidget(it) }
        }

        if (needsInternet) caps.add(PlatformCapability.NETWORKING)
        return caps.sortedBy { it.id }
    }

    fun derive(app: IrApp): List<String> =
        PlatformCapabilityMapper.androidPermissionsFor(deriveCapabilities(app))
}

object IrBuilder {
    fun build(program: KodraProgram): IrApp {
        val stateTypeMap = program.state.associate { it.name to it.type }
        val fnReturnMap = program.functions.associate { it.name to it.returnType }
        val slots = program.state.map {
            IrStateSlot(it.name, it.type, lowerExpr(it.initialValue, stateTypeMap, fnReturnMap), it.nullable, it.persist, it.genericArg, it.isComputed)
        }
        val functions = program.functions.map { fn ->
            val fnScope = stateTypeMap.toMutableMap().apply {
                fn.params.forEach { put(it.name, it.type) }
            }
            IrFunction(
                name = fn.name,
                instructions = fn.actions.flatMap { lowerAction(it, fnScope, fnReturnMap) },
                params = fn.params.map { IrParam(it.name, it.type, it.nullable, it.genericArg) },
                returnType = fn.returnType,
                isAsync = fn.isAsync
            )
        }
        val screens = program.screens.map { screen ->
            IrScreen(
                id = screen.id,
                title = screen.title,
                scrollable = screen.scrollable,
                paddingDp = screen.paddingDp,
                widgets = screen.components.map { lowerWidget(it, stateTypeMap, fnReturnMap) },
                onScreenEnter = screen.onScreenEnter.flatMap { lowerAction(it, stateTypeMap, fnReturnMap) },
                onScreenExit = screen.onScreenExit.flatMap { lowerAction(it, stateTypeMap, fnReturnMap) },
                backgroundColor = screen.backgroundColor
            )
        }
        val onAppStart = program.onAppStart.flatMap { lowerAction(it, stateTypeMap, fnReturnMap) }
        val models = program.models.map { m ->
            IrModel(m.name, m.fields.map { IrModelField(it.name, it.type, it.nullable) })
        }
        val enums = program.enums.map { e -> IrEnum(e.name, e.values) }
        val bottomNav = program.bottomNav.map { n -> IrNavItem(n.label, n.screenId, n.icon) }
        val baseApp = IrApp(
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
            screens = screens,
            onAppStart = onAppStart,
            models = models,
            enums = enums,
            bottomNav = bottomNav
        )
        val caps = IrPermissionAnalyzer.deriveCapabilities(baseApp)
        return baseApp.copy(
            requiredCapabilities = caps,
            requiredPermissions = PlatformCapabilityMapper.androidPermissionsFor(caps)
        )
    }

    private fun lowerWidget(
        c: KodraComponent,
        types: Map<String, KodraType>,
        fnReturns: Map<String, KodraType>
    ): IrWidget {
        val actionScope = if (c.type == "list") {
            types.toMutableMap().apply {
                put("item", KodraType.ANY)
                put("index", KodraType.INT)
            }
        } else types
        val changeScope = types.toMutableMap().apply {
            val bindType = c.binding?.let { types[it] } ?: KodraType.ANY
            put("value", bindType)
        }
        return IrWidget(
            kind = c.type,
            id = c.id,
            text = c.text?.let { lowerExpr(it, types, fnReturns) },
            value = c.value?.let { lowerExpr(it, types, fnReturns) },
            placeholder = c.placeholder,
            binding = c.binding,
            variant = c.variant,
            color = c.color,
            icon = c.icon,
            sizeSp = c.sizeSp,
            spacingDp = c.spacingDp,
            paddingDp = c.paddingDp,
            heightDp = c.heightDp,
            visibleIf = c.visibleIf?.let { lowerExpr(it, types, fnReturns) },
            items = c.items.map { lowerExpr(it, types, fnReturns) },
            onClick = c.action?.let { lowerAction(it, actionScope, fnReturns) } ?: emptyList(),
            children = c.children.map { lowerWidget(it, types, fnReturns) },
            minValue = c.minValue,
            maxValue = c.maxValue,
            stepValue = c.stepValue,
            itemTemplate = c.itemTemplate,
            columns = c.columns,
            onChange = c.onChange.flatMap { lowerAction(it, changeScope, fnReturns) }
        )
    }

    private fun lowerExpr(
        e: KodraExpr,
        types: Map<String, KodraType>,
        fnReturns: Map<String, KodraType>
    ): IrExpr = when (e) {
        is KodraExpr.StringLit -> IrExpr.ConstString(e.value)
        is KodraExpr.NumberLit -> IrExpr.ConstNumber(e.value, e.isInt)
        is KodraExpr.BoolLit -> IrExpr.ConstBool(e.value)
        is KodraExpr.NullLit -> IrExpr.ConstNull
        is KodraExpr.StateRef -> IrExpr.LoadState(e.name, types[e.name] ?: KodraType.UNKNOWN)
        is KodraExpr.Template -> IrExpr.Concat(e.parts.map { lowerExpr(it, types, fnReturns) })
        is KodraExpr.ArrayLit -> IrExpr.ListLiteral(e.elements.map { lowerExpr(it, types, fnReturns) })
        is KodraExpr.ObjectLit -> IrExpr.MapLiteral(e.entries.mapValues { (_, v) -> lowerExpr(v, types, fnReturns) })
        is KodraExpr.IndexAccess -> IrExpr.IndexGet(
            target = lowerExpr(e.target, types, fnReturns),
            index = lowerExpr(e.index, types, fnReturns),
            type = KodraType.ANY
        )
        is KodraExpr.MemberAccess -> {
            val target = lowerExpr(e.target, types, fnReturns)
            val mType = when (e.member) {
                "length", "size" -> KodraType.INT
                "isEmpty" -> KodraType.BOOLEAN
                else -> KodraType.ANY
            }
            IrExpr.MemberGet(target, e.member, mType)
        }
        is KodraExpr.Call -> IrExpr.Call(
            name = e.name,
            args = e.args.map { lowerExpr(it, types, fnReturns) },
            type = fnReturns[e.name] ?: builtinReturnType(e.name)
        )
        is KodraExpr.Ternary -> {
            val cond = lowerExpr(e.condition, types, fnReturns)
            val tExpr = lowerExpr(e.thenExpr, types, fnReturns)
            val eExpr = lowerExpr(e.elseExpr, types, fnReturns)
            val resType = when {
                tExpr.type == eExpr.type -> tExpr.type
                tExpr.type.isNumeric() && eExpr.type.isNumeric() -> KodraType.NUMBER
                else -> KodraType.ANY
            }
            IrExpr.Ternary(cond, tExpr, eExpr, resType)
        }
        is KodraExpr.Unary -> {
            val inner = lowerExpr(e.operand, types, fnReturns)
            val t = if (e.op == "!") KodraType.BOOLEAN else inner.type
            IrExpr.UnOp(e.op, inner, t)
        }
        is KodraExpr.Binary -> {
            val l = lowerExpr(e.left, types, fnReturns)
            val r = lowerExpr(e.right, types, fnReturns)
            val t = when (e.op) {
                "==", "!=", ">", "<", ">=", "<=", "&&", "||" -> KodraType.BOOLEAN
                "+" -> when {
                    l.type == KodraType.STRING || r.type == KodraType.STRING -> KodraType.STRING
                    l.type == KodraType.INT && r.type == KodraType.INT -> KodraType.INT
                    l.type == KodraType.LONG && (r.type == KodraType.INT || r.type == KodraType.LONG) -> KodraType.LONG
                    l.type == KodraType.FLOAT && r.type == KodraType.FLOAT -> KodraType.FLOAT
                    else -> KodraType.NUMBER
                }
                "-" , "*", "%" -> when {
                    l.type == KodraType.INT && r.type == KodraType.INT -> KodraType.INT
                    l.type == KodraType.LONG && (r.type == KodraType.INT || r.type == KodraType.LONG) -> KodraType.LONG
                    l.type == KodraType.FLOAT && r.type == KodraType.FLOAT -> KodraType.FLOAT
                    else -> KodraType.NUMBER
                }
                "/" -> if (l.type == KodraType.FLOAT && r.type == KodraType.FLOAT) KodraType.FLOAT else KodraType.NUMBER
                else -> KodraType.UNKNOWN
            }
            IrExpr.BinOp(e.op, l, r, t)
        }
    }

    private fun lowerAction(
        a: KodraAction,
        types: Map<String, KodraType>,
        fnReturns: Map<String, KodraType>
    ): List<IrInstruction> = when (a) {
        is KodraAction.Navigate -> listOf(IrInstruction.Navigate(a.targetScreen))
        is KodraAction.Back -> listOf(IrInstruction.NavigateBack)
        is KodraAction.SetState -> listOf(IrInstruction.StoreState(a.variable, lowerExpr(a.value, types, fnReturns)))
        is KodraAction.Increment -> listOf(IrInstruction.AddState(a.variable, lowerExpr(a.by, types, fnReturns)))
        is KodraAction.Decrement -> listOf(IrInstruction.SubState(a.variable, lowerExpr(a.by, types, fnReturns)))
        is KodraAction.Multiply -> listOf(IrInstruction.MulState(a.variable, lowerExpr(a.by, types, fnReturns)))
        is KodraAction.Divide -> listOf(IrInstruction.DivState(a.variable, lowerExpr(a.by, types, fnReturns)))
        is KodraAction.Modulo -> listOf(IrInstruction.ModState(a.variable, lowerExpr(a.by, types, fnReturns)))
        is KodraAction.Toggle -> listOf(IrInstruction.ToggleState(a.variable))
        is KodraAction.ArrayPush -> listOf(IrInstruction.ArrayPush(a.variable, lowerExpr(a.value, types, fnReturns)))
        is KodraAction.ArrayRemoveAt -> listOf(IrInstruction.ArrayRemoveAt(a.variable, lowerExpr(a.index, types, fnReturns)))
        is KodraAction.ArrayClear -> listOf(IrInstruction.ArrayClear(a.variable))
        is KodraAction.MapSet -> listOf(IrInstruction.MapSet(a.variable, lowerExpr(a.key, types, fnReturns), lowerExpr(a.value, types, fnReturns)))
        is KodraAction.MapRemove -> listOf(IrInstruction.MapRemove(a.variable, lowerExpr(a.key, types, fnReturns)))
        is KodraAction.ShowAlert -> listOf(IrInstruction.Alert(a.title, lowerExpr(a.message, types, fnReturns)))
        is KodraAction.Toast -> listOf(IrInstruction.Toast(lowerExpr(a.message, types, fnReturns)))
        is KodraAction.Log -> listOf(IrInstruction.Log(a.level, lowerExpr(a.message, types, fnReturns)))
        is KodraAction.ResetState -> listOf(IrInstruction.ResetAllState)
        is KodraAction.CallFunction -> listOf(IrInstruction.InvokeFn(a.name, a.args.map { lowerExpr(it, types, fnReturns) }))
        is KodraAction.Conditional -> listOf(
            IrInstruction.Branch(
                condition = lowerExpr(a.condition, types, fnReturns),
                thenBlock = a.thenActions.flatMap { lowerAction(it, types, fnReturns) },
                elseBlock = a.elseActions.flatMap { lowerAction(it, types, fnReturns) }
            )
        )
        is KodraAction.Switch -> listOf(
            IrInstruction.Switch(
                value = lowerExpr(a.value, types, fnReturns),
                cases = a.cases.map { c ->
                    IrSwitchCase(
                        matchValue = lowerExpr(c.matchValue, types, fnReturns),
                        instructions = c.actions.flatMap { lowerAction(it, types, fnReturns) }
                    )
                },
                defaultBlock = a.defaultActions.flatMap { lowerAction(it, types, fnReturns) }
            )
        )
        is KodraAction.ForEach -> {
            val innerScope = types.toMutableMap().apply { put(a.itemVar, KodraType.ANY) }
            listOf(
                IrInstruction.ForEach(
                    collection = lowerExpr(a.collection, types, fnReturns),
                    itemVar = a.itemVar,
                    body = a.body.flatMap { lowerAction(it, innerScope, fnReturns) }
                )
            )
        }
        is KodraAction.Repeat -> {
            val innerScope = types.toMutableMap().apply { put(a.indexVar, KodraType.INT) }
            listOf(
                IrInstruction.Repeat(
                    count = lowerExpr(a.count, types, fnReturns),
                    indexVar = a.indexVar,
                    body = a.body.flatMap { lowerAction(it, innerScope, fnReturns) }
                )
            )
        }
        is KodraAction.WhileLoop -> listOf(
            IrInstruction.WhileLoop(
                condition = lowerExpr(a.condition, types, fnReturns),
                maxIterations = a.maxIterations.coerceIn(1, 10_000),
                body = a.body.flatMap { lowerAction(it, types, fnReturns) }
            )
        )
        is KodraAction.TryCatch -> {
            val errScope = types.toMutableMap().apply { put(a.errorVar, KodraType.STRING) }
            listOf(
                IrInstruction.TryCatch(
                    body = a.body.flatMap { lowerAction(it, types, fnReturns) },
                    errorVar = a.errorVar,
                    onError = a.onError.flatMap { lowerAction(it, errScope, fnReturns) }
                )
            )
        }
        is KodraAction.Break -> listOf(IrInstruction.Break)
        is KodraAction.Continue -> listOf(IrInstruction.Continue)
        is KodraAction.Return -> listOf(IrInstruction.Return(a.value?.let { lowerExpr(it, types, fnReturns) }))
        is KodraAction.ClipboardCopy -> listOf(IrInstruction.ClipboardCopy(lowerExpr(a.value, types, fnReturns)))
        is KodraAction.Share -> listOf(IrInstruction.Share(lowerExpr(a.text, types, fnReturns), a.title))
        is KodraAction.HttpRequest -> {
            val okScope = types.toMutableMap().apply { put("response", KodraType.STRING) }
            val errScope = types.toMutableMap().apply { put(a.errorVar, KodraType.STRING) }
            listOf(
                IrInstruction.HttpRequest(
                    method = a.method,
                    url = lowerExpr(a.url, types, fnReturns),
                    body = a.body?.let { lowerExpr(it, types, fnReturns) },
                    targetVar = a.targetVar,
                    errorVar = a.errorVar,
                    onSuccess = a.onSuccess.flatMap { lowerAction(it, okScope, fnReturns) },
                    onError = a.onError.flatMap { lowerAction(it, errScope, fnReturns) }
                )
            )
        }
        is KodraAction.Delay -> listOf(
            IrInstruction.Delay(
                ms = lowerExpr(a.ms, types, fnReturns),
                actions = a.actions.flatMap { lowerAction(it, types, fnReturns) }
            )
        )
        is KodraAction.Haptic -> listOf(IrInstruction.Haptic(a.style))
        is KodraAction.PickMedia -> {
            val pickScope = types.toMutableMap().apply { put("uri", KodraType.STRING) }
            listOf(
                IrInstruction.PickMedia(
                    targetVar = a.targetVar,
                    mediaType = a.mediaType,
                    onSuccess = a.onSuccess.flatMap { lowerAction(it, pickScope, fnReturns) }
                )
            )
        }
        is KodraAction.StorageWrite -> listOf(
            IrInstruction.StorageWrite(
                key = lowerExpr(a.key, types, fnReturns),
                value = lowerExpr(a.value, types, fnReturns)
            )
        )
        is KodraAction.StorageRead -> listOf(
            IrInstruction.StorageRead(
                key = lowerExpr(a.key, types, fnReturns),
                targetVar = a.targetVar,
                defaultValue = a.defaultValue?.let { lowerExpr(it, types, fnReturns) }
            )
        )
        is KodraAction.NativeCall -> {
            val okScope = types.toMutableMap().apply { put("result", KodraType.ANY) }
            val errScope = types.toMutableMap().apply { put(a.errorVar, KodraType.STRING) }
            listOf(
                IrInstruction.NativeCall(
                    extension = a.extension,
                    method = a.method,
                    args = a.args.map { lowerExpr(it, types, fnReturns) },
                    targetVar = a.targetVar,
                    errorVar = a.errorVar,
                    onSuccess = a.onSuccess.flatMap { lowerAction(it, okScope, fnReturns) },
                    onError = a.onError.flatMap { lowerAction(it, errScope, fnReturns) }
                )
            )
        }
        is KodraAction.Sequence -> a.actions.flatMap { lowerAction(it, types, fnReturns) }
        is KodraAction.NoOp -> emptyList()
    }

    private fun builtinReturnType(name: String): KodraType = when (name) {
        "abs", "min", "max", "pow", "floor", "ceil", "sqrt", "clamp", "toNumber" -> KodraType.NUMBER
        "round", "len", "toInt" -> KodraType.INT
        "isEmpty", "contains", "startsWith", "endsWith", "containsKey", "toBool" -> KodraType.BOOLEAN
        "upper", "lower", "trim", "toString", "replace", "join" -> KodraType.STRING
        "split", "map", "filter", "sortBy", "distinct", "reverse", "slice" -> KodraType.ARRAY
        "first", "last", "find", "reduce" -> KodraType.ANY
        else -> KodraType.UNKNOWN
    }
}

object IrPrinter {
    fun print(app: IrApp): String = buildString {
        appendLine("; Kodra Typed IR v1.4")
        appendLine("module @${app.packageName} \"${app.name}\"")
        appendLine("entry  %screen_${app.startScreen}")
        appendLine()
        if (app.models.isNotEmpty()) {
            appendLine("models (${app.models.size}):")
            app.models.forEach { m ->
                val fields = m.fields.joinToString(", ") { "${it.name}: ${it.type.displayName}${if (it.nullable) "?" else ""}" }
                appendLine("  model @${m.name} { $fields }")
            }
            appendLine()
        }
        if (app.enums.isNotEmpty()) {
            appendLine("enums (${app.enums.size}):")
            app.enums.forEach { e ->
                appendLine("  enum @${e.name} { ${e.values.joinToString(", ")} }")
            }
            appendLine()
        }
        if (app.bottomNav.isNotEmpty()) {
            appendLine("bottom_nav (${app.bottomNav.size}):")
            app.bottomNav.forEach { n -> appendLine("  tab \"${n.label}\" -> %${n.screenId} (icon=${n.icon})") }
            appendLine()
        }
        if (app.onAppStart.isNotEmpty()) {
            appendLine("on_app_start:")
            app.onAppStart.forEach { printInstr(it, 2, this) }
            appendLine()
        }
        appendLine("state_slots (${app.stateSlots.size}):")
        app.stateSlots.forEach { slot ->
            val nullMark = if (slot.nullable) "?" else ""
            val genMark = slot.genericArg?.let { "<$it>" } ?: ""
            val persistMark = if (slot.persist) " [persist]" else ""
            appendLine("  slot %${slot.name} : ${slot.type.displayName}$genMark$nullMark$persistMark = ${fmtExpr(slot.initial)}")
        }
        appendLine()
        if (app.functions.isNotEmpty()) {
            appendLine("functions (${app.functions.size}):")
            app.functions.forEach { fn ->
                val pList = fn.params.joinToString(", ") {
                    "%${it.name}: ${it.type.displayName}${if (it.nullable) "?" else ""}"
                }
                val ret = if (fn.returnType != KodraType.VOID) " -> ${fn.returnType.displayName}" else ""
                appendLine("  fn @${fn.name}($pList)$ret {")
                fn.instructions.forEach { printInstr(it, 4, this) }
                appendLine("  }")
            }
            appendLine()
        }
        appendLine("screens (${app.screens.size}):")
        app.screens.forEach { s ->
            appendLine("  screen %${s.id} (title=\"${s.title}\", pad=${s.paddingDp}) {")
            if (s.onScreenEnter.isNotEmpty()) {
                appendLine("    on_enter:")
                s.onScreenEnter.forEach { printInstr(it, 6, this) }
            }
            if (s.onScreenExit.isNotEmpty()) {
                appendLine("    on_exit:")
                s.onScreenExit.forEach { printInstr(it, 6, this) }
            }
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
            is IrInstruction.MulState -> sb.appendLine("${pad}mul.state %${ins.name}, ${fmtExpr(ins.factor)}")
            is IrInstruction.DivState -> sb.appendLine("${pad}div.state %${ins.name}, ${fmtExpr(ins.divisor)}")
            is IrInstruction.ModState -> sb.appendLine("${pad}mod.state %${ins.name}, ${fmtExpr(ins.divisor)}")
            is IrInstruction.ToggleState -> sb.appendLine("${pad}not.state %${ins.name}")
            is IrInstruction.ArrayPush -> sb.appendLine("${pad}arr.push %${ins.name}, ${fmtExpr(ins.value)}")
            is IrInstruction.ArrayRemoveAt -> sb.appendLine("${pad}arr.remove_at %${ins.name}, ${fmtExpr(ins.index)}")
            is IrInstruction.ArrayClear -> sb.appendLine("${pad}arr.clear %${ins.name}")
            is IrInstruction.MapSet -> sb.appendLine("${pad}map.set %${ins.name}, ${fmtExpr(ins.key)}, ${fmtExpr(ins.value)}")
            is IrInstruction.MapRemove -> sb.appendLine("${pad}map.remove %${ins.name}, ${fmtExpr(ins.key)}")
            is IrInstruction.Alert -> sb.appendLine("${pad}call.alert \"${ins.title}\", ${fmtExpr(ins.message)}")
            is IrInstruction.Toast -> sb.appendLine("${pad}call.toast ${fmtExpr(ins.message)}")
            is IrInstruction.Log -> sb.appendLine("${pad}call.log.${ins.level} ${fmtExpr(ins.message)}")
            is IrInstruction.ResetAllState -> sb.appendLine("${pad}state.reset_all")
            is IrInstruction.InvokeFn -> {
                val args = ins.args.joinToString(", ") { fmtExpr(it) }
                sb.appendLine("${pad}call @${ins.name}($args)")
            }
            is IrInstruction.Branch -> {
                sb.appendLine("${pad}br ${fmtExpr(ins.condition)}")
                sb.appendLine("$pad  then:")
                ins.thenBlock.forEach { printInstr(it, indent + 4, sb) }
                if (ins.elseBlock.isNotEmpty()) {
                    sb.appendLine("$pad  else:")
                    ins.elseBlock.forEach { printInstr(it, indent + 4, sb) }
                }
            }
            is IrInstruction.Switch -> {
                sb.appendLine("${pad}switch ${fmtExpr(ins.value)}")
                ins.cases.forEach { c ->
                    sb.appendLine("$pad  case ${fmtExpr(c.matchValue)}:")
                    c.instructions.forEach { printInstr(it, indent + 4, sb) }
                }
                if (ins.defaultBlock.isNotEmpty()) {
                    sb.appendLine("$pad  default:")
                    ins.defaultBlock.forEach { printInstr(it, indent + 4, sb) }
                }
            }
            is IrInstruction.ForEach -> {
                sb.appendLine("${pad}foreach %${ins.itemVar} in ${fmtExpr(ins.collection)}")
                ins.body.forEach { printInstr(it, indent + 2, sb) }
            }
            is IrInstruction.Repeat -> {
                sb.appendLine("${pad}repeat ${fmtExpr(ins.count)} as %${ins.indexVar}")
                ins.body.forEach { printInstr(it, indent + 2, sb) }
            }
            is IrInstruction.WhileLoop -> {
                sb.appendLine("${pad}while ${fmtExpr(ins.condition)} (max=${ins.maxIterations})")
                ins.body.forEach { printInstr(it, indent + 2, sb) }
            }
            is IrInstruction.TryCatch -> {
                sb.appendLine("${pad}try:")
                ins.body.forEach { printInstr(it, indent + 2, sb) }
                sb.appendLine("${pad}catch %${ins.errorVar}:")
                ins.onError.forEach { printInstr(it, indent + 2, sb) }
            }
            is IrInstruction.Break -> sb.appendLine("${pad}br.break")
            is IrInstruction.Continue -> sb.appendLine("${pad}br.continue")
            is IrInstruction.Return -> {
                sb.appendLine("${pad}ret${ins.value?.let { " ${fmtExpr(it)}" } ?: ""}")
            }
            is IrInstruction.ClipboardCopy -> sb.appendLine("${pad}call.clipboard_copy ${fmtExpr(ins.value)}")
            is IrInstruction.Share -> sb.appendLine("${pad}call.share \"${ins.title}\", ${fmtExpr(ins.text)}")
            is IrInstruction.HttpRequest -> {
                sb.appendLine("${pad}call.http_${ins.method.lowercase()} ${fmtExpr(ins.url)}${ins.targetVar?.let { " -> %$it" } ?: ""}")
                if (ins.onSuccess.isNotEmpty()) {
                    sb.appendLine("$pad  on_success:")
                    ins.onSuccess.forEach { printInstr(it, indent + 4, sb) }
                }
                if (ins.onError.isNotEmpty()) {
                    sb.appendLine("$pad  on_error %${ins.errorVar}:")
                    ins.onError.forEach { printInstr(it, indent + 4, sb) }
                }
            }
            is IrInstruction.Delay -> {
                sb.appendLine("${pad}delay ${fmtExpr(ins.ms)}ms:")
                ins.actions.forEach { printInstr(it, indent + 2, sb) }
            }
            is IrInstruction.Haptic -> sb.appendLine("${pad}call.haptic.${ins.style}")
            is IrInstruction.PickMedia -> {
                sb.appendLine("${pad}call.pick_media.${ins.mediaType} -> %${ins.targetVar}")
                if (ins.onSuccess.isNotEmpty()) {
                    sb.appendLine("$pad  on_success:")
                    ins.onSuccess.forEach { printInstr(it, indent + 4, sb) }
                }
            }
            is IrInstruction.StorageWrite -> sb.appendLine("${pad}store.kv.write ${fmtExpr(ins.key)}, ${fmtExpr(ins.value)}")
            is IrInstruction.StorageRead -> {
                val def = ins.defaultValue?.let { " default=${fmtExpr(it)}" } ?: ""
                sb.appendLine("${pad}store.kv.read ${fmtExpr(ins.key)} -> %${ins.targetVar}$def")
            }
            is IrInstruction.NativeCall -> {
                val args = ins.args.joinToString(", ") { fmtExpr(it) }
                val tgt = ins.targetVar?.let { " -> %$it" } ?: ""
                sb.appendLine("${pad}native.call @${ins.extension}.${ins.method}($args)$tgt")
                if (ins.onSuccess.isNotEmpty()) {
                    sb.appendLine("$pad  on_success:")
                    ins.onSuccess.forEach { printInstr(it, indent + 4, sb) }
                }
                if (ins.onError.isNotEmpty()) {
                    sb.appendLine("$pad  on_error %${ins.errorVar}:")
                    ins.onError.forEach { printInstr(it, indent + 4, sb) }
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
        is IrExpr.MapLiteral -> "{${e.entries.entries.joinToString(", ") { "${it.key}: ${fmtExpr(it.value)}" }}}"
        is IrExpr.IndexGet -> "index(${fmtExpr(e.target)}, ${fmtExpr(e.index)})"
        is IrExpr.MemberGet -> "get(${fmtExpr(e.target)}.${e.member})"
        is IrExpr.Call -> "call.${e.name}(${e.args.joinToString(", ") { fmtExpr(it) }})"
        is IrExpr.Ternary -> "(? ${fmtExpr(e.condition)} ${fmtExpr(e.thenExpr)} ${fmtExpr(e.elseExpr)})"
    }
}
