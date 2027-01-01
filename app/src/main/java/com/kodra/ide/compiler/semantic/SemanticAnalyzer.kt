package com.kodra.ide.compiler.semantic

import com.kodra.ide.compiler.ast.KodraAction
import com.kodra.ide.compiler.ast.KodraComponent
import com.kodra.ide.compiler.ast.KodraExpr
import com.kodra.ide.compiler.ast.KodraProgram
import com.kodra.ide.compiler.ast.KodraType
import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.language.KodraSpec

data class SymbolTable(
    val stateTypes: Map<String, KodraType>,
    val screenIds: Set<String>,
    val functionNames: Set<String>
)

/**
 * Performs semantic analysis and static type checking on a KodraProgram AST.
 */
object SemanticAnalyzer {

    private val PACKAGE_REGEX = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
    private val IDENT_REGEX = Regex("^[a-zA-Z_][a-zA-Z0-9_]*$")

    fun analyze(program: KodraProgram, diagnostics: DiagnosticBag): SymbolTable {
        // 1. App config checks
        if (program.app.name.isBlank()) {
            diagnostics.error("KDR2001", CompilerStage.SEMANTIC, "App name must not be blank.", program.app.span)
        }
        if (!PACKAGE_REGEX.matches(program.app.packageName)) {
            diagnostics.error(
                code = "KDR2002",
                stage = CompilerStage.SEMANTIC,
                message = "Invalid Android package name '${program.app.packageName}'.",
                span = program.app.span,
                hint = "Use lowercase dot-separated segments like 'com.example.myapp'."
            )
        }
        if (program.app.minSdk < 21 || program.app.minSdk > 36) {
            diagnostics.warning(
                code = "KDR2003",
                stage = CompilerStage.SEMANTIC,
                message = "Unusual minSdk (${program.app.minSdk}); recommended range is 24-35.",
                span = program.app.span
            )
        }

        // 2. State symbol table
        val stateTypes = linkedMapOf<String, KodraType>()
        val usedState = mutableSetOf<String>()
        program.state.forEach { decl ->
            if (!IDENT_REGEX.matches(decl.name)) {
                diagnostics.error(
                    code = "KDR2010",
                    stage = CompilerStage.SEMANTIC,
                    message = "Invalid state identifier '${decl.name}'.",
                    span = decl.span
                )
            }
            if (stateTypes.containsKey(decl.name)) {
                diagnostics.error(
                    code = "KDR2011",
                    stage = CompilerStage.SEMANTIC,
                    message = "Duplicate state variable '${decl.name}'.",
                    span = decl.span
                )
            } else {
                val initType = typeOf(decl.initialValue, stateTypes, usedState, diagnostics)
                if (decl.type != KodraType.UNKNOWN && !isAssignable(decl.type, initType)) {
                    diagnostics.error(
                        code = "KDR3001",
                        stage = CompilerStage.TYPE_CHECK,
                        message = "State '${decl.name}' declared as ${decl.type.displayName}, but initialized with ${initType.displayName}.",
                        span = decl.span
                    )
                }
                stateTypes[decl.name] = if (decl.type != KodraType.UNKNOWN) decl.type else initType
            }
        }

        // 3. Screens
        val screenIds = linkedSetOf<String>()
        val referencedScreens = mutableSetOf<String>()
        if (program.screens.isEmpty()) {
            diagnostics.error(
                code = "KDR2020",
                stage = CompilerStage.SEMANTIC,
                message = "Project must declare at least one screen.",
                span = program.span
            )
        }
        program.screens.forEach { screen ->
            if (!screenIds.add(screen.id)) {
                diagnostics.error(
                    code = "KDR2021",
                    stage = CompilerStage.SEMANTIC,
                    message = "Duplicate screen ID '${screen.id}'.",
                    span = screen.span
                )
            }
        }
        if (program.screens.isNotEmpty() && program.app.startScreen !in screenIds) {
            diagnostics.error(
                code = "KDR2022",
                stage = CompilerStage.SEMANTIC,
                message = "Start screen '${program.app.startScreen}' does not exist.",
                span = program.app.span,
                hint = "Available screens: ${screenIds.joinToString()}."
            )
        } else {
            referencedScreens.add(program.app.startScreen)
        }

        // 4. Functions
        val functionNames = linkedSetOf<String>()
        val calledFunctions = mutableSetOf<String>()
        program.functions.forEach { fn ->
            if (!functionNames.add(fn.name)) {
                diagnostics.error("KDR2030", CompilerStage.SEMANTIC, "Duplicate function '${fn.name}'.", fn.span)
            }
        }

        val symbols = SymbolTable(stateTypes, screenIds, functionNames)

        // Check function bodies
        program.functions.forEach { fn ->
            fn.actions.forEach {
                checkAction(it, symbols, usedState, referencedScreens, calledFunctions, diagnostics)
            }
        }

        // Check screen components
        program.screens.forEach { screen ->
            screen.components.forEach { comp ->
                checkComponent(comp, symbols, usedState, referencedScreens, calledFunctions, diagnostics)
            }
        }

        // 5. Unused symbol warnings
        program.state.forEach { decl ->
            if (decl.name !in usedState) {
                diagnostics.warning(
                    code = "KDR2090",
                    stage = CompilerStage.SEMANTIC,
                    message = "State variable '${decl.name}' is declared but never used.",
                    span = decl.span
                )
            }
        }
        program.screens.forEach { screen ->
            if (screen.id !in referencedScreens) {
                diagnostics.warning(
                    code = "KDR2091",
                    stage = CompilerStage.SEMANTIC,
                    message = "Screen '${screen.id}' is never targeted by a navigate action.",
                    span = screen.span
                )
            }
        }
        program.functions.forEach { fn ->
            if (fn.name !in calledFunctions) {
                diagnostics.warning(
                    code = "KDR2092",
                    stage = CompilerStage.SEMANTIC,
                    message = "Function '${fn.name}' is declared but never called.",
                    span = fn.span
                )
            }
        }

        return symbols
    }

