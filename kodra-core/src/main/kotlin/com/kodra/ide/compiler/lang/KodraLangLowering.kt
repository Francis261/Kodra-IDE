package com.kodra.ide.compiler.lang

import com.kodra.ide.compiler.ast.KodraAction
import com.kodra.ide.compiler.ast.KodraComponent
import com.kodra.ide.compiler.ast.KodraEnumDecl
import com.kodra.ide.compiler.ast.KodraExpr
import com.kodra.ide.compiler.ast.KodraFunctionDecl
import com.kodra.ide.compiler.ast.KodraModelDecl
import com.kodra.ide.compiler.ast.KodraModelField
import com.kodra.ide.compiler.ast.KodraParam
import com.kodra.ide.compiler.ast.KodraScreen
import com.kodra.ide.compiler.ast.KodraStateDecl
import com.kodra.ide.compiler.ast.KodraSwitchCase
import com.kodra.ide.compiler.ast.KodraType
import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag

data class LoweredLangResult(
    val models: List<KodraModelDecl>,
    val enums: List<KodraEnumDecl>,
    val state: List<KodraStateDecl>,
    val functions: List<KodraFunctionDecl>,
    val screens: List<KodraScreen>,
    val unsupportedConstructs: List<String>
)

/**
 * Lowers supported text-based `.kod` AST declarations into the shared platform-neutral
 * Kodra AST nodes so real `.kod` files compile through SemanticAnalyzer -> IR -> Optimizer -> Codegen.
 *
 * Reports KDR1093 honestly whenever a `.kod` file uses constructs that require richer IR support
 * (e.g. class inheritance dispatch, interface vtables, or async/await coroutine lowering).
 */
object KodraLangLowering {

    private val WIDGET_MAP = mapOf(
        "column" to "column",
        "row" to "row",
        "card" to "card",
        "text" to "text",
        "heading" to "heading",
        "button" to "button",
        "input" to "input",
        "toggle" to "toggle",
        "badge" to "badge",
        "spacer" to "spacer",
        "divider" to "divider",
        "progress" to "progress",
        "list" to "list",
        "grid" to "grid",
        "chip" to "chip",
        "snackbar" to "snackbar",
        "bottomsheet" to "bottomSheet",
        "image" to "image",
        "icon" to "icon",
        "slider" to "slider",
        "checkbox" to "checkbox",
        "radio" to "radio",
        "dropdown" to "dropdown",
        "tabs" to "tabs"
    )

