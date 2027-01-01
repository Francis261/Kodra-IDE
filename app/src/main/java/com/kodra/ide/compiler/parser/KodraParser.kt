package com.kodra.ide.compiler.parser

import com.kodra.ide.compiler.ast.KodraAction
import com.kodra.ide.compiler.ast.KodraAppConfig
import com.kodra.ide.compiler.ast.KodraComponent
import com.kodra.ide.compiler.ast.KodraExpr
import com.kodra.ide.compiler.ast.KodraFunctionDecl
import com.kodra.ide.compiler.ast.KodraParam
import com.kodra.ide.compiler.ast.KodraProgram
import com.kodra.ide.compiler.ast.KodraScreen
import com.kodra.ide.compiler.ast.KodraStateDecl
import com.kodra.ide.compiler.ast.KodraThemeConfig
import com.kodra.ide.compiler.ast.KodraType
import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan
import com.kodra.ide.language.KodraSpec

/**
 * Parses either a single Kodra file or a multi-file project map (relativePath -> content)
 * into a formal KodraProgram AST while preserving exact source spans.
 */
object KodraParser {

    fun parseProject(
        files: Map<String, String>,
        diagnostics: DiagnosticBag
    ): KodraProgram? {
        val manifestEntry = files.entries.firstOrNull {
            it.key == "kodra.json" || it.key.endsWith("/kodra.json")
        } ?: files.entries.firstOrNull { it.key.endsWith(".kodra") }

        if (manifestEntry == null) {
            diagnostics.error(
                code = "KDR1001",
                stage = CompilerStage.PARSER,
                message = "No 'kodra.json' manifest or '.kodra' source file found in project.",
                span = SourceSpan.unknown("kodra.json"),
                hint = "Create a kodra.json manifest at the project root."
            )
            return null
        }

        val manifestNode = JsonParser(manifestEntry.key, manifestEntry.value, diagnostics).parse()
        val manifestObj = manifestNode as? JsonObject
        if (manifestObj == null) {
            if (manifestNode != null) {
                diagnostics.error(
                    code = "KDR1002",
                    stage = CompilerStage.PARSER,
                    message = "Root of '${manifestEntry.key}' must be a JSON object.",
                    span = manifestNode.span
                )
            }
            return null
        }

        val kodraObj = manifestObj.obj("kodra")
        val specVersion = kodraObj?.string("version") ?: KodraSpec.SPEC_VERSION
        if (kodraObj == null) {
            diagnostics.warning(
                code = "KDR1003",
                stage = CompilerStage.PARSER,
                message = "Missing 'kodra.version' header; defaulting to ${KodraSpec.SPEC_VERSION}.",
                span = manifestObj.span,
                hint = "Add \"kodra\": { \"version\": \"1.0\" } at the top of kodra.json."
            )
        } else if (specVersion !in KodraSpec.SUPPORTED_VERSIONS) {
            diagnostics.warning(
                code = "KDR1004",
                stage = CompilerStage.PARSER,
                message = "Kodra spec version '$specVersion' may not match compiler v${KodraSpec.SPEC_VERSION}.",
                span = kodraObj.span
            )
        }

        val appObj = manifestObj.obj("app")
        if (appObj == null) {
            diagnostics.error(
                code = "KDR1005",
                stage = CompilerStage.PARSER,
                message = "Missing required 'app' configuration object.",
                span = manifestObj.span,
                hint = "Add \"app\": { \"name\": \"My App\", \"package\": \"com.example.myapp\" }."
            )
        }
        val appConfig = KodraAppConfig(
            name = appObj?.string("name") ?: "Untitled Kodra App",
            packageName = appObj?.string("package") ?: "com.example.kodraapp",
            versionName = appObj?.string("versionName") ?: "1.0.0",
            versionCode = appObj?.int("versionCode") ?: 1,
            minSdk = appObj?.int("minSdk") ?: 24,
            startScreen = appObj?.string("startScreen") ?: "home",
            span = appObj?.span ?: manifestObj.span
        )

        val themeObj = manifestObj.obj("theme")
        val theme = KodraThemeConfig(
            primaryColor = themeObj?.string("primary") ?: "#22D3EE",
            secondaryColor = themeObj?.string("secondary") ?: "#818CF8",
            backgroundColor = themeObj?.string("background") ?: "#0B0F14",
            surfaceColor = themeObj?.string("surface") ?: "#151C26",
            darkMode = themeObj?.boolean("darkMode") ?: true,
            span = themeObj?.span ?: manifestObj.span
        )

        val stateList = mutableListOf<KodraStateDecl>()
        val functionsList = mutableListOf<KodraFunctionDecl>()
        val screensList = mutableListOf<KodraScreen>()

        // Inline state, functions, screens in manifest
        parseStateBlock(manifestObj.obj("state"), stateList, diagnostics)
        parseStateArray(manifestObj.arr("state"), stateList, diagnostics)
        parseFunctions(manifestObj.arr("functions"), functionsList, diagnostics)
        manifestObj.arr("screens")?.elements?.forEach { elem ->
            val obj = elem as? JsonObject
            if (obj != null) {
                parseScreen(obj, diagnostics)?.let { screensList.add(it) }
            } else {
                diagnostics.error("KDR1010", CompilerStage.PARSER, "Each entry in 'screens' must be an object.", elem.span)
            }
        }

        // Additional multi-file .kodra sources (screens/*.kodra, logic/*.kodra)
        files.entries
            .filter { it.key != manifestEntry.key && (it.key.endsWith(".kodra") || (it.key.startsWith("screens/") && it.key.endsWith(".json"))) }
            .sortedBy { it.key }
            .forEach { (path, content) ->
                val node = JsonParser(path, content, diagnostics).parse()
                val obj = node as? JsonObject ?: return@forEach
                when {
                    path.startsWith("screens/") || obj.get("components") != null -> {
                        if (obj.arr("screens") != null) {
                            obj.arr("screens")?.elements?.forEach { elem ->
                                (elem as? JsonObject)?.let { sObj ->
                                    parseScreen(sObj, diagnostics)?.let { screensList.add(it) }
                                }
                            }
                        } else {
                            parseScreen(obj, diagnostics)?.let { screensList.add(it) }
                        }
                    }
                    path.startsWith("logic/") || obj.get("functions") != null || obj.get("state") != null -> {
                        parseStateBlock(obj.obj("state"), stateList, diagnostics)
                        parseStateArray(obj.arr("state"), stateList, diagnostics)
                        parseFunctions(obj.arr("functions"), functionsList, diagnostics)
                    }
                    else -> {
                        // Parse any screen/state/function blocks inside standalone .kodra files
                        parseStateBlock(obj.obj("state"), stateList, diagnostics)
                        parseStateArray(obj.arr("state"), stateList, diagnostics)
                        parseFunctions(obj.arr("functions"), functionsList, diagnostics)
                        obj.arr("screens")?.elements?.forEach { elem ->
                            (elem as? JsonObject)?.let { sObj ->
                                parseScreen(sObj, diagnostics)?.let { screensList.add(it) }
                            }
                        }
                    }
                }
            }

        // Also validate build.kodra.json if present for syntax errors
        files["build.kodra.json"]?.let { buildJson ->
            val node = JsonParser("build.kodra.json", buildJson, diagnostics).parse()
            if (node != null && node !is JsonObject) {
                diagnostics.error("KDR1015", CompilerStage.PARSER, "build.kodra.json must contain a root JSON object.", node.span)
            }
        }

        val resolvedApp = if (appObj?.string("startScreen") == null && screensList.isNotEmpty() && screensList.none { it.id == "home" }) {
            appConfig.copy(startScreen = screensList.first().id)
        } else {
            appConfig
        }

        return KodraProgram(
            specVersion = specVersion,
            app = resolvedApp,
            theme = theme,
            state = stateList,
            functions = functionsList,
            screens = screensList,
            span = manifestObj.span
        )
    }

