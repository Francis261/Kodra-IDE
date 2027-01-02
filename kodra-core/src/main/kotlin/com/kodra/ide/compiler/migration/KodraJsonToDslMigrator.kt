package com.kodra.ide.compiler.migration

import com.kodra.ide.compiler.ast.KodraAction
import com.kodra.ide.compiler.ast.KodraComponent
import com.kodra.ide.compiler.ast.KodraExpr
import com.kodra.ide.compiler.ast.KodraProgram
import com.kodra.ide.compiler.ast.KodraType
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.parser.KodraParser
import com.kodra.ide.core.KodraTomlManifest

data class DslMigrationResult(
    val files: Map<String, String>,
    val convertedModels: Int,
    val convertedEnums: Int,
    val convertedStateVars: Int,
    val convertedFunctions: Int,
    val convertedScreens: Int,
    val warnings: List<String>,
    val diagnostics: DiagnosticBag
) {
    val succeeded: Boolean get() = !diagnostics.hasErrors && files.isNotEmpty()

    fun summary(): String = buildString {
        appendLine("Migrated JSON project to native Kodra DSL (${files.size} files):")
        appendLine("  Models: $convertedModels | Enums: $convertedEnums | State: $convertedStateVars")
        appendLine("  Functions: $convertedFunctions | Screens: $convertedScreens")
        files.keys.sorted().forEach { appendLine("  + $it") }
        if (warnings.isNotEmpty()) {
            appendLine("Warnings (${warnings.size}):")
            warnings.forEach { appendLine("  - $it") }
        }
    }
}

/**
 * AST-based migrator converting legacy `kodra.json` projects into pure native
 * `kodra.toml` + `.kod` source files (`src/main.kod`, `src/models.kod`, `src/logic.kod`, `src/screens/<id>.kod`).
 *
 * Non-destructive: returns a new file map without deleting or overwriting caller inputs.
 */
object KodraJsonToDslMigrator {

    fun migrate(legacyFiles: Map<String, String>): DslMigrationResult {
        val diagnostics = DiagnosticBag()
        val warnings = mutableListOf<String>()
        val program = KodraParser.parseProject(legacyFiles, diagnostics)
            ?: return DslMigrationResult(
                files = emptyMap(),
                convertedModels = 0,
                convertedEnums = 0,
                convertedStateVars = 0,
                convertedFunctions = 0,
                convertedScreens = 0,
                warnings = listOf("Failed to parse legacy JSON project."),
                diagnostics = diagnostics
            )

        return migrateProgram(program, warnings, diagnostics)
    }