    fun lower(
        langFiles: List<KodraLangFile>,
        diagnostics: DiagnosticBag,
        targetPlatform: String = "android"
    ): LoweredLangResult {
        val models = mutableListOf<KodraModelDecl>()
        val enums = mutableListOf<KodraEnumDecl>()
        val state = mutableListOf<KodraStateDecl>()
        val functions = mutableListOf<KodraFunctionDecl>()
        val screens = mutableListOf<KodraScreen>()
        val unsupported = mutableListOf<String>()

        fun visitDecl(decl: KodraDecl, file: String) {
            when (decl) {
                is KodraDecl.StructDecl -> {
                    models.add(
                        KodraModelDecl(
                            name = decl.name,
                            fields = decl.fields.map { f ->
                                KodraModelField(
                                    name = f.name,
                                    type = resolveKodraType(f.type),
                                    nullable = isNullable(f.type),
                                    span = f.span
                                )
                            },
                            span = decl.span
                        )
                    )
                    if (decl.methods.isNotEmpty() || decl.implementsTypes.isNotEmpty()) {
                        unsupported.add("${file}: struct '${decl.name}' methods/implements")
                    }
                }
                is KodraDecl.ClassDecl -> {
                    models.add(
                        KodraModelDecl(
                            name = decl.name,
                            fields = decl.fields.map { f ->
                                KodraModelField(
                                    name = f.name,
                                    type = resolveKodraType(f.type),
                                    nullable = isNullable(f.type),
                                    span = f.span
                                )
                            },
                            span = decl.span
                        )
                    )
                    if (decl.extendsType != null || decl.implementsTypes.isNotEmpty() || decl.methods.isNotEmpty()) {
                        unsupported.add("${file}: class '${decl.name}' inheritance/methods")
                    }
                }
                is KodraDecl.EnumDecl -> {
                    enums.add(KodraEnumDecl(decl.name, decl.entries.map { it.name }, decl.span))
                }
                is KodraDecl.StateDecl -> {
                    val rawType = decl.type?.displayName()
                    val initExpr = decl.initializer?.let { lowerExpr(it) } ?: defaultExprFor(resolveKodraType(decl.type), decl.span)
                    state.add(
                        KodraStateDecl(
                            name = decl.name,
                            type = resolveKodraType(decl.type, initExpr),
                            initialValue = initExpr,
                            span = decl.span,
                            nullable = isNullable(decl.type),
                            genericArg = extractGenericArg(decl.type),
                            rawType = rawType
                        )
                    )
                }
                is KodraDecl.VarDecl -> {
                    val rawType = decl.type?.displayName()
                    val initExpr = decl.initializer?.let { lowerExpr(it) } ?: defaultExprFor(resolveKodraType(decl.type), decl.span)
                    state.add(
                        KodraStateDecl(
                            name = decl.name,
                            type = resolveKodraType(decl.type, initExpr),
                            initialValue = initExpr,
                            span = decl.span,
                            nullable = isNullable(decl.type),
                            genericArg = extractGenericArg(decl.type),
                            rawType = rawType
                        )
                    )
                }
                is KodraDecl.FnDecl -> {
                    if (decl.isAsync) {
                        unsupported.add("${file}: async fn '${decl.name}'")
                    }
                    val actions = when {
                        decl.body != null -> decl.body.statements.mapNotNull { lowerStmt(it) }
                        decl.exprBody != null -> listOf(KodraAction.Return(lowerExpr(decl.exprBody), decl.exprBody.span))
                        else -> emptyList()
                    }
                    functions.add(
                        KodraFunctionDecl(
                            name = decl.name,
                            params = decl.params.map { p ->
                                KodraParam(
                                    name = p.name,
                                    type = resolveKodraType(p.type),
                                    span = p.span,
                                    nullable = isNullable(p.type),
                                    genericArg = extractGenericArg(p.type)
                                )
                            },
                            returnType = resolveKodraType(decl.returnType),
                            actions = actions,
                            span = decl.span
                        )
                    )
                }
                is KodraDecl.ScreenDecl -> {
                    val components = decl.body.statements.mapNotNull { stmt ->
                        if (stmt is KodraStmt.ExprStmt) lowerComponentExpr(stmt.expr) else null
                    }
                    screens.add(
                        KodraScreen(
                            id = decl.name.lowercase(),
                            title = decl.name,
                            components = components,
                            span = decl.span
                        )
                    )
                }
                is KodraDecl.PlatformBlockDecl -> {
                    val blockTarget = decl.platformName.lowercase()
                    if (blockTarget == targetPlatform.lowercase() || blockTarget == "shared" || blockTarget == "common") {
                        decl.declarations.forEach { visitDecl(it, file) }
                    }
                }
                is KodraDecl.InterfaceDecl -> {
                    unsupported.add("${file}: interface '${decl.name}' runtime dispatch")
                }
                is KodraDecl.TypeAliasDecl -> Unit
                is KodraDecl.ComponentDecl -> {
                    unsupported.add("${file}: reusable component '${decl.name}' expansion")
                }
            }
        }

        langFiles.forEach { lf ->
            lf.declarations.forEach { visitDecl(it, lf.file) }
        }

        if (unsupported.isNotEmpty()) {
            diagnostics.warning(
                code = "KDR1093",
                stage = CompilerStage.PARSER,
                message = "Some '.kod' constructs were type-checked but await richer IR lowering: ${unsupported.take(4).joinToString()}${if (unsupported.size > 4) " (+${unsupported.size - 4} more)" else ""}.",
                span = langFiles.first().span
            )
        }

        return LoweredLangResult(models, enums, state, functions, screens, unsupported)
    }

