package com.kodra.ide.compiler.optimizer

import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.compiler.ir.IrExpr
import com.kodra.ide.compiler.ir.IrFunction
import com.kodra.ide.compiler.ir.IrInstruction
import com.kodra.ide.compiler.ir.IrScreen
import com.kodra.ide.compiler.ir.IrStateSlot
import com.kodra.ide.compiler.ir.IrSwitchCase
import com.kodra.ide.compiler.ir.IrWidget
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class OptimizationStats(
    val constantsFolded: Int,
    val deadBranchesRemoved: Int,
    val deadWidgetsRemoved: Int,
    val concatsMerged: Int,
    val redundantStoresRemoved: Int,
    val loopsEliminated: Int = 0,
    val callsFolded: Int = 0,
    val unreachableRemoved: Int = 0,
    val propagatedLoads: Int = 0,
    val deadFunctionsRemoved: Int = 0,
    val inlinedCalls: Int = 0,
    val unreachableScreensRemoved: Int = 0,
    val cseEliminated: Int = 0
) {
    val totalOptimizations: Int
        get() = constantsFolded + deadBranchesRemoved + deadWidgetsRemoved + concatsMerged +
            redundantStoresRemoved + loopsEliminated + callsFolded + unreachableRemoved +
            propagatedLoads + deadFunctionsRemoved + inlinedCalls + unreachableScreensRemoved +
            cseEliminated

    fun summary(): String =
        "folded=$constantsFolded constants / $callsFolded calls, inlined=$inlinedCalls calls, propagated=$propagatedLoads loads, cse=$cseEliminated, merged=$concatsMerged strings, eliminated=$deadBranchesRemoved branches / $loopsEliminated loops / $unreachableRemoved dead / $deadWidgetsRemoved widgets / $deadFunctionsRemoved fns / $unreachableScreensRemoved screens / $redundantStoresRemoved stores"
}

data class OptimizedIrResult(
    val ir: IrApp,
    val stats: OptimizationStats
)

/**
 * Multi-pass behavior-preserving IR optimizer for Kodra v1.4.
 */
object IrOptimizer {

