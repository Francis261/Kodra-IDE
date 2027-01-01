package com.kodra.ide.compiler.ast

import com.kodra.ide.compiler.diagnostics.SourceSpan

/**
 * Formal Kodra v1.0 Abstract Syntax Tree (AST).
 * Independent of Android UI and platform frameworks.
 */
enum class KodraType(val displayName: String, val kotlinType: String) {
    STRING("string", "String"),
    NUMBER("number", "Double"),
    INT("int", "Int"),
    BOOLEAN("boolean", "Boolean"),
    ARRAY("array", "List<Any?>"),
    OBJECT("object", "Map<String, Any?>"),
    COLOR("color", "String"),
    FUNCTION("function", "() -> Unit"),
    VOID("void", "Unit"),
    UNKNOWN("unknown", "Any?");

    fun isNumeric(): Boolean = this == NUMBER || this == INT

    companion object {
        fun fromSpec(raw: String?): KodraType = when (raw?.lowercase()?.trim()) {
            "string", "str", "text" -> STRING
            "number", "double", "float", "num" -> NUMBER
            "int", "integer" -> INT
            "boolean", "bool" -> BOOLEAN
            "array", "list" -> ARRAY
            "object", "map" -> OBJECT
            "color", "hex" -> COLOR
            "function", "fn" -> FUNCTION
            "void", "unit" -> VOID
            else -> UNKNOWN
        }
    }
}

data class KodraProgram(
    val specVersion: String,
    val app: KodraAppConfig,
    val theme: KodraThemeConfig,
    val state: List<KodraStateDecl>,
    val functions: List<KodraFunctionDecl>,
    val screens: List<KodraScreen>,
    val span: SourceSpan
) {
    fun dumpTree(): String = buildString {
        appendLine("KodraProgram(version=\"$specVersion\", package=\"${app.packageName}\")")
        appendLine("  App(name=\"${app.name}\", startScreen=\"${app.startScreen}\", minSdk=${app.minSdk})")
        appendLine("  Theme(primary=\"${theme.primaryColor}\", darkMode=${theme.darkMode})")
        if (state.isNotEmpty()) {
            appendLine("  State (${state.size}):")
            state.forEach { appendLine("    - ${it.name}: ${it.type.displayName} = ${it.initialValue.describe()}") }
        }
        if (functions.isNotEmpty()) {
            appendLine("  Functions (${functions.size}):")
            functions.forEach {
                appendLine("    - fn ${it.name}() -> ${it.actions.size} action(s)")
            }
        }
        appendLine("  Screens (${screens.size}):")
        screens.forEach { screen ->
            appendLine("    Screen(id=\"${screen.id}\", title=\"${screen.title}\", components=${screen.components.size})")
            screen.components.forEach { dumpComponent(it, 6, this) }
        }
    }

    private fun dumpComponent(c: KodraComponent, indent: Int, sb: StringBuilder) {
        val pad = " ".repeat(indent)
        val extra = buildList {
            c.text?.let { add("text=${it.describe()}") }
            c.value?.let { add("value=${it.describe()}") }
            c.binding?.let { add("bind=$it") }
            c.action?.let { add("onClick=${it.describe()}") }
        }.joinToString(", ")
        sb.appendLine("$pad${c.type}${if (extra.isNotEmpty()) "($extra)" else ""}")
        c.children.forEach { dumpComponent(it, indent + 2, sb) }
    }
}

data class KodraAppConfig(
    val name: String,
    val packageName: String,
    val versionName: String = "1.0.0",
    val versionCode: Int = 1,
    val minSdk: Int = 24,
    val startScreen: String = "home",
    val span: SourceSpan
)

data class KodraThemeConfig(
    val primaryColor: String = "#22D3EE",
    val secondaryColor: String = "#818CF8",
    val backgroundColor: String = "#0B0F14",
    val surfaceColor: String = "#151C26",
    val darkMode: Boolean = true,
    val span: SourceSpan
)

data class KodraStateDecl(
    val name: String,
    val type: KodraType,
    val initialValue: KodraExpr,
    val span: SourceSpan
)