    private fun lowerComponentExpr(expr: KodraLangExpr): KodraComponent? {
        if (expr !is KodraLangExpr.Call) return null
        val rawName = when (val c = expr.callee) {
            is KodraLangExpr.Ident -> c.name
            else -> return null
        }
        val mappedType = WIDGET_MAP[rawName.lowercase()] ?: return null

        val trailingLambda = expr.args.lastOrNull() as? KodraLangExpr.Lambda
        val valueArgs = if (trailingLambda != null) expr.args.dropLast(1) else expr.args

        val children = mutableListOf<KodraComponent>()
        var action: KodraAction? = null
        if (trailingLambda?.body != null) {
            if (mappedType == "button" || mappedType == "chip") {
                val acts = trailingLambda.body.statements.mapNotNull { lowerStmt(it) }
                action = if (acts.size == 1) acts.first() else KodraAction.Sequence(acts, trailingLambda.span)
            } else {
                trailingLambda.body.statements.forEach { stmt ->
                    if (stmt is KodraStmt.ExprStmt) {
                        lowerComponentExpr(stmt.expr)?.let { children.add(it) }
                    }
                }
            }
        }

        val firstExpr = valueArgs.firstOrNull()?.let { lowerExpr(it) }
        return KodraComponent(
            type = mappedType,
            text = if (mappedType in setOf("button", "input", "toggle", "chip", "snackbar", "bottomSheet")) firstExpr else null,
            value = if (mappedType in setOf("text", "heading", "badge", "progress", "image")) firstExpr else null,
            action = action,
            children = children,
            span = expr.span
        )
    }

    private fun lowerStmt(stmt: KodraStmt): KodraAction? = when (stmt) {
        is KodraStmt.Block -> KodraAction.Sequence(stmt.statements.mapNotNull { lowerStmt(it) }, stmt.span)
        is KodraStmt.ExprStmt -> lowerExprAsAction(stmt.expr)
        is KodraStmt.ReturnStmt -> KodraAction.Return(stmt.value?.let { lowerExpr(it) }, stmt.span)
        is KodraStmt.BreakStmt -> KodraAction.Break(stmt.span)
        is KodraStmt.ContinueStmt -> KodraAction.Continue(stmt.span)
        is KodraStmt.IfStmt -> KodraAction.Conditional(
            condition = lowerExpr(stmt.condition),
            thenActions = lowerStmtToList(stmt.thenBranch),
            elseActions = stmt.elseBranch?.let { lowerStmtToList(it) } ?: emptyList(),
            span = stmt.span
        )
        is KodraStmt.WhileStmt -> KodraAction.WhileLoop(
            condition = lowerExpr(stmt.condition),
            body = lowerStmtToList(stmt.body),
            span = stmt.span
        )
        is KodraStmt.ForInStmt -> KodraAction.ForEach(
            collection = lowerExpr(stmt.iterable),
            itemVar = stmt.variable,
            body = lowerStmtToList(stmt.body),
            span = stmt.span
        )
        is KodraStmt.TryCatchStmt -> KodraAction.TryCatch(
            body = stmt.tryBlock.statements.mapNotNull { lowerStmt(it) },
            errorVar = stmt.catchParam ?: "error",
            onError = stmt.catchBlock?.statements?.mapNotNull { lowerStmt(it) } ?: emptyList(),
            span = stmt.span
        )
        is KodraStmt.VarStmt -> stmt.decl.initializer?.let {
            KodraAction.SetState(stmt.decl.name, lowerExpr(it), stmt.span)
        }
        is KodraStmt.ThrowStmt -> KodraAction.Log("error", lowerExpr(stmt.value), stmt.span)
    }

    private fun lowerStmtToList(stmt: KodraStmt): List<KodraAction> = when (stmt) {
        is KodraStmt.Block -> stmt.statements.mapNotNull { lowerStmt(it) }
        else -> listOfNotNull(lowerStmt(stmt))
    }