    fun optimize(app: IrApp): OptimizedIrResult {
        var constantsFolded = 0
        var deadBranchesRemoved = 0
        var deadWidgetsRemoved = 0
        var concatsMerged = 0
        var redundantStoresRemoved = 0
        var loopsEliminated = 0
        var callsFolded = 0
        var unreachableRemoved = 0
        var propagatedLoads = 0
        var deadFunctionsRemoved = 0
        var inlinedCalls = 0
        var unreachableScreensRemoved = 0
        var cseEliminated = 0

        fun optExpr(expr: IrExpr): IrExpr = when (expr) {
            is IrExpr.UnOp -> {
                val operand = optExpr(expr.operand)
                when {
                    expr.op == "!" && operand is IrExpr.ConstBool -> {
                        constantsFolded++
                        IrExpr.ConstBool(!operand.value)
                    }
                    expr.op == "-" && operand is IrExpr.ConstNumber -> {
                        constantsFolded++
                        IrExpr.ConstNumber(-operand.value, operand.isInt)
                    }
                    else -> expr.copy(operand = operand)
                }
            }
            is IrExpr.BinOp -> {
                val l = optExpr(expr.left)
                val r = optExpr(expr.right)
                when {
                    l is IrExpr.ConstNumber && r is IrExpr.ConstNumber -> {
                        val isInt = l.isInt && r.isInt
                        val folded: IrExpr? = when (expr.op) {
                            "+" -> IrExpr.ConstNumber(l.value + r.value, isInt)
                            "-" -> IrExpr.ConstNumber(l.value - r.value, isInt)
                            "*" -> IrExpr.ConstNumber(l.value * r.value, isInt)
                            "/" -> if (r.value != 0.0) IrExpr.ConstNumber(l.value / r.value, false) else null
                            "%" -> if (r.value != 0.0) IrExpr.ConstNumber(l.value % r.value, isInt) else null
                            ">" -> IrExpr.ConstBool(l.value > r.value)
                            "<" -> IrExpr.ConstBool(l.value < r.value)
                            ">=" -> IrExpr.ConstBool(l.value >= r.value)
                            "<=" -> IrExpr.ConstBool(l.value <= r.value)
                            "==" -> IrExpr.ConstBool(l.value == r.value)
                            "!=" -> IrExpr.ConstBool(l.value != r.value)
                            else -> null
                        }
                        if (folded != null) {
                            constantsFolded++
                            folded
                        } else expr.copy(left = l, right = r)
                    }
                    l is IrExpr.ConstBool && r is IrExpr.ConstBool -> {
                        val folded = when (expr.op) {
                            "&&" -> IrExpr.ConstBool(l.value && r.value)
                            "||" -> IrExpr.ConstBool(l.value || r.value)
                            "==" -> IrExpr.ConstBool(l.value == r.value)
                            "!=" -> IrExpr.ConstBool(l.value != r.value)
                            else -> null
                        }
                        if (folded != null) {
                            constantsFolded++
                            folded
                        } else expr.copy(left = l, right = r)
                    }
                    expr.op == "&&" && l is IrExpr.ConstBool -> {
                        constantsFolded++
                        if (l.value) r else IrExpr.ConstBool(false)
                    }
                    expr.op == "||" && l is IrExpr.ConstBool -> {
                        constantsFolded++
                        if (l.value) IrExpr.ConstBool(true) else r
                    }
                    expr.op == "+" && l is IrExpr.ConstString && r is IrExpr.ConstString -> {
                        constantsFolded++
                        IrExpr.ConstString(l.value + r.value)
                    }
                    expr.op == "+" && r is IrExpr.ConstNumber && r.value == 0.0 -> {
                        constantsFolded++
                        l
                    }
                    expr.op == "*" && r is IrExpr.ConstNumber && r.value == 1.0 -> {
                        constantsFolded++
                        l
                    }
                    else -> expr.copy(left = l, right = r)
                }
            }
            is IrExpr.Ternary -> {
                val cond = optExpr(expr.condition)
                val thenOpt = optExpr(expr.thenExpr)
                val elseOpt = optExpr(expr.elseExpr)
                if (cond is IrExpr.ConstBool) {
                    constantsFolded++
                    if (cond.value) thenOpt else elseOpt
                } else {
                    expr.copy(condition = cond, thenExpr = thenOpt, elseExpr = elseOpt)
                }
            }
            is IrExpr.Call -> {
                val args = expr.args.map { optExpr(it) }
                val folded = foldPureBuiltin(expr.name, args)
                if (folded != null) {
                    callsFolded++
                    constantsFolded++
                    folded
                } else {
                    expr.copy(args = args)
                }
            }
            is IrExpr.IndexGet -> {
                val target = optExpr(expr.target)
                val index = optExpr(expr.index)
                when {
                    target is IrExpr.ListLiteral && index is IrExpr.ConstNumber -> {
                        val idx = index.value.toInt()
                        if (idx in target.elements.indices) {
                            constantsFolded++
                            target.elements[idx]
                        } else expr.copy(target = target, index = index)
                    }
                    target is IrExpr.MapLiteral && index is IrExpr.ConstString -> {
                        val hit = target.entries[index.value]
                        if (hit != null) {
                            constantsFolded++
                            hit
                        } else expr.copy(target = target, index = index)
                    }
                    else -> expr.copy(target = target, index = index)
                }
            }
            is IrExpr.MemberGet -> {
                val target = optExpr(expr.target)
                when {
                    target is IrExpr.ConstString && (expr.member == "length" || expr.member == "size") -> {
                        constantsFolded++
                        IrExpr.ConstNumber(target.value.length.toDouble(), true)
                    }
                    target is IrExpr.ConstString && expr.member == "isEmpty" -> {
                        constantsFolded++
                        IrExpr.ConstBool(target.value.isEmpty())
                    }
                    target is IrExpr.ListLiteral && (expr.member == "length" || expr.member == "size") -> {
                        constantsFolded++
                        IrExpr.ConstNumber(target.elements.size.toDouble(), true)
                    }
                    target is IrExpr.ListLiteral && expr.member == "isEmpty" -> {
                        constantsFolded++
                        IrExpr.ConstBool(target.elements.isEmpty())
                    }
                    target is IrExpr.MapLiteral && (expr.member == "length" || expr.member == "size") -> {
                        constantsFolded++
                        IrExpr.ConstNumber(target.entries.size.toDouble(), true)
                    }
                    target is IrExpr.MapLiteral && expr.member == "isEmpty" -> {
                        constantsFolded++
                        IrExpr.ConstBool(target.entries.isEmpty())
                    }
                    target is IrExpr.MapLiteral && target.entries.containsKey(expr.member) -> {
                        constantsFolded++
                        target.entries.getValue(expr.member)
                    }
                    else -> expr.copy(target = target)
                }
            }
            is IrExpr.Concat -> {
                val merged = mutableListOf<IrExpr>()
                expr.parts.map { optExpr(it) }.forEach { part ->
                    val prev = merged.lastOrNull()
                    if (prev is IrExpr.ConstString && part is IrExpr.ConstString) {
                        merged[merged.lastIndex] = IrExpr.ConstString(prev.value + part.value)
                        concatsMerged++
                    } else if (!(part is IrExpr.ConstString && part.value.isEmpty())) {
                        merged.add(part)
                    } else {
                        concatsMerged++
                    }
                }
                if (merged.size == 1 && merged.first() is IrExpr.ConstString) merged.first()
                else IrExpr.Concat(merged)
            }
            is IrExpr.ListLiteral -> expr.copy(elements = expr.elements.map { optExpr(it) })
            is IrExpr.MapLiteral -> expr.copy(entries = expr.entries.mapValues { (_, v) -> optExpr(v) })
            else -> expr
        }

        fun substituteConstants(expr: IrExpr, env: Map<String, IrExpr>): IrExpr {
            if (env.isEmpty()) return expr
            return when (expr) {
                is IrExpr.LoadState -> {
                    val known = env[expr.name]
                    if (known != null) {
                        propagatedLoads++
                        known
                    } else expr
                }
                is IrExpr.UnOp -> expr.copy(operand = substituteConstants(expr.operand, env))
                is IrExpr.BinOp -> expr.copy(
                    left = substituteConstants(expr.left, env),
                    right = substituteConstants(expr.right, env)
                )
                is IrExpr.Concat -> expr.copy(parts = expr.parts.map { substituteConstants(it, env) })
                is IrExpr.ListLiteral -> expr.copy(elements = expr.elements.map { substituteConstants(it, env) })
                is IrExpr.MapLiteral -> expr.copy(entries = expr.entries.mapValues { (_, v) -> substituteConstants(v, env) })
                is IrExpr.IndexGet -> expr.copy(
                    target = substituteConstants(expr.target, env),
                    index = substituteConstants(expr.index, env)
                )
                is IrExpr.MemberGet -> expr.copy(target = substituteConstants(expr.target, env))
                is IrExpr.Call -> expr.copy(args = expr.args.map { substituteConstants(it, env) })
                is IrExpr.Ternary -> expr.copy(
                    condition = substituteConstants(expr.condition, env),
                    thenExpr = substituteConstants(expr.thenExpr, env),
                    elseExpr = substituteConstants(expr.elseExpr, env)
                )
                else -> expr
            }
        }

        fun isSimpleConst(expr: IrExpr): Boolean =
            expr is IrExpr.ConstString || expr is IrExpr.ConstNumber ||
                expr is IrExpr.ConstBool || expr is IrExpr.ConstNull

        fun optInstructions(list: List<IrInstruction>): List<IrInstruction> {
            val out = mutableListOf<IrInstruction>()
            val constEnv = mutableMapOf<String, IrExpr>()
            var terminated = false

            for (ins in list) {
                if (terminated) {
                    unreachableRemoved++
                    continue
                }
                when (ins) {
                    is IrInstruction.StoreState -> {
                        val value = optExpr(substituteConstants(ins.value, constEnv))
                        val prev = out.lastOrNull()
                        if (prev is IrInstruction.StoreState && prev.name == ins.name) {
                            out[out.lastIndex] = IrInstruction.StoreState(ins.name, value)
                            redundantStoresRemoved++
                        } else {
                            out.add(IrInstruction.StoreState(ins.name, value))
                        }
                        if (isSimpleConst(value)) constEnv[ins.name] = value else constEnv.remove(ins.name)
                    }
                    is IrInstruction.AddState -> {
                        out.add(ins.copy(delta = optExpr(substituteConstants(ins.delta, constEnv))))
                        constEnv.remove(ins.name)
                    }
                    is IrInstruction.SubState -> {
                        out.add(ins.copy(delta = optExpr(substituteConstants(ins.delta, constEnv))))
                        constEnv.remove(ins.name)
                    }
                    is IrInstruction.MulState -> {
                        out.add(ins.copy(factor = optExpr(substituteConstants(ins.factor, constEnv))))
                        constEnv.remove(ins.name)
                    }
                    is IrInstruction.DivState -> {
                        out.add(ins.copy(divisor = optExpr(substituteConstants(ins.divisor, constEnv))))
                        constEnv.remove(ins.name)
                    }
                    is IrInstruction.ModState -> {
                        out.add(ins.copy(divisor = optExpr(substituteConstants(ins.divisor, constEnv))))
                        constEnv.remove(ins.name)
                    }
                    is IrInstruction.ToggleState -> {
                        out.add(ins)
                        constEnv.remove(ins.name)
                    }
                    is IrInstruction.ArrayPush -> {
                        out.add(ins.copy(value = optExpr(substituteConstants(ins.value, constEnv))))
                        constEnv.remove(ins.name)
                    }
                    is IrInstruction.ArrayRemoveAt -> {
                        out.add(ins.copy(index = optExpr(substituteConstants(ins.index, constEnv))))
                        constEnv.remove(ins.name)
                    }
                    is IrInstruction.ArrayClear -> {
                        out.add(ins)
                        constEnv.remove(ins.name)
                    }
                    is IrInstruction.MapSet -> {
                        out.add(
                            ins.copy(
                                key = optExpr(substituteConstants(ins.key, constEnv)),
                                value = optExpr(substituteConstants(ins.value, constEnv))
                            )
                        )
                        constEnv.remove(ins.name)
                    }
                    is IrInstruction.MapRemove -> {
                        out.add(ins.copy(key = optExpr(substituteConstants(ins.key, constEnv))))
                        constEnv.remove(ins.name)
                    }
                    is IrInstruction.Alert -> out.add(ins.copy(message = optExpr(substituteConstants(ins.message, constEnv))))
                    is IrInstruction.Toast -> out.add(ins.copy(message = optExpr(substituteConstants(ins.message, constEnv))))
                    is IrInstruction.Log -> out.add(ins.copy(message = optExpr(substituteConstants(ins.message, constEnv))))
                    is IrInstruction.ResetAllState -> {
                        constEnv.clear()
                        out.add(ins)
                    }
                    is IrInstruction.InvokeFn -> {
                        val optArgs = ins.args.map { optExpr(substituteConstants(it, constEnv)) }
                        constEnv.clear()
                        out.add(ins.copy(args = optArgs))
                    }
                    is IrInstruction.Branch -> {
                        val cond = optExpr(substituteConstants(ins.condition, constEnv))
                        constEnv.clear()
                        val thenOpt = optInstructions(ins.thenBlock)
                        val elseOpt = optInstructions(ins.elseBlock)
                        if (cond is IrExpr.ConstBool) {
                            deadBranchesRemoved++
                            out.addAll(if (cond.value) thenOpt else elseOpt)
                        } else {
                            out.add(IrInstruction.Branch(cond, thenOpt, elseOpt))
                        }
                    }
                    is IrInstruction.Switch -> {
                        val v = optExpr(substituteConstants(ins.value, constEnv))
                        constEnv.clear()
                        val cases = ins.cases.map { c ->
                            IrSwitchCase(optExpr(c.matchValue), optInstructions(c.instructions))
                        }
                        val def = optInstructions(ins.defaultBlock)
                        out.add(IrInstruction.Switch(v, cases, def))
                    }
                    is IrInstruction.ForEach -> {
                        val col = optExpr(substituteConstants(ins.collection, constEnv))
                        constEnv.clear()
                        val body = optInstructions(ins.body)
                        if (col is IrExpr.ListLiteral && col.elements.isEmpty()) {
                            loopsEliminated++
                        } else {
                            out.add(IrInstruction.ForEach(col, ins.itemVar, body))
                        }
                    }
                    is IrInstruction.Repeat -> {
                        val count = optExpr(substituteConstants(ins.count, constEnv))
                        constEnv.clear()
                        val body = optInstructions(ins.body)
                        if (count is IrExpr.ConstNumber && count.value <= 0.0) {
                            loopsEliminated++
                        } else {
                            out.add(IrInstruction.Repeat(count, ins.indexVar, body))
                        }
                    }
                    is IrInstruction.WhileLoop -> {
                        val cond = optExpr(substituteConstants(ins.condition, constEnv))
                        constEnv.clear()
                        val body = optInstructions(ins.body)
                        if (cond is IrExpr.ConstBool && !cond.value) {
                            loopsEliminated++
                        } else {
                            out.add(IrInstruction.WhileLoop(cond, ins.maxIterations, body))
                        }
                    }
                    is IrInstruction.TryCatch -> {
                        constEnv.clear()
                        out.add(
                            IrInstruction.TryCatch(
                                body = optInstructions(ins.body),
                                errorVar = ins.errorVar,
                                onError = optInstructions(ins.onError)
                            )
                        )
                    }
                    is IrInstruction.Break -> {
                        out.add(ins)
                        terminated = true
                    }
                    is IrInstruction.Continue -> {
                        out.add(ins)
                        terminated = true
                    }
                    is IrInstruction.Return -> {
                        out.add(IrInstruction.Return(ins.value?.let { optExpr(substituteConstants(it, constEnv)) }))
                        terminated = true
                    }
                    is IrInstruction.ClipboardCopy -> {
                        out.add(IrInstruction.ClipboardCopy(optExpr(substituteConstants(ins.value, constEnv))))
                    }
                    is IrInstruction.Share -> {
                        out.add(IrInstruction.Share(optExpr(substituteConstants(ins.text, constEnv)), ins.title))
                    }
                    is IrInstruction.HttpRequest -> {
                        val url = optExpr(substituteConstants(ins.url, constEnv))
                        val body = ins.body?.let { optExpr(substituteConstants(it, constEnv)) }
                        constEnv.clear()
                        out.add(
                            ins.copy(
                                url = url,
                                body = body,
                                onSuccess = optInstructions(ins.onSuccess),
                                onError = optInstructions(ins.onError)
                            )
                        )
                    }
                    is IrInstruction.Delay -> {
                        val ms = optExpr(substituteConstants(ins.ms, constEnv))
                        constEnv.clear()
                        out.add(IrInstruction.Delay(ms, optInstructions(ins.actions)))
                    }
                    is IrInstruction.Haptic -> out.add(ins)
                    is IrInstruction.PickMedia -> {
                        constEnv.clear()
                        out.add(ins.copy(onSuccess = optInstructions(ins.onSuccess)))
                    }
                    is IrInstruction.StorageWrite -> {
                        out.add(
                            ins.copy(
                                key = optExpr(substituteConstants(ins.key, constEnv)),
                                value = optExpr(substituteConstants(ins.value, constEnv))
                            )
                        )
                    }
                    is IrInstruction.StorageRead -> {
                        val k = optExpr(substituteConstants(ins.key, constEnv))
                        val def = ins.defaultValue?.let { optExpr(substituteConstants(it, constEnv)) }
                        constEnv.remove(ins.targetVar)
                        out.add(ins.copy(key = k, defaultValue = def))
                    }
                    is IrInstruction.NativeCall -> {
                        val optArgs = ins.args.map { optExpr(substituteConstants(it, constEnv)) }
                        constEnv.clear()
                        out.add(
                            ins.copy(
                                args = optArgs,
                                onSuccess = optInstructions(ins.onSuccess),
                                onError = optInstructions(ins.onError)
                            )
                        )
                    }
                    else -> out.add(ins)
                }
            }
            return out
        }

        fun optWidget(w: IrWidget): IrWidget? {
            val vis = w.visibleIf?.let { optExpr(it) }
            if (vis is IrExpr.ConstBool && !vis.value) {
                deadWidgetsRemoved++
                return null
            }
            val cleanedVis = if (vis is IrExpr.ConstBool && vis.value) {
                constantsFolded++
                null
            } else vis
            return w.copy(
                text = w.text?.let { optExpr(it) },
                value = w.value?.let { optExpr(it) },
                visibleIf = cleanedVis,
                items = w.items.map { optExpr(it) },
                onClick = optInstructions(w.onClick),
                onChange = optInstructions(w.onChange),
                children = w.children.mapNotNull { optWidget(it) }
            )
        }

        val optStart0 = optInstructions(app.onAppStart)
        val optFunctionsAll0 = app.functions.map {
            IrFunction(it.name, optInstructions(it.instructions), it.params, it.returnType, it.isAsync)
        }
        val optScreens0 = app.screens.map { s ->
            IrScreen(
                id = s.id,
                title = s.title,
                scrollable = s.scrollable,
                paddingDp = s.paddingDp,
                widgets = s.widgets.mapNotNull { optWidget(it) },
                onScreenEnter = optInstructions(s.onScreenEnter),
                onScreenExit = optInstructions(s.onScreenExit),
                backgroundColor = s.backgroundColor
            )
        }
        val optSlots = app.stateSlots.map {
            IrStateSlot(it.name, it.type, optExpr(it.initial), it.nullable, it.persist, it.genericArg, it.isComputed)
        }

        // Helper to detect self-recursive or Return-containing instruction lists
        fun containsCallOrReturn(list: List<IrInstruction>, targetFn: String): Boolean = list.any { ins ->
            when (ins) {
                is IrInstruction.Return -> true
                is IrInstruction.InvokeFn -> ins.name == targetFn
                is IrInstruction.Branch -> containsCallOrReturn(ins.thenBlock, targetFn) || containsCallOrReturn(ins.elseBlock, targetFn)
                is IrInstruction.Switch -> ins.cases.any { containsCallOrReturn(it.instructions, targetFn) } || containsCallOrReturn(ins.defaultBlock, targetFn)
                is IrInstruction.ForEach -> containsCallOrReturn(ins.body, targetFn)
                is IrInstruction.Repeat -> containsCallOrReturn(ins.body, targetFn)
                is IrInstruction.WhileLoop -> containsCallOrReturn(ins.body, targetFn)
                is IrInstruction.TryCatch -> containsCallOrReturn(ins.body, targetFn) || containsCallOrReturn(ins.onError, targetFn)
                is IrInstruction.HttpRequest -> containsCallOrReturn(ins.onSuccess, targetFn) || containsCallOrReturn(ins.onError, targetFn)
                is IrInstruction.Delay -> containsCallOrReturn(ins.actions, targetFn)
                is IrInstruction.PickMedia -> containsCallOrReturn(ins.onSuccess, targetFn)
                is IrInstruction.NativeCall -> containsCallOrReturn(ins.onSuccess, targetFn) || containsCallOrReturn(ins.onError, targetFn)
                else -> false
            }
        }

        // Function inlining pass: inline small, non-recursive, parameterless, synchronous InvokeFn helpers (<= 3 instr, no Return)
        val inlineable = optFunctionsAll0.filter { fn ->
            !fn.isAsync &&
                fn.params.isEmpty() &&
                fn.instructions.size in 1..3 &&
                !containsCallOrReturn(fn.instructions, fn.name)
        }.associateBy { it.name }

        fun inlineInstructions(list: List<IrInstruction>): List<IrInstruction> {
            val out = mutableListOf<IrInstruction>()
            for (ins in list) {
                when (ins) {
                    is IrInstruction.InvokeFn -> {
                        val candidate = if (ins.args.isEmpty()) inlineable[ins.name] else null
                        if (candidate != null) {
                            inlinedCalls++
                            out.addAll(candidate.instructions)
                        } else {
                            out.add(ins)
                        }
                    }
                    is IrInstruction.Branch -> out.add(ins.copy(thenBlock = inlineInstructions(ins.thenBlock), elseBlock = inlineInstructions(ins.elseBlock)))
                    is IrInstruction.Switch -> out.add(ins.copy(cases = ins.cases.map { it.copy(instructions = inlineInstructions(it.instructions)) }, defaultBlock = inlineInstructions(ins.defaultBlock)))
                    is IrInstruction.ForEach -> out.add(ins.copy(body = inlineInstructions(ins.body)))
                    is IrInstruction.Repeat -> out.add(ins.copy(body = inlineInstructions(ins.body)))
                    is IrInstruction.WhileLoop -> out.add(ins.copy(body = inlineInstructions(ins.body)))
                    is IrInstruction.TryCatch -> out.add(ins.copy(body = inlineInstructions(ins.body), onError = inlineInstructions(ins.onError)))
                    is IrInstruction.HttpRequest -> out.add(ins.copy(onSuccess = inlineInstructions(ins.onSuccess), onError = inlineInstructions(ins.onError)))
                    is IrInstruction.Delay -> out.add(ins.copy(actions = inlineInstructions(ins.actions)))
                    is IrInstruction.PickMedia -> out.add(ins.copy(onSuccess = inlineInstructions(ins.onSuccess)))
                    is IrInstruction.NativeCall -> out.add(ins.copy(onSuccess = inlineInstructions(ins.onSuccess), onError = inlineInstructions(ins.onError)))
                    else -> out.add(ins)
                }
            }
            return out
        }

        fun inlineWidget(w: IrWidget): IrWidget = w.copy(
            onClick = inlineInstructions(w.onClick),
            onChange = inlineInstructions(w.onChange),
            children = w.children.map { inlineWidget(it) }
        )

        val optStart = inlineInstructions(optStart0)
        val optFunctionsAll = optFunctionsAll0.map { it.copy(instructions = inlineInstructions(it.instructions)) }
        val optScreensAll = optScreens0.map { s ->
            s.copy(
                widgets = s.widgets.map { inlineWidget(it) },
                onScreenEnter = inlineInstructions(s.onScreenEnter),
                onScreenExit = inlineInstructions(s.onScreenExit)
            )
        }

        // Dead function elimination (transitive reachability from onAppStart, state, and screens)
        val reachable = mutableSetOf<String>()
        val fnByName = optFunctionsAll.associateBy { it.name }
        fun collectExprCalls(expr: IrExpr, out: MutableSet<String>) {
            when (expr) {
                is IrExpr.Call -> {
                    if (expr.name in fnByName) out.add(expr.name)
                    expr.args.forEach { collectExprCalls(it, out) }
                }
                is IrExpr.BinOp -> { collectExprCalls(expr.left, out); collectExprCalls(expr.right, out) }
                is IrExpr.UnOp -> collectExprCalls(expr.operand, out)
                is IrExpr.Concat -> expr.parts.forEach { collectExprCalls(it, out) }
                is IrExpr.ListLiteral -> expr.elements.forEach { collectExprCalls(it, out) }
                is IrExpr.MapLiteral -> expr.entries.values.forEach { collectExprCalls(it, out) }
                is IrExpr.IndexGet -> { collectExprCalls(expr.target, out); collectExprCalls(expr.index, out) }
                is IrExpr.MemberGet -> collectExprCalls(expr.target, out)
                is IrExpr.Ternary -> { collectExprCalls(expr.condition, out); collectExprCalls(expr.thenExpr, out); collectExprCalls(expr.elseExpr, out) }
                else -> Unit
            }
        }
        fun collectInstrCalls(list: List<IrInstruction>, out: MutableSet<String>) {
            list.forEach { ins ->
                when (ins) {
                    is IrInstruction.InvokeFn -> {
                        out.add(ins.name)
                        ins.args.forEach { collectExprCalls(it, out) }
                    }
                    is IrInstruction.StoreState -> collectExprCalls(ins.value, out)
                    is IrInstruction.AddState -> collectExprCalls(ins.delta, out)
                    is IrInstruction.SubState -> collectExprCalls(ins.delta, out)
                    is IrInstruction.MulState -> collectExprCalls(ins.factor, out)
                    is IrInstruction.DivState -> collectExprCalls(ins.divisor, out)
                    is IrInstruction.ModState -> collectExprCalls(ins.divisor, out)
                    is IrInstruction.ArrayPush -> collectExprCalls(ins.value, out)
                    is IrInstruction.ArrayRemoveAt -> collectExprCalls(ins.index, out)
                    is IrInstruction.MapSet -> { collectExprCalls(ins.key, out); collectExprCalls(ins.value, out) }
                    is IrInstruction.MapRemove -> collectExprCalls(ins.key, out)
                    is IrInstruction.Alert -> collectExprCalls(ins.message, out)
                    is IrInstruction.Toast -> collectExprCalls(ins.message, out)
                    is IrInstruction.Log -> collectExprCalls(ins.message, out)
                    is IrInstruction.Branch -> { collectExprCalls(ins.condition, out); collectInstrCalls(ins.thenBlock, out); collectInstrCalls(ins.elseBlock, out) }
                    is IrInstruction.Switch -> {
                        collectExprCalls(ins.value, out)
                        ins.cases.forEach { c -> collectExprCalls(c.matchValue, out); collectInstrCalls(c.instructions, out) }
                        collectInstrCalls(ins.defaultBlock, out)
                    }
                    is IrInstruction.ForEach -> { collectExprCalls(ins.collection, out); collectInstrCalls(ins.body, out) }
                    is IrInstruction.Repeat -> { collectExprCalls(ins.count, out); collectInstrCalls(ins.body, out) }
                    is IrInstruction.WhileLoop -> { collectExprCalls(ins.condition, out); collectInstrCalls(ins.body, out) }
                    is IrInstruction.TryCatch -> { collectInstrCalls(ins.body, out); collectInstrCalls(ins.onError, out) }
                    is IrInstruction.Return -> ins.value?.let { collectExprCalls(it, out) }
                    is IrInstruction.ClipboardCopy -> collectExprCalls(ins.value, out)
                    is IrInstruction.Share -> collectExprCalls(ins.text, out)
                    is IrInstruction.HttpRequest -> {
                        collectExprCalls(ins.url, out)
                        ins.body?.let { collectExprCalls(it, out) }
                        collectInstrCalls(ins.onSuccess, out)
                        collectInstrCalls(ins.onError, out)
                    }
                    is IrInstruction.Delay -> { collectExprCalls(ins.ms, out); collectInstrCalls(ins.actions, out) }
                    is IrInstruction.PickMedia -> collectInstrCalls(ins.onSuccess, out)
                    is IrInstruction.StorageWrite -> { collectExprCalls(ins.key, out); collectExprCalls(ins.value, out) }
                    is IrInstruction.StorageRead -> { collectExprCalls(ins.key, out); ins.defaultValue?.let { collectExprCalls(it, out) } }
                    is IrInstruction.NativeCall -> {
                        ins.args.forEach { collectExprCalls(it, out) }
                        collectInstrCalls(ins.onSuccess, out)
                        collectInstrCalls(ins.onError, out)
                    }
                    else -> Unit
                }
            }
        }
        fun collectWidgetCalls(w: IrWidget, out: MutableSet<String>) {
            w.text?.let { collectExprCalls(it, out) }
            w.value?.let { collectExprCalls(it, out) }
            w.visibleIf?.let { collectExprCalls(it, out) }
            w.items.forEach { collectExprCalls(it, out) }
            collectInstrCalls(w.onClick, out)
            collectInstrCalls(w.onChange, out)
            w.children.forEach { collectWidgetCalls(it, out) }
        }
        val queue = ArrayDeque<String>()
        val roots = mutableSetOf<String>()
        optSlots.forEach { collectExprCalls(it.initial, roots) }
        collectInstrCalls(optStart, roots)
        optScreensAll.forEach { s ->
            collectInstrCalls(s.onScreenEnter, roots)
            collectInstrCalls(s.onScreenExit, roots)
            s.widgets.forEach { collectWidgetCalls(it, roots) }
        }
        roots.forEach { if (it in fnByName && reachable.add(it)) queue.add(it) }
        while (queue.isNotEmpty()) {
            val fnName = queue.removeFirst()
            val nested = mutableSetOf<String>()
            fnByName[fnName]?.let { collectInstrCalls(it.instructions, nested) }
            nested.forEach { if (it in fnByName && reachable.add(it)) queue.add(it) }
        }
        val liveFunctions = optFunctionsAll.filter { it.name in reachable }
        deadFunctionsRemoved = optFunctionsAll.size - liveFunctions.size

        // Unreachable screen elimination (BFS from startScreen + bottomNav targets)
        val screenById = optScreensAll.associateBy { it.id }
        val reachableScreens = linkedSetOf<String>()
        val screenQueue = ArrayDeque<String>()
        fun collectNavTargets(list: List<IrInstruction>, out: MutableSet<String>) {
            list.forEach { ins ->
                when (ins) {
                    is IrInstruction.Navigate -> out.add(ins.screenId)
                    is IrInstruction.Branch -> { collectNavTargets(ins.thenBlock, out); collectNavTargets(ins.elseBlock, out) }
                    is IrInstruction.Switch -> { ins.cases.forEach { collectNavTargets(it.instructions, out) }; collectNavTargets(ins.defaultBlock, out) }
                    is IrInstruction.ForEach -> collectNavTargets(ins.body, out)
                    is IrInstruction.Repeat -> collectNavTargets(ins.body, out)
                    is IrInstruction.WhileLoop -> collectNavTargets(ins.body, out)
                    is IrInstruction.TryCatch -> { collectNavTargets(ins.body, out); collectNavTargets(ins.onError, out) }
                    is IrInstruction.HttpRequest -> { collectNavTargets(ins.onSuccess, out); collectNavTargets(ins.onError, out) }
                    is IrInstruction.Delay -> collectNavTargets(ins.actions, out)
                    is IrInstruction.PickMedia -> collectNavTargets(ins.onSuccess, out)
                    is IrInstruction.NativeCall -> { collectNavTargets(ins.onSuccess, out); collectNavTargets(ins.onError, out) }
                    else -> Unit
                }
            }
        }
        fun collectWidgetNavTargets(w: IrWidget, out: MutableSet<String>) {
            collectNavTargets(w.onClick, out)
            collectNavTargets(w.onChange, out)
            w.children.forEach { collectWidgetNavTargets(it, out) }
        }
        val screenSeeds = mutableSetOf(app.startScreen)
        app.bottomNav.forEach { screenSeeds.add(it.screenId) }
        collectNavTargets(optStart, screenSeeds)
        liveFunctions.forEach { collectNavTargets(it.instructions, screenSeeds) }
        screenSeeds.forEach { if (it in screenById && reachableScreens.add(it)) screenQueue.add(it) }
        while (screenQueue.isNotEmpty()) {
            val sid = screenQueue.removeFirst()
            val s = screenById[sid] ?: continue
            val targets = mutableSetOf<String>()
            collectNavTargets(s.onScreenEnter, targets)
            collectNavTargets(s.onScreenExit, targets)
            s.widgets.forEach { collectWidgetNavTargets(it, targets) }
            targets.forEach { if (it in screenById && reachableScreens.add(it)) screenQueue.add(it) }
        }
        val optScreens = if (optScreensAll.size > 1 && reachableScreens.isNotEmpty()) {
            optScreensAll.filter { it.id in reachableScreens }
        } else optScreensAll
        unreachableScreensRemoved = optScreensAll.size - optScreens.size

        fun cseWidget(w: IrWidget): IrWidget {
            val (c1, n1) = applyLocalCse(w.onClick)
            val (c2, n2) = applyLocalCse(w.onChange)
            cseEliminated += n1 + n2
            return w.copy(onClick = c1, onChange = c2, children = w.children.map { cseWidget(it) })
        }
        val (cseStart, startCseCount) = applyLocalCse(optStart)
        cseEliminated += startCseCount
        val cseFunctions = liveFunctions.map { fn ->
            val (body, n) = applyLocalCse(fn.instructions)
            cseEliminated += n
            fn.copy(instructions = body)
        }
        val cseScreens = optScreens.map { s ->
            val (enter, n1) = applyLocalCse(s.onScreenEnter)
            val (exit, n2) = applyLocalCse(s.onScreenExit)
            cseEliminated += n1 + n2
            s.copy(widgets = s.widgets.map { cseWidget(it) }, onScreenEnter = enter, onScreenExit = exit)
        }

        val optBase = app.copy(
            stateSlots = optSlots,
            functions = cseFunctions,
            screens = cseScreens,
            onAppStart = cseStart
        )
        val optCaps = com.kodra.ide.compiler.ir.IrPermissionAnalyzer.deriveCapabilities(optBase)
        val optApp = optBase.copy(
            requiredCapabilities = optCaps,
            requiredPermissions = com.kodra.ide.core.PlatformCapabilityMapper.androidPermissionsFor(optCaps)
        )

        return OptimizedIrResult(
            ir = optApp,
            stats = OptimizationStats(
                constantsFolded = constantsFolded,
                deadBranchesRemoved = deadBranchesRemoved,
                deadWidgetsRemoved = deadWidgetsRemoved,
                concatsMerged = concatsMerged,
                redundantStoresRemoved = redundantStoresRemoved,
                loopsEliminated = loopsEliminated,
                callsFolded = callsFolded,
                unreachableRemoved = unreachableRemoved,
                propagatedLoads = propagatedLoads,
                deadFunctionsRemoved = deadFunctionsRemoved,
                inlinedCalls = inlinedCalls,
                unreachableScreensRemoved = unreachableScreensRemoved,
                cseEliminated = cseEliminated
            )
        )
    }

