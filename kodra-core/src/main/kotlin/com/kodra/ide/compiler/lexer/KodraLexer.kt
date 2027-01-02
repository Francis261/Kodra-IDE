package com.kodra.ide.compiler.lexer

import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan

/**
 * Distinguishes legacy JSON-schema `.kodra` manifests from native text-based Kodra language files.
 */
enum class KodraSourceFormat {
    JSON_SCHEMA,
    KODRA_LANG;

    companion object {
        fun detect(source: String): KodraSourceFormat {
            var i = 0
            while (i < source.length && source[i].isWhitespace()) i++
            return if (i < source.length && source[i] == '{') JSON_SCHEMA else KODRA_LANG
        }
    }
}

enum class KodraTokenKind {
    // Literals & identifiers
    IDENT,
    INT_LIT,
    FLOAT_LIT,
    CHAR_LIT,
    STRING_LIT,
    STRING_START,
    STRING_PART,
    STRING_END,
    INTERP_START,
    INTERP_END,

    // Declaration & visibility keywords
    LET, CONST, VAR, FN,
    CLASS, STRUCT, INTERFACE, ENUM, TYPE,
    IMPORT, EXPORT, FROM, AS, MODULE,
    PUB, PRIVATE, INTERNAL, OVERRIDE, EXTENDS, IMPLEMENTS,
    PLATFORM, SCREEN, STATE, COMPONENT, APP, NAVIGATION, START, COMPUTED,

    // Control-flow keywords
    IF, ELSE, MATCH, SWITCH, CASE, DEFAULT,
    FOR, IN, WHILE, REPEAT, BREAK, CONTINUE, RETURN,

    // Error handling & async keywords
    TRY, CATCH, FINALLY, THROW, ASYNC, AWAIT,

    // Value keywords
    TRUE, FALSE, NULL, THIS, SUPER,

    // Delimiters & punctuation
    LPAREN, RPAREN, LBRACE, RBRACE, LBRACKET, RBRACKET,
    COMMA, DOT, COLON, SEMICOLON, QUESTION, AT, COLON_COLON,

    // Operators
    PLUS, MINUS, STAR, SLASH, PERCENT,
    ASSIGN, PLUS_ASSIGN, MINUS_ASSIGN, STAR_ASSIGN, SLASH_ASSIGN, PERCENT_ASSIGN,
    EQ, NEQ, LT, LTE, GT, GTE,
    AND, OR, BANG,
    ARROW, FAT_ARROW, RANGE, RANGE_EXCLUSIVE,
    ELVIS, SAFE_DOT, NON_NULL,
    PIPE, AMP,

    // Trivia / control
    NEWLINE,
    ERROR,
    EOF
}

data class KodraToken(
    val kind: KodraTokenKind,
    val lexeme: String,
    val span: SourceSpan,
    val literalValue: Any? = null
)