    private fun lowerExprAsAction(expr: KodraLangExpr): KodraAction? = when (expr) {
        is KodraLangExpr.Assign -> {
            val targetName = (expr.target as? KodraLangExpr.Ident)?.name ?: return null
            val v = lowerExpr(expr.value)
            when (expr.op) {
                "+=" -> KodraAction.Increment(targetName, v, expr.span)
                "-=" -> KodraAction.Decrement(targetName, v, expr.span)
                "*=" -> KodraAction.Multiply(targetName, v, expr.span)
                "/=" -> KodraAction.Divide(targetName, v, expr.span)
                "%=" -> KodraAction.Modulo(targetName, v, expr.span)
                else -> KodraAction.SetState(targetName, v, expr.span)
            }
        }
        is KodraLangExpr.Call -> {
            val name = (expr.callee as? KodraLangExpr.Ident)?.name ?: return null
            val args = expr.args.map { lowerExpr(it) }
            when (name) {
                "toast" -> KodraAction.Toast(args.firstOrNull() ?: KodraExpr.StringLit("", expr.span), expr.span)
                "alert", "showAlert" -> KodraAction.ShowAlert(
                    title = (args.getOrNull(0) as? KodraExpr.StringLit)?.value ?: "Alert",
                    message = args.getOrNull(1) ?: args.getOrNull(0) ?: KodraExpr.StringLit("", expr.span),
                    span = expr.span
                )
                "navigate" -> {
                    val dest = (args.firstOrNull() as? KodraExpr.StringLit)?.value ?: (expr.args.firstOrNull() as? KodraLangExpr.Ident)?.name ?: "home"
                    KodraAction.Navigate(dest.lowercase(), expr.span)
                }
                "back" -> KodraAction.Back(expr.span)
                "log", "print" -> KodraAction.Log("info", args.firstOrNull() ?: KodraExpr.StringLit("", expr.span), expr.span)
                "haptic" -> KodraAction.Haptic((args.firstOrNull() as? KodraExpr.StringLit)?.value ?: "light", expr.span)
                "clipboardCopy" -> KodraAction.ClipboardCopy(args.firstOrNull() ?: KodraExpr.StringLit("", expr.span), expr.span)
                "share" -> KodraAction.Share(args.firstOrNull() ?: KodraExpr.StringLit("", expr.span), span = expr.span)
                "nativeCall" -> KodraAction.NativeCall(
                    extension = (args.getOrNull(0) as? KodraExpr.StringLit)?.value?.trim().orEmpty(),
                    method = (args.getOrNull(1) as? KodraExpr.StringLit)?.value?.trim().orEmpty(),
                    args = if (args.size > 2) args.drop(2) else emptyList(),
                    span = expr.span
                )
                else -> KodraAction.CallFunction(name, args, expr.span)
            }
        }
        is KodraLangExpr.MatchExpr -> {
            val subj = lowerExpr(expr.subject)
            val cases = mutableListOf<KodraSwitchCase>()
            val defaultActs = mutableListOf<KodraAction>()
            expr.arms.forEach { arm ->
                val act = lowerExprAsAction(arm.body) ?: KodraAction.Return(lowerExpr(arm.body), arm.body.span)
                if (arm.pattern == null) defaultActs.add(act)
                else cases.add(KodraSwitchCase(lowerExpr(arm.pattern), listOf(act), arm.span))
            }
            KodraAction.Switch(subj, cases, defaultActs, expr.span)
        }
        else -> null
    }

