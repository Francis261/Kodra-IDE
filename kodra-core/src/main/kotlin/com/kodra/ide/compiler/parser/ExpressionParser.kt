package com.kodra.ide.compiler.parser

import com.kodra.ide.compiler.ast.KodraExpr
import com.kodra.ide.compiler.diagnostics.SourceSpan

/**
 * Recursive-descent expression parser for Kodra v1.1.
 * Supports operator precedence, parentheses, ternary (?:), unary (!, -),
 * member access (.field), indexing ([idx]), function/stdlib calls (fn(a, b)),
 * literals (string, int, float/double, bool, null), and state references (${name} or bare ident).
 */
class ExpressionParser(
    private val input: String,
    private val span: SourceSpan,
    private val allowBareIdents: Boolean = true
) {
    private var pos = 0
    private val len = input.length

    fun parse(): KodraExpr? {
        skipWs()
        if (pos >= len) return null
        val expr = parseTernary() ?: return null
        skipWs()
        return if (pos == len) expr else null
    }

    private fun parseTernary(): KodraExpr? {
        val cond = parseOr() ?: return null
        skipWs()
        if (match('?')) {
            val thenExpr = parseTernary() ?: return null
            skipWs()
            if (!match(':')) return null
            val elseExpr = parseTernary() ?: return null
            return KodraExpr.Ternary(cond, thenExpr, elseExpr, span)
        }
        return cond
    }

    private fun parseOr(): KodraExpr? {
        var left = parseAnd() ?: return null
        while (true) {
            skipWs()
            if (matchStr("||")) {
                val right = parseAnd() ?: return null
                left = KodraExpr.Binary("||", left, right, span)
            } else break
        }
        return left
    }

    private fun parseAnd(): KodraExpr? {
        var left = parseEquality() ?: return null
        while (true) {
            skipWs()
            if (matchStr("&&")) {
                val right = parseEquality() ?: return null
                left = KodraExpr.Binary("&&", left, right, span)
            } else break
        }
        return left
    }

    private fun parseEquality(): KodraExpr? {
        var left = parseComparison() ?: return null
        while (true) {
            skipWs()
            val op = when {
                matchStr("==") -> "=="
                matchStr("!=") -> "!="
                else -> null
            } ?: break
            val right = parseComparison() ?: return null
            left = KodraExpr.Binary(op, left, right, span)
        }
        return left
    }

    private fun parseComparison(): KodraExpr? {
        var left = parseAdditive() ?: return null
        while (true) {
            skipWs()
            val op = when {
                matchStr(">=") -> ">="
                matchStr("<=") -> "<="
                match('>') -> ">"
                match('<') -> "<"
                else -> null
            } ?: break
            val right = parseAdditive() ?: return null
            left = KodraExpr.Binary(op, left, right, span)
        }
        return left
    }

    private fun parseAdditive(): KodraExpr? {
        var left = parseMultiplicative() ?: return null
        while (true) {
            skipWs()
            val op = when {
                match('+') -> "+"
                match('-') -> "-"
                else -> null
            } ?: break
            val right = parseMultiplicative() ?: return null
            left = KodraExpr.Binary(op, left, right, span)
        }
        return left
    }

    private fun parseMultiplicative(): KodraExpr? {
        var left = parseUnary() ?: return null
        while (true) {
            skipWs()
            val op = when {
                match('*') -> "*"
                match('/') -> "/"
                match('%') -> "%"
                else -> null
            } ?: break
            val right = parseUnary() ?: return null
            left = KodraExpr.Binary(op, left, right, span)
        }
        return left
    }

    private fun parseUnary(): KodraExpr? {
        skipWs()
        if (peek() == '!' && peekNext() != '=') {
            pos++
            val operand = parseUnary() ?: return null
            return KodraExpr.Unary("!", operand, span)
        }
        if (peek() == '-' && (pos + 1 < len) && !input[pos + 1].isDigit()) {
            pos++
            val operand = parseUnary() ?: return null
            return KodraExpr.Unary("-", operand, span)
        }
        if (peek() == '-' && pos + 1 < len && input[pos + 1].isDigit()) {
            return parseNumberLiteral()
        }
        return parsePostfix()
    }

    private fun parsePostfix(): KodraExpr? {
        var expr = parsePrimary() ?: return null
        while (true) {
            skipWs()
            when {
                match('.') -> {
                    val name = readIdent() ?: return null
                    skipWs()
                    if (match('(')) {
                        val args = parseArgList() ?: return null
                        // Treat obj.method(args...) as built-in call with receiver as first arg
                        expr = KodraExpr.Call(name, listOf(expr) + args, span)
                    } else {
                        expr = KodraExpr.MemberAccess(expr, name, span)
                    }
                }
                match('[') -> {
                    val index = parseTernary() ?: return null
                    skipWs()
                    if (!match(']')) return null
                    expr = KodraExpr.IndexAccess(expr, index, span)
                }
                else -> break
            }
        }
        return expr
    }

    private fun parsePrimary(): KodraExpr? {
        skipWs()
        if (pos >= len) return null
        val ch = input[pos]

        // Parenthesized expression
        if (ch == '(') {
            pos++
            val inner = parseTernary() ?: return null
            skipWs()
            if (!match(')')) return null
            return inner
        }

        // Array literal [a, b, c]
        if (ch == '[') {
            pos++
            val elems = mutableListOf<KodraExpr>()
            skipWs()
            if (match(']')) return KodraExpr.ArrayLit(elems, span)
            while (true) {
                val elem = parseTernary() ?: return null
                elems.add(elem)
                skipWs()
                if (match(',')) continue
                if (match(']')) break
                return null
            }
            return KodraExpr.ArrayLit(elems, span)
        }

        // ${var} or ${expr}
        if (ch == '$' && pos + 1 < len && input[pos + 1] == '{') {
            pos += 2
            val start = pos
            var depth = 1
            while (pos < len && depth > 0) {
                when (input[pos]) {
                    '{' -> depth++
                    '}' -> depth--
                }
                if (depth > 0) pos++
            }
            if (depth != 0) return null
            val innerRaw = input.substring(start, pos).trim()
            pos++ // consume '}'
            if (innerRaw.isEmpty()) return null
            // Simple identifier inside ${...}
            if (IDENT_ONLY.matches(innerRaw)) {
                return KodraExpr.StateRef(innerRaw, span)
            }
            return ExpressionParser(innerRaw, span, allowBareIdents = true).parse()
        }

        // String literal '...' or "..."
        if (ch == '\'' || ch == '"') {
            val quote = ch
            pos++
            val sb = StringBuilder()
            while (pos < len && input[pos] != quote) {
                if (input[pos] == '\\' && pos + 1 < len) {
                    pos++
                    sb.append(
                        when (input[pos]) {
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            '\\' -> '\\'
                            '\'' -> '\''
                            '"' -> '"'
                            else -> input[pos]
                        }
                    )
                } else {
                    sb.append(input[pos])
                }
                pos++
            }
            if (!match(quote)) return null
            return KodraExpr.StringLit(sb.toString(), span)
        }

        // Number literal
        if (ch.isDigit()) {
            return parseNumberLiteral()
        }

        // Identifier, keyword, or function call
        if (ch.isLetter() || ch == '_') {
            val ident = readIdent() ?: return null
            if (allowBareIdents) skipWs()
            if (match('(')) {
                val args = parseArgList() ?: return null
                return KodraExpr.Call(ident, args, span)
            }
            return when (ident) {
                "true" -> KodraExpr.BoolLit(true, span)
                "false" -> KodraExpr.BoolLit(false, span)
                "null" -> KodraExpr.NullLit(span)
                else -> if (allowBareIdents) KodraExpr.StateRef(ident, span) else null
            }
        }

        return null
    }

    private fun parseArgList(): List<KodraExpr>? {
        val args = mutableListOf<KodraExpr>()
        skipWs()
        if (match(')')) return args
        while (true) {
            val arg = parseTernary() ?: return null
            args.add(arg)
            skipWs()
            if (match(',')) continue
            if (match(')')) return args
            return null
        }
    }

    private fun parseNumberLiteral(): KodraExpr? {
        val start = pos
        if (peek() == '-') pos++
        var hasDigits = false
        while (pos < len && input[pos].isDigit()) {
            hasDigits = true
            pos++
        }
        if (!hasDigits) return null
        var isFloat = false
        if (peek() == '.' && pos + 1 < len && input[pos + 1].isDigit()) {
            isFloat = true
            pos++
            while (pos < len && input[pos].isDigit()) pos++
        }
        val numStr = input.substring(start, pos)
        val value = numStr.toDoubleOrNull() ?: return null
        return KodraExpr.NumberLit(value, isInt = !isFloat, span = span)
    }

    private fun readIdent(): String? {
        val start = pos
        if (pos >= len || !(input[pos].isLetter() || input[pos] == '_')) return null
        while (pos < len && (input[pos].isLetterOrDigit() || input[pos] == '_')) pos++
        return input.substring(start, pos)
    }

    private fun skipWs() {
        while (pos < len && input[pos].isWhitespace()) pos++
    }

    private fun peek(): Char = if (pos < len) input[pos] else '\u0000'
    private fun peekNext(): Char = if (pos + 1 < len) input[pos + 1] else '\u0000'

    private fun match(c: Char): Boolean {
        if (peek() == c) {
            pos++
            return true
        }
        return false
    }

    private fun matchStr(s: String): Boolean {
        if (input.startsWith(s, pos)) {
            pos += s.length
            return true
        }
        return false
    }

    companion object {
        private val IDENT_ONLY = Regex("^[a-zA-Z_][a-zA-Z0-9_]*$")

        /**
         * Parses a string that is intended as a pure expression (conditions, action values, visibleIf, etc.).
         * Returns null if it is not a valid expression (allowing caller to fall back to string literal).
         */
        fun parseStandalone(raw: String, span: SourceSpan): KodraExpr? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            // Quick check: must contain expression syntax so plain prose isn't misparsed
            val hasExprSignal = trimmed.contains("\${") ||
                trimmed.startsWith("!") ||
                trimmed.startsWith("(") ||
                trimmed.contains(" ? ") ||
                trimmed.contains("(") && trimmed.endsWith(")") ||
                trimmed.contains("==") || trimmed.contains("!=") ||
                trimmed.contains("&&") || trimmed.contains("||") ||
                trimmed.contains(" >= ") || trimmed.contains(" <= ") ||
                trimmed.contains(" > ") || trimmed.contains(" < ") ||
                trimmed.contains(" + ") || trimmed.contains(" - ") ||
                trimmed.contains(" * ") || trimmed.contains(" / ") ||
                trimmed.contains(" % ") ||
                trimmed.contains("[") && trimmed.contains("]")
            if (!hasExprSignal) return null
            return ExpressionParser(trimmed, span, allowBareIdents = false).parse()
        }

        /**
         * Parses an inline `${...}` segment inside a template string.
         */
        fun parseTemplateSegment(segment: String, span: SourceSpan): KodraExpr {
            val clean = segment.trim()
            if (IDENT_ONLY.matches(clean)) return KodraExpr.StateRef(clean, span)
            return ExpressionParser(clean, span, allowBareIdents = true).parse()
                ?: KodraExpr.StateRef(clean, span)
        }
    }
}
