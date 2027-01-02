package com.kodra.ide.compiler.parser

import com.kodra.ide.compiler.ast.KodraExpr

/**
 * Parses structured JSON expression objects alongside legacy string expressions
 * (e.g. `"${count} >= 10"`), preserving 100% backward compatibility with older JSON projects.
 *
 * Supported structured expression shapes:
 * - `{"op":"const","value":42}` / literals (`"hi"`, `42`, `true`, `null`)
 * - `{"op":"var","name":"count"}`
 * - `{"op":"add|sub|mul|div|mod|eq|neq|gt|gte|lt|lte|and|or","left":...,"right":...}`
 * - `{"op":"not|neg","operand":...}`
 * - `{"op":"if","condition":...,"then":...,"else":...}`
 * - `{"op":"call","name":"clamp","args":[...]}`
 * - `{"op":"member","target":...,"field":"name"}`
 * - `{"op":"index","target":...,"index":...}`
 * - `{"op":"object","entries":{...}}`
 */
object StructuredJsonExprParser {

    private val BINARY_OPS = mapOf(
        "add" to "+", "+" to "+",
        "sub" to "-", "-" to "-",
        "mul" to "*", "*" to "*",
        "div" to "/", "/" to "/",
        "mod" to "%", "%" to "%",
        "eq" to "==", "==" to "==",
        "neq" to "!=", "!=" to "!=",
        "gt" to ">", ">" to ">",
        "gte" to ">=", ">=" to ">=",
        "lt" to "<", "<" to "<",
        "lte" to "<=", "<=" to "<=",
        "and" to "&&", "&&" to "&&",
        "or" to "||", "||" to "||"
    )

    fun parse(node: JsonNode): KodraExpr? = when (node) {
        is JsonNull -> KodraExpr.NullLit(node.span)
        is JsonBoolean -> KodraExpr.BoolLit(node.value, node.span)
        is JsonNumber -> KodraExpr.NumberLit(node.value, node.isInteger, node.span)
        is JsonString -> {
            val trimmed = node.value.trim()
            if (trimmed.contains("\${")) {
                ExpressionParser(
                    trimmed.replace(Regex("""\$\{([A-Za-z_][A-Za-z0-9_]*)\}""")) { it.groupValues[1] },
                    node.span
                ).parse() ?: KodraExpr.StringLit(node.value, node.span)
            } else {
                KodraExpr.StringLit(node.value, node.span)
            }
        }
        is JsonArray -> {
            val elems = node.elements.map { parse(it) ?: return null }
            KodraExpr.ArrayLit(elems, node.span)
        }
        is JsonObject -> parseObject(node)
    }

    private fun parseObject(obj: JsonObject): KodraExpr? {
        val op = obj.string("op")?.trim()?.lowercase() ?: return null
        val span = obj.span
        BINARY_OPS[op]?.let { symbol ->
            val left = obj.get("left")?.let { parse(it) } ?: return null
            val right = obj.get("right")?.let { parse(it) } ?: return null
            return KodraExpr.Binary(symbol, left, right, span)
        }
        return when (op) {
            "const", "literal" -> obj.get("value")?.let { parse(it) }
            "var", "ref", "state" -> obj.string("name")?.takeIf { it.isNotBlank() }?.let { KodraExpr.StateRef(it, span) }
            "not", "!" -> obj.get("operand")?.let { parse(it) }?.let { KodraExpr.Unary("!", it, span) }
            "neg" -> obj.get("operand")?.let { parse(it) }?.let { KodraExpr.Unary("-", it, span) }
            "if", "ternary" -> {
                val c = obj.get("condition")?.let { parse(it) } ?: return null
                val t = obj.get("then")?.let { parse(it) } ?: return null
                val e = obj.get("else")?.let { parse(it) } ?: return null
                KodraExpr.Ternary(c, t, e, span)
            }
            "call" -> {
                val fnName = obj.string("name")?.takeIf { it.isNotBlank() } ?: return null
                val args = obj.arr("args")?.elements?.map { parse(it) ?: return null } ?: emptyList()
                KodraExpr.Call(fnName, args, span)
            }
            "member" -> {
                val target = obj.get("target")?.let { parse(it) } ?: return null
                val field = obj.string("field")?.takeIf { it.isNotBlank() } ?: return null
                KodraExpr.MemberAccess(target, field, span)
            }
            "index" -> {
                val target = obj.get("target")?.let { parse(it) } ?: return null
                val idx = obj.get("index")?.let { parse(it) } ?: return null
                KodraExpr.IndexAccess(target, idx, span)
            }
            "object" -> {
                val entriesObj = obj.obj("entries") ?: return null
                val map = linkedMapOf<String, KodraExpr>()
                entriesObj.properties.forEach { prop ->
                    val parsedVal = parse(prop.value) ?: return null
                    map[prop.key] = parsedVal
                }
                KodraExpr.ObjectLit(map, span)
            }
            else -> null
        }
    }
}
