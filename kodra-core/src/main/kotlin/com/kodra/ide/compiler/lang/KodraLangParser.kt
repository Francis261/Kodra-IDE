package com.kodra.ide.compiler.lang

import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan
import com.kodra.ide.compiler.lexer.KodraLexer
import com.kodra.ide.compiler.lexer.KodraToken
import com.kodra.ide.compiler.lexer.KodraTokenKind

/**
 * Recursive-descent parser for text-based `.kod` Kodra language source files.
 *
 * Consumes a [KodraLexer] token stream and builds a platform-neutral [KodraLangFile] AST
 * with exact [SourceSpan] positions and synchronization-based error recovery.
 */
class KodraLangParser(
    private val file: String,
    private val tokens: List<KodraToken>,
    private val diagnostics: DiagnosticBag = DiagnosticBag()
) {
    private var pos = 0
    private var allowTrailingBlock = false

    companion object {
        fun parse(file: String, source: String, diagnostics: DiagnosticBag = DiagnosticBag()): KodraLangFile {
            val tokens = KodraLexer(file, source, diagnostics, includeNewlines = false).tokenizeAll()
            return KodraLangParser(file, tokens, diagnostics).parseFile()
        }
    }

    fun parseFile(): KodraLangFile {
        val startSpan = current().span
        var moduleName: String? = null
        val imports = mutableListOf<KodraImportDecl>()
        val declarations = mutableListOf<KodraDecl>()

        if (match(KodraTokenKind.MODULE)) {
            val nameTok = expectIdent("KDR1201", "Expected module name after 'module'.")
            moduleName = nameTok?.lexeme
            match(KodraTokenKind.SEMICOLON)
        }

        while (!isAtEnd()) {
            if (check(KodraTokenKind.IMPORT)) {
                parseImport()?.let { imports.add(it) }
            } else {
                val beforePos = pos
                parseDeclaration()?.let { declarations.add(it) }
                if (pos == beforePos && !isAtEnd()) {
                    error("KDR1200", "Unexpected token '${current().lexeme}'.", current().span)
                    advance()
                }
            }
        }

        val endSpan = if (tokens.isNotEmpty()) tokens.last().span else startSpan
        return KodraLangFile(
            file = file,
            moduleName = moduleName,
            imports = imports,
            declarations = declarations,
            span = mergeSpans(startSpan, endSpan)
        )
    }

    // ── Imports ──────────────────────────────────────────────────────────────

    private fun parseImport(): KodraImportDecl? {
        val start = advance().span // 'import'
        var named = emptyList<KodraImportItem>()
        var defaultName: String? = null
        var namespaceAlias: String? = null

        val sourcePath: String? = when {
            check(KodraTokenKind.STRING_LIT) -> {
                advance().literalValue as? String
            }
            match(KodraTokenKind.LBRACE) -> {
                val items = mutableListOf<KodraImportItem>()
                while (!check(KodraTokenKind.RBRACE) && !isAtEnd()) {
                    val itemTok = expectIdent("KDR1202", "Expected imported symbol name.") ?: break
                    val alias = if (match(KodraTokenKind.AS)) {
                        expectIdent("KDR1203", "Expected alias name after 'as'.")?.lexeme
                    } else null
                    items.add(KodraImportItem(itemTok.lexeme, alias, itemTok.span))
                    if (!match(KodraTokenKind.COMMA)) break
                }
                expect(KodraTokenKind.RBRACE, "KDR1204", "Expected '}' after import list.")
                named = items
                expect(KodraTokenKind.FROM, "KDR1205", "Expected 'from' in import statement.")
                expectString("KDR1206", "Expected module path string after 'from'.")
            }
            match(KodraTokenKind.STAR) -> {
                expect(KodraTokenKind.AS, "KDR1203", "Expected 'as' after 'import *'.")
                namespaceAlias = expectIdent("KDR1203", "Expected namespace alias after 'as'.")?.lexeme
                expect(KodraTokenKind.FROM, "KDR1205", "Expected 'from' in wildcard import statement.")
                expectString("KDR1206", "Expected module path string after 'from'.")
            }
            check(KodraTokenKind.IDENT) || isContextualImportIdent(current().kind) -> {
                val first = advance().lexeme
                if (check(KodraTokenKind.DOT)) {
                    val parts = mutableListOf(first)
                    while (match(KodraTokenKind.DOT)) {
                        if (match(KodraTokenKind.STAR)) {
                            parts.add("*")
                            break
                        }
                        if (check(KodraTokenKind.IDENT) || isContextualImportIdent(current().kind)) {
                            parts.add(advance().lexeme)
                        } else {
                            error("KDR1206", "Expected identifier in dotted import path.", current().span)
                            break
                        }
                    }
                    defaultName = parts.lastOrNull()?.takeIf { it != "*" }
                    parts.joinToString(".")
                } else {
                    defaultName = first
                    expect(KodraTokenKind.FROM, "KDR1205", "Expected 'from' in import statement.")
                    expectString("KDR1206", "Expected module path string after 'from'.")
                }
            }
            else -> {
                error("KDR1206", "Invalid import syntax near '${current().lexeme}'.", current().span)
                synchronizeDecl()
                return null
            }
        }

        val endSpan = previous().span
        match(KodraTokenKind.SEMICOLON)
        return if (sourcePath != null) {
            KodraImportDecl(sourcePath, named, defaultName, namespaceAlias, mergeSpans(start, endSpan))
        } else null
    }

    // ── Declarations ─────────────────────────────────────────────────────────

    private fun parseDeclaration(): KodraDecl? {
        val start = current().span
        var exported = false
        var visibility = KodraVisibility.INTERNAL
        var isOverride = false
        var isAsync = false

        var parsedModifier = true
        while (parsedModifier && !isAtEnd()) {
            when (current().kind) {
                KodraTokenKind.EXPORT -> { exported = true; advance() }
                KodraTokenKind.PUB -> { visibility = KodraVisibility.PUBLIC; advance() }
                KodraTokenKind.PRIVATE -> { visibility = KodraVisibility.PRIVATE; advance() }
                KodraTokenKind.INTERNAL -> { visibility = KodraVisibility.INTERNAL; advance() }
                KodraTokenKind.OVERRIDE -> { isOverride = true; advance() }
                KodraTokenKind.ASYNC -> { isAsync = true; advance() }
                else -> parsedModifier = false
            }
        }

        return when (current().kind) {
            KodraTokenKind.LET, KodraTokenKind.CONST, KodraTokenKind.VAR ->
                parseVarDecl(visibility, exported, start)
            KodraTokenKind.FN ->
                parseFnDecl(visibility, exported, isAsync, isOverride, start, allowBodyless = false)
            KodraTokenKind.STRUCT ->
                parseStructDecl(visibility, exported, start)
            KodraTokenKind.CLASS ->
                parseClassDecl(visibility, exported, start)
            KodraTokenKind.INTERFACE ->
                parseInterfaceDecl(visibility, exported, start)
            KodraTokenKind.ENUM ->
                parseEnumDecl(visibility, exported, start)
            KodraTokenKind.TYPE ->
                parseTypeAliasDecl(visibility, exported, start)
            KodraTokenKind.SCREEN ->
                parseScreenDecl(visibility, exported, start)
            KodraTokenKind.COMPONENT ->
                parseComponentDecl(visibility, exported, start)
            KodraTokenKind.STATE ->
                parseStateDecl(visibility, exported, start)
            KodraTokenKind.COMPUTED ->
                parseComputedDecl(visibility, exported, start)
            KodraTokenKind.APP ->
                parseAppDecl(start)
            KodraTokenKind.PLATFORM ->
                parsePlatformBlock(start)
            else -> {
                error("KDR1210", "Expected declaration, found '${current().lexeme}'.", current().span)
                synchronizeDecl()
                null
            }
        }
    }

    private fun parseVarDecl(vis: KodraVisibility, exported: Boolean, start: SourceSpan): KodraDecl.VarDecl? {
        val kw = advance()
        val isConst = kw.kind == KodraTokenKind.CONST
        val isMutable = kw.kind == KodraTokenKind.VAR
        val nameTok = expectIdent("KDR1211", "Expected variable name after '${kw.lexeme}'.") ?: run {
            synchronizeStmt(); return null
        }
        val typeRef = if (match(KodraTokenKind.COLON)) parseTypeRef() else null
        val initExpr = if (match(KodraTokenKind.ASSIGN)) parseExpression() else null
        val endSpan = previous().span
        match(KodraTokenKind.SEMICOLON)
        return KodraDecl.VarDecl(vis, exported, isMutable, isConst, nameTok.lexeme, typeRef, initExpr, mergeSpans(start, endSpan))
    }

    private fun parseFnDecl(
        vis: KodraVisibility,
        exported: Boolean,
        isAsync: Boolean,
        isOverride: Boolean,
        start: SourceSpan,
        allowBodyless: Boolean
    ): KodraDecl.FnDecl? {
        advance() // 'fn'
        val nameTok = expectIdent("KDR1212", "Expected function name after 'fn'.") ?: run {
            synchronizeDecl(); return null
        }
        val typeParams = parseTypeParams()
        val params = parseParamList()
        val returnType = if (match(KodraTokenKind.COLON)) parseTypeRef() else null

        var blockBody: KodraStmt.Block? = null
        var exprBody: KodraLangExpr? = null
        when {
            check(KodraTokenKind.LBRACE) -> blockBody = parseBlock()
            match(KodraTokenKind.ARROW) || match(KodraTokenKind.FAT_ARROW) || match(KodraTokenKind.ASSIGN) -> {
                exprBody = parseExpression()
                match(KodraTokenKind.SEMICOLON)
            }
            allowBodyless -> match(KodraTokenKind.SEMICOLON)
            else -> {
                error("KDR1213", "Expected function body '{ ... }' or '-> expr' for '${nameTok.lexeme}'.", current().span)
            }
        }
        return KodraDecl.FnDecl(
            vis, exported, isAsync, isOverride,
            nameTok.lexeme, typeParams, params, returnType,
            blockBody, exprBody, mergeSpans(start, previous().span)
        )
    }

    private fun parseStructDecl(vis: KodraVisibility, exported: Boolean, start: SourceSpan): KodraDecl.StructDecl? {
        advance() // 'struct'
        val nameTok = expectIdent("KDR1214", "Expected struct name.") ?: run {
            synchronizeDecl(); return null
        }
        val typeParams = parseTypeParams()
        val implementsTypes = if (match(KodraTokenKind.IMPLEMENTS) || match(KodraTokenKind.COLON)) parseTypeList() else emptyList()
        val (fields, methods) = parseTypeBody(allowFields = true, allowBodylessMethods = false)
        return KodraDecl.StructDecl(vis, exported, nameTok.lexeme, typeParams, implementsTypes, fields, methods, mergeSpans(start, previous().span))
    }

    private fun parseClassDecl(vis: KodraVisibility, exported: Boolean, start: SourceSpan): KodraDecl.ClassDecl? {
        advance() // 'class'
        val nameTok = expectIdent("KDR1215", "Expected class name.") ?: run {
            synchronizeDecl(); return null
        }
        val typeParams = parseTypeParams()
        val extendsType = if (match(KodraTokenKind.EXTENDS)) parseTypeRef() else null
        val implementsTypes = if (match(KodraTokenKind.IMPLEMENTS)) parseTypeList() else emptyList()
        val (fields, methods) = parseTypeBody(allowFields = true, allowBodylessMethods = false)
        return KodraDecl.ClassDecl(vis, exported, nameTok.lexeme, typeParams, extendsType, implementsTypes, fields, methods, mergeSpans(start, previous().span))
    }

    private fun parseInterfaceDecl(vis: KodraVisibility, exported: Boolean, start: SourceSpan): KodraDecl.InterfaceDecl? {
        advance() // 'interface'
        val nameTok = expectIdent("KDR1216", "Expected interface name.") ?: run {
            synchronizeDecl(); return null
        }
        val typeParams = parseTypeParams()
        val extendsTypes = if (match(KodraTokenKind.EXTENDS) || match(KodraTokenKind.COLON)) parseTypeList() else emptyList()
        val (_, methods) = parseTypeBody(allowFields = false, allowBodylessMethods = true)
        return KodraDecl.InterfaceDecl(vis, exported, nameTok.lexeme, typeParams, extendsTypes, methods, mergeSpans(start, previous().span))
    }

    private fun parseTypeBody(
        allowFields: Boolean,
        allowBodylessMethods: Boolean
    ): Pair<List<KodraLangField>, List<KodraDecl.FnDecl>> {
        val fields = mutableListOf<KodraLangField>()
        val methods = mutableListOf<KodraDecl.FnDecl>()
        if (!expect(KodraTokenKind.LBRACE, "KDR1217", "Expected '{' to begin type body.")) return fields to methods

        while (!check(KodraTokenKind.RBRACE) && !isAtEnd()) {
            val memberStart = current().span
            var mVis = KodraVisibility.PUBLIC
            var mOverride = false
            var mAsync = false
            var modLoop = true
            while (modLoop && !isAtEnd()) {
                when (current().kind) {
                    KodraTokenKind.PUB -> { mVis = KodraVisibility.PUBLIC; advance() }
                    KodraTokenKind.PRIVATE -> { mVis = KodraVisibility.PRIVATE; advance() }
                    KodraTokenKind.INTERNAL -> { mVis = KodraVisibility.INTERNAL; advance() }
                    KodraTokenKind.OVERRIDE -> { mOverride = true; advance() }
                    KodraTokenKind.ASYNC -> { mAsync = true; advance() }
                    else -> modLoop = false
                }
            }
            when {
                check(KodraTokenKind.FN) -> {
                    parseFnDecl(mVis, false, mAsync, mOverride, memberStart, allowBodyless = allowBodylessMethods)
                        ?.let { methods.add(it) }
                }
                check(KodraTokenKind.IDENT) && current().lexeme == "init" -> {
                    val initTok = advance()
                    val params = parseParamList()
                    val body = parseBlock()
                    methods.add(
                        KodraDecl.FnDecl(
                            mVis, false, false, false,
                            initTok.lexeme, emptyList(), params, null,
                            body, null, mergeSpans(memberStart, body.span)
                        )
                    )
                }
                allowFields && (check(KodraTokenKind.LET) || check(KodraTokenKind.VAR) || check(KodraTokenKind.CONST)) -> {
                    val kw = advance()
                    val nameTok = expectIdent("KDR1211", "Expected field name.") ?: break
                    val typeRef = if (match(KodraTokenKind.COLON)) parseTypeRef() else null
                    val defaultVal = if (match(KodraTokenKind.ASSIGN)) parseExpression() else null
                    fields.add(KodraLangField(mVis, kw.kind == KodraTokenKind.VAR, nameTok.lexeme, typeRef, defaultVal, mergeSpans(memberStart, previous().span)))
                    match(KodraTokenKind.COMMA) || match(KodraTokenKind.SEMICOLON)
                }
                allowFields && check(KodraTokenKind.IDENT) -> {
                    val nameTok = advance()
                    val typeRef = if (match(KodraTokenKind.COLON)) parseTypeRef() else null
                    val defaultVal = if (match(KodraTokenKind.ASSIGN)) parseExpression() else null
                    fields.add(KodraLangField(mVis, false, nameTok.lexeme, typeRef, defaultVal, mergeSpans(memberStart, previous().span)))
                    match(KodraTokenKind.COMMA) || match(KodraTokenKind.SEMICOLON)
                }
                else -> {
                    error("KDR1218", "Unexpected member '${current().lexeme}' in type body.", current().span)
                    advance()
                }
            }
        }
        expect(KodraTokenKind.RBRACE, "KDR1219", "Expected '}' to close type body.")
        return fields to methods
    }

    private fun parseEnumDecl(vis: KodraVisibility, exported: Boolean, start: SourceSpan): KodraDecl.EnumDecl? {
        advance() // 'enum'
        val nameTok = expectIdent("KDR1220", "Expected enum name.") ?: run {
            synchronizeDecl(); return null
        }
        val entries = mutableListOf<KodraEnumEntry>()
        if (expect(KodraTokenKind.LBRACE, "KDR1220", "Expected '{' after enum name.")) {
            while (!check(KodraTokenKind.RBRACE) && !isAtEnd()) {
                val entryTok = expectIdent("KDR1220", "Expected enum entry identifier.") ?: break
                val raw = if (match(KodraTokenKind.ASSIGN)) parseExpression() else null
                entries.add(KodraEnumEntry(entryTok.lexeme, raw, mergeSpans(entryTok.span, previous().span)))
                if (!match(KodraTokenKind.COMMA)) {
                    match(KodraTokenKind.SEMICOLON)
                }
            }
            expect(KodraTokenKind.RBRACE, "KDR1220", "Expected '}' after enum entries.")
        }
        return KodraDecl.EnumDecl(vis, exported, nameTok.lexeme, entries, mergeSpans(start, previous().span))
    }

    private fun parseTypeAliasDecl(vis: KodraVisibility, exported: Boolean, start: SourceSpan): KodraDecl.TypeAliasDecl? {
        advance() // 'type'
        val nameTok = expectIdent("KDR1221", "Expected type alias name.") ?: return null
        val typeParams = parseTypeParams()
        expect(KodraTokenKind.ASSIGN, "KDR1221", "Expected '=' in type alias declaration.")
        val target = parseTypeRef() ?: KodraTypeRef.Named("any", span = current().span)
        match(KodraTokenKind.SEMICOLON)
        return KodraDecl.TypeAliasDecl(vis, exported, nameTok.lexeme, typeParams, target, mergeSpans(start, previous().span))
    }

    private fun parseScreenDecl(vis: KodraVisibility, exported: Boolean, start: SourceSpan): KodraDecl.ScreenDecl? {
        advance() // 'screen'
        val nameTok = expectIdent("KDR1222", "Expected screen name.") ?: return null
        val params = if (check(KodraTokenKind.LPAREN)) parseParamList() else emptyList()
        val prev = allowTrailingBlock
        allowTrailingBlock = true
        val body = parseBlock()
        allowTrailingBlock = prev
        return KodraDecl.ScreenDecl(vis, exported, nameTok.lexeme, params, body, mergeSpans(start, body.span))
    }

    private fun parseComponentDecl(vis: KodraVisibility, exported: Boolean, start: SourceSpan): KodraDecl.ComponentDecl? {
        advance() // 'component'
        val nameTok = expectIdent("KDR1223", "Expected component name.") ?: return null
        val params = if (check(KodraTokenKind.LPAREN)) parseParamList() else emptyList()
        val prev = allowTrailingBlock
        allowTrailingBlock = true
        val body = parseBlock()
        allowTrailingBlock = prev
        return KodraDecl.ComponentDecl(vis, exported, nameTok.lexeme, params, body, mergeSpans(start, body.span))
    }

    private fun parseStateDecl(vis: KodraVisibility, exported: Boolean, start: SourceSpan): KodraDecl.StateDecl? {
        advance() // 'state'
        val nameTok = expectIdent("KDR1224", "Expected state variable name.") ?: return null
        val typeRef = if (match(KodraTokenKind.COLON)) parseTypeRef() else null
        val initExpr = if (match(KodraTokenKind.ASSIGN)) parseExpression() else null
        match(KodraTokenKind.SEMICOLON)
        return KodraDecl.StateDecl(vis, exported, nameTok.lexeme, typeRef, initExpr, mergeSpans(start, previous().span))
    }

    private fun parseComputedDecl(vis: KodraVisibility, exported: Boolean, start: SourceSpan): KodraDecl.ComputedDecl? {
        advance() // 'computed'
        val nameTok = expectIdent("KDR1224", "Expected computed property name.") ?: return null
        val typeRef = if (match(KodraTokenKind.COLON)) parseTypeRef() else null
        expect(KodraTokenKind.ASSIGN, "KDR1224", "Expected '=' in computed declaration '${nameTok.lexeme}'.")
        val expr = parseExpression()
        match(KodraTokenKind.SEMICOLON)
        return KodraDecl.ComputedDecl(vis, exported, nameTok.lexeme, typeRef, expr, mergeSpans(start, previous().span))
    }

    private fun parseAppDecl(start: SourceSpan): KodraDecl.AppDecl? {
        advance() // 'app'
        val nameTok = expectIdent("KDR1225", "Expected app name after 'app'.") ?: return null
        var startScreen: String? = null
        val routes = mutableListOf<KodraDecl.AppNavRoute>()
        if (expect(KodraTokenKind.LBRACE, "KDR1225", "Expected '{' to open app block.")) {
            while (!check(KodraTokenKind.RBRACE) && !isAtEnd()) {
                when {
                    match(KodraTokenKind.START) -> {
                        val sTok = when {
                            check(KodraTokenKind.IDENT) -> advance().lexeme
                            check(KodraTokenKind.STRING_LIT) -> advance().literalValue as? String
                            else -> {
                                error("KDR1225", "Expected screen name after 'start'.", current().span)
                                null
                            }
                        }
                        if (sTok != null) startScreen = sTok
                        match(KodraTokenKind.SEMICOLON)
                    }
                    match(KodraTokenKind.NAVIGATION) -> {
                        if (expect(KodraTokenKind.LBRACE, "KDR1225", "Expected '{' to open navigation block.")) {
                            while (!check(KodraTokenKind.RBRACE) && !isAtEnd()) {
                                val rStart = current().span
                                if (match(KodraTokenKind.SCREEN)) {
                                    val scrName = when {
                                        check(KodraTokenKind.IDENT) -> advance().lexeme
                                        check(KodraTokenKind.STRING_LIT) -> advance().literalValue as? String
                                        else -> {
                                            error("KDR1225", "Expected screen identifier in navigation block.", current().span)
                                            null
                                        }
                                    }
                                    var label: String? = null
                                    var icon: String? = null
                                    if (match(KodraTokenKind.LPAREN)) {
                                        while (!check(KodraTokenKind.RPAREN) && !isAtEnd()) {
                                            val argName = if (check(KodraTokenKind.IDENT) && peekKind(1) == KodraTokenKind.ASSIGN) {
                                                val n = advance().lexeme; advance(); n
                                            } else null
                                            val expr = parseExpression()
                                            val strVal = (expr as? KodraLangExpr.StringLit)?.value
                                            when (argName) {
                                                "label", "title" -> label = strVal
                                                "icon" -> icon = strVal
                                                null -> if (label == null) label = strVal else if (icon == null) icon = strVal
                                            }
                                            if (!match(KodraTokenKind.COMMA)) break
                                        }
                                        expect(KodraTokenKind.RPAREN, "KDR1225", "Expected ')' in navigation route.")
                                    }
                                    if (scrName != null) {
                                        routes.add(KodraDecl.AppNavRoute(scrName, label, icon, mergeSpans(rStart, previous().span)))
                                    }
                                    match(KodraTokenKind.SEMICOLON)
                                } else {
                                    advance()
                                }
                            }
                            expect(KodraTokenKind.RBRACE, "KDR1225", "Expected '}' to close navigation block.")
                        }
                    }
                    else -> {
                        error("KDR1225", "Unexpected token '${current().lexeme}' inside app block.", current().span)
                        advance()
                    }
                }
            }
            expect(KodraTokenKind.RBRACE, "KDR1225", "Expected '}' to close app block.")
        }
        return KodraDecl.AppDecl(nameTok.lexeme, startScreen, routes, mergeSpans(start, previous().span))
    }

    private fun parsePlatformBlock(start: SourceSpan): KodraDecl.PlatformBlockDecl? {
        advance() // 'platform'
        val platTok = expectIdent("KDR1225", "Expected platform name (e.g. 'android' or 'ios').") ?: return null
        val decls = mutableListOf<KodraDecl>()
        if (expect(KodraTokenKind.LBRACE, "KDR1225", "Expected '{' to open platform block.")) {
            while (!check(KodraTokenKind.RBRACE) && !isAtEnd()) {
                val before = pos
                parseDeclaration()?.let { decls.add(it) }
                if (pos == before && !isAtEnd()) advance()
            }
            expect(KodraTokenKind.RBRACE, "KDR1225", "Expected '}' to close platform block.")
        }
        return KodraDecl.PlatformBlockDecl(platTok.lexeme, decls, mergeSpans(start, previous().span))
    }

    // ── Types & Parameters ───────────────────────────────────────────────────

    private fun parseTypeParams(): List<String> {
        if (!match(KodraTokenKind.LT)) return emptyList()
        val params = mutableListOf<String>()
        while (!check(KodraTokenKind.GT) && !isAtEnd()) {
            expectIdent("KDR1226", "Expected type parameter name.")?.let { params.add(it.lexeme) }
            if (!match(KodraTokenKind.COMMA)) break
        }
        expect(KodraTokenKind.GT, "KDR1226", "Expected '>' after type parameters.")
        return params
    }

    private fun parseParamList(): List<KodraLangParam> {
        val params = mutableListOf<KodraLangParam>()
        if (!expect(KodraTokenKind.LPAREN, "KDR1227", "Expected '(' for parameter list.")) return params
        while (!check(KodraTokenKind.RPAREN) && !isAtEnd()) {
            val nameTok = expectIdent("KDR1227", "Expected parameter name.") ?: break
            val typeRef = if (match(KodraTokenKind.COLON)) parseTypeRef() else null
            val defaultVal = if (match(KodraTokenKind.ASSIGN)) parseExpression() else null
            params.add(KodraLangParam(nameTok.lexeme, typeRef, defaultVal, mergeSpans(nameTok.span, previous().span)))
            if (!match(KodraTokenKind.COMMA)) break
        }
        expect(KodraTokenKind.RPAREN, "KDR1227", "Expected ')' after parameter list.")
        return params
    }

    private fun parseTypeList(): List<KodraTypeRef> {
        val list = mutableListOf<KodraTypeRef>()
        parseTypeRef()?.let { list.add(it) }
        while (match(KodraTokenKind.COMMA)) {
            parseTypeRef()?.let { list.add(it) }
        }
        return list
    }

    private fun parseTypeRef(): KodraTypeRef? {
        val start = current().span
        // Function type: (A, B) -> C
        if (match(KodraTokenKind.LPAREN)) {
            val paramTypes = mutableListOf<KodraTypeRef>()
            if (!check(KodraTokenKind.RPAREN)) {
                paramTypes.addAll(parseTypeList())
            }
            expect(KodraTokenKind.RPAREN, "KDR1228", "Expected ')' in function type.")
            expect(KodraTokenKind.ARROW, "KDR1228", "Expected '->' in function type.")
            val ret = parseTypeRef() ?: KodraTypeRef.Named("void", span = current().span)
            val nullable = match(KodraTokenKind.QUESTION)
            return KodraTypeRef.FunctionType(paramTypes, ret, nullable, mergeSpans(start, previous().span))
        }
        val nameTok = expectIdent("KDR1228", "Expected type name.") ?: return null
        val typeArgs = if (match(KodraTokenKind.LT)) {
            val args = parseTypeList()
            expect(KodraTokenKind.GT, "KDR1228", "Expected '>' after generic type arguments.")
            args
        } else emptyList()
        val nullable = match(KodraTokenKind.QUESTION)
        return KodraTypeRef.Named(nameTok.lexeme, typeArgs, nullable, mergeSpans(start, previous().span))
    }

    // ── Statements ───────────────────────────────────────────────────────────

    private fun parseBlock(): KodraStmt.Block {
        val start = current().span
        val stmts = mutableListOf<KodraStmt>()
        if (!expect(KodraTokenKind.LBRACE, "KDR1229", "Expected '{' to start block.")) {
            return KodraStmt.Block(stmts, start)
        }
        while (!check(KodraTokenKind.RBRACE) && !isAtEnd()) {
            val before = pos
            parseStatement()?.let { stmts.add(it) }
            if (pos == before && !isAtEnd()) advance()
        }
        val end = if (expect(KodraTokenKind.RBRACE, "KDR1229", "Expected '}' to close block.")) previous().span else current().span
        return KodraStmt.Block(stmts, mergeSpans(start, end))
    }

    private fun parseStatement(): KodraStmt? {
        val start = current().span
        return when (current().kind) {
            KodraTokenKind.LBRACE -> parseBlock()
            KodraTokenKind.LET, KodraTokenKind.CONST, KodraTokenKind.VAR -> {
                parseVarDecl(KodraVisibility.INTERNAL, false, start)?.let { KodraStmt.VarStmt(it, it.span) }
            }
            KodraTokenKind.STATE -> {
                val st = parseStateDecl(KodraVisibility.INTERNAL, false, start) ?: return null
                val varDecl = KodraDecl.VarDecl(KodraVisibility.INTERNAL, false, isMutable = true, isConst = false, st.name, st.type, st.initializer, st.span)
                KodraStmt.VarStmt(varDecl, st.span)
            }
            KodraTokenKind.COMPUTED -> {
                parseComputedDecl(KodraVisibility.INTERNAL, false, start)?.let { KodraStmt.ComputedStmt(it, it.span) }
            }
            KodraTokenKind.ASYNC -> {
                advance()
                if (check(KodraTokenKind.FN)) {
                    parseFnDecl(KodraVisibility.INTERNAL, false, isAsync = true, isOverride = false, start = start, allowBodyless = false)
                        ?.let { KodraStmt.FnStmt(it, it.span) }
                } else {
                    error("KDR1210", "Expected 'fn' or 'fun' after 'async'.", current().span)
                    null
                }
            }
            KodraTokenKind.FN -> {
                parseFnDecl(KodraVisibility.INTERNAL, false, isAsync = false, isOverride = false, start = start, allowBodyless = false)
                    ?.let { KodraStmt.FnStmt(it, it.span) }
            }
            KodraTokenKind.RETURN -> {
                advance()
                val value = if (!check(KodraTokenKind.SEMICOLON) && !check(KodraTokenKind.RBRACE) && !isAtEnd()) {
                    parseExpression()
                } else null
                match(KodraTokenKind.SEMICOLON)
                KodraStmt.ReturnStmt(value, mergeSpans(start, previous().span))
            }
            KodraTokenKind.THROW -> {
                advance()
                val value = parseExpression()
                match(KodraTokenKind.SEMICOLON)
                KodraStmt.ThrowStmt(value, mergeSpans(start, previous().span))
            }
            KodraTokenKind.BREAK -> {
                advance(); match(KodraTokenKind.SEMICOLON)
                KodraStmt.BreakStmt(start)
            }
            KodraTokenKind.CONTINUE -> {
                advance(); match(KodraTokenKind.SEMICOLON)
                KodraStmt.ContinueStmt(start)
            }
            KodraTokenKind.IF -> parseIfStmt()
            KodraTokenKind.WHILE -> {
                advance()
                val cond = parseCondition()
                val body = if (check(KodraTokenKind.LBRACE)) parseBlock() else (parseStatement() ?: KodraStmt.Block(emptyList(), current().span))
                KodraStmt.WhileStmt(cond, body, mergeSpans(start, body.span))
            }
            KodraTokenKind.FOR -> parseForInStmt()
            KodraTokenKind.TRY -> parseTryCatchStmt()
            else -> {
                val expr = parseExpression()
                match(KodraTokenKind.SEMICOLON)
                KodraStmt.ExprStmt(expr, mergeSpans(start, previous().span))
            }
        }
    }

    private fun parseIfStmt(): KodraStmt.IfStmt {
        val start = advance().span // 'if'
        val cond = parseCondition()
        val thenBranch = if (check(KodraTokenKind.LBRACE)) parseBlock() else (parseStatement() ?: KodraStmt.Block(emptyList(), current().span))
        val elseBranch = if (match(KodraTokenKind.ELSE)) {
            if (check(KodraTokenKind.IF)) parseIfStmt()
            else if (check(KodraTokenKind.LBRACE)) parseBlock()
            else parseStatement()
        } else null
        return KodraStmt.IfStmt(cond, thenBranch, elseBranch, mergeSpans(start, elseBranch?.span ?: thenBranch.span))
    }

    private fun parseForInStmt(): KodraStmt.ForInStmt {
        val start = advance().span // 'for'
        val hasParen = match(KodraTokenKind.LPAREN)
        val varTok = expectIdent("KDR1229", "Expected loop variable name after 'for'.")
        expect(KodraTokenKind.IN, "KDR1229", "Expected 'in' in for-in loop.")
        val iter = parseExpression()
        if (hasParen) expect(KodraTokenKind.RPAREN, "KDR1229", "Expected ')' after for-in header.")
        val body = if (check(KodraTokenKind.LBRACE)) parseBlock() else (parseStatement() ?: KodraStmt.Block(emptyList(), current().span))
        return KodraStmt.ForInStmt(varTok?.lexeme ?: "_", iter, body, mergeSpans(start, body.span))
    }

    private fun parseTryCatchStmt(): KodraStmt.TryCatchStmt {
        val start = advance().span // 'try'
        val tryBlock = parseBlock()
        var catchParam: String? = null
        var catchType: KodraTypeRef? = null
        var catchBlock: KodraStmt.Block? = null
        var finallyBlock: KodraStmt.Block? = null

        if (match(KodraTokenKind.CATCH)) {
            if (match(KodraTokenKind.LPAREN)) {
                catchParam = expectIdent("KDR1229", "Expected catch parameter name.")?.lexeme
                if (match(KodraTokenKind.COLON)) catchType = parseTypeRef()
                expect(KodraTokenKind.RPAREN, "KDR1229", "Expected ')' after catch parameter.")
            } else if (check(KodraTokenKind.IDENT)) {
                catchParam = advance().lexeme
                if (match(KodraTokenKind.COLON)) catchType = parseTypeRef()
            }
            catchBlock = parseBlock()
        }
        if (match(KodraTokenKind.FINALLY)) {
            finallyBlock = parseBlock()
        }
        val end = finallyBlock?.span ?: catchBlock?.span ?: tryBlock.span
        return KodraStmt.TryCatchStmt(tryBlock, catchParam, catchType, catchBlock, finallyBlock, mergeSpans(start, end))
    }

    private fun parseCondition(): KodraLangExpr {
        val prev = allowTrailingBlock
        allowTrailingBlock = false
        val result = if (match(KodraTokenKind.LPAREN)) {
            val expr = parseExpression()
            expect(KodraTokenKind.RPAREN, "KDR1229", "Expected ')' after condition.")
            expr
        } else {
            parseExpression()
        }
        allowTrailingBlock = prev
        return result
    }

    // ── Expressions (precedence climbing) ────────────────────────────────────

    fun parseExpression(): KodraLangExpr = parseAssignment()

    private fun parseAssignment(): KodraLangExpr {
        val left = parseElvis()
        val assignKind = current().kind
        if (assignKind == KodraTokenKind.ASSIGN ||
            assignKind == KodraTokenKind.PLUS_ASSIGN ||
            assignKind == KodraTokenKind.MINUS_ASSIGN ||
            assignKind == KodraTokenKind.STAR_ASSIGN ||
            assignKind == KodraTokenKind.SLASH_ASSIGN ||
            assignKind == KodraTokenKind.PERCENT_ASSIGN
        ) {
            val opTok = advance()
            val value = parseAssignment()
            return KodraLangExpr.Assign(left, opTok.lexeme, value, mergeSpans(left.span, value.span))
        }
        return left
    }

    private fun parseElvis(): KodraLangExpr {
        var left = parseLogicalOr()
        while (match(KodraTokenKind.ELVIS)) {
            val right = parseLogicalOr()
            left = KodraLangExpr.Binary(left, "?:", right, mergeSpans(left.span, right.span))
        }
        return left
    }

    private fun parseLogicalOr(): KodraLangExpr {
        var left = parseLogicalAnd()
        while (match(KodraTokenKind.OR)) {
            val right = parseLogicalAnd()
            left = KodraLangExpr.Binary(left, "||", right, mergeSpans(left.span, right.span))
        }
        return left
    }

    private fun parseLogicalAnd(): KodraLangExpr {
        var left = parseEquality()
        while (match(KodraTokenKind.AND)) {
            val right = parseEquality()
            left = KodraLangExpr.Binary(left, "&&", right, mergeSpans(left.span, right.span))
        }
        return left
    }

    private fun parseEquality(): KodraLangExpr {
        var left = parseComparison()
        while (check(KodraTokenKind.EQ) || check(KodraTokenKind.NEQ)) {
            val op = advance().lexeme
            val right = parseComparison()
            left = KodraLangExpr.Binary(left, op, right, mergeSpans(left.span, right.span))
        }
        return left
    }

    private fun parseComparison(): KodraLangExpr {
        var left = parseRange()
        while (check(KodraTokenKind.LT) || check(KodraTokenKind.LTE) || check(KodraTokenKind.GT) || check(KodraTokenKind.GTE)) {
            val op = advance().lexeme
            val right = parseRange()
            left = KodraLangExpr.Binary(left, op, right, mergeSpans(left.span, right.span))
        }
        return left
    }

    private fun parseRange(): KodraLangExpr {
        val left = parseAdditive()
        return when {
            match(KodraTokenKind.RANGE) -> {
                val right = parseAdditive()
                KodraLangExpr.Range(left, right, exclusive = false, mergeSpans(left.span, right.span))
            }
            match(KodraTokenKind.RANGE_EXCLUSIVE) -> {
                val right = parseAdditive()
                KodraLangExpr.Range(left, right, exclusive = true, mergeSpans(left.span, right.span))
            }
            else -> left
        }
    }

    private fun parseAdditive(): KodraLangExpr {
        var left = parseMultiplicative()
        while (check(KodraTokenKind.PLUS) || check(KodraTokenKind.MINUS)) {
            val op = advance().lexeme
            val right = parseMultiplicative()
            left = KodraLangExpr.Binary(left, op, right, mergeSpans(left.span, right.span))
        }
        return left
    }

    private fun parseMultiplicative(): KodraLangExpr {
        var left = parseUnary()
        while (check(KodraTokenKind.STAR) || check(KodraTokenKind.SLASH) || check(KodraTokenKind.PERCENT)) {
            val op = advance().lexeme
            val right = parseUnary()
            left = KodraLangExpr.Binary(left, op, right, mergeSpans(left.span, right.span))
        }
        return left
    }

    private fun parseUnary(): KodraLangExpr {
        return when {
            match(KodraTokenKind.AWAIT) -> {
                val start = previous().span
                val operand = parseUnary()
                KodraLangExpr.Await(operand, mergeSpans(start, operand.span))
            }
            check(KodraTokenKind.BANG) || check(KodraTokenKind.MINUS) || check(KodraTokenKind.PLUS) -> {
                val opTok = advance()
                val operand = parseUnary()
                KodraLangExpr.Unary(opTok.lexeme, operand, mergeSpans(opTok.span, operand.span))
            }
            else -> parsePostfix()
        }
    }

    private fun parsePostfix(): KodraLangExpr {
        var expr = parsePrimary()
        while (!isAtEnd()) {
            expr = when {
                match(KodraTokenKind.DOT) -> {
                    val member = expectIdent("KDR1229", "Expected property or method name after '.'.")
                    KodraLangExpr.Member(expr, member?.lexeme ?: "", safe = false, mergeSpans(expr.span, previous().span))
                }
                match(KodraTokenKind.SAFE_DOT) -> {
                    val member = expectIdent("KDR1229", "Expected property or method name after '?.'.")
                    KodraLangExpr.Member(expr, member?.lexeme ?: "", safe = true, mergeSpans(expr.span, previous().span))
                }
                match(KodraTokenKind.NON_NULL) -> {
                    KodraLangExpr.NonNull(expr, mergeSpans(expr.span, previous().span))
                }
                match(KodraTokenKind.LBRACKET) -> {
                    val idx = parseExpression()
                    expect(KodraTokenKind.RBRACKET, "KDR1229", "Expected ']' after index expression.")
                    KodraLangExpr.Index(expr, idx, mergeSpans(expr.span, previous().span))
                }
                match(KodraTokenKind.LPAREN) -> {
                    val args = mutableListOf<KodraLangExpr>()
                    if (!check(KodraTokenKind.RPAREN)) {
                        do {
                            val argStart = current().span
                            if (check(KodraTokenKind.IDENT) && peekKind(1) == KodraTokenKind.ASSIGN) {
                                val argName = advance().lexeme
                                advance() // '='
                                val argVal = parseExpression()
                                args.add(KodraLangExpr.NamedArg(argName, argVal, mergeSpans(argStart, argVal.span)))
                            } else {
                                args.add(parseExpression())
                            }
                        } while (match(KodraTokenKind.COMMA))
                    }
                    expect(KodraTokenKind.RPAREN, "KDR1229", "Expected ')' after call arguments.")
                    val callSpan = mergeSpans(expr.span, previous().span)
                    if (allowTrailingBlock && check(KodraTokenKind.LBRACE)) {
                        val blk = parseBlock()
                        KodraLangExpr.Call(
                            expr,
                            emptyList(),
                            args + KodraLangExpr.Lambda(emptyList(), blk, null, blk.span),
                            mergeSpans(callSpan, blk.span)
                        )
                    } else {
                        KodraLangExpr.Call(expr, emptyList(), args, callSpan)
                    }
                }
                allowTrailingBlock && check(KodraTokenKind.LBRACE) && (expr is KodraLangExpr.Ident || expr is KodraLangExpr.Member) -> {
                    val blk = parseBlock()
                    KodraLangExpr.Call(
                        expr,
                        emptyList(),
                        listOf(KodraLangExpr.Lambda(emptyList(), blk, null, blk.span)),
                        mergeSpans(expr.span, blk.span)
                    )
                }
                else -> break
            }
        }
        return expr
    }

    private fun parsePrimary(): KodraLangExpr {
        val tok = current()
        return when (tok.kind) {
            KodraTokenKind.INT_LIT -> { advance(); KodraLangExpr.IntLit(tok.literalValue as? Long ?: 0L, tok.span) }
            KodraTokenKind.FLOAT_LIT -> { advance(); KodraLangExpr.FloatLit(tok.literalValue as? Double ?: 0.0, tok.span) }
            KodraTokenKind.CHAR_LIT -> { advance(); KodraLangExpr.CharLit(tok.literalValue as? Char ?: '\u0000', tok.span) }
            KodraTokenKind.STRING_LIT -> { advance(); KodraLangExpr.StringLit(tok.literalValue as? String ?: "", tok.span) }
            KodraTokenKind.STRING_START -> parseStringInterpolation()
            KodraTokenKind.TRUE -> { advance(); KodraLangExpr.BoolLit(true, tok.span) }
            KodraTokenKind.FALSE -> { advance(); KodraLangExpr.BoolLit(false, tok.span) }
            KodraTokenKind.NULL -> { advance(); KodraLangExpr.NullLit(tok.span) }
            KodraTokenKind.THIS -> { advance(); KodraLangExpr.ThisExpr(tok.span) }
            KodraTokenKind.SUPER -> { advance(); KodraLangExpr.SuperExpr(tok.span) }
            KodraTokenKind.IDENT -> { advance(); KodraLangExpr.Ident(tok.lexeme, tok.span) }
            KodraTokenKind.LBRACKET -> parseArrayLiteral()
            KodraTokenKind.LBRACE -> parseObjectLiteral()
            KodraTokenKind.IF -> parseIfExpr()
            KodraTokenKind.MATCH -> parseMatchExpr()
            KodraTokenKind.LPAREN -> {
                if (looksLikeLambda()) parseLambda()
                else {
                    advance()
                    val inner = parseExpression()
                    expect(KodraTokenKind.RPAREN, "KDR1229", "Expected ')' after grouped expression.")
                    inner
                }
            }
            else -> {
                error("KDR1229", "Expected expression, found '${tok.lexeme}'.", tok.span)
                advance()
                KodraLangExpr.ErrorExpr(tok.span)
            }
        }
    }

    private fun parseStringInterpolation(): KodraLangExpr.StringInterp {
        val start = current().span
        val parts = mutableListOf<KodraStringPart>()
        val firstText = advance().literalValue as? String ?: ""
        if (firstText.isNotEmpty()) parts.add(KodraStringPart.Text(firstText))

        while (!isAtEnd()) {
            if (match(KodraTokenKind.INTERP_START)) {
                val expr = parseExpression()
                parts.add(KodraStringPart.Expr(expr))
                expect(KodraTokenKind.INTERP_END, "KDR1229", "Expected '}' to close string interpolation.")
            } else if (check(KodraTokenKind.STRING_PART)) {
                val txt = advance().literalValue as? String ?: ""
                if (txt.isNotEmpty()) parts.add(KodraStringPart.Text(txt))
            } else if (check(KodraTokenKind.STRING_END)) {
                val txt = advance().literalValue as? String ?: ""
                if (txt.isNotEmpty()) parts.add(KodraStringPart.Text(txt))
                break
            } else {
                break
            }
        }
        return KodraLangExpr.StringInterp(parts, mergeSpans(start, previous().span))
    }

    private fun parseArrayLiteral(): KodraLangExpr.ArrayLit {
        val start = advance().span // '['
        val elements = mutableListOf<KodraLangExpr>()
        while (!check(KodraTokenKind.RBRACKET) && !isAtEnd()) {
            elements.add(parseExpression())
            if (!match(KodraTokenKind.COMMA)) break
        }
        expect(KodraTokenKind.RBRACKET, "KDR1229", "Expected ']' after array literal.")
        return KodraLangExpr.ArrayLit(elements, mergeSpans(start, previous().span))
    }

    private fun parseObjectLiteral(): KodraLangExpr.ObjectLit {
        val start = advance().span // '{'
        val entries = mutableListOf<KodraObjectEntry>()
        while (!check(KodraTokenKind.RBRACE) && !isAtEnd()) {
            val keyTok = current()
            val key = when (keyTok.kind) {
                KodraTokenKind.IDENT -> { advance(); keyTok.lexeme }
                KodraTokenKind.STRING_LIT -> { advance(); keyTok.literalValue as? String ?: "" }
                else -> {
                    error("KDR1229", "Expected object property key, found '${keyTok.lexeme}'.", keyTok.span)
                    break
                }
            }
            expect(KodraTokenKind.COLON, "KDR1229", "Expected ':' after object key '$key'.")
            val value = parseExpression()
            entries.add(KodraObjectEntry(key, value, mergeSpans(keyTok.span, value.span)))
            if (!match(KodraTokenKind.COMMA)) break
        }
        expect(KodraTokenKind.RBRACE, "KDR1229", "Expected '}' after object literal.")
        return KodraLangExpr.ObjectLit(entries, mergeSpans(start, previous().span))
    }

    private fun parseIfExpr(): KodraLangExpr.IfExpr {
        val start = advance().span // 'if'
        val cond = parseCondition()
        val thenExpr = if (check(KodraTokenKind.LBRACE)) {
            val blk = parseBlock()
            blk.statements.filterIsInstance<KodraStmt.ExprStmt>().lastOrNull()?.expr ?: KodraLangExpr.NullLit(blk.span)
        } else parseExpression()
        val elseExpr = if (match(KodraTokenKind.ELSE)) {
            if (check(KodraTokenKind.LBRACE)) {
                val blk = parseBlock()
                blk.statements.filterIsInstance<KodraStmt.ExprStmt>().lastOrNull()?.expr ?: KodraLangExpr.NullLit(blk.span)
            } else parseExpression()
        } else null
        return KodraLangExpr.IfExpr(cond, thenExpr, elseExpr, mergeSpans(start, elseExpr?.span ?: thenExpr.span))
    }

    private fun parseMatchExpr(): KodraLangExpr.MatchExpr {
        val start = advance().span // 'match'
        val subject = parseCondition()
        val arms = mutableListOf<KodraMatchArm>()
        if (expect(KodraTokenKind.LBRACE, "KDR1229", "Expected '{' after match subject.")) {
            while (!check(KodraTokenKind.RBRACE) && !isAtEnd()) {
                val armStart = current().span
                val pattern: KodraLangExpr? = when {
                    match(KodraTokenKind.ELSE) || match(KodraTokenKind.DEFAULT) -> null
                    check(KodraTokenKind.IDENT) && current().lexeme == "_" -> { advance(); null }
                    else -> parseExpression()
                }
                if (!match(KodraTokenKind.ARROW) && !match(KodraTokenKind.FAT_ARROW)) {
                    error("KDR1229", "Expected '=>' or '->' in match arm.", current().span)
                }
                val body = parseExpression()
                arms.add(KodraMatchArm(pattern, body, mergeSpans(armStart, body.span)))
                if (!match(KodraTokenKind.COMMA)) match(KodraTokenKind.SEMICOLON)
            }
            expect(KodraTokenKind.RBRACE, "KDR1229", "Expected '}' after match arms.")
        }
        return KodraLangExpr.MatchExpr(subject, arms, mergeSpans(start, previous().span))
    }

    private fun looksLikeLambda(): Boolean {
        if (!check(KodraTokenKind.LPAREN)) return false
        var idx = pos + 1
        var depth = 1
        while (idx < tokens.size && depth > 0) {
            when (tokens[idx].kind) {
                KodraTokenKind.LPAREN -> depth++
                KodraTokenKind.RPAREN -> depth--
                KodraTokenKind.EOF -> return false
                else -> Unit
            }
            idx++
        }
        return idx < tokens.size && (tokens[idx].kind == KodraTokenKind.FAT_ARROW || tokens[idx].kind == KodraTokenKind.ARROW)
    }

    private fun parseLambda(): KodraLangExpr.Lambda {
        val start = current().span
        val params = parseParamList()
        if (!match(KodraTokenKind.FAT_ARROW) && !match(KodraTokenKind.ARROW)) {
            error("KDR1229", "Expected '=>' or '->' in lambda expression.", current().span)
        }
        return if (check(KodraTokenKind.LBRACE)) {
            val block = parseBlock()
            KodraLangExpr.Lambda(params, block, null, mergeSpans(start, block.span))
        } else {
            val expr = parseExpression()
            KodraLangExpr.Lambda(params, null, expr, mergeSpans(start, expr.span))
        }
    }

    // ── Token helpers & recovery ─────────────────────────────────────────────

    private fun isContextualImportIdent(kind: KodraTokenKind): Boolean = when (kind) {
        KodraTokenKind.APP, KodraTokenKind.NAVIGATION, KodraTokenKind.START,
        KodraTokenKind.COMPUTED, KodraTokenKind.SCREEN, KodraTokenKind.COMPONENT,
        KodraTokenKind.STATE, KodraTokenKind.MODULE -> true
        else -> false
    }

    private fun current(): KodraToken = tokens.getOrElse(pos) { tokens.last() }
    private fun peekKind(offset: Int): KodraTokenKind = tokens.getOrElse(pos + offset) { tokens.last() }.kind
    private fun previous(): KodraToken = tokens.getOrElse((pos - 1).coerceAtLeast(0)) { current() }
    private fun isAtEnd(): Boolean = current().kind == KodraTokenKind.EOF
    private fun check(kind: KodraTokenKind): Boolean = !isAtEnd() && current().kind == kind
    private fun advance(): KodraToken {
        val tok = current()
        if (!isAtEnd()) pos++
        return tok
    }

    private fun match(kind: KodraTokenKind): Boolean {
        if (!check(kind)) return false
        advance()
        return true
    }

    private fun expect(kind: KodraTokenKind, code: String, message: String): Boolean {
        if (check(kind)) {
            advance()
            return true
        }
        error(code, message, current().span)
        return false
    }

    private fun expectIdent(code: String, message: String): KodraToken? {
        if (check(KodraTokenKind.IDENT)) return advance()
        error(code, message, current().span)
        return null
    }

    private fun expectString(code: String, message: String): String? {
        if (check(KodraTokenKind.STRING_LIT)) return advance().literalValue as? String
        error(code, message, current().span)
        return null
    }

    private fun error(code: String, message: String, span: SourceSpan) {
        diagnostics.error(code = code, stage = CompilerStage.PARSER, message = message, span = span)
    }

    private fun synchronizeDecl() {
        while (!isAtEnd()) {
            if (previous().kind == KodraTokenKind.SEMICOLON || previous().kind == KodraTokenKind.RBRACE) return
            when (current().kind) {
                KodraTokenKind.EXPORT, KodraTokenKind.PUB, KodraTokenKind.PRIVATE, KodraTokenKind.INTERNAL,
                KodraTokenKind.FN, KodraTokenKind.LET, KodraTokenKind.CONST, KodraTokenKind.VAR,
                KodraTokenKind.STRUCT, KodraTokenKind.CLASS, KodraTokenKind.INTERFACE, KodraTokenKind.ENUM,
                KodraTokenKind.TYPE, KodraTokenKind.SCREEN, KodraTokenKind.COMPONENT, KodraTokenKind.STATE,
                KodraTokenKind.COMPUTED, KodraTokenKind.APP, KodraTokenKind.PLATFORM, KodraTokenKind.IMPORT -> return
                else -> advance()
            }
        }
    }

    private fun synchronizeStmt() {
        while (!isAtEnd()) {
            if (previous().kind == KodraTokenKind.SEMICOLON) return
            when (current().kind) {
                KodraTokenKind.LET, KodraTokenKind.CONST, KodraTokenKind.VAR,
                KodraTokenKind.IF, KodraTokenKind.WHILE, KodraTokenKind.FOR,
                KodraTokenKind.RETURN, KodraTokenKind.THROW, KodraTokenKind.TRY,
                KodraTokenKind.RBRACE -> return
                else -> advance()
            }
        }
    }

    private fun mergeSpans(a: SourceSpan, b: SourceSpan): SourceSpan = SourceSpan(
        file = a.file,
        line = a.line,
        column = a.column,
        endLine = b.endLine,
        endColumn = b.endColumn,
        offset = a.offset,
        length = ((b.offset + b.length) - a.offset).coerceAtLeast(1)
    )
}
