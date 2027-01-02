package com.kodra.ide.compiler.semantic

import com.kodra.ide.compiler.ast.KodraAction
import com.kodra.ide.compiler.ast.KodraComponent
import com.kodra.ide.compiler.ast.KodraExpr
import com.kodra.ide.compiler.ast.KodraModelField
import com.kodra.ide.compiler.ast.KodraParam
import com.kodra.ide.compiler.ast.KodraProgram
import com.kodra.ide.compiler.ast.KodraType
import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.core.NativeExtensionManifest
import com.kodra.ide.core.NativeExtensionValidator
import com.kodra.ide.language.KodraSpec

data class SymbolTable(
    val stateTypes: Map<String, KodraType>,
    val screenIds: Set<String>,
    val functionNames: Set<String>,
    val stateNullability: Map<String, Boolean> = emptyMap(),
    val functionParams: Map<String, List<KodraParam>> = emptyMap(),
    val functionReturns: Map<String, KodraType> = emptyMap(),
    val models: Map<String, List<KodraModelField>> = emptyMap(),
    val enums: Map<String, List<String>> = emptyMap(),
    val stateGenericArgs: Map<String, String> = emptyMap(),
    val nativeExtensions: List<NativeExtensionManifest> = emptyList()
)

/**
 * Performs semantic analysis and static type checking on a KodraProgram AST.
 */
object SemanticAnalyzer {

    private val PACKAGE_REGEX = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
    private val IDENT_REGEX = Regex("^[a-zA-Z_][a-zA-Z0-9_]*$")

