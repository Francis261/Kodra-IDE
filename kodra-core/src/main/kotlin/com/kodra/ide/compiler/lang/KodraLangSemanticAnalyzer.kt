package com.kodra.ide.compiler.lang

import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.core.ImportKind
import com.kodra.ide.core.KodraFileFormats
import com.kodra.ide.core.KodraSourceDiscovery
import com.kodra.ide.core.LockfileInfo
import com.kodra.ide.core.ModuleManifestInfo

data class KodraLangSymbol(
    val name: String,
    val kind: String,
    val typeName: String?,
    val nullable: Boolean,
    val mutable: Boolean,
    val visibility: KodraVisibility,
    val exported: Boolean,
    val definedInFile: String
)

data class KodraLangSymbolTable(
    val files: Map<String, KodraLangFile>,
    val exportsByFile: Map<String, Map<String, KodraLangSymbol>>,
    val types: Map<String, KodraDecl>,
    val functions: Map<String, KodraDecl.FnDecl>,
    val stateVars: Map<String, KodraDecl.StateDecl>,
    val screens: Map<String, KodraDecl.ScreenDecl>,
    val components: Map<String, KodraDecl.ComponentDecl>,
    val enumEntries: Map<String, Set<String>>
)

/**
 * Semantic analyzer & static type checker for text-based `.kod` language AST files.
 *
 * Enforces:
 * - Duplicate declaration checks (KDR2201–KDR2202)
 * - Import/export visibility checks across `.kod` files (KDR2203)
 * - `extends` / `implements` & interface contract checks (KDR2204–KDR2206)
 * - Platform block target validation (KDR2207)
 * - `let`/`const` immutability checks (KDR3201)
 * - Null-safety & declared type compatibility checks (KDR3202–KDR3203)
 * - Function return type checks (KDR3204)
 * - `await` outside `async fn` (KDR3205)
 * - Undefined identifier checks inside expressions/statements (KDR3206)
 * - Enum `match` exhaustiveness warnings (KDR3207)
 */
object KodraLangSemanticAnalyzer {

    private val VALID_PLATFORMS = setOf("android", "ios", "shared", "common")
    private val BUILTIN_SYMBOLS = setOf(
        "Column", "Row", "Card", "Text", "Heading", "Button", "Input", "Toggle",
        "Badge", "Spacer", "Divider", "Progress", "List", "Grid", "Chip", "Snackbar",
        "BottomSheet", "Image", "Icon", "Slider", "Checkbox", "Radio", "Dropdown", "Tabs",
        "column", "row", "card", "text", "heading", "button", "input", "toggle",
        "badge", "spacer", "divider", "progress", "list", "grid", "chip", "snackbar",
        "bottomSheet", "bottomsheet", "image", "icon", "slider", "checkbox", "radio", "dropdown", "tabs",
        "box", "modal", "fab", "navBar", "appBar", "canvas", "Canvas",
        "Money", "Result", "Option", "Success", "Some", "None",
        "toast", "alert", "showAlert", "navigate", "back", "log", "haptic",
        "clipboardCopy", "share", "storageWrite", "storageRead", "nativeCall", "len", "print",
        "join", "slice", "filter", "map", "reduce", "reverse", "sortBy", "abs", "min", "max", "round",
        "sin", "cos", "tan", "sqrt", "floor", "ceil", "clamp", "pow",
        "toString", "toInt", "toDouble", "Error", "Exception"
    )

