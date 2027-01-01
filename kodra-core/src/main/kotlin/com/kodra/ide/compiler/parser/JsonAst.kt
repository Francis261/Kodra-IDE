package com.kodra.ide.compiler.parser

import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan

/**
 * Span-preserving RFC-8259 JSON AST for accurate IDE diagnostics,
 * go-to-definition, symbol indexing, and compiler error reporting.
 */
sealed class JsonNode(open val span: SourceSpan)

data class JsonProperty(
    val key: String,
    val keySpan: SourceSpan,
    val value: JsonNode
)

data class JsonObject(
    val properties: List<JsonProperty>,
    override val span: SourceSpan
) : JsonNode(span) {
    private val lookup: Map<String, JsonProperty> by lazy {
        properties.associateBy { it.key }
    }

    operator fun get(key: String): JsonNode? = lookup[key]?.value
    fun property(key: String): JsonProperty? = lookup[key]
    fun string(key: String): String? = (get(key) as? JsonString)?.value
    fun number(key: String): Double? = (get(key) as? JsonNumber)?.value
    fun int(key: String): Int? = (get(key) as? JsonNumber)?.value?.toInt()
    fun boolean(key: String): Boolean? = (get(key) as? JsonBoolean)?.value
    fun obj(key: String): JsonObject? = get(key) as? JsonObject
    fun arr(key: String): JsonArray? = get(key) as? JsonArray
    fun keys(): Set<String> = lookup.keys
}

data class JsonArray(
    val elements: List<JsonNode>,
    override val span: SourceSpan
) : JsonNode(span)

data class JsonString(
    val value: String,
    override val span: SourceSpan
) : JsonNode(span)

data class JsonNumber(
    val value: Double,
    val raw: String,
    override val span: SourceSpan
) : JsonNode(span) {
    val isInteger: Boolean get() = !raw.contains('.') && !raw.contains('e', ignoreCase = true)
}

data class JsonBoolean(
    val value: Boolean,
    override val span: SourceSpan
) : JsonNode(span)

data class JsonNull(
    override val span: SourceSpan
) : JsonNode(span)

private enum class TokenType {
    LBRACE, RBRACE, LBRACKET, RBRACKET, COLON, COMMA,
    STRING, NUMBER, TRUE, FALSE, NULL, EOF
}

private data class Token(
    val type: TokenType,
    val text: String,
    val span: SourceSpan
)