private val KODRA_KEYWORDS: Map<String, KodraTokenKind> = mapOf(
    "let" to KodraTokenKind.LET,
    "const" to KodraTokenKind.CONST,
    "var" to KodraTokenKind.VAR,
    "fn" to KodraTokenKind.FN,
    "fun" to KodraTokenKind.FN,
    "class" to KodraTokenKind.CLASS,
    "struct" to KodraTokenKind.STRUCT,
    "interface" to KodraTokenKind.INTERFACE,
    "enum" to KodraTokenKind.ENUM,
    "type" to KodraTokenKind.TYPE,
    "import" to KodraTokenKind.IMPORT,
    "export" to KodraTokenKind.EXPORT,
    "from" to KodraTokenKind.FROM,
    "as" to KodraTokenKind.AS,
    "module" to KodraTokenKind.MODULE,
    "pub" to KodraTokenKind.PUB,
    "private" to KodraTokenKind.PRIVATE,
    "internal" to KodraTokenKind.INTERNAL,
    "override" to KodraTokenKind.OVERRIDE,
    "extends" to KodraTokenKind.EXTENDS,
    "implements" to KodraTokenKind.IMPLEMENTS,
    "platform" to KodraTokenKind.PLATFORM,
    "screen" to KodraTokenKind.SCREEN,
    "state" to KodraTokenKind.STATE,
    "component" to KodraTokenKind.COMPONENT,
    "app" to KodraTokenKind.APP,
    "navigation" to KodraTokenKind.NAVIGATION,
    "start" to KodraTokenKind.START,
    "computed" to KodraTokenKind.COMPUTED,
    "if" to KodraTokenKind.IF,
    "else" to KodraTokenKind.ELSE,
    "match" to KodraTokenKind.MATCH,
    "when" to KodraTokenKind.MATCH,
    "switch" to KodraTokenKind.SWITCH,
    "case" to KodraTokenKind.CASE,
    "default" to KodraTokenKind.DEFAULT,
    "for" to KodraTokenKind.FOR,
    "in" to KodraTokenKind.IN,
    "while" to KodraTokenKind.WHILE,
    "repeat" to KodraTokenKind.REPEAT,
    "break" to KodraTokenKind.BREAK,
    "continue" to KodraTokenKind.CONTINUE,
    "return" to KodraTokenKind.RETURN,
    "try" to KodraTokenKind.TRY,
    "catch" to KodraTokenKind.CATCH,
    "finally" to KodraTokenKind.FINALLY,
    "throw" to KodraTokenKind.THROW,
    "async" to KodraTokenKind.ASYNC,
    "await" to KodraTokenKind.AWAIT,
    "true" to KodraTokenKind.TRUE,
    "false" to KodraTokenKind.FALSE,
    "null" to KodraTokenKind.NULL,
    "this" to KodraTokenKind.THIS,
    "super" to KodraTokenKind.SUPER
)

/**
 * Platform-neutral lexer for the text-based Kodra programming language.
 *
 * Produces a complete token stream with exact 1-based [SourceSpan] positions,
 * nested block comments, hex/binary/scientific numeric literals, escape sequences,
 * and nested `${...}` string interpolation using a brace-depth mode stack.
 */