    fun lowerExpr(expr: KodraLangExpr): KodraExpr = when (expr) {
        is KodraLangExpr.IntLit -> KodraExpr.NumberLit(expr.value.toDouble(), isInt = true, span = expr.span)
        is KodraLangExpr.FloatLit -> KodraExpr.NumberLit(expr.value, isInt = false, span = expr.span)
        is KodraLangExpr.CharLit -> KodraExpr.StringLit(expr.value.toString(), expr.span)
        is KodraLangExpr.StringLit -> KodraExpr.StringLit(expr.value, expr.span)
        is KodraLangExpr.StringInterp -> {
            val parts = expr.parts.map { p ->
                when (p) {
                    is KodraStringPart.Text -> KodraExpr.StringLit(p.value, expr.span)
                    is KodraStringPart.Expr -> lowerExpr(p.expr)
                }
            }
            KodraExpr.Template(raw = "", parts = parts, span = expr.span)
        }
        is KodraLangExpr.BoolLit -> KodraExpr.BoolLit(expr.value, expr.span)
        is KodraLangExpr.NullLit -> KodraExpr.NullLit(expr.span)
        is KodraLangExpr.Ident -> KodraExpr.StateRef(expr.name, expr.span)
        is KodraLangExpr.ThisExpr -> KodraExpr.StateRef("this", expr.span)
        is KodraLangExpr.SuperExpr -> KodraExpr.StateRef("super", expr.span)
        is KodraLangExpr.Binary -> KodraExpr.Binary(expr.op, lowerExpr(expr.left), lowerExpr(expr.right), expr.span)
        is KodraLangExpr.Unary -> KodraExpr.Unary(expr.op, lowerExpr(expr.operand), expr.span)
        is KodraLangExpr.Await -> lowerExpr(expr.expr)
        is KodraLangExpr.Member -> KodraExpr.MemberAccess(lowerExpr(expr.target), expr.name, expr.span)
        is KodraLangExpr.Index -> KodraExpr.IndexAccess(lowerExpr(expr.target), lowerExpr(expr.index), expr.span)
        is KodraLangExpr.NonNull -> lowerExpr(expr.target)
        is KodraLangExpr.Call -> {
            val name = (expr.callee as? KodraLangExpr.Ident)?.name ?: "call"
            KodraExpr.Call(name, expr.args.map { lowerExpr(it) }, expr.span)
        }
        is KodraLangExpr.ArrayLit -> KodraExpr.ArrayLit(expr.elements.map { lowerExpr(it) }, expr.span)
        is KodraLangExpr.ObjectLit -> KodraExpr.ObjectLit(expr.entries.associate { it.key to lowerExpr(it.value) }, expr.span)
        is KodraLangExpr.IfExpr -> KodraExpr.Ternary(
            lowerExpr(expr.condition),
            lowerExpr(expr.thenBranch),
            expr.elseBranch?.let { lowerExpr(it) } ?: KodraExpr.NullLit(expr.span),
            expr.span
        )
        is KodraLangExpr.Range -> KodraExpr.Call(
            if (expr.exclusive) "rangeUntil" else "range",
            listOf(lowerExpr(expr.start), lowerExpr(expr.end)),
            expr.span
        )
        is KodraLangExpr.MatchExpr -> {
            // Lower chained if/else ternary for expression-position match
            val subj = lowerExpr(expr.subject)
            val fallback = expr.arms.firstOrNull { it.pattern == null }?.let { lowerExpr(it.body) } ?: KodraExpr.NullLit(expr.span)
            expr.arms.filter { it.pattern != null }.foldRight(fallback) { arm, acc ->
                KodraExpr.Ternary(
                    KodraExpr.Binary("==", subj, lowerExpr(arm.pattern!!), arm.span),
                    lowerExpr(arm.body),
                    acc,
                    arm.span
                )
            }
        }
        is KodraLangExpr.Lambda,
        is KodraLangExpr.Assign,
        is KodraLangExpr.ErrorExpr -> KodraExpr.NullLit(expr.span)
    }

    private fun resolveKodraType(ref: KodraTypeRef?, fallbackExpr: KodraExpr? = null): KodraType {
        if (ref is KodraTypeRef.Named) {
            val spec = KodraType.fromSpec(ref.name)
            if (spec != KodraType.UNKNOWN) return spec
            return KodraType.UNKNOWN
        }
        if (ref is KodraTypeRef.FunctionType) return KodraType.FUNCTION
        return when (fallbackExpr) {
            is KodraExpr.NumberLit -> if (fallbackExpr.isInt) KodraType.INT else KodraType.NUMBER
            is KodraExpr.StringLit, is KodraExpr.Template -> KodraType.STRING
            is KodraExpr.BoolLit -> KodraType.BOOLEAN
            is KodraExpr.ArrayLit -> KodraType.ARRAY
            is KodraExpr.ObjectLit -> KodraType.OBJECT
            else -> KodraType.ANY
        }
    }

    private fun isNullable(ref: KodraTypeRef?): Boolean = when (ref) {
        is KodraTypeRef.Named -> ref.nullable
        is KodraTypeRef.FunctionType -> ref.nullable
        null -> false
    }

    private fun extractGenericArg(ref: KodraTypeRef?): String? =
        if (ref is KodraTypeRef.Named) ref.typeArgs.firstOrNull()?.displayName() else null

    private fun defaultExprFor(type: KodraType, span: com.kodra.ide.compiler.diagnostics.SourceSpan): KodraExpr = when (type) {
        KodraType.INT, KodraType.LONG, KodraType.FLOAT, KodraType.NUMBER -> KodraExpr.NumberLit(0.0, isInt = type == KodraType.INT, span = span)
        KodraType.BOOLEAN -> KodraExpr.BoolLit(false, span)
        KodraType.STRING -> KodraExpr.StringLit("", span)
        KodraType.ARRAY -> KodraExpr.ArrayLit(emptyList(), span)
        KodraType.OBJECT -> KodraExpr.ObjectLit(emptyMap(), span)
        else -> KodraExpr.NullLit(span)
    }
}