    private fun checkComponent(
        comp: KodraComponent,
        symbols: SymbolTable,
        usedState: MutableSet<String>,
        referencedScreens: MutableSet<String>,
        calledFunctions: MutableSet<String>,
        diagnostics: DiagnosticBag
    ) {
        val spec = KodraSpec.componentMap[comp.type]
        if (spec == null) {
            diagnostics.error(
                code = "KDR2040",
                stage = CompilerStage.SEMANTIC,
                message = "Unknown component type '${comp.type}'.",
                span = comp.span,
                hint = "Supported components: ${KodraSpec.components.joinToString { it.type }}."
            )
        } else {
            // Required property checks
            spec.requiredProps.forEach { req ->
                val present = when (req) {
                    "value" -> comp.value != null
                    "text" -> comp.text != null
                    "action" -> comp.action != null
                    "binding" -> !comp.binding.isNullOrBlank()
                    "children" -> true
                    "items" -> comp.items.isNotEmpty() || comp.binding != null
                    "height" -> comp.heightDp != null
                    else -> true
                }
                if (!present) {
                    diagnostics.warning(
                        code = "KDR2041",
                        stage = CompilerStage.SEMANTIC,
                        message = "Component '${comp.type}' recommends property '$req'.",
                        span = comp.span
                    )
                }
            }
        }

        comp.text?.let { typeOf(it, symbols.stateTypes, usedState, diagnostics) }
        comp.value?.let { expr ->
            val t = typeOf(expr, symbols.stateTypes, usedState, diagnostics)
            if (comp.type == "progress" && !t.isNumeric() && t != KodraType.UNKNOWN) {
                diagnostics.error(
                    code = "KDR3010",
                    stage = CompilerStage.TYPE_CHECK,
                    message = "Component 'progress' expects a numeric value, got ${t.displayName}.",
                    span = expr.span
                )
            }
        }
        comp.visibleIf?.let { expr ->
            val t = typeOf(expr, symbols.stateTypes, usedState, diagnostics)
            if (t != KodraType.BOOLEAN && t != KodraType.UNKNOWN) {
                diagnostics.error(
                    code = "KDR3011",
                    stage = CompilerStage.TYPE_CHECK,
                    message = "'visibleIf' expects a boolean expression, got ${t.displayName}.",
                    span = expr.span
                )
            }
        }
        comp.binding?.let { varName ->
            val varType = symbols.stateTypes[varName]
            if (varType == null) {
                diagnostics.error(
                    code = "KDR2045",
                    stage = CompilerStage.SEMANTIC,
                    message = "Undefined state binding '$varName'.",
                    span = comp.span,
                    hint = "Declare '$varName' in the 'state' section of kodra.json."
                )
            } else {
                usedState.add(varName)
                if (comp.type == "toggle" && varType != KodraType.BOOLEAN && varType != KodraType.UNKNOWN) {
                    diagnostics.error(
                        code = "KDR3012",
                        stage = CompilerStage.TYPE_CHECK,
                        message = "Toggle binding '$varName' must be boolean, got ${varType.displayName}.",
                        span = comp.span
                    )
                }
            }
        }
        comp.items.forEach { typeOf(it, symbols.stateTypes, usedState, diagnostics) }
        comp.action?.let { checkAction(it, symbols, usedState, referencedScreens, calledFunctions, diagnostics) }
        comp.children.forEach { checkComponent(it, symbols, usedState, referencedScreens, calledFunctions, diagnostics) }
    }

