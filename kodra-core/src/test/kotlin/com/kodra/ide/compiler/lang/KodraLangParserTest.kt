package com.kodra.ide.compiler.lang

import com.kodra.ide.compiler.KodraCompilerPipeline
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KodraLangParserTest {

    @Test
    fun `parses module header and all import forms`() {
        val src = """
            module AppMain
            import { Button, Text as Label } from "kodra:ui"
            import * as Db from "kodra:database"
            import AuthService from "../../modules/auth/auth"
            import "kodra:core"
        """.trimIndent()
        val bag = DiagnosticBag()
        val file = KodraLangParser.parse("src/main/main.kod", src, bag)
        assertFalse("Unexpected errors: ${bag.errors}", bag.hasErrors)
        assertEquals("AppMain", file.moduleName)
        assertEquals(4, file.imports.size)
        assertEquals(2, file.imports[0].namedItems.size)
        assertEquals("Label", file.imports[0].namedItems[1].alias)
        assertEquals("Db", file.imports[1].namespaceAlias)
        assertEquals("AuthService", file.imports[2].defaultName)
        assertEquals("kodra:core", file.imports[3].source)
    }

    @Test
    fun `parses structs classes interfaces enums type aliases and visibility`() {
        val src = """
            export interface Repository<T> {
                async fn findById(id: string): T?
            }

            export struct User implements Repository<User> {
                pub id: string
                private var name: string = "Guest"
                async fn findById(id: string): User? {
                    return null
                }
            }

            class AdminUser extends User {
                override fn findById(id: string): User? -> this
            }

            export enum Role {
                USER,
                ADMIN = 1,
                OWNER
            }

            export type Callback = (string, int) -> void
        """.trimIndent()
        val bag = DiagnosticBag()
        val file = KodraLangParser.parse("src/main/models.kod", src, bag)
        assertFalse("Unexpected errors: ${bag.errors}", bag.hasErrors)
        assertEquals(5, file.declarations.size)

        val iface = file.declarations[0] as KodraDecl.InterfaceDecl
        assertTrue(iface.isExported)
        assertEquals(listOf("T"), iface.typeParams)
        assertEquals(1, iface.members.size)
        assertTrue(iface.members[0].isAsync)

        val struct = file.declarations[1] as KodraDecl.StructDecl
        assertEquals(2, struct.fields.size)
        assertEquals(KodraVisibility.PUBLIC, struct.fields[0].visibility)
        assertEquals(KodraVisibility.PRIVATE, struct.fields[1].visibility)
        assertTrue(struct.fields[1].isMutable)
        assertEquals(1, struct.methods.size)

        val cls = file.declarations[2] as KodraDecl.ClassDecl
        assertEquals("User", cls.extendsType?.displayName())
        assertTrue(cls.methods[0].isOverride)
        assertNotNull(cls.methods[0].exprBody)

        val enumDecl = file.declarations[3] as KodraDecl.EnumDecl
        assertEquals(listOf("USER", "ADMIN", "OWNER"), enumDecl.entries.map { it.name })

        val alias = file.declarations[4] as KodraDecl.TypeAliasDecl
        assertEquals("(string, int) -> void", alias.targetType.displayName())
    }

    @Test
    fun `parses control flow try catch await lambdas match and string interpolation`() {
        val src = """
            export async fn loadProfile(id: string?): string {
                let safeId = id ?: "anon"
                let len = safeId?.length ?: 0
                let items = [1, 2, 3]
                let doubled = items.map((x: int) => x * 2)
                for (n in 1..5) {
                    if (n == 3) { continue }
                    if (n == 5) { break }
                }
                while (len < 10) {
                    len += 1
                }
                let label = match (len) {
                    0 => "empty",
                    10 => "ready",
                    _ => "count=${'$'}{len}"
                }
                try {
                    let data = await fetchUser(safeId!!)
                    return "${'$'}{label}:${'$'}{data.name}"
                } catch (e: Error) {
                    throw e
                } finally {
                    cleanup()
                }
            }
        """.trimIndent()
        val bag = DiagnosticBag()
        val file = KodraLangParser.parse("src/main/logic.kod", src, bag)
        assertFalse("Unexpected errors: ${bag.errors}", bag.hasErrors)
        val fn = file.declarations.single() as KodraDecl.FnDecl
        assertTrue(fn.isAsync)
        assertNotNull(fn.body)
        val stmts = fn.body!!.statements
        assertTrue(stmts.any { it is KodraStmt.ForInStmt })
        assertTrue(stmts.any { it is KodraStmt.WhileStmt })
        assertTrue(stmts.any { it is KodraStmt.TryCatchStmt })

        val labelStmt = stmts.filterIsInstance<KodraStmt.VarStmt>().first { it.decl.name == "label" }
        val matchExpr = labelStmt.decl.initializer as KodraLangExpr.MatchExpr
        assertEquals(3, matchExpr.arms.size)
        assertTrue(matchExpr.arms[2].pattern == null)
        assertTrue(matchExpr.arms[2].body is KodraLangExpr.StringInterp)

        val doubledStmt = stmts.filterIsInstance<KodraStmt.VarStmt>().first { it.decl.name == "doubled" }
        val call = doubledStmt.decl.initializer as KodraLangExpr.Call
        assertTrue(call.args.first() is KodraLangExpr.Lambda)
    }

    @Test
    fun `parses operator precedence ranges and object literals`() {
        val src = """
            let math = 1 + 2 * 3
            let rng = 0..<10
            let cfg = { host: "example.com", "port": 8080, tls: true }
        """.trimIndent()
        val bag = DiagnosticBag()
        val file = KodraLangParser.parse("src/main/expr.kod", src, bag)
        assertFalse("Unexpected errors: ${bag.errors}", bag.hasErrors)

        val math = (file.declarations[0] as KodraDecl.VarDecl).initializer as KodraLangExpr.Binary
        assertEquals("+", math.op)
        assertEquals("*", (math.right as KodraLangExpr.Binary).op)

        val rng = (file.declarations[1] as KodraDecl.VarDecl).initializer as KodraLangExpr.Range
        assertTrue(rng.exclusive)

        val obj = (file.declarations[2] as KodraDecl.VarDecl).initializer as KodraLangExpr.ObjectLit
        assertEquals(listOf("host", "port", "tls"), obj.entries.map { it.key })
    }

    @Test
    fun `parses screen component state and platform specific blocks`() {
        val src = """
            state count: int = 0
            component Badge(label: string) {
                Text(label)
            }
            screen Home {
                Column {
                    Badge("Hello")
                }
            }
            platform ios {
                fn hapticStyle(): string -> "impact"
            }
            platform android {
                fn hapticStyle(): string -> "tick"
            }
        """.trimIndent()
        val bag = DiagnosticBag()
        val file = KodraLangParser.parse("src/main/ui.kod", src, bag)
        assertFalse("Unexpected errors: ${bag.errors}", bag.hasErrors)
        assertEquals(5, file.declarations.size)
        assertTrue(file.declarations[0] is KodraDecl.StateDecl)
        assertTrue(file.declarations[1] is KodraDecl.ComponentDecl)
        assertTrue(file.declarations[2] is KodraDecl.ScreenDecl)
        assertEquals("ios", (file.declarations[3] as KodraDecl.PlatformBlockDecl).platformName)
        assertEquals("android", (file.declarations[4] as KodraDecl.PlatformBlockDecl).platformName)
        assertTrue(file.dumpTree().contains("platform ios"))
    }

    @Test
    fun `recovers cleanly from multiple syntax errors`() {
        val src = """
            import { } from
            fn bad( {
            }
            let ok: int = 42
            struct Incomplete {
                x:
            }
            let after: string = "recovered"
        """.trimIndent()
        val bag = DiagnosticBag()
        val file = KodraLangParser.parse("src/main/broken.kod", src, bag)
        assertTrue("Expected syntax errors", bag.hasErrors)
        assertTrue("Parser should emit multiple diagnostics on broken input", bag.errors.size >= 2)
        assertTrue(
            "Expected recovery to parse subsequent valid declarations",
            file.declarations.any { it is KodraDecl.VarDecl && it.name == "after" }
        )
    }

    @Test
    fun `integrates parsed kod AST and circular import check into CompilerPipeline`() {
        val files = mapOf(
            "kodra.json" to """
                {
                  "kodra": { "version": "1.4" },
                  "app": { "name": "CycleTest", "package": "com.example.cycle" }
                }
            """.trimIndent(),
            "src/main/a.kod" to """
                import { b } from "./b"
                export fn a(): int -> 1
            """.trimIndent(),
            "src/main/b.kod" to """
                import { a } from "./a"
                export fn b(): int -> 2
            """.trimIndent()
        )
        val snap = KodraCompilerPipeline.compile(files)
        assertEquals(2, snap.program?.langFiles?.size)
        assertTrue("Expected circular import error KDR1095: ${snap.diagnostics}", snap.diagnostics.any { it.code == "KDR1095" })
        assertTrue("Expected AST dump to include parsed .kod files", snap.astDump.contains("KodraLangFiles (2)"))
    }
}