    fun analyze(
        langFiles: List<KodraLangFile>,
        diagnostics: DiagnosticBag,
        projectFiles: Set<String> = langFiles.map { KodraFileFormats.normalizePath(it.file) }.toSet(),
        modules: Map<String, ModuleManifestInfo> = emptyMap(),
        lockfile: LockfileInfo? = null
    ): KodraLangSymbolTable {
        val fileMap = linkedMapOf<String, KodraLangFile>()
        val exportsByFile = linkedMapOf<String, MutableMap<String, KodraLangSymbol>>()
        val types = linkedMapOf<String, KodraDecl>()
        val functions = linkedMapOf<String, KodraDecl.FnDecl>()
        val stateVars = linkedMapOf<String, KodraDecl.StateDecl>()
        val screens = linkedMapOf<String, KodraDecl.ScreenDecl>()
        val components = linkedMapOf<String, KodraDecl.ComponentDecl>()
        val enumEntries = linkedMapOf<String, Set<String>>()
        val globalVars = linkedMapOf<String, KodraLangSymbol>()

        // Pass 1: Collect top-level declarations and exports per file
        langFiles.forEach { lf ->
            val normPath = KodraFileFormats.normalizePath(lf.file)
            fileMap[normPath] = lf
            val fileExports = exportsByFile.getOrPut(normPath) { linkedMapOf() }

            fun registerExport(sym: KodraLangSymbol) {
                if (sym.exported || sym.visibility == KodraVisibility.PUBLIC) {
                    fileExports[sym.name] = sym
                }
            }

            fun visitTopDecl(decl: KodraDecl, insidePlatform: Boolean = false) {
                when (decl) {
                    is KodraDecl.VarDecl -> {
                        val sym = KodraLangSymbol(
                            name = decl.name,
                            kind = if (decl.isConst) "const" else if (decl.isMutable) "var" else "let",
                            typeName = decl.type?.baseName(),
                            nullable = decl.type?.isNullable() ?: false,
                            mutable = decl.isMutable,
                            visibility = decl.visibility,
                            exported = decl.isExported,
                            definedInFile = normPath
                        )
                        if (!insidePlatform && globalVars.containsKey(decl.name)) {
                            diagnostics.error("KDR2201", CompilerStage.SEMANTIC, "Duplicate declaration '${decl.name}'.", decl.span)
                        } else {
                            globalVars[decl.name] = sym
                        }
                        registerExport(sym)
                    }
                    is KodraDecl.StateDecl -> {
                        val sym = KodraLangSymbol(
                            name = decl.name,
                            kind = "state",
                            typeName = decl.type?.baseName(),
                            nullable = decl.type?.isNullable() ?: false,
                            mutable = true,
                            visibility = decl.visibility,
                            exported = decl.isExported,
                            definedInFile = normPath
                        )
                        if (!insidePlatform && stateVars.containsKey(decl.name)) {
                            diagnostics.error("KDR2201", CompilerStage.SEMANTIC, "Duplicate state declaration '${decl.name}'.", decl.span)
                        } else {
                            stateVars[decl.name] = decl
                            globalVars[decl.name] = sym
                        }
                        registerExport(sym)
                    }
                    is KodraDecl.ComputedDecl -> {
                        val sym = KodraLangSymbol(
                            name = decl.name,
                            kind = "const",
                            typeName = decl.type?.baseName(),
                            nullable = decl.type?.isNullable() ?: false,
                            mutable = false,
                            visibility = decl.visibility,
                            exported = decl.isExported,
                            definedInFile = normPath
                        )
                        globalVars[decl.name] = sym
                        registerExport(sym)
                    }
                    is KodraDecl.AppDecl -> Unit
                    is KodraDecl.FnDecl -> {
                        val sym = KodraLangSymbol(
                            name = decl.name,
                            kind = "fn",
                            typeName = decl.returnType?.baseName() ?: "void",
                            nullable = decl.returnType?.isNullable() ?: false,
                            mutable = false,
                            visibility = decl.visibility,
                            exported = decl.isExported,
                            definedInFile = normPath
                        )
                        if (!insidePlatform && functions.containsKey(decl.name)) {
                            diagnostics.error("KDR2201", CompilerStage.SEMANTIC, "Duplicate function '${decl.name}'.", decl.span)
                        } else {
                            functions[decl.name] = decl
                        }
                        registerExport(sym)
                    }
                    is KodraDecl.StructDecl -> {
                        registerType(decl.name, decl, types, diagnostics)
                        checkDuplicateMembers(decl.name, decl.fields.map { it.name }, decl.methods.map { it.name }, decl.span, diagnostics)
                        registerExport(KodraLangSymbol(decl.name, "struct", decl.name, false, false, decl.visibility, decl.isExported, normPath))
                    }
                    is KodraDecl.ClassDecl -> {
                        registerType(decl.name, decl, types, diagnostics)
                        checkDuplicateMembers(decl.name, decl.fields.map { it.name }, decl.methods.map { it.name }, decl.span, diagnostics)
                        registerExport(KodraLangSymbol(decl.name, "class", decl.name, false, false, decl.visibility, decl.isExported, normPath))
                    }
                    is KodraDecl.InterfaceDecl -> {
                        registerType(decl.name, decl, types, diagnostics)
                        registerExport(KodraLangSymbol(decl.name, "interface", decl.name, false, false, decl.visibility, decl.isExported, normPath))
                    }
                    is KodraDecl.EnumDecl -> {
                        registerType(decl.name, decl, types, diagnostics)
                        val seen = mutableSetOf<String>()
                        decl.entries.forEach { e ->
                            if (!seen.add(e.name)) {
                                diagnostics.error("KDR2202", CompilerStage.SEMANTIC, "Duplicate enum entry '${e.name}' in '${decl.name}'.", e.span)
                            }
                        }
                        enumEntries[decl.name] = seen
                        registerExport(KodraLangSymbol(decl.name, "enum", decl.name, false, false, decl.visibility, decl.isExported, normPath))
                    }
                    is KodraDecl.TypeAliasDecl -> {
                        registerType(decl.name, decl, types, diagnostics)
                        registerExport(KodraLangSymbol(decl.name, "type", decl.targetType.baseName(), decl.targetType.isNullable(), false, decl.visibility, decl.isExported, normPath))
                    }
                    is KodraDecl.ScreenDecl -> {
                        if (!insidePlatform && screens.containsKey(decl.name)) {
                            diagnostics.error("KDR2201", CompilerStage.SEMANTIC, "Duplicate screen '${decl.name}'.", decl.span)
                        } else {
                            screens[decl.name] = decl
                        }
                        registerExport(KodraLangSymbol(decl.name, "screen", "Screen", false, false, decl.visibility, decl.isExported, normPath))
                    }
                    is KodraDecl.ComponentDecl -> {
                        if (!insidePlatform && components.containsKey(decl.name)) {
                            diagnostics.error("KDR2201", CompilerStage.SEMANTIC, "Duplicate component '${decl.name}'.", decl.span)
                        } else {
                            components[decl.name] = decl
                        }
                        registerExport(KodraLangSymbol(decl.name, "component", "Component", false, false, decl.visibility, decl.isExported, normPath))
                    }
                    is KodraDecl.PlatformBlockDecl -> {
                        if (decl.platformName.lowercase() !in VALID_PLATFORMS) {
                            diagnostics.warning(
                                code = "KDR2207",
                                stage = CompilerStage.SEMANTIC,
                                message = "Unknown platform block target '${decl.platformName}'. Expected 'android', 'ios', or 'shared'.",
                                span = decl.span
                            )
                        }
                        decl.declarations.forEach { visitTopDecl(it, insidePlatform = true) }
                    }
                }
            }

            lf.declarations.forEach { visitTopDecl(it) }
        }

        // Pass 2: Validate import/export visibility across `.kod` files
        langFiles.forEach { lf ->
            val normFrom = KodraFileFormats.normalizePath(lf.file)
            lf.imports.forEach { imp ->
                val resolved = KodraSourceDiscovery.resolveImport(imp.source, normFrom, projectFiles, modules, lockfile)
                if (resolved.kind == ImportKind.RELATIVE || resolved.kind == ImportKind.PROJECT || resolved.kind == ImportKind.MODULE) {
                    val targetPath = resolved.targetPath
                    if (targetPath != null && fileMap.containsKey(targetPath)) {
                        val targetExports = exportsByFile[targetPath].orEmpty()
                        imp.namedItems.forEach { item ->
                            val sym = targetExports[item.name]
                            if (sym == null) {
                                diagnostics.error(
                                    code = "KDR2203",
                                    stage = CompilerStage.SEMANTIC,
                                    message = "Symbol '${item.name}' is not exported by '$targetPath'.",
                                    span = item.span,
                                    hint = "Mark '${item.name}' with 'export' or 'pub' in '$targetPath'."
                                )
                            }
                        }
                    }
                }
            }
        }

        // Pass 3: Inheritance & interface contract checks
        types.values.forEach { decl ->
            when (decl) {
                is KodraDecl.ClassDecl -> {
                    decl.extendsType?.let { ext ->
                        val baseName = ext.baseName()
                        val baseDecl = types[baseName]
                        when {
                            baseDecl == null -> diagnostics.error(
                                "KDR2204", CompilerStage.SEMANTIC,
                                "Unknown superclass '$baseName' extended by class '${decl.name}'.", ext.span
                            )
                            baseDecl !is KodraDecl.ClassDecl -> diagnostics.error(
                                "KDR2205", CompilerStage.SEMANTIC,
                                "Class '${decl.name}' cannot extend non-class '$baseName'.", ext.span
                            )
                        }
                    }
                    checkImplements(decl.name, decl.implementsTypes, decl.methods.map { it.name }.toSet(), types, decl.span, diagnostics)
                }
                is KodraDecl.StructDecl -> {
                    checkImplements(decl.name, decl.implementsTypes, decl.methods.map { it.name }.toSet(), types, decl.span, diagnostics)
                }
                else -> Unit
            }
        }

        // Pass 4: Type-check declarations, function bodies, statements, and expressions
        val rootScope = Scope(null)
        globalVars.forEach { (k, v) -> rootScope.define(v) }
        functions.forEach { (k, fn) ->
            rootScope.define(KodraLangSymbol(k, "fn", fn.returnType?.baseName() ?: "void", false, false, fn.visibility, fn.isExported, ""))
        }
        types.keys.forEach { tName ->
            rootScope.define(KodraLangSymbol(tName, "type", tName, false, false, KodraVisibility.PUBLIC, true, ""))
        }
        screens.keys.forEach { sName ->
            rootScope.define(KodraLangSymbol(sName, "screen", "Screen", false, false, KodraVisibility.PUBLIC, true, ""))
        }
        components.keys.forEach { cName ->
            rootScope.define(KodraLangSymbol(cName, "component", "Component", false, false, KodraVisibility.PUBLIC, true, ""))
        }
        BUILTIN_SYMBOLS.forEach { b ->
            rootScope.define(KodraLangSymbol(b, "builtin", null, true, false, KodraVisibility.PUBLIC, true, ""))
        }

        val checker = TypeChecker(rootScope, types, enumEntries, diagnostics)
        langFiles.forEach { lf ->
            lf.declarations.forEach { decl -> checker.checkTopDecl(decl) }
        }

        return KodraLangSymbolTable(
            files = fileMap,
            exportsByFile = exportsByFile,
            types = types,
            functions = functions,
            stateVars = stateVars,
            screens = screens,
            components = components,
            enumEntries = enumEntries
        )
    }