    fun migrateProgram(
        program: KodraProgram,
        warnings: MutableList<String> = mutableListOf(),
        diagnostics: DiagnosticBag = DiagnosticBag()
    ): DslMigrationResult {
        val out = linkedMapOf<String, String>()

        out["kodra.toml"] = KodraTomlManifest.serialize(
            name = program.app.name,
            packageName = program.app.packageName,
            version = program.app.versionName,
            startScreen = program.app.startScreen,
            entry = "src/main.kod",
            primaryColor = program.theme.primaryColor,
            secondaryColor = program.theme.secondaryColor,
            backgroundColor = program.theme.backgroundColor,
            surfaceColor = program.theme.surfaceColor,
            darkMode = program.theme.darkMode,
            bottomNav = program.bottomNav.map { Triple(it.label, it.screenId, it.icon) },
            minSdk = program.app.minSdk
        )

        if (program.models.isNotEmpty() || program.enums.isNotEmpty()) {
            out["src/models.kod"] = buildString {
                appendLine("// Auto-migrated data models and enums")
                program.enums.forEach { enumDecl ->
                    appendLine()
                    appendLine("export enum ${enumDecl.name} {")
                    enumDecl.values.forEach { v -> appendLine("    $v,") }
                    appendLine("}")
                }
                program.models.forEach { model ->
                    appendLine()
                    appendLine("export struct ${model.name} {")
                    model.fields.forEach { f ->
                        val q = if (f.nullable) "?" else ""
                        appendLine("    ${f.name}: ${typeName(f.type)}$q")
                    }
                    appendLine("}")
                }
            }
        }

        if (program.state.isNotEmpty() || program.functions.isNotEmpty()) {
            out["src/logic.kod"] = buildString {
                appendLine("// Auto-migrated reactive state and business logic")
                program.state.forEach { s ->
                    val q = if (s.nullable) "?" else ""
                    val tName = s.rawType ?: typeName(s.type)
                    appendLine("export state ${s.name}: $tName$q = ${emitExpr(s.initialValue)}")
                }
                program.functions.forEach { fn ->
                    appendLine()
                    val params = fn.params.joinToString(", ") { p ->
                        val q = if (p.nullable) "?" else ""
                        "${p.name}: ${typeName(p.type)}$q"
                    }
                    val ret = if (fn.returnType != KodraType.VOID && fn.returnType != KodraType.UNKNOWN) {
                        ": ${typeName(fn.returnType)}"
                    } else ""
                    appendLine("export fun ${fn.name}($params)$ret {")
                    fn.actions.forEach { act -> emitAction(act, 1, this, warnings) }
                    appendLine("}")
                }
            }
        }

        program.screens.forEach { screen ->
            val screenId = screen.id.lowercase().replace(Regex("[^a-z0-9_]"), "_")
            val screenName = screen.id.replaceFirstChar { it.uppercase() }
                .replace(Regex("[^A-Za-z0-9_]"), "")
            out["src/screens/$screenId.kod"] = buildString {
                appendLine("// Auto-migrated screen: ${screen.title}")
                if (program.state.isNotEmpty() || program.functions.isNotEmpty()) {
                    appendLine("import \"../logic\"")
                    appendLine()
                }
                appendLine("export screen $screenName {")
                screen.components.forEach { c -> emitComponent(c, 1, this, warnings) }
                appendLine("}")
            }
        }

        val appSymbol = program.app.name.replace(Regex("[^A-Za-z0-9]"), "").ifEmpty { "KodraApp" }
        val startSymbol = program.app.startScreen.replaceFirstChar { it.uppercase() }
            .replace(Regex("[^A-Za-z0-9_]"), "").ifEmpty { "Home" }
        out["src/main.kod"] = buildString {
            appendLine("// Native Kodra entry point — migrated from kodra.json")
            if (program.models.isNotEmpty() || program.enums.isNotEmpty()) {
                appendLine("import \"./models\"")
            }
            if (program.state.isNotEmpty() || program.functions.isNotEmpty()) {
                appendLine("import \"./logic\"")
            }
            program.screens.forEach { s ->
                val sid = s.id.lowercase().replace(Regex("[^a-z0-9_]"), "_")
                appendLine("import \"./screens/$sid\"")
            }
            appendLine()
            appendLine("app $appSymbol {")
            appendLine("    start $startSymbol")
            if (program.bottomNav.isNotEmpty()) {
                appendLine("    navigation {")
                program.bottomNav.forEach { nav ->
                    val target = nav.screenId.replaceFirstChar { it.uppercase() }
                        .replace(Regex("[^A-Za-z0-9_]"), "")
                    appendLine("        screen $target(label = \"${escape(nav.label)}\", icon = \"${escape(nav.icon)}\")")
                }
                appendLine("    }")
            }
            appendLine("}")
        }

        if (program.onAppStart.isNotEmpty()) {
            warnings.add("onAppStart lifecycle actions were not emitted automatically; move them into an init function in src/logic.kod.")
        }

        return DslMigrationResult(
            files = out,
            convertedModels = program.models.size,
            convertedEnums = program.enums.size,
            convertedStateVars = program.state.size,
            convertedFunctions = program.functions.size,
            convertedScreens = program.screens.size,
            warnings = warnings,
            diagnostics = diagnostics
        )
    }