    /**
     * Pure-expression Common Subexpression Elimination (CSE) within a straight-line instruction list.
     * Reuses a previously computed pure non-trivial expression stored in a state slot when no
     * intervening store invalidates any slot referenced by that expression.
     */
    fun applyLocalCse(instructions: List<IrInstruction>): Pair<List<IrInstruction>, Int> {
        val exprToSlot = linkedMapOf<IrExpr, String>()
        var replaced = 0
        val out = ArrayList<IrInstruction>(instructions.size)

        for (ins in instructions) {
            if (ins is IrInstruction.StoreState) {
                val rhs = ins.value
                val existingSlot = if (isCseCandidate(rhs)) exprToSlot[rhs] else null
                if (existingSlot != null && existingSlot != ins.name) {
                    replaced++
                    out.add(ins.copy(value = IrExpr.LoadState(existingSlot, rhs.type)))
                } else {
                    out.add(ins)
                }
                // Invalidate any cached entries referencing the mutated slot (or stored in it).
                exprToSlot.entries.removeIf { (expr, slot) ->
                    slot == ins.name || referencesSlot(expr, ins.name)
                }
                if (existingSlot == null && isCseCandidate(rhs) && !referencesSlot(rhs, ins.name)) {
                    exprToSlot[rhs] = ins.name
                }
            } else {
                // Conservative barrier on control-flow or external calls.
                exprToSlot.clear()
                out.add(ins)
            }
        }
        return out to replaced
    }

