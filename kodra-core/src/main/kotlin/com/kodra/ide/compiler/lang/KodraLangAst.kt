package com.kodra.ide.compiler.lang

import com.kodra.ide.compiler.diagnostics.SourceSpan

/**
 * Platform-neutral formal AST for text-based `.kod` Kodra language source files.
 *
 * Completely independent of Android, iOS, or JSON-schema DSL representations.
 * Produced by [KodraLangParser] from a [com.kodra.ide.compiler.lexer.KodraLexer] token stream.
 */
data class KodraLangFile(
    val file: String,
    val moduleName: String? = null,
    val imports: List<KodraImportDecl> = emptyList(),
    val declarations: List<KodraDecl> = emptyList(),
    val span: SourceSpan
) {
    fun dumpTree(): String = buildString {
        appendLine("KodraLangFile($file${moduleName?.let { ", module=$it" } ?: ""})")
        imports.forEach { imp ->
            appendLine("  Import(${imp.clauseDescription()} from \"${imp.source}\")")
        }
        declarations.forEach { decl ->
            appendDecl(decl, indent = 1)
        }
    }

    private fun StringBuilder.appendDecl(decl: KodraDecl, indent: Int) {
        val pad = "  ".repeat(indent)
        when (decl) {
            is KodraDecl.VarDecl -> {
                val kw = when {
                    decl.isConst -> "const"
                    decl.isMutable -> "var"
                    else -> "let"
                }
                appendLine("$pad${prefix(decl.visibility, decl.isExported)}$kw ${decl.name}${decl.type?.let { ": ${it.displayName()}" } ?: ""}")
            }
            is KodraDecl.FnDecl -> {
                val asyncStr = if (decl.isAsync) "async " else ""
                val tp = if (decl.typeParams.isNotEmpty()) "<${decl.typeParams.joinToString()}>" else ""
                val params = decl.params.joinToString { "${it.name}: ${it.type?.displayName() ?: "any"}" }
                appendLine("$pad${prefix(decl.visibility, decl.isExported)}${asyncStr}fn ${decl.name}$tp($params)${decl.returnType?.let { ": ${it.displayName()}" } ?: ""}")
            }
            is KodraDecl.StructDecl -> {
                appendLine("$pad${prefix(decl.visibility, decl.isExported)}struct ${decl.name} (${decl.fields.size} field(s), ${decl.methods.size} method(s))")
                decl.methods.forEach { appendDecl(it, indent + 1) }
            }
            is KodraDecl.ClassDecl -> {
                val ext = decl.extendsType?.let { " extends ${it.displayName()}" } ?: ""
                val imp = if (decl.implementsTypes.isNotEmpty()) " implements ${decl.implementsTypes.joinToString { it.displayName() }}" else ""
                appendLine("$pad${prefix(decl.visibility, decl.isExported)}class ${decl.name}$ext$imp (${decl.fields.size} field(s), ${decl.methods.size} method(s))")
                decl.methods.forEach { appendDecl(it, indent + 1) }
            }
            is KodraDecl.InterfaceDecl -> {
                appendLine("$pad${prefix(decl.visibility, decl.isExported)}interface ${decl.name} (${decl.members.size} member(s))")
                decl.members.forEach { appendDecl(it, indent + 1) }
            }
            is KodraDecl.EnumDecl -> {
                appendLine("$pad${prefix(decl.visibility, decl.isExported)}enum ${decl.name} { ${decl.entries.joinToString { it.name }} }")
            }
            is KodraDecl.TypeAliasDecl -> {
                appendLine("$pad${prefix(decl.visibility, decl.isExported)}type ${decl.name} = ${decl.targetType.displayName()}")
            }
            is KodraDecl.ScreenDecl -> {
                appendLine("$pad${prefix(decl.visibility, decl.isExported)}screen ${decl.name} (${decl.body.statements.size} stmt(s))")
            }
            is KodraDecl.ComponentDecl -> {
                appendLine("$pad${prefix(decl.visibility, decl.isExported)}component ${decl.name} (${decl.body.statements.size} stmt(s))")
            }
            is KodraDecl.StateDecl -> {
                appendLine("$pad${prefix(decl.visibility, decl.isExported)}state ${decl.name}${decl.type?.let { ": ${it.displayName()}" } ?: ""}")
            }
            is KodraDecl.ComputedDecl -> {
                appendLine("$pad${prefix(decl.visibility, decl.isExported)}computed ${decl.name}${decl.type?.let { ": ${it.displayName()}" } ?: ""}")
            }
            is KodraDecl.AppDecl -> {
                appendLine("${pad}app ${decl.name} (start=${decl.startScreen ?: "auto"}, nav=${decl.navRoutes.size})")
            }
            is KodraDecl.PlatformBlockDecl -> {
                appendLine("${pad}platform ${decl.platformName} {")
                decl.declarations.forEach { appendDecl(it, indent + 1) }
                appendLine("$pad}")
            }
        }
    }

    private fun prefix(vis: KodraVisibility, exported: Boolean): String = buildString {
        if (exported) append("export ")
        if (vis != KodraVisibility.INTERNAL) append("${vis.name.lowercase()} ")
    }
}