class JsonParser(
    private val file: String,
    private val source: String,
    private val diagnostics: DiagnosticBag
) {
    private var pos = 0
    private var line = 1
    private var col = 1
    private val tokens = mutableListOf<Token>()
    private var tokenIndex = 0

    fun parse(): JsonNode? {
        tokenize()
        if (tokens.isEmpty() || peek().type == TokenType.EOF) {
            diagnostics.error(
                code = "KDR0001",
                stage = CompilerStage.PARSER,
                message = "File is empty; expected a JSON object.",
                span = SourceSpan.unknown(file),
                hint = "Add a root object { ... }."
            )
            return null
        }
        val root = parseValue()
        if (root != null && peek().type != TokenType.EOF) {
            diagnostics.error(
                code = "KDR0002",
                stage = CompilerStage.PARSER,
                message = "Unexpected trailing token '${peek().text}'.",
                span = peek().span,
                hint = "Remove extra characters after the closing brace."
            )
        }
        return root
    }

    private fun tokenize() {
        while (pos < source.length) {
            val c = source[pos]
            when {
                c == ' ' || c == '\t' || c == '\r' -> advance()
                c == '\n' -> {
                    pos++
                    line++
                    col = 1
                }
                c == '{' -> addSingle(TokenType.LBRACE)
                c == '}' -> addSingle(TokenType.RBRACE)
                c == '[' -> addSingle(TokenType.LBRACKET)
                c == ']' -> addSingle(TokenType.RBRACKET)
                c == ':' -> addSingle(TokenType.COLON)
                c == ',' -> addSingle(TokenType.COMMA)
                c == '"' -> readString()
                c == '-' || c.isDigit() -> readNumber()
                c.isLetter() -> readLiteral()
                // Support line comments gracefully with a warning for developer ergonomics? No, strict JSON error with hint.
                c == '/' && pos + 1 < source.length && source[pos + 1] == '/' -> {
                    val startSpan = currentSpan()
                    while (pos < source.length && source[pos] != '\n') advance()
                    diagnostics.warning(
                        code = "KDR0009",
                        stage = CompilerStage.LEXER,
                        message = "Line comment '//' is not standard JSON and was ignored.",
                        span = startSpan,
                        hint = "Use a \"_comment\" field for strict JSON compatibility."
                    )
                }
                else -> {
                    diagnostics.error(
                        code = "KDR0003",
                        stage = CompilerStage.LEXER,
                        message = "Unexpected character '$c'.",
                        span = currentSpan()
                    )
                    advance()
                }
            }
        }
        tokens.add(Token(TokenType.EOF, "", currentSpan()))
    }

    private fun addSingle(type: TokenType) {
        val startOffset = pos
        val startLine = line
        val startCol = col
        val ch = source[pos].toString()
        advance()
        tokens.add(Token(type, ch, SourceSpan(file, startLine, startCol, line, col, startOffset, 1)))
    }

    private fun readString() {
        val startOffset = pos
        val startLine = line
        val startCol = col
        advance() // opening quote
        val sb = StringBuilder()
        var closed = false
        while (pos < source.length) {
            val c = source[pos]
            if (c == '"') {
                advance()
                closed = true
                break
            } else if (c == '\\') {
                advance()
                if (pos >= source.length) break
                when (val esc = source[pos]) {
                    '"' -> { sb.append('"'); advance() }
                    '\\' -> { sb.append('\\'); advance() }
                    '/' -> { sb.append('/'); advance() }
                    'b' -> { sb.append('\b'); advance() }
                    'f' -> { sb.append('\u000C'); advance() }
                    'n' -> { sb.append('\n'); advance() }
                    'r' -> { sb.append('\r'); advance() }
                    't' -> { sb.append('\t'); advance() }
                    'u' -> {
                        if (pos + 4 < source.length) {
                            val hex = source.substring(pos + 1, pos + 5)
                            val parsed = hex.toIntOrNull(16)
                            if (parsed != null) {
                                sb.append(parsed.toChar())
                                repeat(5) { advance() }
                            } else {
                                diagnostics.error("KDR0004", CompilerStage.LEXER, "Invalid unicode escape '\\u$hex'.", currentSpan())
                                advance()
                            }
                        } else {
                            diagnostics.error("KDR0004", CompilerStage.LEXER, "Incomplete unicode escape.", currentSpan())
                            advance()
                        }
                    }
                    else -> {
                        diagnostics.error("KDR0004", CompilerStage.LEXER, "Invalid escape sequence '\\$esc'.", currentSpan())
                        sb.append(esc)
                        advance()
                    }
                }
            } else if (c == '\n') {
                diagnostics.error(
                    code = "KDR0005",
                    stage = CompilerStage.LEXER,
                    message = "Unterminated string literal.",
                    span = SourceSpan(file, startLine, startCol, line, col, startOffset, pos - startOffset),
                    hint = "Close the string with '\"' before the end of the line."
                )
                return
            } else {
                sb.append(c)
                advance()
            }
        }
        val span = SourceSpan(file, startLine, startCol, line, col, startOffset, pos - startOffset)
        if (!closed) {
            diagnostics.error("KDR0005", CompilerStage.LEXER, "Unterminated string literal.", span)
        }
        tokens.add(Token(TokenType.STRING, sb.toString(), span))
    }

    private fun readNumber() {
        val startOffset = pos
        val startLine = line
        val startCol = col
        if (source[pos] == '-') advance()
        while (pos < source.length && source[pos].isDigit()) advance()
        if (pos < source.length && source[pos] == '.') {
            advance()
            while (pos < source.length && source[pos].isDigit()) advance()
        }
        if (pos < source.length && (source[pos] == 'e' || source[pos] == 'E')) {
            advance()
            if (pos < source.length && (source[pos] == '+' || source[pos] == '-')) advance()
            while (pos < source.length && source[pos].isDigit()) advance()
        }
        val raw = source.substring(startOffset, pos)
        val span = SourceSpan(file, startLine, startCol, line, col, startOffset, pos - startOffset)
        if (raw.toDoubleOrNull() == null) {
            diagnostics.error("KDR0006", CompilerStage.LEXER, "Invalid number literal '$raw'.", span)
        }
        tokens.add(Token(TokenType.NUMBER, raw, span))
    }

    private fun readLiteral() {
        val startOffset = pos
        val startLine = line
        val startCol = col
        while (pos < source.length && (source[pos].isLetterOrDigit() || source[pos] == '_')) advance()
        val text = source.substring(startOffset, pos)
        val span = SourceSpan(file, startLine, startCol, line, col, startOffset, pos - startOffset)
        when (text) {
            "true" -> tokens.add(Token(TokenType.TRUE, text, span))
            "false" -> tokens.add(Token(TokenType.FALSE, text, span))
            "null" -> tokens.add(Token(TokenType.NULL, text, span))
            else -> {
                diagnostics.error(
                    code = "KDR0007",
                    stage = CompilerStage.LEXER,
                    message = "Unexpected identifier '$text'.",
                    span = span,
                    hint = "Wrap strings in double quotes (\"$text\")."
                )
            }
        }
    }

    private fun parseValue(): JsonNode? {
        val t = peek()
        return when (t.type) {
            TokenType.LBRACE -> parseObject()
            TokenType.LBRACKET -> parseArray()
            TokenType.STRING -> {
                next()
                JsonString(t.text, t.span)
            }
            TokenType.NUMBER -> {
                next()
                JsonNumber(t.text.toDoubleOrNull() ?: 0.0, t.text, t.span)
            }
            TokenType.TRUE -> {
                next()
                JsonBoolean(true, t.span)
            }
            TokenType.FALSE -> {
                next()
                JsonBoolean(false, t.span)
            }
            TokenType.NULL -> {
                next()
                JsonNull(t.span)
            }
            TokenType.EOF -> {
                diagnostics.error("KDR0010", CompilerStage.PARSER, "Unexpected end of file.", t.span)
                null
            }
            else -> {
                diagnostics.error("KDR0011", CompilerStage.PARSER, "Expected a value but found '${t.text}'.", t.span)
                next()
                null
            }
        }
    }

    private fun parseObject(): JsonObject {
        val open = next()
        val properties = mutableListOf<JsonProperty>()
        val seenKeys = mutableSetOf<String>()
        while (peek().type != TokenType.RBRACE && peek().type != TokenType.EOF) {
            val keyToken = peek()
            if (keyToken.type != TokenType.STRING) {
                diagnostics.error(
                    code = "KDR0012",
                    stage = CompilerStage.PARSER,
                    message = "Expected property name string but found '${keyToken.text}'.",
                    span = keyToken.span,
                    hint = "Enclose JSON keys in double quotes."
                )
                if (keyToken.type == TokenType.COMMA) {
                    next()
                    continue
                }
                next()
                if (peek().type == TokenType.EOF) break
                continue
            }
            next()
            if (!seenKeys.add(keyToken.text)) {
                diagnostics.warning(
                    code = "KDR0015",
                    stage = CompilerStage.PARSER,
                    message = "Duplicate property '${keyToken.text}' in object.",
                    span = keyToken.span,
                    hint = "Remove the duplicate key so behavior is unambiguous."
                )
            }
            if (peek().type == TokenType.COLON) {
                next()
            } else {
                diagnostics.error(
                    code = "KDR0013",
                    stage = CompilerStage.PARSER,
                    message = "Expected ':' after property '${keyToken.text}'.",
                    span = peek().span
                )
            }
            val value = parseValue() ?: JsonNull(peek().span)
            properties.add(JsonProperty(keyToken.text, keyToken.span, value))
            if (peek().type == TokenType.COMMA) {
                next()
                if (peek().type == TokenType.RBRACE) {
                    diagnostics.error(
                        code = "KDR0014",
                        stage = CompilerStage.PARSER,
                        message = "Trailing comma before '}' is invalid in JSON.",
                        span = peek().span,
                        hint = "Remove the comma after the last property."
                    )
                    break
                }
            } else if (peek().type != TokenType.RBRACE) {
                diagnostics.error(
                    code = "KDR0016",
                    stage = CompilerStage.PARSER,
                    message = "Expected ',' or '}' after property '${keyToken.text}'.",
                    span = peek().span
                )
                if (peek().type == TokenType.EOF) break
            }
        }
        val close = if (peek().type == TokenType.RBRACE) {
            next()
        } else {
            diagnostics.error(
                code = "KDR0017",
                stage = CompilerStage.PARSER,
                message = "Unclosed object '{'; expected '}'.",
                span = open.span
            )
            peek()
        }
        return JsonObject(
            properties = properties,
            span = open.span.copy(endLine = close.span.endLine, endColumn = close.span.endColumn)
        )
    }

    private fun parseArray(): JsonArray {
        val open = next()
        val elements = mutableListOf<JsonNode>()
        while (peek().type != TokenType.RBRACKET && peek().type != TokenType.EOF) {
            val value = parseValue() ?: break
            elements.add(value)
            if (peek().type == TokenType.COMMA) {
                next()
                if (peek().type == TokenType.RBRACKET) {
                    diagnostics.error(
                        code = "KDR0014",
                        stage = CompilerStage.PARSER,
                        message = "Trailing comma before ']' is invalid in JSON.",
                        span = peek().span,
                        hint = "Remove the comma after the last element."
                    )
                    break
                }
            } else if (peek().type != TokenType.RBRACKET) {
                diagnostics.error(
                    code = "KDR0018",
                    stage = CompilerStage.PARSER,
                    message = "Expected ',' or ']' in array.",
                    span = peek().span
                )
                if (peek().type == TokenType.EOF) break
            }
        }
        val close = if (peek().type == TokenType.RBRACKET) {
            next()
        } else {
            diagnostics.error(
                code = "KDR0019",
                stage = CompilerStage.PARSER,
                message = "Unclosed array '['; expected ']'.",
                span = open.span
            )
            peek()
        }
        return JsonArray(
            elements = elements,
            span = open.span.copy(endLine = close.span.endLine, endColumn = close.span.endColumn)
        )
    }

    private fun peek(): Token = tokens.getOrElse(tokenIndex) { tokens.last() }
    private fun next(): Token {
        val t = peek()
        if (tokenIndex < tokens.size - 1) tokenIndex++
        return t
    }

    private fun advance() {
        pos++
        col++
    }

    private fun currentSpan(): SourceSpan = SourceSpan(file, line, col, line, col + 1, pos, 1)
}