    private fun parseStateBlock(
        obj: JsonObject?,
        out: MutableList<KodraStateDecl>,
        diagnostics: DiagnosticBag
    ) {
        if (obj == null) return
        obj.properties.forEach { prop ->
            when (val value = prop.value) {
                is JsonObject -> {
                    val explicitType = KodraType.fromSpec(value.string("type"))
                    val initNode = value["initial"] ?: value["value"] ?: value["default"]
                    val initExpr = if (initNode != null) parseExprNode(initNode) else defaultExprFor(explicitType, value.span)
                    val resolvedType = if (explicitType != KodraType.UNKNOWN) explicitType else inferNodeType(initNode)
                    out.add(KodraStateDecl(prop.key, resolvedType, initExpr, prop.keySpan))
                }
                else -> {
                    val expr = parseExprNode(value)
                    out.add(KodraStateDecl(prop.key, inferNodeType(value), expr, prop.keySpan))
                }
            }
        }
    }

    private fun parseStateArray(
        arr: JsonArray?,
        out: MutableList<KodraStateDecl>,
        diagnostics: DiagnosticBag
    ) {
        if (arr == null) return
        arr.elements.forEach { elem ->
            val obj = elem as? JsonObject
            if (obj == null) {
                diagnostics.error("KDR1020", CompilerStage.PARSER, "State declaration must be an object.", elem.span)
                return@forEach
            }
            val name = obj.string("name")
            if (name.isNullOrBlank()) {
                diagnostics.error("KDR1021", CompilerStage.PARSER, "State declaration is missing 'name'.", obj.span)
                return@forEach
            }
            val explicitType = KodraType.fromSpec(obj.string("type"))
            val initNode = obj["initial"] ?: obj["value"] ?: obj["default"]
            val initExpr = if (initNode != null) parseExprNode(initNode) else defaultExprFor(explicitType, obj.span)
            val type = if (explicitType != KodraType.UNKNOWN) explicitType else inferNodeType(initNode)
            out.add(KodraStateDecl(name, type, initExpr, obj.span))
        }
    }