enum class KodraVisibility {
    PUBLIC,
    PRIVATE,
    INTERNAL
}

sealed class KodraTypeRef(open val span: SourceSpan) {
    abstract fun displayName(): String

    data class Named(
        val name: String,
        val typeArgs: List<KodraTypeRef> = emptyList(),
        val nullable: Boolean = false,
        override val span: SourceSpan
    ) : KodraTypeRef(span) {
        override fun displayName(): String {
            val args = if (typeArgs.isNotEmpty()) "<${typeArgs.joinToString(", ") { it.displayName() }}>" else ""
            return "$name$args${if (nullable) "?" else ""}"
        }
    }

    data class FunctionType(
        val paramTypes: List<KodraTypeRef>,
        val returnType: KodraTypeRef,
        val nullable: Boolean = false,
        override val span: SourceSpan
    ) : KodraTypeRef(span) {
        override fun displayName(): String {
            val base = "(${paramTypes.joinToString(", ") { it.displayName() }}) -> ${returnType.displayName()}"
            return if (nullable) "($base)?" else base
        }
    }
}

data class KodraImportItem(
    val name: String,
    val alias: String? = null,
    val span: SourceSpan
)

data class KodraImportDecl(
    val source: String,
    val namedItems: List<KodraImportItem> = emptyList(),
    val defaultName: String? = null,
    val namespaceAlias: String? = null,
    val span: SourceSpan
) {
    fun clauseDescription(): String = when {
        namespaceAlias != null -> "* as $namespaceAlias"
        namedItems.isNotEmpty() -> "{ ${namedItems.joinToString { it.alias?.let { a -> "${it.name} as $a" } ?: it.name }} }"
        defaultName != null -> defaultName
        else -> "(side-effect)"
    }
}

data class KodraLangParam(
    val name: String,
    val type: KodraTypeRef?,
    val defaultValue: KodraLangExpr? = null,
    val span: SourceSpan
)

data class KodraLangField(
    val visibility: KodraVisibility,
    val isMutable: Boolean,
    val name: String,
    val type: KodraTypeRef?,
    val defaultValue: KodraLangExpr? = null,
    val span: SourceSpan
)

data class KodraEnumEntry(
    val name: String,
    val rawValue: KodraLangExpr? = null,
    val span: SourceSpan
)