    private fun checkAction(
        action: KodraAction,
        symbols: SymbolTable,
        usedState: MutableSet<String>,
        referencedScreens: MutableSet<String>,
        calledFunctions: MutableSet<String>,
        diagnostics: DiagnosticBag
    ) {
        when (action) {
            is KodraAction.Navigate -> {
                if (action.targetScreen !in symbols.screenIds) {
                    diagnostics.error(
                        code = "KDR2050",
                        stage = CompilerStage.SEMANTIC,
                        message = "Navigate target screen '${action.targetScreen}' does not exist.",
                        span = action.span,
                        hint = "Available screens: ${symbols.screenIds.joinToString()}."
                    )
                } else {
                    referencedScreens.add(action.targetScreen)
                }
            }
            is KodraAction.SetState -> {
                val targetType = symbols.stateTypes[action.variable]
                val exprType = typeOf(action.value, symbols.stateTypes, usedState, diagnostics)
                if (targetType == null) {
                    diagnostics.error(
                        code = "KDR2051",
                        stage = CompilerStage.SEMANTIC,
                        message = "Cannot set undefined state variable '${action.variable}'.",
                        span = action.span
                    )
                } else {
                    usedState.add(action.variable)
                    if (!isAssignable(targetType, exprType)) {
                        diagnostics.error(
                            code = "KDR3020",
                            stage = CompilerStage.TYPE_CHECK,
                            message = "Type mismatch assigning ${exprType.displayName} to '${action.variable}' (${targetType.displayName}).",
                            span = action.span
                        )
                    }
                }
            }
            is KodraAction.Increment -> {
                checkNumericMutation(action.variable, action.by, symbols, usedState, action.span, diagnostics)
            }
            is KodraAction.Decrement -> {
                checkNumericMutation(action.variable, action.by, symbols, usedState, action.span, diagnostics)
            }
            is KodraAction.Toggle -> {
                val t = symbols.stateTypes[action.variable]
                if (t == null) {
                    diagnostics.error("KDR2052", CompilerStage.SEMANTIC, "Cannot toggle undefined state '${action.variable}'.", action.span)
                } else {
                    usedState.add(action.variable)
                    if (t != KodraType.BOOLEAN && t != KodraType.UNKNOWN) {
                        diagnostics.error(
                            code = "KDR3021",
                            stage = CompilerStage.TYPE_CHECK,
                            message = "Toggle requires a boolean variable, but '${action.variable}' is ${t.displayName}.",
                            span = action.span
                        )
                    }
                }
            }
            is KodraAction.ShowAlert -> {
                typeOf(action.message, symbols.stateTypes, usedState, diagnostics)
            }
            is KodraAction.CallFunction -> {
                if (action.name !in symbols.functionNames) {
                    diagnostics.error(
                        code = "KDR2053",
                        stage = CompilerStage.SEMANTIC,
                        message = "Call to undefined function '${action.name}'.",
                        span = action.span
                    )
                } else {
                    calledFunctions.add(action.name)
                }
            }
            is KodraAction.Conditional -> {
                val cType = typeOf(action.condition, symbols.stateTypes, usedState, diagnostics)
                if (cType != KodraType.BOOLEAN && cType != KodraType.UNKNOWN) {
                    diagnostics.error(
                        code = "KDR3022",
                        stage = CompilerStage.TYPE_CHECK,
                        message = "Condition in 'if' action must be boolean, got ${cType.displayName}.",
                        span = action.condition.span
                    )
                }
                action.thenActions.forEach { checkAction(it, symbols, usedState, referencedScreens, calledFunctions, diagnostics) }
                action.elseActions.forEach { checkAction(it, symbols, usedState, referencedScreens, calledFunctions, diagnostics) }
            }
            is KodraAction.Sequence -> {
                action.actions.forEach { checkAction(it, symbols, usedState, referencedScreens, calledFunctions, diagnostics) }
            }
            is KodraAction.Back, is KodraAction.ResetState, is KodraAction.NoOp -> Unit
        }
    }

    private fun checkNumericMutation(
        variable: String,
        by: KodraExpr,
        symbols: SymbolTable,
        usedState: MutableSet<String>,
        span: com.kodra.ide.compiler.diagnostics.SourceSpan,
        diagnostics: DiagnosticBag
    ) {
        val targetType = symbols.stateTypes[variable]
        val deltaType = typeOf(by, symbols.stateTypes, usedState, diagnostics)
        if (targetType == null) {
            diagnostics.error("KDR2054", CompilerStage.SEMANTIC, "Undefined numeric state variable '$variable'.", span)
        } else {
            usedState.add(variable)
            if (!targetType.isNumeric() && targetType != KodraType.UNKNOWN) {
                diagnostics.error(
                    code = "KDR3023",
                    stage = CompilerStage.TYPE_CHECK,
                    message = "Variable '$variable' must be numeric (int/number), got ${targetType.displayName}.",
                    span = span
                )
            }
        }
        if (!deltaType.isNumeric() && deltaType != KodraType.UNKNOWN) {
            diagnostics.error(
                code = "KDR3024",
                stage = CompilerStage.TYPE_CHECK,
                message = "Step value must be numeric, got ${deltaType.displayName}.",
                span = by.span
            )
        }
    }