    private fun registerType(
        name: String,
        decl: KodraDecl,
        types: MutableMap<String, KodraDecl>,
        diagnostics: DiagnosticBag
    ) {
        if (types.containsKey(name)) {
            diagnostics.error("KDR2201", CompilerStage.SEMANTIC, "Duplicate type declaration '$name'.", decl.span)
        } else {
            types[name] = decl
        }
    }

    private fun checkDuplicateMembers(
        owner: String,
        fieldNames: List<String>,
        methodNames: List<String>,
        span: com.kodra.ide.compiler.diagnostics.SourceSpan,
        diagnostics: DiagnosticBag
    ) {
        val seenFields = mutableSetOf<String>()
        fieldNames.forEach { f ->
            if (!seenFields.add(f)) {
                diagnostics.error("KDR2202", CompilerStage.SEMANTIC, "Duplicate field '$f' in '$owner'.", span)
            }
        }
        val seenMethods = mutableSetOf<String>()
        methodNames.forEach { m ->
            if (!seenMethods.add(m)) {
                diagnostics.error("KDR2202", CompilerStage.SEMANTIC, "Duplicate method '$m' in '$owner'.", span)
            }
        }
    }

    private fun checkImplements(
        ownerName: String,
        ifaceRefs: List<KodraTypeRef>,
        implementedMethods: Set<String>,
        types: Map<String, KodraDecl>,
        ownerSpan: com.kodra.ide.compiler.diagnostics.SourceSpan,
        diagnostics: DiagnosticBag
    ) {
        ifaceRefs.forEach { ref ->
            val name = ref.baseName()
            val target = types[name]
            when {
                target == null -> diagnostics.error(
                    "KDR2204", CompilerStage.SEMANTIC,
                    "Unknown interface '$name' implemented by '$ownerName'.", ref.span
                )
                target !is KodraDecl.InterfaceDecl -> diagnostics.error(
                    "KDR2205", CompilerStage.SEMANTIC,
                    "'$ownerName' cannot implement non-interface '$name'.", ref.span
                )
                else -> {
                    target.members.forEach { member ->
                        if (member.body == null && member.exprBody == null && member.name !in implementedMethods) {
                            diagnostics.error(
                                "KDR2206", CompilerStage.SEMANTIC,
                                "'$ownerName' does not implement required method '${member.name}' from interface '$name'.",
                                ownerSpan
                            )
                        }
                    }
                }
            }
        }
    }