class KodraLexer(
    private val file: String,
    private val source: String,
    private val diagnostics: DiagnosticBag = DiagnosticBag(),
    private val includeNewlines: Boolean = false
) {
    private var index = 0
    private var line = 1
    private var col = 1

    /**
     * Tracks active string interpolation frames. Each entry is the brace depth
     * inside a `${ ... }` expression; when depth returns to 0 on `}`, lexing
     * resumes inside the enclosing string literal.
     */
    private val interpBraceStack = ArrayDeque<Int>()

    fun tokenize(): List<KodraToken> = tokenizeAll()

    private fun peek(offset: Int = 0): Char =
        if (index + offset < source.length) source[index + offset] else '\u0000'

    private fun isAtEnd(): Boolean = index >= source.length

    private fun advance(): Char {
        val c = source[index++]
        if (c == '\n') {
            line++
            col = 1
        } else {
            col++
        }
        return c
    }

    private fun match(expected: Char): Boolean {
        if (isAtEnd() || source[index] != expected) return false
        advance()
        return true
    }

    private fun spanFrom(startOffset: Int, startLine: Int, startCol: Int): SourceSpan =
        SourceSpan(
            file = file,
            line = startLine,
            column = startCol,
            endLine = line,
            endColumn = col,
            offset = startOffset,
            length = (index - startOffset).coerceAtLeast(1)
        )

    private fun nextToken(): KodraToken {
        while (!isAtEnd()) {
            val c = peek()
            when {
                c == ' ' || c == '\t' || c == '\r' -> advance()
                c == '\n' -> {
                    val so = index; val sl = line; val sc = col
                    advance()
                    if (includeNewlines) {
                        return KodraToken(KodraTokenKind.NEWLINE, "\\n", spanFrom(so, sl, sc))
                    }
                }
                c == '/' && peek(1) == '/' -> skipLineComment()
                c == '/' && peek(1) == '*' -> skipBlockComment()
                else -> break
            }
        }

        if (isAtEnd()) {
            while (interpBraceStack.isNotEmpty()) {
                interpBraceStack.removeLast()
                diagnostics.error(
                    code = "KDR0007",
                    stage = CompilerStage.LEXER,
                    message = "Unterminated string interpolation '\${...}'.",
                    span = SourceSpan(file, line, col, line, col, index, 1)
                )
            }
            return KodraToken(KodraTokenKind.EOF, "", SourceSpan(file, line, col, line, col, index, 0))
        }

        val startOffset = index
        val startLine = line
        val startCol = col
        val c = advance()

        return when {
            c == '"' -> lexString(startOffset, startLine, startCol, continuation = false)
            c == '\'' -> lexChar(startOffset, startLine, startCol)
            c.isDigit() -> lexNumber(c, startOffset, startLine, startCol)
            isIdentStart(c) -> lexIdentifierOrKeyword(startOffset, startLine, startCol)

            c == '(' -> single(KodraTokenKind.LPAREN, "(", startOffset, startLine, startCol)
            c == ')' -> single(KodraTokenKind.RPAREN, ")", startOffset, startLine, startCol)
            c == '[' -> single(KodraTokenKind.LBRACKET, "[", startOffset, startLine, startCol)
            c == ']' -> single(KodraTokenKind.RBRACKET, "]", startOffset, startLine, startCol)
            c == ',' -> single(KodraTokenKind.COMMA, ",", startOffset, startLine, startCol)
            c == ';' -> single(KodraTokenKind.SEMICOLON, ";", startOffset, startLine, startCol)
            c == '@' -> single(KodraTokenKind.AT, "@", startOffset, startLine, startCol)

            c == '{' -> {
                if (interpBraceStack.isNotEmpty()) {
                    interpBraceStack[interpBraceStack.lastIndex] = interpBraceStack.last() + 1
                }
                single(KodraTokenKind.LBRACE, "{", startOffset, startLine, startCol)
            }
            c == '}' -> {
                if (interpBraceStack.isNotEmpty()) {
                    val depth = interpBraceStack.last()
                    if (depth == 0) {
                        interpBraceStack.removeLast()
                        val endTok = KodraToken(KodraTokenKind.INTERP_END, "}", spanFrom(startOffset, startLine, startCol))
                        // Immediately queue continuation lexing via a tiny buffer or inline?
                        // We return INTERP_END and remember we need to continue the enclosing string!
                        pendingStringContinuation = true
                        return endTok
                    } else {
                        interpBraceStack[interpBraceStack.lastIndex] = depth - 1
                    }
                }
                single(KodraTokenKind.RBRACE, "}", startOffset, startLine, startCol)
            }

            c == ':' -> if (match(':')) single(KodraTokenKind.COLON_COLON, "::", startOffset, startLine, startCol)
                        else single(KodraTokenKind.COLON, ":", startOffset, startLine, startCol)

            c == '?' -> when {
                match(':') -> single(KodraTokenKind.ELVIS, "?:", startOffset, startLine, startCol)
                match('.') -> single(KodraTokenKind.SAFE_DOT, "?.", startOffset, startLine, startCol)
                else -> single(KodraTokenKind.QUESTION, "?", startOffset, startLine, startCol)
            }

            c == '.' -> when {
                match('.') -> if (match('<')) single(KodraTokenKind.RANGE_EXCLUSIVE, "..<", startOffset, startLine, startCol)
                              else single(KodraTokenKind.RANGE, "..", startOffset, startLine, startCol)
                else -> single(KodraTokenKind.DOT, ".", startOffset, startLine, startCol)
            }

            c == '+' -> if (match('=')) single(KodraTokenKind.PLUS_ASSIGN, "+=", startOffset, startLine, startCol)
                        else single(KodraTokenKind.PLUS, "+", startOffset, startLine, startCol)

            c == '-' -> when {
                match('=') -> single(KodraTokenKind.MINUS_ASSIGN, "-=", startOffset, startLine, startCol)
                match('>') -> single(KodraTokenKind.ARROW, "->", startOffset, startLine, startCol)
                else -> single(KodraTokenKind.MINUS, "-", startOffset, startLine, startCol)
            }

            c == '*' -> if (match('=')) single(KodraTokenKind.STAR_ASSIGN, "*=", startOffset, startLine, startCol)
                        else single(KodraTokenKind.STAR, "*", startOffset, startLine, startCol)

            c == '/' -> if (match('=')) single(KodraTokenKind.SLASH_ASSIGN, "/=", startOffset, startLine, startCol)
                        else single(KodraTokenKind.SLASH, "/", startOffset, startLine, startCol)

            c == '%' -> if (match('=')) single(KodraTokenKind.PERCENT_ASSIGN, "%=", startOffset, startLine, startCol)
                        else single(KodraTokenKind.PERCENT, "%", startOffset, startLine, startCol)

            c == '=' -> when {
                match('=') -> single(KodraTokenKind.EQ, "==", startOffset, startLine, startCol)
                match('>') -> single(KodraTokenKind.FAT_ARROW, "=>", startOffset, startLine, startCol)
                else -> single(KodraTokenKind.ASSIGN, "=", startOffset, startLine, startCol)
            }

            c == '!' -> when {
                match('=') -> single(KodraTokenKind.NEQ, "!=", startOffset, startLine, startCol)
                match('!') -> single(KodraTokenKind.NON_NULL, "!!", startOffset, startLine, startCol)
                else -> single(KodraTokenKind.BANG, "!", startOffset, startLine, startCol)
            }

            c == '<' -> if (match('=')) single(KodraTokenKind.LTE, "<=", startOffset, startLine, startCol)
                        else single(KodraTokenKind.LT, "<", startOffset, startLine, startCol)

            c == '>' -> if (match('=')) single(KodraTokenKind.GTE, ">=", startOffset, startLine, startCol)
                        else single(KodraTokenKind.GT, ">", startOffset, startLine, startCol)

            c == '&' -> if (match('&')) single(KodraTokenKind.AND, "&&", startOffset, startLine, startCol)
                        else single(KodraTokenKind.AMP, "&", startOffset, startLine, startCol)

            c == '|' -> if (match('|')) single(KodraTokenKind.OR, "||", startOffset, startLine, startCol)
                        else single(KodraTokenKind.PIPE, "|", startOffset, startLine, startCol)

            else -> {
                val span = spanFrom(startOffset, startLine, startCol)
                diagnostics.error(
                    code = "KDR0006",
                    stage = CompilerStage.LEXER,
                    message = "Unexpected character '$c'.",
                    span = span
                )
                KodraToken(KodraTokenKind.ERROR, c.toString(), span)
            }
        }
    }

    private var pendingStringContinuation = false
    private var pendingInterpStart: KodraToken? = null

    /**
     * Public pull-style entrypoint that correctly sequences interpolation tokens:
     *   STRING_START -> INTERP_START -> <expr tokens> -> INTERP_END -> STRING_PART/STRING_END.
     */
    fun next(): KodraToken {
        val queued = pendingInterpStart
        if (queued != null) {
            pendingInterpStart = null
            return queued
        }
        if (pendingStringContinuation) {
            pendingStringContinuation = false
            return lexString(index, line, col, continuation = true)
        }
        return nextToken()
    }

    fun tokenizeAll(): List<KodraToken> {
        val tokens = mutableListOf<KodraToken>()
        while (true) {
            val tok = next()
            tokens.add(tok)
            if (tok.kind == KodraTokenKind.EOF) break
        }
        return tokens
    }

    private fun single(kind: KodraTokenKind, lexeme: String, so: Int, sl: Int, sc: Int): KodraToken =
        KodraToken(kind, lexeme, spanFrom(so, sl, sc))

    private fun skipLineComment() {
        advance(); advance() // //
        while (!isAtEnd() && peek() != '\n') advance()
    }

    private fun skipBlockComment() {
        val so = index; val sl = line; val sc = col
        advance(); advance() // /*
        var depth = 1
        while (!isAtEnd() && depth > 0) {
            val c = advance()
            if (c == '/' && peek() == '*') {
                advance(); depth++
            } else if (c == '*' && peek() == '/') {
                advance(); depth--
            }
        }
        if (depth > 0) {
            diagnostics.error(
                code = "KDR0002",
                stage = CompilerStage.LEXER,
                message = "Unterminated block comment.",
                span = spanFrom(so, sl, sc)
            )
        }
    }

    private fun lexString(startOffset: Int, startLine: Int, startCol: Int, continuation: Boolean): KodraToken {
        val sb = StringBuilder()
        while (!isAtEnd()) {
            val c = peek()
            if (c == '"') {
                advance()
                val raw = source.substring(startOffset, index)
                val kind = if (continuation) KodraTokenKind.STRING_END else KodraTokenKind.STRING_LIT
                return KodraToken(kind, raw, spanFrom(startOffset, startLine, startCol), literalValue = sb.toString())
            }
            if (c == '$' && peek(1) == '{') {
                val raw = source.substring(startOffset, index)
                val strSpan = spanFrom(startOffset, startLine, startCol)
                val iso = index; val isl = line; val isc = col
                advance(); advance() // ${
                interpBraceStack.addLast(0)
                pendingInterpStart = KodraToken(KodraTokenKind.INTERP_START, "\${", spanFrom(iso, isl, isc))
                val kind = if (continuation) KodraTokenKind.STRING_PART else KodraTokenKind.STRING_START
                return KodraToken(kind, raw, strSpan, literalValue = sb.toString())
            }
            if (c == '\n') {
                val span = spanFrom(startOffset, startLine, startCol)
                diagnostics.error(
                    code = "KDR0001",
                    stage = CompilerStage.LEXER,
                    message = "Unterminated string literal.",
                    span = span
                )
                return KodraToken(KodraTokenKind.ERROR, source.substring(startOffset, index), span)
            }
            if (c == '\\') {
                advance()
                sb.append(lexEscape())
            } else {
                sb.append(advance())
            }
        }
        val span = spanFrom(startOffset, startLine, startCol)
        diagnostics.error(
            code = "KDR0001",
            stage = CompilerStage.LEXER,
            message = "Unterminated string literal.",
            span = span
        )
        return KodraToken(KodraTokenKind.ERROR, source.substring(startOffset, index), span)
    }

    private fun lexChar(startOffset: Int, startLine: Int, startCol: Int): KodraToken {
        if (isAtEnd() || peek() == '\n') {
            val span = spanFrom(startOffset, startLine, startCol)
            diagnostics.error("KDR0005", CompilerStage.LEXER, "Unterminated character literal.", span)
            return KodraToken(KodraTokenKind.ERROR, source.substring(startOffset, index), span)
        }
        val ch = if (peek() == '\\') {
            advance()
            lexEscape()
        } else {
            advance()
        }
        if (isAtEnd() || advance() != '\'') {
            val span = spanFrom(startOffset, startLine, startCol)
            diagnostics.error("KDR0005", CompilerStage.LEXER, "Malformed character literal; expected closing '''.", span)
            return KodraToken(KodraTokenKind.ERROR, source.substring(startOffset, index), span)
        }
        return KodraToken(
            kind = KodraTokenKind.CHAR_LIT,
            lexeme = source.substring(startOffset, index),
            span = spanFrom(startOffset, startLine, startCol),
            literalValue = ch
        )
    }

    private fun lexEscape(): Char {
        if (isAtEnd()) return '\\'
        val escOffset = index; val escLine = line; val escCol = col
        return when (val e = advance()) {
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            '\\' -> '\\'
            '"' -> '"'
            '\'' -> '\''
            '$' -> '$'
            '0' -> '\u0000'
            'u' -> {
                val hex = StringBuilder()
                repeat(4) {
                    if (!isAtEnd() && peek().isHexDigit()) hex.append(advance())
                }
                if (hex.length != 4) {
                    diagnostics.error(
                        code = "KDR0003",
                        stage = CompilerStage.LEXER,
                        message = "Invalid unicode escape '\\u$hex' (expected 4 hex digits).",
                        span = spanFrom(escOffset, escLine, escCol)
                    )
                    '?'
                } else {
                    hex.toString().toInt(16).toChar()
                }
            }
            else -> {
                diagnostics.error(
                    code = "KDR0003",
                    stage = CompilerStage.LEXER,
                    message = "Invalid escape sequence '\\$e'.",
                    span = spanFrom(escOffset, escLine, escCol)
                )
                e
            }
        }
    }

    private fun lexNumber(first: Char, startOffset: Int, startLine: Int, startCol: Int): KodraToken {
        // Hex (0x...) or binary (0b...)
        if (first == '0' && (peek() == 'x' || peek() == 'X')) {
            advance()
            val digits = StringBuilder()
            while (!isAtEnd() && (peek().isHexDigit() || peek() == '_')) {
                val ch = advance()
                if (ch != '_') digits.append(ch)
            }
            val span = spanFrom(startOffset, startLine, startCol)
            val lexeme = source.substring(startOffset, index)
            if (digits.isEmpty() || lexeme.endsWith('_')) {
                diagnostics.error("KDR0004", CompilerStage.LEXER, "Malformed hexadecimal literal '$lexeme'.", span)
                return KodraToken(KodraTokenKind.ERROR, lexeme, span)
            }
            return KodraToken(KodraTokenKind.INT_LIT, lexeme, span, digits.toString().toLongOrNull(16))
        }
        if (first == '0' && (peek() == 'b' || peek() == 'B')) {
            advance()
            val digits = StringBuilder()
            while (!isAtEnd() && (peek() == '0' || peek() == '1' || peek() == '_')) {
                val ch = advance()
                if (ch != '_') digits.append(ch)
            }
            val span = spanFrom(startOffset, startLine, startCol)
            val lexeme = source.substring(startOffset, index)
            if (digits.isEmpty() || lexeme.endsWith('_')) {
                diagnostics.error("KDR0004", CompilerStage.LEXER, "Malformed binary literal '$lexeme'.", span)
                return KodraToken(KodraTokenKind.ERROR, lexeme, span)
            }
            return KodraToken(KodraTokenKind.INT_LIT, lexeme, span, digits.toString().toLongOrNull(2))
        }

        val cleaned = StringBuilder().append(first)
        var isFloat = false
        while (!isAtEnd() && (peek().isDigit() || peek() == '_')) {
            val ch = advance()
            if (ch != '_') cleaned.append(ch)
        }
        // Decimal point only if followed by a digit (preserve range `1..5` and member call `42.toString()`)
        if (peek() == '.' && peek(1).isDigit()) {
            isFloat = true
            cleaned.append(advance())
            while (!isAtEnd() && (peek().isDigit() || peek() == '_')) {
                val ch = advance()
                if (ch != '_') cleaned.append(ch)
            }
        }
        // Scientific exponent
        if (peek() == 'e' || peek() == 'E') {
            isFloat = true
            cleaned.append(advance())
            if (peek() == '+' || peek() == '-') cleaned.append(advance())
            val expStart = index
            while (!isAtEnd() && peek().isDigit()) cleaned.append(advance())
            if (index == expStart) {
                val lexeme = source.substring(startOffset, index)
                val span = spanFrom(startOffset, startLine, startCol)
                diagnostics.error("KDR0004", CompilerStage.LEXER, "Malformed exponent in number literal '$lexeme'.", span)
                return KodraToken(KodraTokenKind.ERROR, lexeme, span)
            }
        }

        val lexeme = source.substring(startOffset, index)
        val span = spanFrom(startOffset, startLine, startCol)
        if (lexeme.endsWith('_')) {
            diagnostics.error("KDR0004", CompilerStage.LEXER, "Numeric literal '$lexeme' cannot end with '_'.", span)
            return KodraToken(KodraTokenKind.ERROR, lexeme, span)
        }
        return if (isFloat) {
            KodraToken(KodraTokenKind.FLOAT_LIT, lexeme, span, cleaned.toString().toDoubleOrNull())
        } else {
            KodraToken(KodraTokenKind.INT_LIT, lexeme, span, cleaned.toString().toLongOrNull())
        }
    }

    private fun lexIdentifierOrKeyword(startOffset: Int, startLine: Int, startCol: Int): KodraToken {
        while (!isAtEnd() && isIdentPart(peek())) advance()
        val lexeme = source.substring(startOffset, index)
        val span = spanFrom(startOffset, startLine, startCol)
        val kind = KODRA_KEYWORDS[lexeme] ?: KodraTokenKind.IDENT
        val litVal: Any? = when (kind) {
            KodraTokenKind.TRUE -> true
            KodraTokenKind.FALSE -> false
            else -> null
        }
        return KodraToken(kind, lexeme, span, literalValue = litVal)
    }

    private fun isIdentStart(c: Char): Boolean = c.isLetter() || c == '_'
    private fun isIdentPart(c: Char): Boolean = c.isLetterOrDigit() || c == '_'
    private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
}