    private fun emitComponent(
        c: KodraComponent,
        indent: Int,
        sb: StringBuilder,
        warnings: MutableList<String>
    ) {
        val pad = "    ".repeat(indent)
        val args = mutableListOf<String>()
        c.text?.let { args.add("text = ${emitExpr(it)}") }
        c.value?.let { args.add("value = ${emitExpr(it)}") }
        c.placeholder?.let { args.add("placeholder = \"${escape(it)}\"") }
        c.binding?.let { args.add("binding = $it") }
        c.variant?.let { args.add("variant = \"${escape(it)}\"") }
        c.color?.let { args.add("color = \"${escape(it)}\"") }
        c.icon?.let { args.add("icon = \"${escape(it)}\"") }
        c.sizeSp?.let { args.add("size = $it") }
        c.spacingDp?.let { args.add("spacing = $it") }
        c.paddingDp?.let { args.add("padding = $it") }
        c.heightDp?.let { args.add("height = $it") }
        c.minValue?.let { args.add("min = $it") }
        c.maxValue?.let { args.add("max = $it") }
        c.columns?.let { args.add("columns = $it") }
        c.visibleIf?.let { args.add("visibleIf = ${emitExpr(it)}") }
        if (c.items.isNotEmpty()) {
            args.add("items = [${c.items.joinToString(", ") { emitExpr(it) }}]")
        }

        val argList = args.joinToString(", ")
        val hasBlock = c.children.isNotEmpty() || c.action != null || c.onChange.isNotEmpty()
        if (!hasBlock) {
            sb.appendLine("$pad${c.type}($argList)")
        } else {
            val head = if (argList.isEmpty()) "${c.type}" else "${c.type}($argList)"
            sb.appendLine("$pad$head {")
            c.children.forEach { emitComponent(it, indent + 1, sb, warnings) }
            c.action?.let { emitAction(it, indent + 1, sb, warnings) }
            c.onChange.forEach { emitAction(it, indent + 1, sb, warnings) }
            sb.appendLine("$pad}")
        }
    }

    private fun emitAction(
        action: KodraAction,
        indent: Int,
        sb: StringBuilder,
        warnings: MutableList<String>
    ) {
        val pad = "    ".repeat(indent)
        when (action) {
            is KodraAction.SetState -> sb.appendLine("$pad${action.variable} = ${emitExpr(action.value)}")
            is KodraAction.Increment -> sb.appendLine("$pad${action.variable} += ${emitExpr(action.by)}")
            is KodraAction.Decrement -> sb.appendLine("$pad${action.variable} -= ${emitExpr(action.by)}")
            is KodraAction.Multiply -> sb.appendLine("$pad${action.variable} *= ${emitExpr(action.by)}")
            is KodraAction.Divide -> sb.appendLine("$pad${action.variable} /= ${emitExpr(action.by)}")
            is KodraAction.Modulo -> sb.appendLine("$pad${action.variable} %= ${emitExpr(action.by)}")
            is KodraAction.Navigate -> sb.appendLine("${pad}navigate(\"${escape(action.targetScreen)}\")")
            is KodraAction.Back -> sb.appendLine("${pad}back()")
            is KodraAction.Toast -> sb.appendLine("${pad}toast(${emitExpr(action.message)})")
            is KodraAction.ShowAlert -> sb.appendLine("${pad}alert(\"${escape(action.title)}\", ${emitExpr(action.message)})")
            is KodraAction.Log -> sb.appendLine("${pad}log(${emitExpr(action.message)})")
            is KodraAction.Haptic -> sb.appendLine("${pad}haptic(\"${escape(action.style)}\")")
            is KodraAction.ClipboardCopy -> sb.appendLine("${pad}clipboardCopy(${emitExpr(action.value)})")
            is KodraAction.Share -> sb.appendLine("${pad}share(${emitExpr(action.text)})")
            is KodraAction.Return -> if (action.value != null) {
                sb.appendLine("${pad}return ${emitExpr(action.value)}")
            } else {
                sb.appendLine("${pad}return")
            }
            is KodraAction.Break -> sb.appendLine("${pad}break")
            is KodraAction.Continue -> sb.appendLine("${pad}continue")
            is KodraAction.CallFunction -> {
                val a = action.args.joinToString(", ") { emitExpr(it) }
                sb.appendLine("$pad${action.name}($a)")
            }
            is KodraAction.Sequence -> action.actions.forEach { emitAction(it, indent, sb, warnings) }
            is KodraAction.Conditional -> {
                sb.appendLine("${pad}if ${emitExpr(action.condition)} {")
                action.thenActions.forEach { emitAction(it, indent + 1, sb, warnings) }
                if (action.elseActions.isNotEmpty()) {
                    sb.appendLine("$pad} else {")
                    action.elseActions.forEach { emitAction(it, indent + 1, sb, warnings) }
                }
                sb.appendLine("$pad}")
            }
            is KodraAction.WhileLoop -> {
                sb.appendLine("${pad}while ${emitExpr(action.condition)} {")
                action.body.forEach { emitAction(it, indent + 1, sb, warnings) }
                sb.appendLine("$pad}")
            }
            is KodraAction.ForEach -> {
                sb.appendLine("${pad}for ${action.itemVar} in ${emitExpr(action.collection)} {")
                action.body.forEach { emitAction(it, indent + 1, sb, warnings) }
                sb.appendLine("$pad}")
            }
            is KodraAction.TryCatch -> {
                sb.appendLine("${pad}try {")
                action.body.forEach { emitAction(it, indent + 1, sb, warnings) }
                sb.appendLine("$pad} catch ${action.errorVar} {")
                action.onError.forEach { emitAction(it, indent + 1, sb, warnings) }
                sb.appendLine("$pad}")
            }
            is KodraAction.NativeCall -> {
                val args = listOf("\"${escape(action.extension)}\"", "\"${escape(action.method)}\"") +
                    action.args.map { emitExpr(it) }
                sb.appendLine("${pad}nativeCall(${args.joinToString(", ")})")
            }
            else -> {
                warnings.add("Action '${action::class.simpleName}' converted to log placeholder; review manually.")
                sb.appendLine("${pad}log(\"TODO: review migrated action ${action::class.simpleName}\")")
            }
        }
    }