sealed class KodraDecl(
    open val visibility: KodraVisibility,
    open val isExported: Boolean,
    open val span: SourceSpan
) {
    data class VarDecl(
        override val visibility: KodraVisibility,
        override val isExported: Boolean,
        val isMutable: Boolean,
        val isConst: Boolean,
        val name: String,
        val type: KodraTypeRef?,
        val initializer: KodraLangExpr?,
        override val span: SourceSpan
    ) : KodraDecl(visibility, isExported, span)

    data class FnDecl(
        override val visibility: KodraVisibility,
        override val isExported: Boolean,
        val isAsync: Boolean,
        val isOverride: Boolean,
        val name: String,
        val typeParams: List<String>,
        val params: List<KodraLangParam>,
        val returnType: KodraTypeRef?,
        val body: KodraStmt.Block?,
        val exprBody: KodraLangExpr?,
        override val span: SourceSpan
    ) : KodraDecl(visibility, isExported, span)

    data class StructDecl(
        override val visibility: KodraVisibility,
        override val isExported: Boolean,
        val name: String,
        val typeParams: List<String>,
        val implementsTypes: List<KodraTypeRef>,
        val fields: List<KodraLangField>,
        val methods: List<FnDecl>,
        override val span: SourceSpan
    ) : KodraDecl(visibility, isExported, span)

    data class ClassDecl(
        override val visibility: KodraVisibility,
        override val isExported: Boolean,
        val name: String,
        val typeParams: List<String>,
        val extendsType: KodraTypeRef?,
        val implementsTypes: List<KodraTypeRef>,
        val fields: List<KodraLangField>,
        val methods: List<FnDecl>,
        override val span: SourceSpan
    ) : KodraDecl(visibility, isExported, span)

    data class InterfaceDecl(
        override val visibility: KodraVisibility,
        override val isExported: Boolean,
        val name: String,
        val typeParams: List<String>,
        val extendsTypes: List<KodraTypeRef>,
        val members: List<FnDecl>,
        override val span: SourceSpan
    ) : KodraDecl(visibility, isExported, span)

    data class EnumDecl(
        override val visibility: KodraVisibility,
        override val isExported: Boolean,
        val name: String,
        val entries: List<KodraEnumEntry>,
        override val span: SourceSpan
    ) : KodraDecl(visibility, isExported, span)

    data class TypeAliasDecl(
        override val visibility: KodraVisibility,
        override val isExported: Boolean,
        val name: String,
        val typeParams: List<String>,
        val targetType: KodraTypeRef,
        override val span: SourceSpan
    ) : KodraDecl(visibility, isExported, span)

    data class ScreenDecl(
        override val visibility: KodraVisibility,
        override val isExported: Boolean,
        val name: String,
        val params: List<KodraLangParam>,
        val body: KodraStmt.Block,
        override val span: SourceSpan
    ) : KodraDecl(visibility, isExported, span)

    data class ComponentDecl(
        override val visibility: KodraVisibility,
        override val isExported: Boolean,
        val name: String,
        val params: List<KodraLangParam>,
        val body: KodraStmt.Block,
        override val span: SourceSpan
    ) : KodraDecl(visibility, isExported, span)

    data class StateDecl(
        override val visibility: KodraVisibility,
        override val isExported: Boolean,
        val name: String,
        val type: KodraTypeRef?,
        val initializer: KodraLangExpr?,
        override val span: SourceSpan
    ) : KodraDecl(visibility, isExported, span)

    data class ComputedDecl(
        override val visibility: KodraVisibility,
        override val isExported: Boolean,
        val name: String,
        val type: KodraTypeRef?,
        val expression: KodraLangExpr,
        override val span: SourceSpan
    ) : KodraDecl(visibility, isExported, span)

    data class AppNavRoute(
        val screenName: String,
        val label: String? = null,
        val icon: String? = null,
        val span: SourceSpan
    )

    data class AppDecl(
        val name: String,
        val startScreen: String?,
        val navRoutes: List<AppNavRoute>,
        val spanOverride: SourceSpan
    ) : KodraDecl(KodraVisibility.PUBLIC, true, spanOverride)

    data class PlatformBlockDecl(
        val platformName: String,
        val declarations: List<KodraDecl>,
        override val span: SourceSpan
    ) : KodraDecl(KodraVisibility.INTERNAL, false, span)
}

sealed class KodraStmt(open val span: SourceSpan) {
    data class Block(val statements: List<KodraStmt>, override val span: SourceSpan) : KodraStmt(span)
    data class VarStmt(val decl: KodraDecl.VarDecl, override val span: SourceSpan) : KodraStmt(span)
    data class ComputedStmt(val decl: KodraDecl.ComputedDecl, override val span: SourceSpan) : KodraStmt(span)
    data class FnStmt(val decl: KodraDecl.FnDecl, override val span: SourceSpan) : KodraStmt(span)
    data class ExprStmt(val expr: KodraLangExpr, override val span: SourceSpan) : KodraStmt(span)
    data class ReturnStmt(val value: KodraLangExpr?, override val span: SourceSpan) : KodraStmt(span)
    data class ThrowStmt(val value: KodraLangExpr, override val span: SourceSpan) : KodraStmt(span)
    data class BreakStmt(override val span: SourceSpan) : KodraStmt(span)
    data class ContinueStmt(override val span: SourceSpan) : KodraStmt(span)
    data class IfStmt(
        val condition: KodraLangExpr,
        val thenBranch: KodraStmt,
        val elseBranch: KodraStmt?,
        override val span: SourceSpan
    ) : KodraStmt(span)
    data class WhileStmt(
        val condition: KodraLangExpr,
        val body: KodraStmt,
        override val span: SourceSpan
    ) : KodraStmt(span)
    data class ForInStmt(
        val variable: String,
        val iterable: KodraLangExpr,
        val body: KodraStmt,
        override val span: SourceSpan
    ) : KodraStmt(span)
    data class TryCatchStmt(
        val tryBlock: Block,
        val catchParam: String?,
        val catchType: KodraTypeRef?,
        val catchBlock: Block?,
        val finallyBlock: Block?,
        override val span: SourceSpan
    ) : KodraStmt(span)
}

