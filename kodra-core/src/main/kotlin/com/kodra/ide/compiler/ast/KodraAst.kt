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
    LONG("long", "Long"),
    FLOAT("float", "Float"),
    CHAR("char", "Char"),
    BOOLEAN("boolean", "Boolean"),
    ARRAY("array", "List<Any?>"),
    OBJECT("object", "Map<String, Any?>"),
    COLOR("color", "String"),
    URL("url", "String"),
    DATE("date", "String"),
    FUNCTION("function", "() -> Unit"),
    VOID("void", "Unit"),
    ANY("any", "Any?"),
    UNKNOWN("unknown", "Any?");

    fun isNumeric(): Boolean = this == NUMBER || this == INT || this == LONG || this == FLOAT

    companion object {
        fun fromSpec(raw: String?): KodraType {
            val cleaned = raw?.trim()?.removeSuffix("?")?.substringBefore('<')?.lowercase()?.trim()
            return when (cleaned) {
                "string", "str", "text" -> STRING
                "number", "double", "num" -> NUMBER
                "float" -> FLOAT
                "int", "integer" -> INT
                "long" -> LONG
                "char" -> CHAR
                "boolean", "bool" -> BOOLEAN
                "array", "list" -> ARRAY
                "object", "map" -> OBJECT
                "color", "hex" -> COLOR
                "url", "uri" -> URL
                "date", "datetime", "timestamp" -> DATE
                "function", "fn" -> FUNCTION
                "any" -> ANY
                "void", "unit" -> VOID
                else -> UNKNOWN
            }
        }

        fun extractGenericArg(raw: String?): String? {
            if (raw == null) return null
            val cleaned = raw.trim().removeSuffix("?")
            val lt = cleaned.indexOf('<')
            val gt = cleaned.lastIndexOf('>')
            return if (lt > 0 && gt > lt + 1) cleaned.substring(lt + 1, gt).trim() else null
        }

        fun isNullableSpec(raw: String?): Boolean = raw?.trim()?.endsWith("?") == true
    }
}

data class KodraModelField(
    val name: String,
    val type: KodraType,
    val nullable: Boolean = false,
    val span: SourceSpan
)

data class KodraModelDecl(
    val name: String,
    val fields: List<KodraModelField>,
    val span: SourceSpan
)

data class KodraEnumDecl(
    val name: String,
    val values: List<String>,
    val span: SourceSpan
)

data class KodraNavItem(
    val label: String,
    val screenId: String,
    val icon: String = "home",
    val span: SourceSpan
)