object JsonFormatter {
    fun format(source: String, indentSpaces: Int = 2): String? {
        val bag = DiagnosticBag()
        val node = JsonParser("<format>", source, bag).parse() ?: return null
        if (bag.hasErrors) return null
        return render(node, 0, " ".repeat(indentSpaces))
    }

    fun render(node: JsonNode, depth: Int, indentUnit: String = "  "): String {
        val pad = indentUnit.repeat(depth)
        val innerPad = indentUnit.repeat(depth + 1)
        return when (node) {
            is JsonString -> "\"${escape(node.value)}\""
            is JsonNumber -> node.raw
            is JsonBoolean -> node.value.toString()
            is JsonNull -> "null"
            is JsonArray -> {
                if (node.elements.isEmpty()) "[]"
                else buildString {
                    append("[\n")
                    node.elements.forEachIndexed { idx, elem ->
                        append(innerPad)
                        append(render(elem, depth + 1, indentUnit))
                        if (idx < node.elements.lastIndex) append(",")
                        append("\n")
                    }
                    append(pad).append("]")
                }
            }
            is JsonObject -> {
                if (node.properties.isEmpty()) "{}"
                else buildString {
                    append("{\n")
                    node.properties.forEachIndexed { idx, prop ->
                        append(innerPad)
                        append("\"").append(escape(prop.key)).append("\": ")
                        append(render(prop.value, depth + 1, indentUnit))
                        if (idx < node.properties.lastIndex) append(",")
                        append("\n")
                    }
                    append(pad).append("}")
                }
            }
        }
    }

    fun escape(value: String): String = buildString {
        value.forEach { c ->
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> append(c)
            }
        }
    }
}
