package com.kodra.ide.compiler.lexer

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KodraLexerTest {

    @Test
    fun `detects JSON schema vs text-based Kodra source format`() {
        assertEquals(KodraSourceFormat.JSON_SCHEMA, KodraSourceFormat.detect("  \n{ \"kodra\": {} }"))
        assertEquals(KodraSourceFormat.KODRA_LANG, KodraSourceFormat.detect("// comment\nfn main() {}"))
    }

    @Test
    fun `tokenizes declarations, types, operators, and comments with accurate spans`() {
        val src = """
            // Greeting module
            /* outer /* nested */ comment */
            export async fn greet(name: string?): string -> "Hi"
            let nums = 1..10
            let half = 1..<5
            let val = opt?.length ?: 0
            let big = 1_000_000
            let hex = 0xFF
            let bin = 0b1010
            let sci = 2.5e-3
            let ch = '\n'
        """.trimIndent()
        val bag = DiagnosticBag()
        val tokens = KodraLexer("main.kodra", src, bag).tokenizeAll()
        assertFalse("Unexpected lexer errors: ${bag.errors}", bag.hasErrors)

        val kinds = tokens.map { it.kind }
        assertTrue(KodraTokenKind.EXPORT in kinds)
        assertTrue(KodraTokenKind.ASYNC in kinds)
        assertTrue(KodraTokenKind.FN in kinds)
        assertTrue(KodraTokenKind.ARROW in kinds)
        assertTrue(KodraTokenKind.RANGE in kinds)
        assertTrue(KodraTokenKind.RANGE_EXCLUSIVE in kinds)
        assertTrue(KodraTokenKind.SAFE_DOT in kinds)
        assertTrue(KodraTokenKind.ELVIS in kinds)

        val fnTok = tokens.first { it.kind == KodraTokenKind.FN }
        assertEquals(3, fnTok.span.line)
        assertEquals("main.kodra", fnTok.span.file)

        assertEquals(1_000_000L, tokens.first { it.lexeme == "1_000_000" }.literalValue)
        assertEquals(255L, tokens.first { it.lexeme == "0xFF" }.literalValue)
        assertEquals(10L, tokens.first { it.lexeme == "0b1010" }.literalValue)
        assertEquals(0.0025, tokens.first { it.lexeme == "2.5e-3" }.literalValue as Double, 1e-9)
        assertEquals('\n', tokens.first { it.kind == KodraTokenKind.CHAR_LIT }.literalValue)
    }

    @Test
    fun `tokenizes nested string interpolation and braces accurately`() {
        val src = """let msg = "Hello ${'$'}{user.name}, map=${'$'}{if (ok) { "yes" } else { "no" }}!""""
        val bag = DiagnosticBag()
        val tokens = KodraLexer("interp.kodra", src, bag).tokenizeAll()
        assertFalse("Unexpected lexer errors: ${bag.errors}", bag.hasErrors)

        val seq = tokens.map { it.kind }
        assertEquals(KodraTokenKind.STRING_START, seq[3])
        assertEquals(KodraTokenKind.INTERP_START, seq[4])
        assertTrue("Expected inner STRING_LIT tokens", tokens.count { it.kind == KodraTokenKind.STRING_LIT } == 2)
        assertEquals(KodraTokenKind.STRING_END, tokens.last { it.kind == KodraTokenKind.STRING_END }.kind)
        assertEquals("!", tokens.last { it.kind == KodraTokenKind.STRING_END }.literalValue)
        assertEquals(2, tokens.count { it.kind == KodraTokenKind.INTERP_END })
    }

    @Test
    fun `preserves range and member dots after integers`() {
        val bag = DiagnosticBag()
        val tokens = KodraLexer("nums.kodra", "1..5 42.toString()", bag).tokenizeAll()
        assertFalse(bag.hasErrors)
        assertEquals(
            listOf(
                KodraTokenKind.INT_LIT,
                KodraTokenKind.RANGE,
                KodraTokenKind.INT_LIT,
                KodraTokenKind.INT_LIT,
                KodraTokenKind.DOT,
                KodraTokenKind.IDENT,
                KodraTokenKind.LPAREN,
                KodraTokenKind.RPAREN,
                KodraTokenKind.EOF
            ),
            tokens.map { it.kind }
        )
    }

    @Test
    fun `reports structured diagnostics for invalid tokens and recovers`() {
        val src = "let bad = \"unterminated\nlet c = '\nlet h = 0x\nlet u = @\n/* open"
        val bag = DiagnosticBag()
        val tokens = KodraLexer("bad.kodra", src, bag).tokenizeAll()
        assertTrue(bag.hasErrors)
        assertEquals(KodraTokenKind.EOF, tokens.last().kind)
        val codes = bag.errors.map { it.code }.toSet()
        assertTrue("Expected KDR0001 (unterminated string): $codes", "KDR0001" in codes)
        assertTrue("Expected KDR0005 (char literal): $codes", "KDR0005" in codes)
        assertTrue("Expected KDR0004 (malformed hex): $codes", "KDR0004" in codes)
        assertTrue("Expected KDR0002 (unterminated block comment): $codes", "KDR0002" in codes)
    }
}