    private fun emitExpr(expr: KodraExpr): String = when (expr) {
        is KodraExpr.StringLit -> "\"${escape(expr.value)}\""
        is KodraExpr.NumberLit -> if (expr.isInt) expr.value.toInt().toString() else expr.value.toString()
        is KodraExpr.BoolLit -> expr.value.toString()
        is KodraExpr.NullLit -> "null"
        is KodraExpr.StateRef -> expr.name
        is KodraExpr.Template -> if (expr.parts.isEmpty()) "\"${escape(expr.raw)}\"" else {
            val inner = expr.parts.joinToString("") { p ->
                when (p) {
                    is KodraExpr.StringLit -> escape(p.value)
                    else -> "\${${emitExpr(p)}}"
                }
            }
            "\"$inner\""
        }
        is KodraExpr.Binary -> "(${emitExpr(expr.left)} ${expr.op} ${emitExpr(expr.right)})"
        is KodraExpr.Unary -> "${expr.op}${emitExpr(expr.operand)}"
        is KodraExpr.Call -> "${expr.name}(${expr.args.joinToString(", ") { emitExpr(it) }})"
        is KodraExpr.MemberAccess -> "${emitExpr(expr.target)}.${expr.member}"
        is KodraExpr.IndexAccess -> "${emitExpr(expr.target)}[${emitExpr(expr.index)}]"
        is KodraExpr.ArrayLit -> "[${expr.elements.joinToString(", ") { emitExpr(it) }}]"
        is KodraExpr.ObjectLit -> "{ ${expr.entries.entries.joinToString(", ") { "${it.key}: ${emitExpr(it.value)}" }} }"
        is KodraExpr.Ternary -> "if (${emitExpr(expr.condition)}) ${emitExpr(expr.thenExpr)} else ${emitExpr(expr.elseExpr)}"
    }

    private fun typeName(type: KodraType): String = when (type) {
        KodraType.STRING -> "String"
        KodraType.INT -> "Int"
        KodraType.LONG -> "Long"
        KodraType.FLOAT -> "Float"
        KodraType.NUMBER -> "Double"
        KodraType.CHAR -> "Char"
        KodraType.BOOLEAN -> "Boolean"
        KodraType.ARRAY -> "Array"
        KodraType.OBJECT -> "Map"
        KodraType.COLOR -> "String"
        KodraType.URL -> "String"
        KodraType.DATE -> "String"
        KodraType.FUNCTION -> "Any"
        KodraType.VOID -> "Unit"
        KodraType.ANY, KodraType.UNKNOWN -> "Any"
    }

    private fun escape(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
}