    private fun parseFunctions(
        arr: JsonArray?,
        out: MutableList<KodraFunctionDecl>,
        diagnostics: DiagnosticBag
    ) {
        if (arr == null) return
        arr.elements.forEach { elem ->
            val obj = elem as? JsonObject
            if (obj == null) {
                diagnostics.error("KDR1022", CompilerStage.PARSER, "Function declaration must be an object.", elem.span)
                return@forEach
            }
            val name = obj.string("name")
            if (name.isNullOrBlank()) {
                diagnostics.error("KDR1023", CompilerStage.PARSER, "Function declaration is missing 'name'.", obj.span)
                return@forEach
            }
            val params = obj.arr("params")?.elements?.mapNotNull { p ->
                val pObj = p as? JsonObject ?: return@mapNotNull null
                val pName = pObj.string("name") ?: return@mapNotNull null
                KodraParam(pName, KodraType.fromSpec(pObj.string("type")), pObj.span)
            } ?: emptyList()
            val returnType = KodraType.fromSpec(obj.string("returns") ?: "void")
            val actions = obj.arr("actions")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList()
            out.add(KodraFunctionDecl(name, params, returnType, actions, obj.span))
        }
    }

    private fun parseScreen(obj: JsonObject, diagnostics: DiagnosticBag): KodraScreen? {
        val id = obj.string("id")
        if (id.isNullOrBlank()) {
            diagnostics.error(
                code = "KDR1030",
                stage = CompilerStage.PARSER,
                message = "Screen object is missing required string property 'id'.",
                span = obj.span,
                hint = "Add \"id\": \"home\"."
            )
            return null
        }
        val title = obj.string("title") ?: id.replaceFirstChar { it.uppercase() }
        val scrollable = obj.boolean("scrollable") ?: true
        val padding = obj.int("padding") ?: 16
        val compArr = obj.arr("components")
        if (compArr == null) {
            diagnostics.warning(
                code = "KDR1031",
                stage = CompilerStage.PARSER,
                message = "Screen '$id' has no 'components' array.",
                span = obj.span
            )
        }
        val components = compArr?.elements?.mapNotNull { elem ->
            val cObj = elem as? JsonObject
            if (cObj == null) {
                diagnostics.error("KDR1032", CompilerStage.PARSER, "Component must be a JSON object.", elem.span)
                null
            } else {
                parseComponent(cObj, diagnostics)
            }
        } ?: emptyList()
        return KodraScreen(id, title, scrollable, padding, components, obj.span)
    }

    private fun parseComponent(obj: JsonObject, diagnostics: DiagnosticBag): KodraComponent {
        val type = obj.string("type") ?: run {
            diagnostics.error(
                code = "KDR1040",
                stage = CompilerStage.PARSER,
                message = "Component is missing required 'type' property.",
                span = obj.span,
                hint = "Valid types: ${KodraSpec.components.joinToString { it.type }}."
            )
            "unknown"
        }
        val actionNode = obj["action"] ?: obj["onClick"]
        val children = obj.arr("children")?.elements?.mapNotNull { child ->
            (child as? JsonObject)?.let { parseComponent(it, diagnostics) }
        } ?: emptyList()
        val items = obj.arr("items")?.elements?.map { parseExprNode(it) } ?: emptyList()

        return KodraComponent(
            type = type,
            id = obj.string("id"),
            text = obj["text"]?.let { parseExprNode(it) },
            value = obj["value"]?.let { parseExprNode(it) },
            placeholder = obj.string("placeholder"),
            binding = obj.string("binding") ?: obj.string("bind"),
            variant = obj.string("variant"),
            color = obj.string("color"),
            icon = obj.string("icon"),
            sizeSp = obj.int("size"),
            spacingDp = obj.int("spacing"),
            paddingDp = obj.int("padding"),
            heightDp = obj.int("height"),
            visibleIf = obj["visibleIf"]?.let { parseExprNode(it) },
            items = items,
            action = actionNode?.let { parseAction(it, diagnostics) },
            children = children,
            span = obj.span
        )
    }

