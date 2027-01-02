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
    val navItems: List<com.kodra.ide.compiler.ast.KodraNavItem>,
    val appName: String?,
    val startScreen: String?,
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
        "tabs" to "tabs",
        "box" to "card",
        "modal" to "bottomSheet",
        "fab" to "button",
        "canvas" to "canvas"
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
        val navItems = mutableListOf<com.kodra.ide.compiler.ast.KodraNavItem>()
        var declaredAppName: String? = null
        var declaredStartScreen: String? = null
        val unsupported = mutableListOf<String>()
        val componentDecls = linkedMapOf<String, KodraDecl.ComponentDecl>()

        fun collectComponents(decl: KodraDecl) {
            when (decl) {
                is KodraDecl.ComponentDecl -> componentDecls[decl.name.lowercase()] = decl
                is KodraDecl.PlatformBlockDecl -> {
                    val blockTarget = decl.platformName.lowercase()
                    if (blockTarget == targetPlatform.lowercase() || blockTarget == "shared" || blockTarget == "common") {
                        decl.declarations.forEach { collectComponents(it) }
                    }
                }
                else -> Unit
            }
        }
        langFiles.forEach { lf -> lf.declarations.forEach { collectComponents(it) } }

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
                            returnType = if (decl.returnType == null) KodraType.VOID else resolveKodraType(decl.returnType),
                            actions = actions,
                            span = decl.span,
                            isAsync = decl.isAsync
                        )
                    )
                }
                is KodraDecl.ComputedDecl -> {
                    val expr = lowerExpr(decl.expression)
                    state.add(
                        KodraStateDecl(
                            name = decl.name,
                            type = resolveKodraType(decl.type, expr),
                            initialValue = expr,
                            span = decl.span,
                            nullable = isNullable(decl.type),
                            genericArg = extractGenericArg(decl.type),
                            rawType = decl.type?.displayName(),
                            isComputed = true
                        )
                    )
                }
                is KodraDecl.AppDecl -> {
                    if (declaredAppName == null) declaredAppName = decl.name
                    if (declaredStartScreen == null && decl.startScreen != null) {
                        declaredStartScreen = decl.startScreen.lowercase()
                    }
                    decl.navRoutes.forEach { route ->
                        navItems.add(
                            com.kodra.ide.compiler.ast.KodraNavItem(
                                label = route.label ?: route.screenName.replaceFirstChar { it.uppercase() },
                                screenId = route.screenName.lowercase(),
                                icon = route.icon ?: "home",
                                span = route.span
                            )
                        )
                    }
                }
                is KodraDecl.ScreenDecl -> {
                    val components = mutableListOf<KodraComponent>()
                    decl.body.statements.forEach { stmt ->
                        when (stmt) {
                            is KodraStmt.VarStmt -> {
                                val v = stmt.decl
                                if (state.none { it.name == v.name }) {
                                    val initExpr = v.initializer?.let { lowerExpr(it) } ?: defaultExprFor(resolveKodraType(v.type), v.span)
                                    state.add(
                                        KodraStateDecl(
                                            name = v.name,
                                            type = resolveKodraType(v.type, initExpr),
                                            initialValue = initExpr,
                                            span = v.span,
                                            nullable = isNullable(v.type),
                                            genericArg = extractGenericArg(v.type),
                                            rawType = v.type?.displayName()
                                        )
                                    )
                                }
                            }
                            is KodraStmt.ComputedStmt -> {
                                val c = stmt.decl
                                if (state.none { it.name == c.name }) {
                                    val expr = lowerExpr(c.expression)
                                    state.add(
                                        KodraStateDecl(
                                            name = c.name,
                                            type = resolveKodraType(c.type, expr),
                                            initialValue = expr,
                                            span = c.span,
                                            nullable = isNullable(c.type),
                                            genericArg = extractGenericArg(c.type),
                                            rawType = c.type?.displayName(),
                                            isComputed = true
                                        )
                                    )
                                }
                            }
                            is KodraStmt.FnStmt -> {
                                visitDecl(stmt.decl, file)
                            }
                            is KodraStmt.ExprStmt -> lowerComponentExpr(stmt.expr, componentDecls, emptySet(), 0)?.let { components.add(it) }
                            else -> Unit
                        }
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
                is KodraDecl.ComponentDecl -> Unit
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

        return LoweredLangResult(
            models = models,
            enums = enums,
            state = state,
            functions = functions,
            screens = screens,
            navItems = navItems,
            appName = declaredAppName,
            startScreen = declaredStartScreen,
            unsupportedConstructs = unsupported
        )
    }

    private const val MAX_COMPONENT_DEPTH = 6

    private fun lowerComponentExpr(
        expr: KodraLangExpr,
        componentDecls: Map<String, KodraDecl.ComponentDecl> = emptyMap(),
        activeComponents: Set<String> = emptySet(),
        depth: Int = 0
    ): KodraComponent? {
        if (expr !is KodraLangExpr.Call) return null
        val rawName = when (val c = expr.callee) {
            is KodraLangExpr.Ident -> c.name
            else -> return null
        }
        val mappedType = WIDGET_MAP[rawName.lowercase()]
        if (mappedType == null) {
            val compDecl = componentDecls[rawName.lowercase()] ?: return null
            if (rawName.lowercase() in activeComponents || depth >= MAX_COMPONENT_DEPTH) return null
            return expandComponentDecl(compDecl, expr, componentDecls, activeComponents + rawName.lowercase(), depth + 1)
        }

        val trailingLambda = expr.args.lastOrNull() as? KodraLangExpr.Lambda
        val rawArgs = if (trailingLambda != null) expr.args.dropLast(1) else expr.args

        val named = linkedMapOf<String, KodraLangExpr>()
        val positional = mutableListOf<KodraLangExpr>()
        rawArgs.forEach { a ->
            if (a is KodraLangExpr.NamedArg) named[a.name] = a.value
            else positional.add(a)
        }

        val children = mutableListOf<KodraComponent>()
        var action: KodraAction? = null
        val onChangeActions = mutableListOf<KodraAction>()
        if (trailingLambda?.body != null) {
            when (mappedType) {
                "button", "chip" -> {
                    val acts = trailingLambda.body.statements.mapNotNull { lowerStmt(it) }
                    action = if (acts.size == 1) acts.first() else KodraAction.Sequence(acts, trailingLambda.span)
                }
                "input", "toggle", "slider", "checkbox", "radio", "dropdown", "tabs" -> {
                    onChangeActions.addAll(trailingLambda.body.statements.mapNotNull { lowerStmt(it) })
                }
                else -> {
                    trailingLambda.body.statements.forEach { stmt ->
                        if (stmt is KodraStmt.ExprStmt) {
                            lowerComponentExpr(stmt.expr, componentDecls, activeComponents, depth)?.let { children.add(it) }
                        }
                    }
                }
            }
        }

        fun namedStr(vararg keys: String): String? =
            keys.firstNotNullOfOrNull { k -> (named[k] as? KodraLangExpr.StringLit)?.value }

        fun namedInt(vararg keys: String): Int? =
            keys.firstNotNullOfOrNull { k ->
                when (val v = named[k]) {
                    is KodraLangExpr.IntLit -> v.value.toInt()
                    is KodraLangExpr.FloatLit -> v.value.toInt()
                    else -> null
                }
            }

        fun namedDouble(vararg keys: String): Double? =
            keys.firstNotNullOfOrNull { k ->
                when (val v = named[k]) {
                    is KodraLangExpr.FloatLit -> v.value
                    is KodraLangExpr.IntLit -> v.value.toDouble()
                    else -> null
                }
            }

        fun namedExpr(vararg keys: String): KodraExpr? =
            keys.firstNotNullOfOrNull { k -> named[k]?.let { lowerExpr(it) } }

        val firstExpr = positional.firstOrNull()?.let { lowerExpr(it) }
        val textExpr = namedExpr("text", "label", "title")
            ?: if (mappedType in setOf("button", "input", "toggle", "chip", "snackbar", "bottomSheet", "checkbox", "radio", "dropdown", "tabs")) firstExpr else null
        val valueExpr = namedExpr("value", "content")
            ?: if (mappedType in setOf("text", "heading", "badge", "progress", "image", "slider")) firstExpr else null
        val bindingName = (named["binding"] as? KodraLangExpr.Ident)?.name
            ?: (named["binding"] as? KodraLangExpr.StringLit)?.value
            ?: if (mappedType in setOf("input", "toggle", "slider", "checkbox", "radio", "dropdown", "tabs")) {
                (named["value"] as? KodraLangExpr.Ident)?.name
            } else null

        val itemsList = (named["items"] as? KodraLangExpr.ArrayLit)?.elements?.map { lowerExpr(it) }.orEmpty()

        return KodraComponent(
            type = mappedType,
            id = namedStr("id"),
            text = textExpr,
            value = valueExpr,
            placeholder = namedStr("placeholder", "hint"),
            binding = bindingName,
            variant = namedStr("variant", "style"),
            color = namedStr("color"),
            icon = namedStr("icon"),
            sizeSp = namedInt("size", "sizeSp"),
            spacingDp = namedInt("spacing", "spacingDp", "gap"),
            paddingDp = namedInt("padding", "paddingDp"),
            heightDp = namedInt("height", "heightDp"),
            minValue = namedDouble("min", "minValue"),
            maxValue = namedDouble("max", "maxValue"),
            stepValue = namedDouble("step", "stepValue"),
            columns = namedInt("columns", "cols"),
            visibleIf = namedExpr("visibleIf", "visible"),
            items = itemsList,
            action = action,
            onChange = onChangeActions,
            children = children,
            span = expr.span
        )
    }

    private fun expandComponentDecl(
        decl: KodraDecl.ComponentDecl,
        call: KodraLangExpr.Call,
        componentDecls: Map<String, KodraDecl.ComponentDecl>,
        activeComponents: Set<String>,
        depth: Int
    ): KodraComponent? {
        val named = linkedMapOf<String, KodraLangExpr>()
        val positional = mutableListOf<KodraLangExpr>()
        call.args.forEach { a ->
            if (a is KodraLangExpr.NamedArg) named[a.name] = a.value
            else positional.add(a)
        }
        val env = linkedMapOf<String, KodraLangExpr>()
        decl.params.forEachIndexed { idx, p ->
            val bound = named[p.name] ?: positional.getOrNull(idx) ?: p.defaultValue
            if (bound != null) env[p.name] = bound
        }
        val expanded = decl.body.statements.mapNotNull { stmt ->
            if (stmt is KodraStmt.ExprStmt) {
                lowerComponentExpr(substExpr(stmt.expr, env), componentDecls, activeComponents, depth)
            } else null
        }
        return when {
            expanded.isEmpty() -> null
            expanded.size == 1 -> expanded.first()
            else -> KodraComponent(
                type = "column",
                spacingDp = 8,
                children = expanded,
                span = call.span
            )
        }
    }

    private fun substExpr(expr: KodraLangExpr, env: Map<String, KodraLangExpr>): KodraLangExpr {
        if (env.isEmpty()) return expr
        return when (expr) {
            is KodraLangExpr.Ident -> env[expr.name] ?: expr
            is KodraLangExpr.StringInterp -> expr.copy(parts = expr.parts.map { part ->
                when (part) {
                    is KodraStringPart.Text -> part
                    is KodraStringPart.Expr -> KodraStringPart.Expr(substExpr(part.expr, env))
                }
            })
            is KodraLangExpr.Binary -> expr.copy(left = substExpr(expr.left, env), right = substExpr(expr.right, env))
            is KodraLangExpr.Unary -> expr.copy(operand = substExpr(expr.operand, env))
            is KodraLangExpr.Await -> expr.copy(expr = substExpr(expr.expr, env))
            is KodraLangExpr.Assign -> expr.copy(value = substExpr(expr.value, env))
            is KodraLangExpr.Member -> expr.copy(target = substExpr(expr.target, env))
            is KodraLangExpr.Index -> expr.copy(target = substExpr(expr.target, env), index = substExpr(expr.index, env))
            is KodraLangExpr.NonNull -> expr.copy(target = substExpr(expr.target, env))
            is KodraLangExpr.NamedArg -> expr.copy(value = substExpr(expr.value, env))
            is KodraLangExpr.Call -> expr.copy(
                args = expr.args.map { substExpr(it, env) }
            )
            is KodraLangExpr.ArrayLit -> expr.copy(elements = expr.elements.map { substExpr(it, env) })
            is KodraLangExpr.ObjectLit -> expr.copy(entries = expr.entries.map { it.copy(value = substExpr(it.value, env)) })
            is KodraLangExpr.Range -> expr.copy(start = substExpr(expr.start, env), end = substExpr(expr.end, env))
            is KodraLangExpr.IfExpr -> expr.copy(
                condition = substExpr(expr.condition, env),
                thenBranch = substExpr(expr.thenBranch, env),
                elseBranch = expr.elseBranch?.let { substExpr(it, env) }
            )
            is KodraLangExpr.Lambda -> expr.copy(
                body = expr.body?.copy(statements = expr.body.statements.map { substStmt(it, env) }),
                exprBody = expr.exprBody?.let { substExpr(it, env) }
            )
            else -> expr
        }
    }

    private fun substStmt(stmt: KodraStmt, env: Map<String, KodraLangExpr>): KodraStmt = when (stmt) {
        is KodraStmt.Block -> stmt.copy(statements = stmt.statements.map { substStmt(it, env) })
        is KodraStmt.ExprStmt -> stmt.copy(expr = substExpr(stmt.expr, env))
        is KodraStmt.ReturnStmt -> stmt.copy(value = stmt.value?.let { substExpr(it, env) })
        is KodraStmt.ThrowStmt -> stmt.copy(value = substExpr(stmt.value, env))
        is KodraStmt.IfStmt -> stmt.copy(
            condition = substExpr(stmt.condition, env),
            thenBranch = substStmt(stmt.thenBranch, env),
            elseBranch = stmt.elseBranch?.let { substStmt(it, env) }
        )
        is KodraStmt.WhileStmt -> stmt.copy(condition = substExpr(stmt.condition, env), body = substStmt(stmt.body, env))
        is KodraStmt.ForInStmt -> stmt.copy(iterable = substExpr(stmt.iterable, env), body = substStmt(stmt.body, env))
        is KodraStmt.VarStmt -> stmt.copy(decl = stmt.decl.copy(initializer = stmt.decl.initializer?.let { substExpr(it, env) }))
        else -> stmt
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
        is KodraStmt.ComputedStmt -> KodraAction.SetState(stmt.decl.name, lowerExpr(stmt.decl.expression), stmt.span)
        is KodraStmt.FnStmt -> null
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
        is KodraLangExpr.NamedArg -> lowerExpr(expr.value)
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