    private class Scope(val parent: Scope?) {
        private val symbols = linkedMapOf<String, KodraLangSymbol>()
        fun define(sym: KodraLangSymbol) { symbols[sym.name] = sym }
        fun resolve(name: String): KodraLangSymbol? = symbols[name] ?: parent?.resolve(name)
    }

    private data class InferredType(val name: String?, val nullable: Boolean = false) {
        companion object {
            val UNKNOWN = InferredType(null, true)
            val INT = InferredType("int", false)
            val FLOAT = InferredType("float", false)
            val STRING = InferredType("string", false)
            val CHAR = InferredType("char", false)
            val BOOL = InferredType("boolean", false)
            val NULL = InferredType("null", true)
            val VOID = InferredType("void", false)
        }
    }

    private class TypeChecker(
        private var scope: Scope,
        private val types: Map<String, KodraDecl>,
        private val enumEntries: Map<String, Set<String>>,
        private val diagnostics: DiagnosticBag
    ) {
        private var inAsyncFn = false
        private var currentReturnType: KodraTypeRef? = null

        fun checkTopDecl(decl: KodraDecl) {
            when (decl) {
                is KodraDecl.VarDecl -> checkVarDecl(decl, addToScope = false)
                is KodraDecl.StateDecl -> decl.initializer?.let { init ->
                    val initType = checkExpr(init)
                    checkAssignable(decl.name, decl.type, initType, init.span)
                }
                is KodraDecl.FnDecl -> checkFnDecl(decl)
                is KodraDecl.StructDecl -> {
                    val classScope = Scope(scope)
                    decl.fields.forEach { f ->
                        classScope.define(KodraLangSymbol(f.name, "field", f.type?.baseName(), f.type?.isNullable() ?: false, f.isMutable, f.visibility, false, ""))
                    }
                    withScope(classScope) { decl.methods.forEach { checkFnDecl(it) } }
                }
                is KodraDecl.ClassDecl -> {
                    val classScope = Scope(scope)
                    decl.fields.forEach { f ->
                        classScope.define(KodraLangSymbol(f.name, "field", f.type?.baseName(), f.type?.isNullable() ?: false, f.isMutable, f.visibility, false, ""))
                    }
                    withScope(classScope) { decl.methods.forEach { checkFnDecl(it) } }
                }
                is KodraDecl.ScreenDecl -> {
                    val sScope = Scope(scope)
                    decl.params.forEach { p ->
                        sScope.define(KodraLangSymbol(p.name, "param", p.type?.baseName(), p.type?.isNullable() ?: false, false, KodraVisibility.INTERNAL, false, ""))
                    }
                    withScope(sScope) { checkBlock(decl.body) }
                }
                is KodraDecl.ComponentDecl -> {
                    val cScope = Scope(scope)
                    decl.params.forEach { p ->
                        cScope.define(KodraLangSymbol(p.name, "param", p.type?.baseName(), p.type?.isNullable() ?: false, false, KodraVisibility.INTERNAL, false, ""))
                    }
                    withScope(cScope) { checkBlock(decl.body) }
                }
                is KodraDecl.ComputedDecl -> {
                    val exprType = checkExpr(decl.expression)
                    checkAssignable(decl.name, decl.type, exprType, decl.expression.span)
                }
                is KodraDecl.AppDecl -> Unit
                is KodraDecl.PlatformBlockDecl -> decl.declarations.forEach { checkTopDecl(it) }
                is KodraDecl.InterfaceDecl,
                is KodraDecl.EnumDecl,
                is KodraDecl.TypeAliasDecl -> Unit
            }
        }

        private fun checkFnDecl(fn: KodraDecl.FnDecl) {
            val prevAsync = inAsyncFn
            val prevRet = currentReturnType
            inAsyncFn = fn.isAsync
            currentReturnType = fn.returnType
            val fnScope = Scope(scope)
            fn.params.forEach { p ->
                fnScope.define(KodraLangSymbol(p.name, "param", p.type?.baseName(), p.type?.isNullable() ?: false, false, KodraVisibility.INTERNAL, false, ""))
                p.defaultValue?.let { dv -> checkAssignable(p.name, p.type, checkExpr(dv), dv.span) }
            }
            withScope(fnScope) {
                fn.body?.let { checkBlock(it) }
                fn.exprBody?.let { expr ->
                    val exprType = checkExpr(expr)
                    checkReturnAssignable(fn.name, fn.returnType, exprType, expr.span)
                }
            }
            inAsyncFn = prevAsync
            currentReturnType = prevRet
        }

        private fun checkVarDecl(decl: KodraDecl.VarDecl, addToScope: Boolean) {
            val initType = decl.initializer?.let { checkExpr(it) }
            if (initType != null) {
                checkAssignable(decl.name, decl.type, initType, decl.initializer.span)
            }
            if (addToScope) {
                val resolvedName = decl.type?.baseName() ?: initType?.name
                val nullable = decl.type?.isNullable() ?: (initType == InferredType.NULL)
                scope.define(KodraLangSymbol(decl.name, if (decl.isConst) "const" else if (decl.isMutable) "var" else "let", resolvedName, nullable, decl.isMutable, decl.visibility, decl.isExported, ""))
            }
        }

        private fun checkBlock(block: KodraStmt.Block) {
            withScope(Scope(scope)) {
                // Pre-register local functions and state/computed symbols so UI handlers can reference them in any order
                block.statements.forEach { s ->
                    when (s) {
                        is KodraStmt.FnStmt -> scope.define(
                            KodraLangSymbol(s.decl.name, "fn", s.decl.returnType?.baseName() ?: "void", false, false, s.decl.visibility, false, "")
                        )
                        is KodraStmt.VarStmt -> if (s.decl.isMutable) scope.define(
                            KodraLangSymbol(s.decl.name, "state", s.decl.type?.baseName(), s.decl.type?.isNullable() ?: false, true, s.decl.visibility, false, "")
                        )
                        is KodraStmt.ComputedStmt -> scope.define(
                            KodraLangSymbol(s.decl.name, "const", s.decl.type?.baseName(), s.decl.type?.isNullable() ?: false, false, s.decl.visibility, false, "")
                        )
                        else -> Unit
                    }
                }
                block.statements.forEach { checkStmt(it) }
            }
        }

        private fun checkStmt(stmt: KodraStmt) {
            when (stmt) {
                is KodraStmt.Block -> checkBlock(stmt)
                is KodraStmt.VarStmt -> checkVarDecl(stmt.decl, addToScope = true)
                is KodraStmt.ComputedStmt -> {
                    val t = checkExpr(stmt.decl.expression)
                    checkAssignable(stmt.decl.name, stmt.decl.type, t, stmt.decl.expression.span)
                    scope.define(
                        KodraLangSymbol(
                            stmt.decl.name,
                            "const",
                            stmt.decl.type?.baseName() ?: t.name,
                            stmt.decl.type?.isNullable() ?: t.nullable,
                            false,
                            stmt.decl.visibility,
                            false,
                            ""
                        )
                    )
                }
                is KodraStmt.FnStmt -> {
                    scope.define(KodraLangSymbol(stmt.decl.name, "fn", stmt.decl.returnType?.baseName() ?: "void", false, false, stmt.decl.visibility, false, ""))
                    checkFnDecl(stmt.decl)
                }
                is KodraStmt.ExprStmt -> checkExpr(stmt.expr)
                is KodraStmt.ReturnStmt -> {
                    val valType = stmt.value?.let { checkExpr(it) } ?: InferredType.VOID
                    checkReturnAssignable("return", currentReturnType, valType, stmt.span)
                }
                is KodraStmt.ThrowStmt -> checkExpr(stmt.value)
                is KodraStmt.BreakStmt, is KodraStmt.ContinueStmt -> Unit
                is KodraStmt.IfStmt -> {
                    checkExpr(stmt.condition)
                    checkStmt(stmt.thenBranch)
                    stmt.elseBranch?.let { checkStmt(it) }
                }
                is KodraStmt.WhileStmt -> {
                    checkExpr(stmt.condition)
                    checkStmt(stmt.body)
                }
                is KodraStmt.ForInStmt -> {
                    checkExpr(stmt.iterable)
                    val loopScope = Scope(scope)
                    loopScope.define(KodraLangSymbol(stmt.variable, "let", null, false, false, KodraVisibility.INTERNAL, false, ""))
                    withScope(loopScope) { checkStmt(stmt.body) }
                }
                is KodraStmt.TryCatchStmt -> {
                    checkBlock(stmt.tryBlock)
                    stmt.catchBlock?.let { cb ->
                        val cScope = Scope(scope)
                        stmt.catchParam?.let { p ->
                            cScope.define(KodraLangSymbol(p, "catch", stmt.catchType?.baseName() ?: "Error", false, false, KodraVisibility.INTERNAL, false, ""))
                        }
                        withScope(cScope) { checkBlock(cb) }
                    }
                    stmt.finallyBlock?.let { checkBlock(it) }
                }
            }
        }

        private fun checkExpr(expr: KodraLangExpr): InferredType = when (expr) {
            is KodraLangExpr.IntLit -> InferredType.INT
            is KodraLangExpr.FloatLit -> InferredType.FLOAT
            is KodraLangExpr.CharLit -> InferredType.CHAR
            is KodraLangExpr.StringLit -> InferredType.STRING
            is KodraLangExpr.StringInterp -> {
                expr.parts.forEach { if (it is KodraStringPart.Expr) checkExpr(it.expr) }
                InferredType.STRING
            }
            is KodraLangExpr.BoolLit -> InferredType.BOOL
            is KodraLangExpr.NullLit -> InferredType.NULL
            is KodraLangExpr.ThisExpr, is KodraLangExpr.SuperExpr, is KodraLangExpr.ErrorExpr -> InferredType.UNKNOWN
            is KodraLangExpr.Ident -> {
                val sym = scope.resolve(expr.name)
                if (sym == null) {
                    diagnostics.error(
                        "KDR3206", CompilerStage.TYPE_CHECK,
                        "Undefined identifier '${expr.name}'.", expr.span
                    )
                    InferredType.UNKNOWN
                } else {
                    InferredType(sym.typeName, sym.nullable)
                }
            }
            is KodraLangExpr.Binary -> {
                val lt = checkExpr(expr.left)
                val rt = checkExpr(expr.right)
                when (expr.op) {
                    "==", "!=", "<", "<=", ">", ">=", "&&", "||" -> InferredType.BOOL
                    "?:" -> InferredType(rt.name ?: lt.name, rt.nullable)
                    "+" -> if (lt == InferredType.STRING || rt == InferredType.STRING) InferredType.STRING else lt
                    else -> lt
                }
            }
            is KodraLangExpr.Unary -> {
                val inner = checkExpr(expr.operand)
                if (expr.op == "!") InferredType.BOOL else inner
            }
            is KodraLangExpr.Await -> {
                if (!inAsyncFn) {
                    diagnostics.error(
                        "KDR3205", CompilerStage.TYPE_CHECK,
                        "'await' can only be used inside an 'async fn'.", expr.span
                    )
                }
                checkExpr(expr.expr)
            }
            is KodraLangExpr.Assign -> {
                if (expr.target is KodraLangExpr.Ident) {
                    val sym = scope.resolve(expr.target.name)
                    if (sym != null && !sym.mutable && (sym.kind == "let" || sym.kind == "const")) {
                        diagnostics.error(
                            "KDR3201", CompilerStage.TYPE_CHECK,
                            "Cannot reassign immutable '${sym.kind}' variable '${sym.name}'.",
                            expr.span,
                            hint = "Declare '${sym.name}' with 'var' if it needs to be reassigned."
                        )
                    } else if (sym == null) {
                        diagnostics.error("KDR3206", CompilerStage.TYPE_CHECK, "Undefined variable '${expr.target.name}'.", expr.target.span)
                    }
                } else {
                    checkExpr(expr.target)
                }
                checkExpr(expr.value)
            }
            is KodraLangExpr.Member -> { checkExpr(expr.target); InferredType.UNKNOWN }
            is KodraLangExpr.Index -> { checkExpr(expr.target); checkExpr(expr.index); InferredType.UNKNOWN }
            is KodraLangExpr.NonNull -> {
                val t = checkExpr(expr.target)
                InferredType(t.name, false)
            }
            is KodraLangExpr.Call -> {
                val calleeType = checkExpr(expr.callee)
                expr.args.forEach { checkExpr(it) }
                InferredType(calleeType.name, calleeType.nullable)
            }
            is KodraLangExpr.ArrayLit -> {
                expr.elements.forEach { checkExpr(it) }
                InferredType("array", false)
            }
            is KodraLangExpr.ObjectLit -> {
                expr.entries.forEach { checkExpr(it.value) }
                InferredType("object", false)
            }
            is KodraLangExpr.Range -> {
                checkExpr(expr.start); checkExpr(expr.end)
                InferredType("array", false)
            }
            is KodraLangExpr.Lambda -> {
                val lScope = Scope(scope)
                expr.params.forEach { p ->
                    lScope.define(KodraLangSymbol(p.name, "param", p.type?.baseName(), p.type?.isNullable() ?: false, false, KodraVisibility.INTERNAL, false, ""))
                }
                withScope(lScope) {
                    expr.body?.let { checkBlock(it) }
                    expr.exprBody?.let { checkExpr(it) }
                }
                InferredType("function", false)
            }
            is KodraLangExpr.IfExpr -> {
                checkExpr(expr.condition)
                val t = checkExpr(expr.thenBranch)
                expr.elseBranch?.let { checkExpr(it) }
                t
            }
            is KodraLangExpr.MatchExpr -> {
                val subjType = checkExpr(expr.subject)
                val hasWildcard = expr.arms.any { it.pattern == null }
                val covered = mutableSetOf<String>()
                var resultType = InferredType.UNKNOWN
                expr.arms.forEach { arm ->
                    val pat = arm.pattern
                    if (pat is KodraLangExpr.Member) covered.add(pat.name)
                    if (pat is KodraLangExpr.Ident) covered.add(pat.name)
                    resultType = checkExpr(arm.body)
                }
                val subjName = subjType.name
                val expectedEntries = if (subjName != null) enumEntries[subjName] else null
                if (expectedEntries != null && !hasWildcard) {
                    val missing = expectedEntries - covered
                    if (missing.isNotEmpty()) {
                        diagnostics.warning(
                            "KDR3207", CompilerStage.TYPE_CHECK,
                            "Non-exhaustive 'match' on enum '$subjName'; missing case(s): ${missing.joinToString()}.",
                            expr.span,
                            hint = "Add the missing enum arms or a wildcard '_' arm."
                        )
                    }
                }
                resultType
            }
            is KodraLangExpr.NamedArg -> checkExpr(expr.value)
        }

        private fun checkAssignable(name: String, declared: KodraTypeRef?, actual: InferredType, span: com.kodra.ide.compiler.diagnostics.SourceSpan) {
            if (declared == null || actual == InferredType.UNKNOWN) return
            val targetName = declared.baseName().lowercase()
            val nullable = declared.isNullable()
            if (actual == InferredType.NULL) {
                if (!nullable && targetName != "any") {
                    diagnostics.error(
                        "KDR3202", CompilerStage.TYPE_CHECK,
                        "Cannot assign 'null' to non-nullable '$name: ${declared.displayName()}'.",
                        span,
                        hint = "Mark the type nullable ('${declared.displayName()}?') or provide a non-null value."
                    )
                }
                return
            }
            val actualName = actual.name?.lowercase() ?: return
            if (!isCompatible(targetName, actualName)) {
                diagnostics.error(
                    "KDR3203", CompilerStage.TYPE_CHECK,
                    "Type mismatch for '$name': expected '${declared.displayName()}' but got '$actualName'.",
                    span
                )
            }
        }

        private fun checkReturnAssignable(context: String, declared: KodraTypeRef?, actual: InferredType, span: com.kodra.ide.compiler.diagnostics.SourceSpan) {
            if (declared == null) return
            val target = declared.baseName().lowercase()
            if (target == "void" || target == "unit") return
            if (actual == InferredType.VOID) {
                diagnostics.error(
                    "KDR3204", CompilerStage.TYPE_CHECK,
                    "Missing return value in '$context': expected '${declared.displayName()}'.",
                    span
                )
                return
            }
            checkAssignable(context, declared, actual, span)
        }

        private fun isCompatible(target: String, actual: String): Boolean {
            if (target == actual || target == "any" || actual == "any") return true
            if (target in setOf("number", "double", "float") && actual in setOf("int", "long", "float", "double", "number")) return true
            if (target == "long" && actual == "int") return true
            if (target == "list" && actual == "array") return true
            if (target == "array" && actual == "list") return true
            if (target == "map" && actual == "object") return true
            if (target == "object" && actual == "map") return true
            if (types.containsKey(actual) && target == actual) return true
            return false
        }

        private fun withScope(next: Scope, block: () -> Unit) {
            val prev = scope
            scope = next
            try { block() } finally { scope = prev }
        }
    }

    private fun KodraTypeRef.baseName(): String = when (this) {
        is KodraTypeRef.Named -> name
        is KodraTypeRef.FunctionType -> "function"
    }

    private fun KodraTypeRef.isNullable(): Boolean = when (this) {
        is KodraTypeRef.Named -> nullable
        is KodraTypeRef.FunctionType -> nullable
    }
}