    private fun typeOf(
        expr: KodraExpr,
        stateTypes: Map<String, KodraType>,
        usedState: MutableSet<String>,
        diagnostics: DiagnosticBag
    ): KodraType = when (expr) {
        is KodraExpr.StringLit -> KodraType.STRING
        is KodraExpr.NumberLit -> if (expr.isInt) KodraType.INT else KodraType.NUMBER
        is KodraExpr.BoolLit -> KodraType.BOOLEAN
        is KodraExpr.NullLit -> KodraType.UNKNOWN
        is KodraExpr.ArrayLit -> {
            expr.elements.forEach { typeOf(it, stateTypes, usedState, diagnostics) }
            KodraType.ARRAY
        }
        is KodraExpr.Template -> {
            expr.parts.forEach { typeOf(it, stateTypes, usedState, diagnostics) }
            KodraType.STRING
        }
        is KodraExpr.StateRef -> {
            val t = stateTypes[expr.name]
            if (t == null) {
                diagnostics.error(
                    code = "KDR2060",
                    stage = CompilerStage.SEMANTIC,
                    message = "Undefined state reference '\${${expr.name}}'.",
                    span = expr.span
                )
                KodraType.UNKNOWN
            } else {
                usedState.add(expr.name)
                t
            }
        }
        is KodraExpr.Unary -> {
            val inner = typeOf(expr.operand, stateTypes, usedState, diagnostics)
            when (expr.op) {
                "!" -> {
                    if (inner != KodraType.BOOLEAN && inner != KodraType.UNKNOWN) {
                        diagnostics.error("KDR3030", CompilerStage.TYPE_CHECK, "Operator '!' requires boolean, got ${inner.displayName}.", expr.span)
                    }
                    KodraType.BOOLEAN
                }
                "-" -> {
                    if (!inner.isNumeric() && inner != KodraType.UNKNOWN) {
                        diagnostics.error("KDR3031", CompilerStage.TYPE_CHECK, "Unary '-' requires number, got ${inner.displayName}.", expr.span)
                    }
                    inner
                }
                else -> KodraType.UNKNOWN
            }
        }
        is KodraExpr.Binary -> {
            val lt = typeOf(expr.left, stateTypes, usedState, diagnostics)
            val rt = typeOf(expr.right, stateTypes, usedState, diagnostics)
            when (expr.op) {
                "+", "-", "*", "/" -> {
                    if (expr.op == "+" && (lt == KodraType.STRING || rt == KodraType.STRING)) {
                        KodraType.STRING
                    } else if ((!lt.isNumeric() && lt != KodraType.UNKNOWN) || (!rt.isNumeric() && rt != KodraType.UNKNOWN)) {
                        diagnostics.error(
                            code = "KDR3032",
                            stage = CompilerStage.TYPE_CHECK,
                            message = "Operator '${expr.op}' incompatible with ${lt.displayName} and ${rt.displayName}.",
                            span = expr.span
                        )
                        KodraType.UNKNOWN
                    } else if (lt == KodraType.INT && rt == KodraType.INT) KodraType.INT else KodraType.NUMBER
                }
                "==", "!=", ">", "<", ">=", "<=" -> KodraType.BOOLEAN
                "&&", "||" -> {
                    if ((lt != KodraType.BOOLEAN && lt != KodraType.UNKNOWN) || (rt != KodraType.BOOLEAN && rt != KodraType.UNKNOWN)) {
                        diagnostics.error(
                            code = "KDR3033",
                            stage = CompilerStage.TYPE_CHECK,
                            message = "Logical operator '${expr.op}' requires booleans, got ${lt.displayName} and ${rt.displayName}.",
                            span = expr.span
                        )
                    }
                    KodraType.BOOLEAN
                }
                else -> KodraType.UNKNOWN
            }
        }
    }

    private fun isAssignable(target: KodraType, actual: KodraType): Boolean {
        if (target == KodraType.UNKNOWN || actual == KodraType.UNKNOWN) return true
        if (target == actual) return true
        if (target == KodraType.NUMBER && actual == KodraType.INT) return true
        if (target == KodraType.COLOR && actual == KodraType.STRING) return true
        return false
    }
}
