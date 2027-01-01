package com.kodra.ide.compiler.optimizer

import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.compiler.ir.IrExpr
import com.kodra.ide.compiler.ir.IrFunction
import com.kodra.ide.compiler.ir.IrInstruction
import com.kodra.ide.compiler.ir.IrScreen
import com.kodra.ide.compiler.ir.IrStateSlot
import com.kodra.ide.compiler.ir.IrWidget

data class OptimizationStats(
    val constantsFolded: Int,
    val deadBranchesRemoved: Int,
    val deadWidgetsRemoved: Int,
    val concatsMerged: Int,
    val redundantStoresRemoved: Int
) {
    val totalOptimizations: Int
        get() = constantsFolded + deadBranchesRemoved + deadWidgetsRemoved + concatsMerged + redundantStoresRemoved

    fun summary(): String =
        "folded=$constantsFolded constants, merged=$concatsMerged strings, eliminated=$deadBranchesRemoved branches / $deadWidgetsRemoved widgets / $redundantStoresRemoved stores"
}

data class OptimizedIrResult(
    val ir: IrApp,
    val stats: OptimizationStats
)

/**
 * Multi-pass behavior-preserving IR optimizer.
 */
object IrOptimizer {

    fun optimize(app: IrApp): OptimizedIrResult {
        var constantsFolded = 0
        var deadBranchesRemoved = 0
        var deadWidgetsRemoved = 0
        var concatsMerged = 0
        var redundantStoresRemoved = 0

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
                    // Algebraic identities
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
            else -> expr
        }

        fun optInstructions(list: List<IrInstruction>): List<IrInstruction> {
            val out = mutableListOf<IrInstruction>()
            list.forEach { ins ->
                when (ins) {
                    is IrInstruction.StoreState -> {
                        val value = optExpr(ins.value)
                        val prev = out.lastOrNull()
                        if (prev is IrInstruction.StoreState && prev.name == ins.name) {
                            out[out.lastIndex] = IrInstruction.StoreState(ins.name, value)
                            redundantStoresRemoved++
                        } else {
                            out.add(IrInstruction.StoreState(ins.name, value))
                        }
                    }
                    is IrInstruction.AddState -> out.add(ins.copy(delta = optExpr(ins.delta)))
                    is IrInstruction.SubState -> out.add(ins.copy(delta = optExpr(ins.delta)))
                    is IrInstruction.Alert -> out.add(ins.copy(message = optExpr(ins.message)))
                    is IrInstruction.Branch -> {
                        val cond = optExpr(ins.condition)
                        val thenOpt = optInstructions(ins.thenBlock)
                        val elseOpt = optInstructions(ins.elseBlock)
                        if (cond is IrExpr.ConstBool) {
                            deadBranchesRemoved++
                            out.addAll(if (cond.value) thenOpt else elseOpt)
                        } else {
                            out.add(IrInstruction.Branch(cond, thenOpt, elseOpt))
                        }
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
                children = w.children.mapNotNull { optWidget(it) }
            )
        }

        val optApp = app.copy(
            stateSlots = app.stateSlots.map { IrStateSlot(it.name, it.type, optExpr(it.initial)) },
            functions = app.functions.map { IrFunction(it.name, optInstructions(it.instructions)) },
            screens = app.screens.map { s ->
                IrScreen(s.id, s.title, s.scrollable, s.paddingDp, s.widgets.mapNotNull { optWidget(it) })
            }
        )

        return OptimizedIrResult(
            ir = optApp,
            stats = OptimizationStats(
                constantsFolded = constantsFolded,
                deadBranchesRemoved = deadBranchesRemoved,
                deadWidgetsRemoved = deadWidgetsRemoved,
                concatsMerged = concatsMerged,
                redundantStoresRemoved = redundantStoresRemoved
            )
        )
    }
}