    private fun isCseCandidate(expr: IrExpr): Boolean = when (expr) {
        is IrExpr.BinOp -> isPureExpr(expr.left) && isPureExpr(expr.right)
        is IrExpr.UnOp -> isPureExpr(expr.operand)
        else -> false
    }

    private fun isPureExpr(expr: IrExpr): Boolean = when (expr) {
        is IrExpr.ConstString, is IrExpr.ConstNumber, is IrExpr.ConstBool, is IrExpr.ConstNull, is IrExpr.LoadState -> true
        is IrExpr.BinOp -> isPureExpr(expr.left) && isPureExpr(expr.right)
        is IrExpr.UnOp -> isPureExpr(expr.operand)
        else -> false
    }

    private fun referencesSlot(expr: IrExpr, slot: String): Boolean = when (expr) {
        is IrExpr.LoadState -> expr.name == slot
        is IrExpr.BinOp -> referencesSlot(expr.left, slot) || referencesSlot(expr.right, slot)
        is IrExpr.UnOp -> referencesSlot(expr.operand, slot)
        else -> false
    }

    private fun foldPureBuiltin(name: String, args: List<IrExpr>): IrExpr? {
        return when (name) {
            "abs" -> (args.singleOrNull() as? IrExpr.ConstNumber)?.let {
                IrExpr.ConstNumber(abs(it.value), it.isInt)
            }
            "round" -> (args.singleOrNull() as? IrExpr.ConstNumber)?.let {
                if (it.value.isFinite()) IrExpr.ConstNumber(it.value.roundToInt().toDouble(), true) else null
            }
            "floor" -> (args.singleOrNull() as? IrExpr.ConstNumber)?.let {
                if (it.value.isFinite()) IrExpr.ConstNumber(floor(it.value), false) else null
            }
            "ceil" -> (args.singleOrNull() as? IrExpr.ConstNumber)?.let {
                if (it.value.isFinite()) IrExpr.ConstNumber(ceil(it.value), false) else null
            }
            "sqrt" -> (args.singleOrNull() as? IrExpr.ConstNumber)?.let {
                if (it.value >= 0.0) IrExpr.ConstNumber(sqrt(it.value), false) else null
            }
            "min" -> {
                val a = args.getOrNull(0) as? IrExpr.ConstNumber ?: return null
                val b = args.getOrNull(1) as? IrExpr.ConstNumber ?: return null
                IrExpr.ConstNumber(min(a.value, b.value), a.isInt && b.isInt)
            }
            "max" -> {
                val a = args.getOrNull(0) as? IrExpr.ConstNumber ?: return null
                val b = args.getOrNull(1) as? IrExpr.ConstNumber ?: return null
                IrExpr.ConstNumber(max(a.value, b.value), a.isInt && b.isInt)
            }
            "pow" -> {
                val a = args.getOrNull(0) as? IrExpr.ConstNumber ?: return null
                val b = args.getOrNull(1) as? IrExpr.ConstNumber ?: return null
                val res = a.value.pow(b.value)
                if (res.isFinite()) IrExpr.ConstNumber(res, false) else null
            }
            "clamp" -> {
                val v = args.getOrNull(0) as? IrExpr.ConstNumber ?: return null
                val lo = args.getOrNull(1) as? IrExpr.ConstNumber ?: return null
                val hi = args.getOrNull(2) as? IrExpr.ConstNumber ?: return null
                val res = v.value.coerceIn(min(lo.value, hi.value), max(lo.value, hi.value))
                IrExpr.ConstNumber(res, v.isInt && lo.isInt && hi.isInt)
            }
            "upper" -> (args.singleOrNull() as? IrExpr.ConstString)?.let { IrExpr.ConstString(it.value.uppercase()) }
            "lower" -> (args.singleOrNull() as? IrExpr.ConstString)?.let { IrExpr.ConstString(it.value.lowercase()) }
            "trim" -> (args.singleOrNull() as? IrExpr.ConstString)?.let { IrExpr.ConstString(it.value.trim()) }
            "len" -> when (val a = args.singleOrNull()) {
                is IrExpr.ConstString -> IrExpr.ConstNumber(a.value.length.toDouble(), true)
                is IrExpr.ListLiteral -> IrExpr.ConstNumber(a.elements.size.toDouble(), true)
                is IrExpr.MapLiteral -> IrExpr.ConstNumber(a.entries.size.toDouble(), true)
                else -> null
            }
            "isEmpty" -> when (val a = args.singleOrNull()) {
                is IrExpr.ConstString -> IrExpr.ConstBool(a.value.isEmpty())
                is IrExpr.ListLiteral -> IrExpr.ConstBool(a.elements.isEmpty())
                is IrExpr.MapLiteral -> IrExpr.ConstBool(a.entries.isEmpty())
                else -> null
            }
            "contains" -> {
                val a = args.getOrNull(0) as? IrExpr.ConstString ?: return null
                val b = args.getOrNull(1) as? IrExpr.ConstString ?: return null
                IrExpr.ConstBool(a.value.contains(b.value))
            }
            "startsWith" -> {
                val a = args.getOrNull(0) as? IrExpr.ConstString ?: return null
                val b = args.getOrNull(1) as? IrExpr.ConstString ?: return null
                IrExpr.ConstBool(a.value.startsWith(b.value))
            }
            "endsWith" -> {
                val a = args.getOrNull(0) as? IrExpr.ConstString ?: return null
                val b = args.getOrNull(1) as? IrExpr.ConstString ?: return null
                IrExpr.ConstBool(a.value.endsWith(b.value))
            }
            "replace" -> {
                val a = args.getOrNull(0) as? IrExpr.ConstString ?: return null
                val old = args.getOrNull(1) as? IrExpr.ConstString ?: return null
                val new = args.getOrNull(2) as? IrExpr.ConstString ?: return null
                IrExpr.ConstString(a.value.replace(old.value, new.value))
            }
            "reverse" -> (args.singleOrNull() as? IrExpr.ListLiteral)?.let {
                IrExpr.ListLiteral(it.elements.reversed())
            }
            "distinct" -> (args.singleOrNull() as? IrExpr.ListLiteral)?.let { list ->
                if (list.elements.all { it is IrExpr.ConstString || it is IrExpr.ConstNumber || it is IrExpr.ConstBool || it is IrExpr.ConstNull }) {
                    IrExpr.ListLiteral(list.elements.distinct())
                } else null
            }
            "slice" -> {
                val list = args.getOrNull(0) as? IrExpr.ListLiteral ?: return null
                val from = (args.getOrNull(1) as? IrExpr.ConstNumber)?.value?.toInt() ?: return null
                val to = (args.getOrNull(2) as? IrExpr.ConstNumber)?.value?.toInt() ?: return null
                val lo = from.coerceIn(0, list.elements.size)
                val hi = to.coerceIn(lo, list.elements.size)
                IrExpr.ListLiteral(list.elements.subList(lo, hi))
            }
            else -> null
        }
    }
}