sealed class KodraStringPart {
    data class Text(val value: String) : KodraStringPart()
    data class Expr(val expr: KodraLangExpr) : KodraStringPart()
}

data class KodraMatchArm(
    val pattern: KodraLangExpr?, // null represents wildcard `_` or `else`/`default`
    val body: KodraLangExpr,
    val span: SourceSpan
)

data class KodraObjectEntry(
    val key: String,
    val value: KodraLangExpr,
    val span: SourceSpan
)

sealed class KodraLangExpr(open val span: SourceSpan) {
    data class IntLit(val value: Long, override val span: SourceSpan) : KodraLangExpr(span)
    data class FloatLit(val value: Double, override val span: SourceSpan) : KodraLangExpr(span)
    data class CharLit(val value: Char, override val span: SourceSpan) : KodraLangExpr(span)
    data class StringLit(val value: String, override val span: SourceSpan) : KodraLangExpr(span)
    data class StringInterp(val parts: List<KodraStringPart>, override val span: SourceSpan) : KodraLangExpr(span)
    data class BoolLit(val value: Boolean, override val span: SourceSpan) : KodraLangExpr(span)
    data class NullLit(override val span: SourceSpan) : KodraLangExpr(span)
    data class Ident(val name: String, override val span: SourceSpan) : KodraLangExpr(span)
    data class ThisExpr(override val span: SourceSpan) : KodraLangExpr(span)
    data class SuperExpr(override val span: SourceSpan) : KodraLangExpr(span)
    data class Binary(val left: KodraLangExpr, val op: String, val right: KodraLangExpr, override val span: SourceSpan) : KodraLangExpr(span)
    data class Unary(val op: String, val operand: KodraLangExpr, override val span: SourceSpan) : KodraLangExpr(span)
    data class Await(val expr: KodraLangExpr, override val span: SourceSpan) : KodraLangExpr(span)
    data class Assign(val target: KodraLangExpr, val op: String, val value: KodraLangExpr, override val span: SourceSpan) : KodraLangExpr(span)
    data class Member(val target: KodraLangExpr, val name: String, val safe: Boolean, override val span: SourceSpan) : KodraLangExpr(span)
    data class Index(val target: KodraLangExpr, val index: KodraLangExpr, override val span: SourceSpan) : KodraLangExpr(span)
    data class NonNull(val target: KodraLangExpr, override val span: SourceSpan) : KodraLangExpr(span)
    data class Call(
        val callee: KodraLangExpr,
        val typeArgs: List<KodraTypeRef> = emptyList(),
        val args: List<KodraLangExpr> = emptyList(),
        override val span: SourceSpan
    ) : KodraLangExpr(span)
    data class ArrayLit(val elements: List<KodraLangExpr>, override val span: SourceSpan) : KodraLangExpr(span)
    data class ObjectLit(val entries: List<KodraObjectEntry>, override val span: SourceSpan) : KodraLangExpr(span)
    data class Range(val start: KodraLangExpr, val end: KodraLangExpr, val exclusive: Boolean, override val span: SourceSpan) : KodraLangExpr(span)
    data class Lambda(
        val params: List<KodraLangParam>,
        val body: KodraStmt.Block?,
        val exprBody: KodraLangExpr?,
        override val span: SourceSpan
    ) : KodraLangExpr(span)
    data class IfExpr(
        val condition: KodraLangExpr,
        val thenBranch: KodraLangExpr,
        val elseBranch: KodraLangExpr?,
        override val span: SourceSpan
    ) : KodraLangExpr(span)
    data class MatchExpr(
        val subject: KodraLangExpr,
        val arms: List<KodraMatchArm>,
        override val span: SourceSpan
    ) : KodraLangExpr(span)
    data class NamedArg(
        val name: String,
        val value: KodraLangExpr,
        override val span: SourceSpan
    ) : KodraLangExpr(span)
    data class ErrorExpr(override val span: SourceSpan) : KodraLangExpr(span)
}