data class KodraFunctionDecl(
    val name: String,
    val params: List<KodraParam> = emptyList(),
    val returnType: KodraType = KodraType.VOID,
    val actions: List<KodraAction>,
    val span: SourceSpan
)

data class KodraParam(
    val name: String,
    val type: KodraType,
    val span: SourceSpan
)

data class KodraScreen(
    val id: String,
    val title: String,
    val scrollable: Boolean = true,
    val paddingDp: Int = 16,
    val components: List<KodraComponent>,
    val span: SourceSpan
)

data class KodraComponent(
    val type: String,
    val id: String? = null,
    val text: KodraExpr? = null,
    val value: KodraExpr? = null,
    val placeholder: String? = null,
    val binding: String? = null,
    val variant: String? = null,
    val color: String? = null,
    val icon: String? = null,
    val sizeSp: Int? = null,
    val spacingDp: Int? = null,
    val paddingDp: Int? = null,
    val heightDp: Int? = null,
    val visibleIf: KodraExpr? = null,
    val items: List<KodraExpr> = emptyList(),
    val action: KodraAction? = null,
    val children: List<KodraComponent> = emptyList(),
    val span: SourceSpan
)

sealed class KodraExpr(open val span: SourceSpan) {
    abstract fun describe(): String

    data class StringLit(val value: String, override val span: SourceSpan) : KodraExpr(span) {
        override fun describe(): String = "\"$value\""
    }

    data class NumberLit(val value: Double, val isInt: Boolean = false, override val span: SourceSpan) : KodraExpr(span) {
        override fun describe(): String = if (isInt) value.toInt().toString() else value.toString()
    }

    data class BoolLit(val value: Boolean, override val span: SourceSpan) : KodraExpr(span) {
        override fun describe(): String = value.toString()
    }

    data class NullLit(override val span: SourceSpan) : KodraExpr(span) {
        override fun describe(): String = "null"
    }

    data class StateRef(val name: String, override val span: SourceSpan) : KodraExpr(span) {
        override fun describe(): String = "\$$name"
    }

    data class Template(val raw: String, val parts: List<KodraExpr>, override val span: SourceSpan) : KodraExpr(span) {
        override fun describe(): String = "\"$raw\""
    }

    data class Binary(
        val op: String,
        val left: KodraExpr,
        val right: KodraExpr,
        override val span: SourceSpan
    ) : KodraExpr(span) {
        override fun describe(): String = "(${left.describe()} $op ${right.describe()})"
    }

    data class Unary(
        val op: String,
        val operand: KodraExpr,
        override val span: SourceSpan
    ) : KodraExpr(span) {
        override fun describe(): String = "$op${operand.describe()}"
    }

    data class ArrayLit(val elements: List<KodraExpr>, override val span: SourceSpan) : KodraExpr(span) {
        override fun describe(): String = "[${elements.joinToString(", ") { it.describe() }}]"
    }
}

sealed class KodraAction(open val span: SourceSpan) {
    abstract fun describe(): String

    data class Navigate(val targetScreen: String, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "navigate($targetScreen)"
    }

    data class Back(override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "back()"
    }

    data class SetState(val variable: String, val value: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$variable = ${value.describe()}"
    }

    data class Increment(val variable: String, val by: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$variable += ${by.describe()}"
    }

    data class Decrement(val variable: String, val by: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$variable -= ${by.describe()}"
    }

    data class Toggle(val variable: String, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "toggle($variable)"
    }

    data class ShowAlert(val title: String, val message: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "alert(\"$title\")"
    }

    data class ResetState(override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "resetState()"
    }

    data class CallFunction(val name: String, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$name()"
    }

    data class Conditional(
        val condition: KodraExpr,
        val thenActions: List<KodraAction>,
        val elseActions: List<KodraAction> = emptyList(),
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "if (${condition.describe()})"
    }

    data class Sequence(val actions: List<KodraAction>, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "seq(${actions.size})"
    }

    data class NoOp(override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "noop"
    }
}