data class KodraProgram(
    val specVersion: String,
    val app: KodraAppConfig,
    val theme: KodraThemeConfig,
    val state: List<KodraStateDecl>,
    val functions: List<KodraFunctionDecl>,
    val screens: List<KodraScreen>,
    val span: SourceSpan,
    val onAppStart: List<KodraAction> = emptyList(),
    val models: List<KodraModelDecl> = emptyList(),
    val enums: List<KodraEnumDecl> = emptyList(),
    val bottomNav: List<KodraNavItem> = emptyList(),
    val langFiles: List<com.kodra.ide.compiler.lang.KodraLangFile> = emptyList()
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
        if (langFiles.isNotEmpty()) {
            appendLine("  KodraLangFiles (${langFiles.size}):")
            langFiles.forEach { lf ->
                lf.dumpTree().lines().filter { it.isNotBlank() }.forEach { line ->
                    appendLine("    $line")
                }
            }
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
    val span: SourceSpan,
    val nullable: Boolean = false,
    val persist: Boolean = false,
    val genericArg: String? = null,
    val rawType: String? = null,
    val isComputed: Boolean = false
)

data class KodraFunctionDecl(
    val name: String,
    val params: List<KodraParam> = emptyList(),
    val returnType: KodraType = KodraType.VOID,
    val actions: List<KodraAction>,
    val span: SourceSpan,
    val isAsync: Boolean = false
)

data class KodraParam(
    val name: String,
    val type: KodraType,
    val span: SourceSpan,
    val nullable: Boolean = false,
    val genericArg: String? = null
)

data class KodraScreen(
    val id: String,
    val title: String,
    val scrollable: Boolean = true,
    val paddingDp: Int = 16,
    val components: List<KodraComponent>,
    val span: SourceSpan,
    val onScreenEnter: List<KodraAction> = emptyList(),
    val onScreenExit: List<KodraAction> = emptyList(),
    val backgroundColor: String? = null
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
    val minValue: Double? = null,
    val maxValue: Double? = null,
    val stepValue: Double? = null,
    val itemTemplate: String? = null,
    val columns: Int? = null,
    val visibleIf: KodraExpr? = null,
    val items: List<KodraExpr> = emptyList(),
    val action: KodraAction? = null,
    val onChange: List<KodraAction> = emptyList(),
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

    data class ObjectLit(val entries: Map<String, KodraExpr>, override val span: SourceSpan) : KodraExpr(span) {
        override fun describe(): String = "{${entries.entries.joinToString(", ") { "${it.key}: ${it.value.describe()}" }}}"
    }

    data class IndexAccess(val target: KodraExpr, val index: KodraExpr, override val span: SourceSpan) : KodraExpr(span) {
        override fun describe(): String = "${target.describe()}[${index.describe()}]"
    }

    data class MemberAccess(val target: KodraExpr, val member: String, override val span: SourceSpan) : KodraExpr(span) {
        override fun describe(): String = "${target.describe()}.$member"
    }

    data class Call(val name: String, val args: List<KodraExpr>, override val span: SourceSpan) : KodraExpr(span) {
        override fun describe(): String = "$name(${args.joinToString(", ") { it.describe() }})"
    }

    data class Ternary(
        val condition: KodraExpr,
        val thenExpr: KodraExpr,
        val elseExpr: KodraExpr,
        override val span: SourceSpan
    ) : KodraExpr(span) {
        override fun describe(): String = "(${condition.describe()} ? ${thenExpr.describe()} : ${elseExpr.describe()})"
    }
}

data class KodraSwitchCase(
    val matchValue: KodraExpr,
    val actions: List<KodraAction>,
    val span: SourceSpan
)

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

    data class Multiply(val variable: String, val by: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$variable *= ${by.describe()}"
    }

    data class Divide(val variable: String, val by: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$variable /= ${by.describe()}"
    }

    data class Modulo(val variable: String, val by: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$variable %= ${by.describe()}"
    }

    data class Toggle(val variable: String, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "toggle($variable)"
    }

    data class ArrayPush(val variable: String, val value: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$variable.push(${value.describe()})"
    }

    data class ArrayRemoveAt(val variable: String, val index: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$variable.removeAt(${index.describe()})"
    }

    data class ArrayClear(val variable: String, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$variable.clear()"
    }

    data class MapSet(val variable: String, val key: KodraExpr, val value: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$variable[${key.describe()}] = ${value.describe()}"
    }

    data class MapRemove(val variable: String, val key: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "$variable.remove(${key.describe()})"
    }

    data class ShowAlert(val title: String, val message: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "alert(\"$title\")"
    }

    data class Toast(val message: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "toast(${message.describe()})"
    }

    data class Log(val level: String, val message: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "log.$level(${message.describe()})"
    }

    data class ResetState(override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "resetState()"
    }

    data class CallFunction(
        val name: String,
        val args: List<KodraExpr> = emptyList(),
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "$name(${args.joinToString(", ") { it.describe() }})"
    }

    data class Conditional(
        val condition: KodraExpr,
        val thenActions: List<KodraAction>,
        val elseActions: List<KodraAction> = emptyList(),
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "if (${condition.describe()})"
    }

    data class Switch(
        val value: KodraExpr,
        val cases: List<KodraSwitchCase>,
        val defaultActions: List<KodraAction> = emptyList(),
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "switch (${value.describe()})"
    }

    data class ForEach(
        val collection: KodraExpr,
        val itemVar: String,
        val body: List<KodraAction>,
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "forEach ($itemVar in ${collection.describe()})"
    }

    data class Repeat(
        val count: KodraExpr,
        val indexVar: String = "i",
        val body: List<KodraAction>,
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "repeat (${count.describe()})"
    }

    data class WhileLoop(
        val condition: KodraExpr,
        val maxIterations: Int = 1000,
        val body: List<KodraAction>,
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "while (${condition.describe()})"
    }

    data class TryCatch(
        val body: List<KodraAction>,
        val errorVar: String = "error",
        val onError: List<KodraAction>,
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "try/catch ($errorVar)"
    }

    data class Break(override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "break"
    }

    data class Continue(override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "continue"
    }

    data class Return(val value: KodraExpr? = null, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "return${value?.let { " ${it.describe()}" } ?: ""}"
    }

    data class ClipboardCopy(val value: KodraExpr, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "clipboardCopy(${value.describe()})"
    }

    data class Share(val text: KodraExpr, val title: String = "Share", override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "share(${text.describe()})"
    }

    data class HttpRequest(
        val method: String,
        val url: KodraExpr,
        val body: KodraExpr? = null,
        val targetVar: String? = null,
        val errorVar: String = "error",
        val onSuccess: List<KodraAction> = emptyList(),
        val onError: List<KodraAction> = emptyList(),
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "http$method(${url.describe()})"
    }

    data class Delay(
        val ms: KodraExpr,
        val actions: List<KodraAction>,
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "delay(${ms.describe()}ms)"
    }

    data class Haptic(
        val style: String = "light",
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "haptic($style)"
    }

    data class PickMedia(
        val targetVar: String,
        val mediaType: String = "image",
        val onSuccess: List<KodraAction> = emptyList(),
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "pickMedia($targetVar)"
    }

    data class StorageWrite(
        val key: KodraExpr,
        val value: KodraExpr,
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "storageWrite(${key.describe()})"
    }

    data class StorageRead(
        val key: KodraExpr,
        val targetVar: String,
        val defaultValue: KodraExpr? = null,
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "storageRead(${key.describe()} -> $targetVar)"
    }

    data class NativeCall(
        val extension: String,
        val method: String,
        val args: List<KodraExpr> = emptyList(),
        val targetVar: String? = null,
        val errorVar: String = "error",
        val onSuccess: List<KodraAction> = emptyList(),
        val onError: List<KodraAction> = emptyList(),
        override val span: SourceSpan
    ) : KodraAction(span) {
        override fun describe(): String = "nativeCall($extension.$method)"
    }

    data class Sequence(val actions: List<KodraAction>, override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "seq(${actions.size})"
    }

    data class NoOp(override val span: SourceSpan) : KodraAction(span) {
        override fun describe(): String = "noop"
    }
}