    fun analyze(
        program: KodraProgram,
        diagnostics: DiagnosticBag,
        nativeExtensions: List<NativeExtensionManifest> = emptyList()
    ): SymbolTable {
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

        // 1b. User-defined models (structs) & enums
        val modelNames = linkedMapOf<String, List<KodraModelField>>()
        val enumNames = linkedMapOf<String, List<String>>()
        program.models.forEach { model ->
            if (!IDENT_REGEX.matches(model.name)) {
                diagnostics.error("KDR2032", CompilerStage.SEMANTIC, "Invalid model identifier '${model.name}'.", model.span)
            }
            if (modelNames.containsKey(model.name) || enumNames.containsKey(model.name)) {
                diagnostics.error("KDR2032", CompilerStage.SEMANTIC, "Duplicate model or enum declaration '${model.name}'.", model.span)
            } else {
                modelNames[model.name] = model.fields
                val fieldSet = mutableSetOf<String>()
                model.fields.forEach { field ->
                    if (!fieldSet.add(field.name)) {
                        diagnostics.error("KDR2032", CompilerStage.SEMANTIC, "Duplicate field '${field.name}' in model '${model.name}'.", field.span)
                    }
                }
            }
        }
        program.enums.forEach { enumDecl ->
            if (!IDENT_REGEX.matches(enumDecl.name)) {
                diagnostics.error("KDR2032", CompilerStage.SEMANTIC, "Invalid enum identifier '${enumDecl.name}'.", enumDecl.span)
            }
            if (enumNames.containsKey(enumDecl.name) || modelNames.containsKey(enumDecl.name)) {
                diagnostics.error("KDR2032", CompilerStage.SEMANTIC, "Duplicate model or enum declaration '${enumDecl.name}'.", enumDecl.span)
            } else {
                enumNames[enumDecl.name] = enumDecl.values
                if (enumDecl.values.isEmpty()) {
                    diagnostics.error("KDR3005", CompilerStage.TYPE_CHECK, "Enum '${enumDecl.name}' must define at least one value.", enumDecl.span)
                }
                val seen = mutableSetOf<String>()
                enumDecl.values.forEach { v ->
                    if (v.isBlank() || !seen.add(v)) {
                        diagnostics.error("KDR3005", CompilerStage.TYPE_CHECK, "Invalid or duplicate enum value '$v' in '${enumDecl.name}'.", enumDecl.span)
                    }
                }
            }
        }

        // 2. State symbol table
        val stateTypes = linkedMapOf<String, KodraType>()
        val stateNullability = linkedMapOf<String, Boolean>()
        val stateGenericArgs = linkedMapOf<String, String>()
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
                val isNullInit = decl.initialValue is KodraExpr.NullLit
                if (isNullInit && !decl.nullable && decl.type != KodraType.UNKNOWN && decl.type != KodraType.ANY) {
                    diagnostics.error(
                        code = "KDR3002",
                        stage = CompilerStage.TYPE_CHECK,
                        message = "Non-nullable state '${decl.name}' (${decl.type.displayName}) cannot be initialized to null. Use '${decl.type.displayName}?'.",
                        span = decl.span
                    )
                } else if (decl.type != KodraType.UNKNOWN && !isNullInit && !isAssignable(decl.type, initType)) {
                    diagnostics.error(
                        code = "KDR3001",
                        stage = CompilerStage.TYPE_CHECK,
                        message = "State '${decl.name}' declared as ${decl.type.displayName}, but initialized with ${initType.displayName}.",
                        span = decl.span
                    )
                }
                val effectiveType = if (decl.type != KodraType.UNKNOWN) decl.type else initType
                stateTypes[decl.name] = effectiveType
                stateNullability[decl.name] = decl.nullable || isNullInit
                val directEnumValues = decl.rawType?.let { enumNames[it] }
                if (directEnumValues != null && !isNullInit) {
                    val lit = decl.initialValue as? KodraExpr.StringLit
                    if (lit == null || lit.value !in directEnumValues) {
                        diagnostics.error(
                            code = "KDR3005",
                            stage = CompilerStage.TYPE_CHECK,
                            message = "Initial value for enum state '${decl.name}' (${decl.rawType}) must be one of: ${directEnumValues.joinToString()}.",
                            span = decl.initialValue.span
                        )
                    }
                }
                val gArg = decl.genericArg
                if (gArg != null) {
                    stateGenericArgs[decl.name] = gArg
                    if (effectiveType == KodraType.ARRAY && decl.initialValue is KodraExpr.ArrayLit) {
                        val expectedElemType = KodraType.fromSpec(gArg)
                        val enumAllowed = enumNames[gArg]
                        decl.initialValue.elements.forEachIndexed { idx, el ->
                            if (enumAllowed != null && el is KodraExpr.StringLit) {
                                if (el.value !in enumAllowed) {
                                    diagnostics.error(
                                        code = "KDR3005",
                                        stage = CompilerStage.TYPE_CHECK,
                                        message = "Element '$idx' of '${decl.name}' ('${el.value}') is not a valid value of enum '$gArg'. Allowed: ${enumAllowed.joinToString()}.",
                                        span = el.span
                                    )
                                }
                            } else if (expectedElemType != KodraType.UNKNOWN && expectedElemType != KodraType.ANY) {
                                val actualElType = typeOf(el, stateTypes, usedState, diagnostics)
                                if (el !is KodraExpr.NullLit && !isAssignable(expectedElemType, actualElType)) {
                                    diagnostics.error(
                                        code = "KDR3003",
                                        stage = CompilerStage.TYPE_CHECK,
                                        message = "Generic element type mismatch in '${decl.name}' (array<$gArg>): index $idx is ${actualElType.displayName}, expected ${expectedElemType.displayName}.",
                                        span = el.span
                                    )
                                }
                            }
                        }
                    } else if (effectiveType == KodraType.OBJECT && decl.initialValue is KodraExpr.ObjectLit) {
                        val parts = gArg.split(",").map { it.trim() }
                        val valueTypeSpec = parts.getOrNull(1) ?: parts.getOrNull(0)
                        val expectedValType = KodraType.fromSpec(valueTypeSpec)
                        val enumAllowed = valueTypeSpec?.let { enumNames[it] }
                        decl.initialValue.entries.forEach { (k, v) ->
                            if (enumAllowed != null && v is KodraExpr.StringLit) {
                                if (v.value !in enumAllowed) {
                                    diagnostics.error(
                                        code = "KDR3005",
                                        stage = CompilerStage.TYPE_CHECK,
                                        message = "Value for key '$k' in '${decl.name}' ('${v.value}') is not a valid value of enum '$valueTypeSpec'. Allowed: ${enumAllowed.joinToString()}.",
                                        span = v.span
                                    )
                                }
                            } else if (expectedValType != KodraType.UNKNOWN && expectedValType != KodraType.ANY) {
                                val actualValType = typeOf(v, stateTypes, usedState, diagnostics)
                                if (v !is KodraExpr.NullLit && !isAssignable(expectedValType, actualValType)) {
                                    diagnostics.error(
                                        code = "KDR3004",
                                        stage = CompilerStage.TYPE_CHECK,
                                        message = "Generic map value mismatch in '${decl.name}' (object<$gArg>): key '$k' is ${actualValType.displayName}, expected ${expectedValType.displayName}.",
                                        span = v.span
                                    )
                                }
                            }
                        }
                    }
                }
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
        val functionParams = linkedMapOf<String, List<KodraParam>>()
        val functionReturns = linkedMapOf<String, KodraType>()
        val calledFunctions = mutableSetOf<String>()
        program.functions.forEach { fn ->
            if (!functionNames.add(fn.name)) {
                diagnostics.error("KDR2030", CompilerStage.SEMANTIC, "Duplicate function '${fn.name}'.", fn.span)
            } else {
                functionParams[fn.name] = fn.params
                functionReturns[fn.name] = fn.returnType
            }
        }

        // Validate bottomNav targets
        program.bottomNav.forEach { nav ->
            if (nav.screenId !in screenIds) {
                diagnostics.error(
                    code = "KDR2050",
                    stage = CompilerStage.SEMANTIC,
                    message = "bottomNav item '${nav.label}' targets unknown screen '${nav.screenId}'.",
                    span = nav.span,
                    hint = "Available screens: ${screenIds.joinToString()}."
                )
            } else {
                referencedScreens.add(nav.screenId)
            }
        }

        val symbols = SymbolTable(
            stateTypes = stateTypes,
            screenIds = screenIds,
            functionNames = functionNames,
            stateNullability = stateNullability,
            functionParams = functionParams,
            functionReturns = functionReturns,
            models = modelNames,
            enums = enumNames,
            stateGenericArgs = stateGenericArgs,
            nativeExtensions = nativeExtensions
        )

        // Check app start lifecycle hook
        program.onAppStart.forEach {
            checkAction(it, symbols, stateTypes, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth = 0, currentReturnType = KodraType.VOID)
        }

        // Check function bodies with parameter scope
        program.functions.forEach { fn ->
            val scope = stateTypes.toMutableMap()
            fn.params.forEach { p -> scope[p.name] = p.type }
            fn.actions.forEach {
                checkAction(it, symbols, scope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth = 0, currentReturnType = fn.returnType)
            }
        }

        // Check screen lifecycle hooks & components
        program.screens.forEach { screen ->
            screen.onScreenEnter.forEach {
                checkAction(it, symbols, stateTypes, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth = 0, currentReturnType = KodraType.VOID)
            }
            screen.onScreenExit.forEach {
                checkAction(it, symbols, stateTypes, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth = 0, currentReturnType = KodraType.VOID)
            }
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
        if (spec == null && comp.type != "canvas") {
            diagnostics.error(
                code = "KDR2040",
                stage = CompilerStage.SEMANTIC,
                message = "Unknown component type '${comp.type}'.",
                span = comp.span,
                hint = "Supported components: ${KodraSpec.components.joinToString { it.type }}, canvas."
            )
        } else if (spec != null) {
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

        comp.text?.let { typeOf(it, symbols.stateTypes, usedState, diagnostics, symbols, calledFunctions) }
        comp.value?.let { expr ->
            val t = typeOf(expr, symbols.stateTypes, usedState, diagnostics, symbols, calledFunctions)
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
            val t = typeOf(expr, symbols.stateTypes, usedState, diagnostics, symbols, calledFunctions)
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
                if ((comp.type == "toggle" || comp.type == "checkbox") && varType != KodraType.BOOLEAN && varType != KodraType.UNKNOWN) {
                    diagnostics.error(
                        code = "KDR3012",
                        stage = CompilerStage.TYPE_CHECK,
                        message = "${comp.type.replaceFirstChar { it.uppercase() }} binding '$varName' must be boolean, got ${varType.displayName}.",
                        span = comp.span
                    )
                }
                if (comp.type == "slider" && !varType.isNumeric() && varType != KodraType.UNKNOWN) {
                    diagnostics.error(
                        code = "KDR3013",
                        stage = CompilerStage.TYPE_CHECK,
                        message = "Slider binding '$varName' must be numeric, got ${varType.displayName}.",
                        span = comp.span
                    )
                }
            }
        }
        comp.items.forEach { typeOf(it, symbols.stateTypes, usedState, diagnostics, symbols, calledFunctions) }
        val actionScope = if (comp.type == "list") {
            symbols.stateTypes.toMutableMap().apply {
                put("item", KodraType.ANY)
                put("index", KodraType.INT)
            }
        } else symbols.stateTypes
        comp.action?.let { checkAction(it, symbols, actionScope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth = 0, currentReturnType = KodraType.VOID) }
        if (comp.onChange.isNotEmpty()) {
            val changeScope = symbols.stateTypes.toMutableMap().apply {
                val bindType = comp.binding?.let { symbols.stateTypes[it] } ?: KodraType.ANY
                put("value", bindType)
            }
            comp.onChange.forEach {
                checkAction(it, symbols, changeScope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth = 0, currentReturnType = KodraType.VOID)
            }
        }
        comp.children.forEach { checkComponent(it, symbols, usedState, referencedScreens, calledFunctions, diagnostics) }
    }

    private fun checkAction(
        action: KodraAction,
        symbols: SymbolTable,
        scope: Map<String, KodraType>,
        usedState: MutableSet<String>,
        referencedScreens: MutableSet<String>,
        calledFunctions: MutableSet<String>,
        diagnostics: DiagnosticBag,
        loopDepth: Int = 0,
        currentReturnType: KodraType = KodraType.VOID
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
                val exprType = typeOf(action.value, scope, usedState, diagnostics, symbols, calledFunctions)
                if (targetType == null) {
                    diagnostics.error(
                        code = "KDR2051",
                        stage = CompilerStage.SEMANTIC,
                        message = "Cannot set undefined state variable '${action.variable}'.",
                        span = action.span
                    )
                } else {
                    usedState.add(action.variable)
                    val isNull = action.value is KodraExpr.NullLit
                    val nullable = symbols.stateNullability[action.variable] == true
                    if (isNull && !nullable && targetType != KodraType.ANY && targetType != KodraType.UNKNOWN) {
                        diagnostics.error(
                            code = "KDR3002",
                            stage = CompilerStage.TYPE_CHECK,
                            message = "Cannot assign null to non-nullable '${action.variable}' (${targetType.displayName}).",
                            span = action.span
                        )
                    } else if (!isNull && !isAssignable(targetType, exprType)) {
                        diagnostics.error(
                            code = "KDR3020",
                            stage = CompilerStage.TYPE_CHECK,
                            message = "Type mismatch assigning ${exprType.displayName} to '${action.variable}' (${targetType.displayName}).",
                            span = action.span
                        )
                    }
                }
            }
            is KodraAction.Increment -> checkNumericMutation(action.variable, action.by, symbols, scope, usedState, action.span, diagnostics)
            is KodraAction.Decrement -> checkNumericMutation(action.variable, action.by, symbols, scope, usedState, action.span, diagnostics)
            is KodraAction.Multiply -> checkNumericMutation(action.variable, action.by, symbols, scope, usedState, action.span, diagnostics)
            is KodraAction.Divide -> checkNumericMutation(action.variable, action.by, symbols, scope, usedState, action.span, diagnostics)
            is KodraAction.Modulo -> checkNumericMutation(action.variable, action.by, symbols, scope, usedState, action.span, diagnostics)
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
            is KodraAction.ArrayPush -> {
                val t = symbols.stateTypes[action.variable]
                typeOf(action.value, scope, usedState, diagnostics)
                if (t == null) {
                    diagnostics.error("KDR2055", CompilerStage.SEMANTIC, "Undefined array state '${action.variable}'.", action.span)
                } else {
                    usedState.add(action.variable)
                    if (t != KodraType.ARRAY && t != KodraType.ANY && t != KodraType.UNKNOWN) {
                        diagnostics.error("KDR3025", CompilerStage.TYPE_CHECK, "'arrayPush' requires array variable, got ${t.displayName}.", action.span)
                    }
                }
            }
            is KodraAction.ArrayRemoveAt -> {
                val t = symbols.stateTypes[action.variable]
                val idxType = typeOf(action.index, scope, usedState, diagnostics)
                if (t == null) {
                    diagnostics.error("KDR2055", CompilerStage.SEMANTIC, "Undefined array state '${action.variable}'.", action.span)
                } else {
                    usedState.add(action.variable)
                    if (t != KodraType.ARRAY && t != KodraType.ANY && t != KodraType.UNKNOWN) {
                        diagnostics.error("KDR3025", CompilerStage.TYPE_CHECK, "'arrayRemoveAt' requires array variable, got ${t.displayName}.", action.span)
                    }
                }
                if (!idxType.isNumeric() && idxType != KodraType.UNKNOWN) {
                    diagnostics.error("KDR3026", CompilerStage.TYPE_CHECK, "'arrayRemoveAt' index must be numeric, got ${idxType.displayName}.", action.index.span)
                }
            }
            is KodraAction.ArrayClear -> {
                val t = symbols.stateTypes[action.variable]
                if (t == null) {
                    diagnostics.error("KDR2055", CompilerStage.SEMANTIC, "Undefined array state '${action.variable}'.", action.span)
                } else {
                    usedState.add(action.variable)
                    if (t != KodraType.ARRAY && t != KodraType.ANY && t != KodraType.UNKNOWN) {
                        diagnostics.error("KDR3025", CompilerStage.TYPE_CHECK, "'arrayClear' requires array variable, got ${t.displayName}.", action.span)
                    }
                }
            }
            is KodraAction.MapSet -> {
                val t = symbols.stateTypes[action.variable]
                typeOf(action.key, scope, usedState, diagnostics)
                typeOf(action.value, scope, usedState, diagnostics)
                if (t == null) {
                    diagnostics.error("KDR2056", CompilerStage.SEMANTIC, "Undefined object/map state '${action.variable}'.", action.span)
                } else {
                    usedState.add(action.variable)
                    if (t != KodraType.OBJECT && t != KodraType.ANY && t != KodraType.UNKNOWN) {
                        diagnostics.error("KDR3027", CompilerStage.TYPE_CHECK, "'mapSet' requires object/map variable, got ${t.displayName}.", action.span)
                    }
                }
            }
            is KodraAction.MapRemove -> {
                val t = symbols.stateTypes[action.variable]
                typeOf(action.key, scope, usedState, diagnostics)
                if (t == null) {
                    diagnostics.error("KDR2056", CompilerStage.SEMANTIC, "Undefined object/map state '${action.variable}'.", action.span)
                } else {
                    usedState.add(action.variable)
                    if (t != KodraType.OBJECT && t != KodraType.ANY && t != KodraType.UNKNOWN) {
                        diagnostics.error("KDR3027", CompilerStage.TYPE_CHECK, "'mapRemove' requires object/map variable, got ${t.displayName}.", action.span)
                    }
                }
            }
            is KodraAction.ShowAlert -> {
                typeOf(action.message, scope, usedState, diagnostics)
            }
            is KodraAction.Toast -> {
                typeOf(action.message, scope, usedState, diagnostics)
            }
            is KodraAction.Log -> {
                typeOf(action.message, scope, usedState, diagnostics)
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
                    val params = symbols.functionParams[action.name].orEmpty()
                    if (action.args.size != params.size) {
                        diagnostics.error(
                            code = "KDR3040",
                            stage = CompilerStage.TYPE_CHECK,
                            message = "Function '${action.name}' expects ${params.size} argument(s), got ${action.args.size}.",
                            span = action.span
                        )
                    }
                    action.args.forEachIndexed { i, arg ->
                        val argType = typeOf(arg, scope, usedState, diagnostics)
                        val p = params.getOrNull(i)
                        if (p != null && !isAssignable(p.type, argType)) {
                            diagnostics.error(
                                code = "KDR3041",
                                stage = CompilerStage.TYPE_CHECK,
                                message = "Argument '${p.name}' of '${action.name}' expects ${p.type.displayName}, got ${argType.displayName}.",
                                span = arg.span
                            )
                        }
                    }
                }
            }
            is KodraAction.Conditional -> {
                val cType = typeOf(action.condition, scope, usedState, diagnostics)
                if (cType != KodraType.BOOLEAN && cType != KodraType.UNKNOWN) {
                    diagnostics.error(
                        code = "KDR3022",
                        stage = CompilerStage.TYPE_CHECK,
                        message = "Condition in 'if' action must be boolean, got ${cType.displayName}.",
                        span = action.condition.span
                    )
                }
                action.thenActions.forEach { checkAction(it, symbols, scope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
                action.elseActions.forEach { checkAction(it, symbols, scope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
            }
            is KodraAction.Switch -> {
                typeOf(action.value, scope, usedState, diagnostics, symbols, calledFunctions)
                action.cases.forEach { c ->
                    typeOf(c.matchValue, scope, usedState, diagnostics, symbols, calledFunctions)
                    c.actions.forEach { checkAction(it, symbols, scope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
                }
                action.defaultActions.forEach { checkAction(it, symbols, scope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
            }
            is KodraAction.ForEach -> {
                val colType = typeOf(action.collection, scope, usedState, diagnostics, symbols, calledFunctions)
                if (colType != KodraType.ARRAY && colType != KodraType.ANY && colType != KodraType.UNKNOWN) {
                    diagnostics.error("KDR3028", CompilerStage.TYPE_CHECK, "'forEach' requires an array collection, got ${colType.displayName}.", action.collection.span)
                }
                val innerScope = scope.toMutableMap().apply { put(action.itemVar, KodraType.ANY) }
                action.body.forEach { checkAction(it, symbols, innerScope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth + 1, currentReturnType) }
            }
            is KodraAction.Repeat -> {
                val cType = typeOf(action.count, scope, usedState, diagnostics, symbols, calledFunctions)
                if (!cType.isNumeric() && cType != KodraType.UNKNOWN) {
                    diagnostics.error("KDR3029", CompilerStage.TYPE_CHECK, "'repeat' count must be numeric, got ${cType.displayName}.", action.count.span)
                }
                val innerScope = scope.toMutableMap().apply { put(action.indexVar, KodraType.INT) }
                action.body.forEach { checkAction(it, symbols, innerScope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth + 1, currentReturnType) }
            }
            is KodraAction.WhileLoop -> {
                val cType = typeOf(action.condition, scope, usedState, diagnostics, symbols, calledFunctions)
                if (cType != KodraType.BOOLEAN && cType != KodraType.UNKNOWN) {
                    diagnostics.error("KDR3022", CompilerStage.TYPE_CHECK, "Condition in 'while' loop must be boolean, got ${cType.displayName}.", action.condition.span)
                }
                action.body.forEach { checkAction(it, symbols, scope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth + 1, currentReturnType) }
            }
            is KodraAction.TryCatch -> {
                action.body.forEach { checkAction(it, symbols, scope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
                val errScope = scope.toMutableMap().apply { put(action.errorVar, KodraType.STRING) }
                action.onError.forEach { checkAction(it, symbols, errScope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
            }
            is KodraAction.Break -> {
                if (loopDepth == 0) {
                    diagnostics.error("KDR2070", CompilerStage.SEMANTIC, "'break' can only be used inside a loop (forEach, repeat, or while).", action.span)
                }
            }
            is KodraAction.Continue -> {
                if (loopDepth == 0) {
                    diagnostics.error("KDR2070", CompilerStage.SEMANTIC, "'continue' can only be used inside a loop (forEach, repeat, or while).", action.span)
                }
            }
            is KodraAction.Return -> {
                val valExpr = action.value
                if (valExpr != null) {
                    val retType = typeOf(valExpr, scope, usedState, diagnostics, symbols, calledFunctions)
                    if (currentReturnType != KodraType.VOID && currentReturnType != KodraType.UNKNOWN && !isAssignable(currentReturnType, retType)) {
                        diagnostics.error(
                            code = "KDR3043",
                            stage = CompilerStage.TYPE_CHECK,
                            message = "Return value type mismatch: expected ${currentReturnType.displayName}, got ${retType.displayName}.",
                            span = valExpr.span
                        )
                    }
                } else if (currentReturnType != KodraType.VOID && currentReturnType != KodraType.UNKNOWN) {
                    diagnostics.error(
                        code = "KDR3043",
                        stage = CompilerStage.TYPE_CHECK,
                        message = "Function declares return type ${currentReturnType.displayName}, so 'return' must include a 'value'.",
                        span = action.span
                    )
                }
            }
            is KodraAction.ClipboardCopy -> {
                typeOf(action.value, scope, usedState, diagnostics, symbols, calledFunctions)
            }
            is KodraAction.Share -> {
                typeOf(action.text, scope, usedState, diagnostics, symbols, calledFunctions)
            }
            is KodraAction.HttpRequest -> {
                typeOf(action.url, scope, usedState, diagnostics, symbols, calledFunctions)
                action.body?.let { typeOf(it, scope, usedState, diagnostics, symbols, calledFunctions) }
                action.targetVar?.let { tv ->
                    if (tv !in symbols.stateTypes) {
                        diagnostics.error("KDR2051", CompilerStage.SEMANTIC, "HTTP targetVar '$tv' is not declared in state.", action.span)
                    } else {
                        usedState.add(tv)
                    }
                }
                val okScope = scope.toMutableMap().apply { put("response", KodraType.STRING) }
                action.onSuccess.forEach { checkAction(it, symbols, okScope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
                val errScope = scope.toMutableMap().apply { put(action.errorVar, KodraType.STRING) }
                action.onError.forEach { checkAction(it, symbols, errScope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
            }
            is KodraAction.Delay -> {
                val msType = typeOf(action.ms, scope, usedState, diagnostics, symbols, calledFunctions)
                if (!msType.isNumeric() && msType != KodraType.UNKNOWN) {
                    diagnostics.error("KDR3024", CompilerStage.TYPE_CHECK, "'delay' ms must be numeric, got ${msType.displayName}.", action.ms.span)
                }
                action.actions.forEach { checkAction(it, symbols, scope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
            }
            is KodraAction.Haptic -> Unit
            is KodraAction.PickMedia -> {
                if (action.targetVar !in symbols.stateTypes) {
                    diagnostics.error("KDR2051", CompilerStage.SEMANTIC, "pickMedia targetVar '${action.targetVar}' is not declared in state.", action.span)
                } else {
                    usedState.add(action.targetVar)
                }
                val pickScope = scope.toMutableMap().apply { put("uri", KodraType.STRING) }
                action.onSuccess.forEach { checkAction(it, symbols, pickScope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
            }
            is KodraAction.StorageWrite -> {
                typeOf(action.key, scope, usedState, diagnostics, symbols, calledFunctions)
                typeOf(action.value, scope, usedState, diagnostics, symbols, calledFunctions)
            }
            is KodraAction.StorageRead -> {
                typeOf(action.key, scope, usedState, diagnostics, symbols, calledFunctions)
                if (action.targetVar !in symbols.stateTypes) {
                    diagnostics.error("KDR2051", CompilerStage.SEMANTIC, "storageRead targetVar '${action.targetVar}' is not declared in state.", action.span)
                } else {
                    usedState.add(action.targetVar)
                }
                action.defaultValue?.let { typeOf(it, scope, usedState, diagnostics, symbols, calledFunctions) }
            }
            is KodraAction.NativeCall -> {
                action.args.forEach { typeOf(it, scope, usedState, diagnostics, symbols, calledFunctions) }
                if (action.extension.isBlank() || action.method.isBlank()) {
                    diagnostics.error("KDR1413", CompilerStage.SEMANTIC, "nativeCall requires non-empty 'extension' and 'method' names.", action.span)
                } else {
                    NativeExtensionValidator.validateInvocation(
                        extensions = symbols.nativeExtensions,
                        extensionName = action.extension,
                        methodName = action.method,
                        argCount = action.args.size,
                        span = action.span,
                        diagnostics = diagnostics
                    )
                }
                val okScope = scope.toMutableMap().apply { put("result", KodraType.ANY) }
                action.targetVar?.let { tv ->
                    if (tv !in symbols.stateTypes) {
                        diagnostics.error("KDR2051", CompilerStage.SEMANTIC, "nativeCall targetVar '$tv' is not declared in state.", action.span)
                    } else {
                        usedState.add(tv)
                    }
                }
                action.onSuccess.forEach { checkAction(it, symbols, okScope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
                val errScope = scope.toMutableMap().apply { put(action.errorVar, KodraType.STRING) }
                action.onError.forEach { checkAction(it, symbols, errScope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
            }
            is KodraAction.Sequence -> {
                action.actions.forEach { checkAction(it, symbols, scope, usedState, referencedScreens, calledFunctions, diagnostics, loopDepth, currentReturnType) }
            }
            is KodraAction.Back, is KodraAction.ResetState, is KodraAction.NoOp -> Unit
        }
    }

    private fun checkNumericMutation(
        variable: String,
        by: KodraExpr,
        symbols: SymbolTable,
        scope: Map<String, KodraType>,
        usedState: MutableSet<String>,
        span: com.kodra.ide.compiler.diagnostics.SourceSpan,
        diagnostics: DiagnosticBag
    ) {
        val targetType = symbols.stateTypes[variable]
        val deltaType = typeOf(by, scope, usedState, diagnostics)
        if (targetType == null) {
            diagnostics.error("KDR2054", CompilerStage.SEMANTIC, "Undefined numeric state variable '$variable'.", span)
        } else {
            usedState.add(variable)
            if (!targetType.isNumeric() && targetType != KodraType.UNKNOWN) {
                diagnostics.error(
                    code = "KDR3023",
                    stage = CompilerStage.TYPE_CHECK,
                    message = "Variable '$variable' must be numeric (int/long/float/number), got ${targetType.displayName}.",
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
        scope: Map<String, KodraType>,
        usedState: MutableSet<String>,
        diagnostics: DiagnosticBag,
        symbols: SymbolTable? = null,
        calledFunctions: MutableSet<String>? = null
    ): KodraType = when (expr) {
        is KodraExpr.StringLit -> KodraType.STRING
        is KodraExpr.NumberLit -> if (expr.isInt) KodraType.INT else KodraType.NUMBER
        is KodraExpr.BoolLit -> KodraType.BOOLEAN
        is KodraExpr.NullLit -> KodraType.UNKNOWN
        is KodraExpr.ArrayLit -> {
            expr.elements.forEach { typeOf(it, scope, usedState, diagnostics, symbols, calledFunctions) }
            KodraType.ARRAY
        }
        is KodraExpr.ObjectLit -> {
            expr.entries.values.forEach { typeOf(it, scope, usedState, diagnostics, symbols, calledFunctions) }
            KodraType.OBJECT
        }
        is KodraExpr.IndexAccess -> {
            val tt = typeOf(expr.target, scope, usedState, diagnostics, symbols, calledFunctions)
            val it = typeOf(expr.index, scope, usedState, diagnostics, symbols, calledFunctions)
            if (tt == KodraType.ARRAY && !it.isNumeric() && it != KodraType.UNKNOWN) {
                diagnostics.error("KDR3034", CompilerStage.TYPE_CHECK, "Array index must be numeric, got ${it.displayName}.", expr.index.span)
            }
            KodraType.ANY
        }
        is KodraExpr.MemberAccess -> {
            val tt = typeOf(expr.target, scope, usedState, diagnostics, symbols, calledFunctions)
            when (expr.member) {
                "length", "size" -> KodraType.INT
                "isEmpty" -> KodraType.BOOLEAN
                else -> if (tt == KodraType.OBJECT || tt == KodraType.ANY || tt == KodraType.UNKNOWN) KodraType.ANY else KodraType.UNKNOWN
            }
        }
        is KodraExpr.Call -> {
            val argTypes = expr.args.map { typeOf(it, scope, usedState, diagnostics, symbols, calledFunctions) }
            if (symbols != null && expr.name in symbols.functionNames) {
                calledFunctions?.add(expr.name)
                val params = symbols.functionParams[expr.name].orEmpty()
                if (expr.args.size != params.size) {
                    diagnostics.error(
                        code = "KDR3040",
                        stage = CompilerStage.TYPE_CHECK,
                        message = "Function '${expr.name}' expects ${params.size} argument(s), got ${expr.args.size}.",
                        span = expr.span
                    )
                }
                argTypes.forEachIndexed { i, argType ->
                    val p = params.getOrNull(i)
                    if (p != null && !isAssignable(p.type, argType)) {
                        diagnostics.error(
                            code = "KDR3041",
                            stage = CompilerStage.TYPE_CHECK,
                            message = "Argument '${p.name}' of '${expr.name}' expects ${p.type.displayName}, got ${argType.displayName}.",
                            span = expr.args[i].span
                        )
                    }
                }
                symbols.functionReturns[expr.name] ?: KodraType.ANY
            } else {
                inferBuiltinReturnType(expr.name, expr.args.size, expr.span, diagnostics)
            }
        }
        is KodraExpr.Ternary -> {
            val ct = typeOf(expr.condition, scope, usedState, diagnostics, symbols, calledFunctions)
            if (ct != KodraType.BOOLEAN && ct != KodraType.UNKNOWN) {
                diagnostics.error("KDR3035", CompilerStage.TYPE_CHECK, "Ternary condition must be boolean, got ${ct.displayName}.", expr.condition.span)
            }
            val tt = typeOf(expr.thenExpr, scope, usedState, diagnostics, symbols, calledFunctions)
            val et = typeOf(expr.elseExpr, scope, usedState, diagnostics, symbols, calledFunctions)
            if (tt == et) tt else if (tt.isNumeric() && et.isNumeric()) KodraType.NUMBER else KodraType.ANY
        }
        is KodraExpr.Template -> {
            expr.parts.forEach { typeOf(it, scope, usedState, diagnostics, symbols, calledFunctions) }
            KodraType.STRING
        }
        is KodraExpr.StateRef -> {
            val t = scope[expr.name]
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
            val inner = typeOf(expr.operand, scope, usedState, diagnostics, symbols, calledFunctions)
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
            val lt = typeOf(expr.left, scope, usedState, diagnostics, symbols, calledFunctions)
            val rt = typeOf(expr.right, scope, usedState, diagnostics, symbols, calledFunctions)
            when (expr.op) {
                "+", "-", "*", "/", "%" -> {
                    if (expr.op == "+" && (lt == KodraType.STRING || rt == KodraType.STRING)) {
                        KodraType.STRING
                    } else if ((!lt.isNumeric() && lt != KodraType.UNKNOWN && lt != KodraType.ANY) ||
                        (!rt.isNumeric() && rt != KodraType.UNKNOWN && rt != KodraType.ANY)
                    ) {
                        diagnostics.error(
                            code = "KDR3032",
                            stage = CompilerStage.TYPE_CHECK,
                            message = "Operator '${expr.op}' incompatible with ${lt.displayName} and ${rt.displayName}.",
                            span = expr.span
                        )
                        KodraType.UNKNOWN
                    } else if (lt == KodraType.INT && rt == KodraType.INT && expr.op != "/") KodraType.INT
                    else if (lt == KodraType.LONG && (rt == KodraType.INT || rt == KodraType.LONG) && expr.op != "/") KodraType.LONG
                    else if (lt == KodraType.FLOAT && rt == KodraType.FLOAT) KodraType.FLOAT
                    else KodraType.NUMBER
                }
                "==", "!=", ">", "<", ">=", "<=" -> KodraType.BOOLEAN
                "&&", "||" -> {
                    if ((lt != KodraType.BOOLEAN && lt != KodraType.UNKNOWN && lt != KodraType.ANY) ||
                        (rt != KodraType.BOOLEAN && rt != KodraType.UNKNOWN && rt != KodraType.ANY)
                    ) {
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

    private fun inferBuiltinReturnType(
        name: String,
        argCount: Int,
        span: com.kodra.ide.compiler.diagnostics.SourceSpan,
        diagnostics: DiagnosticBag
    ): KodraType {
        val (expectedArgs, retType) = when (name) {
            "abs" -> 1 to KodraType.NUMBER
            "min", "max", "pow" -> 2 to KodraType.NUMBER
            "round" -> 1 to KodraType.INT
            "floor", "ceil", "sqrt" -> 1 to KodraType.NUMBER
            "clamp" -> 3 to KodraType.NUMBER
            "len" -> 1 to KodraType.INT
            "isEmpty" -> 1 to KodraType.BOOLEAN
            "upper", "lower", "trim", "toString" -> 1 to KodraType.STRING
            "contains", "startsWith", "endsWith", "containsKey", "toBool" -> when (name) {
                "toBool" -> 1 to KodraType.BOOLEAN
                else -> 2 to KodraType.BOOLEAN
            }
            "replace" -> 3 to KodraType.STRING
            "split" -> 2 to KodraType.ARRAY
            "join" -> 2 to KodraType.STRING
            "first", "last" -> 1 to KodraType.ANY
            "toInt" -> 1 to KodraType.INT
            "toNumber" -> 1 to KodraType.NUMBER
            // v1.4 Higher-Order Collection Built-ins
            "map", "filter", "sortBy" -> 2 to KodraType.ARRAY
            "find" -> 2 to KodraType.ANY
            "reduce" -> 3 to KodraType.ANY
            "distinct", "reverse" -> 1 to KodraType.ARRAY
            "slice" -> 3 to KodraType.ARRAY
            else -> {
                diagnostics.error(
                    code = "KDR2061",
                    stage = CompilerStage.SEMANTIC,
                    message = "Unknown built-in function '$name()'.",
                    span = span,
                    hint = "Built-ins: ${KodraSpec.builtinFunctions.keys.joinToString()}"
                )
                return KodraType.UNKNOWN
            }
        }
        if (argCount != expectedArgs) {
            diagnostics.error(
                code = "KDR3042",
                stage = CompilerStage.TYPE_CHECK,
                message = "Built-in '$name()' expects $expectedArgs argument(s), got $argCount.",
                span = span
            )
        }
        return retType
    }

    private fun isAssignable(target: KodraType, actual: KodraType): Boolean {
        if (target == KodraType.UNKNOWN || actual == KodraType.UNKNOWN || target == KodraType.ANY) return true
        if (target == actual) return true
        // Numeric widening: int -> long -> float -> number
        if (target == KodraType.LONG && actual == KodraType.INT) return true
        if (target == KodraType.FLOAT && (actual == KodraType.INT || actual == KodraType.LONG)) return true
        if (target == KodraType.NUMBER && actual.isNumeric()) return true
        // String subtypes
        if (target == KodraType.STRING && (actual == KodraType.COLOR || actual == KodraType.URL || actual == KodraType.DATE)) return true
        if ((target == KodraType.COLOR || target == KodraType.URL || target == KodraType.DATE) && actual == KodraType.STRING) return true
        return false
    }
}