    private fun parseAction(node: JsonNode, diagnostics: DiagnosticBag): KodraAction {
        if (node is JsonArray) {
            return KodraAction.Sequence(node.elements.map { parseAction(it, diagnostics) }, node.span)
        }
        val obj = node as? JsonObject
        if (obj == null) {
            diagnostics.error("KDR1050", CompilerStage.PARSER, "Action must be an object or array of actions.", node.span)
            return KodraAction.NoOp(node.span)
        }
        val type = obj.string("type")
        if (type == null) {
            diagnostics.error("KDR1051", CompilerStage.PARSER, "Action object is missing 'type'.", obj.span)
            return KodraAction.NoOp(obj.span)
        }
        return when (type) {
            "navigate" -> KodraAction.Navigate(
                targetScreen = obj.string("screen") ?: obj.string("target") ?: "",
                span = obj.span
            )
            "back" -> KodraAction.Back(obj.span)
            "setState" -> KodraAction.SetState(
                variable = obj.string("var") ?: obj.string("variable") ?: obj.string("name") ?: "",
                value = obj["value"]?.let { parseExprNode(it) } ?: KodraExpr.NullLit(obj.span),
                span = obj.span
            )
            "increment" -> KodraAction.Increment(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                by = obj["by"]?.let { parseExprNode(it) } ?: KodraExpr.NumberLit(1.0, isInt = true, span = obj.span),
                span = obj.span
            )
            "decrement" -> KodraAction.Decrement(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                by = obj["by"]?.let { parseExprNode(it) } ?: KodraExpr.NumberLit(1.0, isInt = true, span = obj.span),
                span = obj.span
            )
            "toggle" -> KodraAction.Toggle(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                span = obj.span
            )
            "showAlert" -> KodraAction.ShowAlert(
                title = obj.string("title") ?: "Alert",
                message = obj["message"]?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                span = obj.span
            )
            "resetState" -> KodraAction.ResetState(obj.span)
            "call" -> KodraAction.CallFunction(
                name = obj.string("function") ?: obj.string("name") ?: "",
                span = obj.span
            )
            "if" -> KodraAction.Conditional(
                condition = obj["condition"]?.let { parseExprNode(it) } ?: KodraExpr.BoolLit(false, obj.span),
                thenActions = obj.arr("then")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                elseActions = obj.arr("else")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            "sequence" -> KodraAction.Sequence(
                actions = obj.arr("actions")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            else -> {
                diagnostics.error(
                    code = "KDR1052",
                    stage = CompilerStage.PARSER,
                    message = "Unknown action type '$type'.",
                    span = obj.span,
                    hint = "Valid actions: ${KodraSpec.actions.joinToString { it.type }}."
                )
                KodraAction.NoOp(obj.span)
            }
        }
    }

    fun parseExprNode(node: JsonNode): KodraExpr = when (node) {
        is JsonString -> parseStringOrExpr(node.value, node.span)
        is JsonNumber -> KodraExpr.NumberLit(node.value, node.isInteger, node.span)
        is JsonBoolean -> KodraExpr.BoolLit(node.value, node.span)
        is JsonNull -> KodraExpr.NullLit(node.span)
        is JsonArray -> KodraExpr.ArrayLit(node.elements.map { parseExprNode(it) }, node.span)
        is JsonObject -> {
            // Support structured expression objects { "op": "+", "left": ..., "right": ... }
            val op = node.string("op")
            val left = node["left"]
            val right = node["right"]
            val ref = node.string("ref")
            when {
                ref != null -> KodraExpr.StateRef(ref, node.span)
                op != null && left != null && right != null ->
                    KodraExpr.Binary(op, parseExprNode(left), parseExprNode(right), node.span)
                op != null && left != null ->
                    KodraExpr.Unary(op, parseExprNode(left), node.span)
                else -> KodraExpr.StringLit(JsonFormatter.render(node, 0), node.span)
            }
        }
    }

    /**
     * Parses template strings ("Hello ${name}") and standalone expressions ("${count} + 1").
     */
    private fun parseStringOrExpr(raw: String, span: SourceSpan): KodraExpr {
        if (!raw.contains("\${")) return KodraExpr.StringLit(raw, span)

        val trimmed = raw.trim()
        // Pure expression like "${count} + 1" or "${isReady}" or "${a} > 5"
        if (trimmed.startsWith("\${") && trimmed.endsWith("}") && trimmed.count { it == '$' } == 1 && !trimmed.contains(' ')) {
            val varName = trimmed.substring(2, trimmed.length - 1).trim()
            if (varName.isNotEmpty()) return KodraExpr.StateRef(varName, span)
        }

        // Check simple binary expression with operators outside quotes
        val exprParsed = tryParseSimpleBinary(trimmed, span)
        if (exprParsed != null) return exprParsed

        // Otherwise string template interpolation
        val parts = mutableListOf<KodraExpr>()
        var idx = 0
        while (idx < raw.length) {
            val start = raw.indexOf("\${", idx)
            if (start < 0) {
                parts.add(KodraExpr.StringLit(raw.substring(idx), span))
                break
            }
            if (start > idx) {
                parts.add(KodraExpr.StringLit(raw.substring(idx, start), span))
            }
            val end = raw.indexOf('}', start + 2)
            if (end < 0) {
                parts.add(KodraExpr.StringLit(raw.substring(start), span))
                break
            }
            val exprText = raw.substring(start + 2, end).trim()
            parts.add(KodraExpr.StateRef(exprText, span))
            idx = end + 1
        }
        return KodraExpr.Template(raw, parts, span)
    }

    private fun tryParseSimpleBinary(text: String, span: SourceSpan): KodraExpr? {
        val ops = listOf("||", "&&", "==", "!=", ">=", "<=", ">", "<", "+", "-", "*", "/")
        if (!text.startsWith("\${") && !text.startsWith("!")) return null
        // Avoid mis-parsing prose sentences that happen to contain a hyphen or slash
        val candidate = text.trim()
        if (candidate.startsWith("!")) {
            val inner = candidate.drop(1).trim()
            if (inner.startsWith("\${") && inner.endsWith("}")) {
                val name = inner.substring(2, inner.length - 1).trim()
                return KodraExpr.Unary("!", KodraExpr.StateRef(name, span), span)
            }
        }
        for (op in ops) {
            val token = " $op "
            val splitIdx = candidate.indexOf(token)
            if (splitIdx > 0) {
                val lText = candidate.substring(0, splitIdx).trim()
                val rText = candidate.substring(splitIdx + token.length).trim()
                val left = parseAtom(lText, span) ?: continue
                val right = parseAtom(rText, span) ?: continue
                return KodraExpr.Binary(op, left, right, span)
            }
        }
        return null
    }

    private fun parseAtom(raw: String, span: SourceSpan): KodraExpr? {
        val t = raw.trim()
        return when {
            t.startsWith("\${") && t.endsWith("}") ->
                KodraExpr.StateRef(t.substring(2, t.length - 1).trim(), span)
            t == "true" -> KodraExpr.BoolLit(true, span)
            t == "false" -> KodraExpr.BoolLit(false, span)
            t == "null" -> KodraExpr.NullLit(span)
            t.toDoubleOrNull() != null ->
                KodraExpr.NumberLit(t.toDouble(), !t.contains('.'), span)
            t.startsWith("'") && t.endsWith("'") ->
                KodraExpr.StringLit(t.substring(1, t.length - 1), span)
            else -> null
        }
    }

    private fun inferNodeType(node: JsonNode?): KodraType = when (node) {
        is JsonString -> KodraType.STRING
        is JsonNumber -> if (node.isInteger) KodraType.INT else KodraType.NUMBER
        is JsonBoolean -> KodraType.BOOLEAN
        is JsonArray -> KodraType.ARRAY
        is JsonObject -> KodraType.OBJECT
        else -> KodraType.UNKNOWN
    }

    private fun defaultExprFor(type: KodraType, span: SourceSpan): KodraExpr = when (type) {
        KodraType.STRING, KodraType.COLOR -> KodraExpr.StringLit("", span)
        KodraType.INT -> KodraExpr.NumberLit(0.0, true, span)
        KodraType.NUMBER -> KodraExpr.NumberLit(0.0, false, span)
        KodraType.BOOLEAN -> KodraExpr.BoolLit(false, span)
        KodraType.ARRAY -> KodraExpr.ArrayLit(emptyList(), span)
        else -> KodraExpr.NullLit(span)
    }
}
