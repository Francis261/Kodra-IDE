package com.kodra.ide.devtools

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan
import com.kodra.ide.compiler.lang.KodraDecl
import com.kodra.ide.compiler.lang.KodraLangExpr
import com.kodra.ide.compiler.lang.KodraLangFile
import com.kodra.ide.compiler.lang.KodraLangParser
import com.kodra.ide.compiler.lang.KodraStmt
import com.kodra.ide.compiler.lang.KodraStringPart
import com.kodra.ide.compiler.lexer.KodraLexer
import com.kodra.ide.compiler.lexer.KodraSourceFormat
import kotlin.math.abs

data class KodraTestCaseResult(
    val file: String,
    val name: String,
    val passed: Boolean,
    val durationMs: Long,
    val failureMessage: String? = null,
    val failureSpan: SourceSpan? = null
)

data class KodraTestSuiteResult(
    val total: Int,
    val passed: Int,
    val failed: Int,
    val parseErrors: List<String>,
    val durationMs: Long,
    val cases: List<KodraTestCaseResult>
) {
    val success: Boolean get() = failed == 0 && parseErrors.isEmpty()

    fun formatText(): String = buildString {
        if (parseErrors.isNotEmpty()) {
            appendLine("Test parse errors:")
            parseErrors.forEach { appendLine("  ERROR $it") }
        }
        if (cases.isEmpty() && parseErrors.isEmpty()) {
            appendLine("No Kodra tests found (add 'fn test_*()' in tests/*.kod or *_test.kod).")
            return@buildString
        }
        cases.forEach { c ->
            val icon = if (c.passed) "PASS" else "FAIL"
            appendLine("  [$icon] ${c.file} :: ${c.name} (${c.durationMs}ms)")
            if (!c.passed && c.failureMessage != null) {
                val loc = c.failureSpan?.format()?.let { " at $it" }.orEmpty()
                appendLine("         ${c.failureMessage}$loc")
            }
        }
        appendLine("Result: $passed/$total passed, $failed failed (${durationMs}ms)")
    }.trimEnd()

    fun toJson(): String = buildString {
        appendLine("{")
        appendLine("  \"success\": $success,")
        appendLine("  \"total\": $total,")
        appendLine("  \"passed\": $passed,")
        appendLine("  \"failed\": $failed,")
        appendLine("  \"durationMs\": $durationMs,")
        append("  \"parseErrors\": [")
        append(parseErrors.joinToString(",") { "\"${esc(it)}\"" })
        appendLine("],")
        append("  \"cases\": [")
        append(cases.joinToString(",") { c ->
            val msg = c.failureMessage?.let { "\"${esc(it)}\"" } ?: "null"
            val loc = c.failureSpan?.format()?.let { "\"${esc(it)}\"" } ?: "null"
            """{"file":"${esc(c.file)}","name":"${esc(c.name)}","passed":${c.passed},"durationMs":${c.durationMs},"failureMessage":$msg,"failureLocation":$loc}"""
        })
        appendLine("]")
        append("}")
    }

    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
}

/**
 * Real, pure-JVM test runner for user-authored `.kod` unit tests.
 *
 * Discovers test files under `tests/` or matching `*_test.kod` / `*.test.kod`,
 * loads helper functions from project `.kod` files, parses with [KodraLexer] and
 * [KodraLangParser], and executes every `fn test_*()` with real assertions and
 * bounded step/recursion guards.
 */
object KodraTestRunner {

    private const val MAX_LOOP_STEPS = 100_000
    private const val MAX_RECURSION_DEPTH = 64

    fun isTestFile(path: String): Boolean {
        val norm = path.replace('\\', '/').lowercase()
        return norm.endsWith(".kod") && (
            norm.startsWith("tests/") ||
                norm.contains("/tests/") ||
                norm.endsWith("_test.kod") ||
                norm.endsWith(".test.kod")
            )
    }

    fun runProjectTests(files: Map<String, String>): KodraTestSuiteResult {
        val startAll = System.nanoTime()
        val parseErrors = mutableListOf<String>()
        val helperFiles = linkedMapOf<String, KodraLangFile>()
        val testFiles = linkedMapOf<String, KodraLangFile>()

        files.entries.sortedBy { it.key }.forEach { (path, content) ->
            if (!path.endsWith(".kod")) return@forEach
            if (KodraSourceFormat.detect(content) != KodraSourceFormat.KODRA_LANG) return@forEach
            val diag = DiagnosticBag()
            val tokens = KodraLexer(path, content, diag).tokenize()
            val ast = KodraLangParser(path, tokens, diag).parseFile()
            if (isTestFile(path)) {
                if (diag.hasErrors) {
                    diag.errors.forEach { parseErrors.add(it.formatLine()) }
                } else {
                    testFiles[path] = ast
                }
            } else if (!diag.hasErrors) {
                helperFiles[path] = ast
            }
        }

        val sharedFunctions = linkedMapOf<String, KodraDecl.FnDecl>()
        val sharedConsts = linkedMapOf<String, KodraDecl.VarDecl>()
        helperFiles.values.forEach { f ->
            f.declarations.forEach { d ->
                when (d) {
                    is KodraDecl.FnDecl -> sharedFunctions[d.name] = d
                    is KodraDecl.VarDecl -> sharedConsts[d.name] = d
                    else -> Unit
                }
            }
        }

        val results = mutableListOf<KodraTestCaseResult>()
        testFiles.forEach { (path, ast) ->
            val fileFns = LinkedHashMap(sharedFunctions)
            val fileConsts = LinkedHashMap(sharedConsts)
            val testFns = mutableListOf<KodraDecl.FnDecl>()
            ast.declarations.forEach { d ->
                when (d) {
                    is KodraDecl.FnDecl -> {
                        fileFns[d.name] = d
                        if (d.name.startsWith("test_") || d.name.startsWith("test")) {
                            if (d.params.isEmpty() && d.name != "test") testFns.add(d)
                        }
                    }
                    is KodraDecl.VarDecl -> fileConsts[d.name] = d
                    else -> Unit
                }
            }

            testFns.forEach { fn ->
                val t0 = System.nanoTime()
                val interpreter = MiniKodraInterpreter(fileFns)
                val outcome = try {
                    val globalEnv = Env(null)
                    fileConsts.forEach { (name, decl) ->
                        val v = decl.initializer?.let { interpreter.evalExpr(it, globalEnv) }
                        globalEnv.define(name, v)
                    }
                    interpreter.invokeFunction(fn, emptyList(), globalEnv)
                    KodraTestCaseResult(
                        file = path,
                        name = fn.name,
                        passed = true,
                        durationMs = (System.nanoTime() - t0) / 1_000_000L
                    )
                } catch (ae: TestAssertionException) {
                    KodraTestCaseResult(
                        file = path,
                        name = fn.name,
                        passed = false,
                        durationMs = (System.nanoTime() - t0) / 1_000_000L,
                        failureMessage = ae.message,
                        failureSpan = ae.span
                    )
                } catch (te: KodraRuntimeException) {
                    KodraTestCaseResult(
                        file = path,
                        name = fn.name,
                        passed = false,
                        durationMs = (System.nanoTime() - t0) / 1_000_000L,
                        failureMessage = te.message,
                        failureSpan = te.span
                    )
                }
                results.add(outcome)
            }
        }

        val passed = results.count { it.passed }
        val failed = results.size - passed
        return KodraTestSuiteResult(
            total = results.size,
            passed = passed,
            failed = failed,
            parseErrors = parseErrors,
            durationMs = (System.nanoTime() - startAll) / 1_000_000L,
            cases = results
        )
    }

    private class TestAssertionException(override val message: String, val span: SourceSpan?) : RuntimeException(message)
    private class KodraRuntimeException(override val message: String, val span: SourceSpan?) : RuntimeException(message)
    private class ReturnSignal(val value: Any?) : RuntimeException()
    private class BreakSignal : RuntimeException()
    private class ContinueSignal : RuntimeException()

    private class Env(val parent: Env?) {
        private val vars = linkedMapOf<String, Any?>()
        fun define(name: String, value: Any?) { vars[name] = value }
        fun get(name: String): Any? =
            if (vars.containsKey(name)) vars[name] else parent?.get(name)
        fun has(name: String): Boolean =
            vars.containsKey(name) || (parent?.has(name) ?: false)
        fun assign(name: String, value: Any?) {
            when {
                vars.containsKey(name) -> vars[name] = value
                parent != null -> parent.assign(name, value)
                else -> vars[name] = value
            }
        }
    }

    private class MiniKodraInterpreter(
        private val functions: Map<String, KodraDecl.FnDecl>
    ) {
        private var depth = 0
        private var steps = 0

        private fun tick(span: SourceSpan?) {
            steps++
            if (steps > MAX_LOOP_STEPS) {
                throw KodraRuntimeException("Test exceeded execution step limit ($MAX_LOOP_STEPS).", span)
            }
        }

        fun invokeFunction(fn: KodraDecl.FnDecl, args: List<Any?>, callerEnv: Env): Any? {
            if (++depth > MAX_RECURSION_DEPTH) {
                throw KodraRuntimeException("Maximum recursion depth ($MAX_RECURSION_DEPTH) exceeded in '${fn.name}'.", fn.span)
            }
            try {
                val fnEnv = Env(callerEnv)
                fn.params.forEachIndexed { idx, p ->
                    val argVal = if (idx < args.size) args[idx]
                    else p.defaultValue?.let { evalExpr(it, fnEnv) }
                    fnEnv.define(p.name, argVal)
                }
                return when {
                    fn.exprBody != null -> evalExpr(fn.exprBody, fnEnv)
                    fn.body != null -> {
                        try {
                            execBlock(fn.body, fnEnv)
                            null
                        } catch (r: ReturnSignal) {
                            r.value
                        }
                    }
                    else -> null
                }
            } finally {
                depth--
            }
        }

        private fun execBlock(block: KodraStmt.Block, parentEnv: Env) {
            val scope = Env(parentEnv)
            block.statements.forEach { execStmt(it, scope) }
        }

        private fun execStmt(stmt: KodraStmt, env: Env) {
            tick(stmt.span)
            when (stmt) {
                is KodraStmt.Block -> execBlock(stmt, env)
                is KodraStmt.VarStmt -> {
                    val v = stmt.decl.initializer?.let { evalExpr(it, env) }
                    env.define(stmt.decl.name, v)
                }
                is KodraStmt.ComputedStmt -> {
                    env.define(stmt.decl.name, evalExpr(stmt.decl.expression, env))
                }
                is KodraStmt.FnStmt -> Unit
                is KodraStmt.ExprStmt -> evalExpr(stmt.expr, env)
                is KodraStmt.ReturnStmt -> throw ReturnSignal(stmt.value?.let { evalExpr(it, env) })
                is KodraStmt.BreakStmt -> throw BreakSignal()
                is KodraStmt.ContinueStmt -> throw ContinueSignal()
                is KodraStmt.ThrowStmt -> {
                    val v = evalExpr(stmt.value, env)
                    throw KodraRuntimeException(v?.toString() ?: "null", stmt.span)
                }
                is KodraStmt.IfStmt -> {
                    if (isTruthy(evalExpr(stmt.condition, env))) execStmt(stmt.thenBranch, env)
                    else stmt.elseBranch?.let { execStmt(it, env) }
                }
                is KodraStmt.WhileStmt -> {
                    while (isTruthy(evalExpr(stmt.condition, env))) {
                        tick(stmt.span)
                        try {
                            execStmt(stmt.body, env)
                        } catch (_: BreakSignal) {
                            break
                        } catch (_: ContinueSignal) {
                            continue
                        }
                    }
                }
                is KodraStmt.ForInStmt -> {
                    val seq = evalExpr(stmt.iterable, env)
                    val items: Iterable<*> = when (seq) {
                        is Iterable<*> -> seq
                        is String -> seq.toList()
                        else -> throw KodraRuntimeException("Value '$seq' is not iterable.", stmt.iterable.span)
                    }
                    for (item in items) {
                        tick(stmt.span)
                        val loopEnv = Env(env)
                        loopEnv.define(stmt.variable, item)
                        try {
                            execStmt(stmt.body, loopEnv)
                        } catch (_: BreakSignal) {
                            break
                        } catch (_: ContinueSignal) {
                            continue
                        }
                    }
                }
                is KodraStmt.TryCatchStmt -> {
                    try {
                        execBlock(stmt.tryBlock, env)
                    } catch (e: KodraRuntimeException) {
                        if (stmt.catchBlock != null) {
                            val catchEnv = Env(env)
                            stmt.catchParam?.let { catchEnv.define(it, e.message) }
                            execBlock(stmt.catchBlock, catchEnv)
                        } else throw e
                    } finally {
                        stmt.finallyBlock?.let { execBlock(it, env) }
                    }
                }
            }
        }

        @Suppress("UNCHECKED_CAST")
        fun evalExpr(expr: KodraLangExpr, env: Env): Any? {
            tick(expr.span)
            return when (expr) {
                is KodraLangExpr.IntLit -> expr.value
                is KodraLangExpr.FloatLit -> expr.value
                is KodraLangExpr.CharLit -> expr.value.toString()
                is KodraLangExpr.StringLit -> expr.value
                is KodraLangExpr.BoolLit -> expr.value
                is KodraLangExpr.NullLit -> null
                is KodraLangExpr.NamedArg -> evalExpr(expr.value, env)
                is KodraLangExpr.StringInterp -> buildString {
                    expr.parts.forEach { part ->
                        when (part) {
                            is KodraStringPart.Text -> append(part.value)
                            is KodraStringPart.Expr -> append(stringify(evalExpr(part.expr, env)))
                        }
                    }
                }
                is KodraLangExpr.Ident -> {
                    if (env.has(expr.name)) env.get(expr.name)
                    else if (functions.containsKey(expr.name)) functions.getValue(expr.name)
                    else throw KodraRuntimeException("Unresolved identifier '${expr.name}'.", expr.span)
                }
                is KodraLangExpr.ArrayLit -> expr.elements.map { evalExpr(it, env) }.toMutableList()
                is KodraLangExpr.ObjectLit -> {
                    val map = linkedMapOf<String, Any?>()
                    expr.entries.forEach { map[it.key] = evalExpr(it.value, env) }
                    map
                }
                is KodraLangExpr.Range -> {
                    val s = toLong(evalExpr(expr.start, env), expr.start.span)
                    val e = toLong(evalExpr(expr.end, env), expr.end.span)
                    if (expr.exclusive) (s until e).toList() else (s..e).toList()
                }
                is KodraLangExpr.Unary -> {
                    val v = evalExpr(expr.operand, env)
                    when (expr.op) {
                        "!" -> !isTruthy(v)
                        "-" -> if (v is Double) -v else -toLong(v, expr.span)
                        "+" -> if (v is Double) v else toLong(v, expr.span)
                        else -> throw KodraRuntimeException("Unsupported unary operator '${expr.op}'.", expr.span)
                    }
                }
                is KodraLangExpr.Binary -> evalBinary(expr, env)
                is KodraLangExpr.Assign -> evalAssign(expr, env)
                is KodraLangExpr.Member -> {
                    val target = evalExpr(expr.target, env)
                    if (target == null && expr.safe) return null
                    when {
                        target is Map<*, *> -> target[expr.name]
                        target is List<*> && (expr.name == "length" || expr.name == "size") -> target.size.toLong()
                        target is String && (expr.name == "length" || expr.name == "size") -> target.length.toLong()
                        else -> throw KodraRuntimeException("Cannot read member '${expr.name}' on ${target?.javaClass?.simpleName ?: "null"}.", expr.span)
                    }
                }
                is KodraLangExpr.Index -> {
                    val target = evalExpr(expr.target, env)
                    val key = evalExpr(expr.index, env)
                    when (target) {
                        is List<*> -> {
                            val idx = toLong(key, expr.index.span).toInt()
                            if (idx !in target.indices) throw KodraRuntimeException("Index $idx out of bounds (size ${target.size}).", expr.span)
                            target[idx]
                        }
                        is Map<*, *> -> target[key]
                        is String -> {
                            val idx = toLong(key, expr.index.span).toInt()
                            target.getOrNull(idx)?.toString()
                        }
                        else -> throw KodraRuntimeException("Value is not indexable.", expr.span)
                    }
                }
                is KodraLangExpr.NonNull -> {
                    evalExpr(expr.target, env)
                        ?: throw KodraRuntimeException("Unexpected null value in non-null assertion (!!).", expr.span)
                }
                is KodraLangExpr.IfExpr -> {
                    if (isTruthy(evalExpr(expr.condition, env))) evalExpr(expr.thenBranch, env)
                    else expr.elseBranch?.let { evalExpr(it, env) }
                }
                is KodraLangExpr.MatchExpr -> {
                    val subj = evalExpr(expr.subject, env)
                    for (arm in expr.arms) {
                        if (arm.pattern == null || valuesEqual(subj, evalExpr(arm.pattern, env))) {
                            return evalExpr(arm.body, env)
                        }
                    }
                    null
                }
                is KodraLangExpr.Call -> evalCall(expr, env)
                is KodraLangExpr.Await -> evalExpr(expr.expr, env)
                is KodraLangExpr.Lambda -> expr
                is KodraLangExpr.ThisExpr, is KodraLangExpr.SuperExpr, is KodraLangExpr.ErrorExpr -> null
            }
        }

        private fun evalBinary(expr: KodraLangExpr.Binary, env: Env): Any? {
            if (expr.op == "&&") return isTruthy(evalExpr(expr.left, env)) && isTruthy(evalExpr(expr.right, env))
            if (expr.op == "||") return isTruthy(evalExpr(expr.left, env)) || isTruthy(evalExpr(expr.right, env))
            if (expr.op == "?:") return evalExpr(expr.left, env) ?: evalExpr(expr.right, env)
            val l = evalExpr(expr.left, env)
            val r = evalExpr(expr.right, env)
            return when (expr.op) {
                "==" -> valuesEqual(l, r)
                "!=" -> !valuesEqual(l, r)
                "+" -> if (l is String || r is String) stringify(l) + stringify(r)
                else if (l is Double || r is Double) toDouble(l, expr.span) + toDouble(r, expr.span)
                else toLong(l, expr.span) + toLong(r, expr.span)
                "-" -> if (l is Double || r is Double) toDouble(l, expr.span) - toDouble(r, expr.span)
                else toLong(l, expr.span) - toLong(r, expr.span)
                "*" -> if (l is Double || r is Double) toDouble(l, expr.span) * toDouble(r, expr.span)
                else toLong(l, expr.span) * toLong(r, expr.span)
                "/" -> {
                    val rv = toDouble(r, expr.span)
                    if (rv == 0.0) throw KodraRuntimeException("Division by zero.", expr.span)
                    if (l is Double || r is Double) toDouble(l, expr.span) / rv
                    else toLong(l, expr.span) / toLong(r, expr.span)
                }
                "%" -> toLong(l, expr.span) % toLong(r, expr.span)
                "<" -> compare(l, r, expr.span) < 0
                "<=" -> compare(l, r, expr.span) <= 0
                ">" -> compare(l, r, expr.span) > 0
                ">=" -> compare(l, r, expr.span) >= 0
                else -> throw KodraRuntimeException("Unsupported operator '${expr.op}'.", expr.span)
            }
        }

        private fun evalAssign(expr: KodraLangExpr.Assign, env: Env): Any? {
            val rhs = evalExpr(expr.value, env)
            val ident = expr.target as? KodraLangExpr.Ident
                ?: throw KodraRuntimeException("Unsupported assignment target.", expr.target.span)
            val current = if (env.has(ident.name)) env.get(ident.name) else null
            val next = when (expr.op) {
                "=" -> rhs
                "+=" -> if (current is String || rhs is String) stringify(current) + stringify(rhs)
                else if (current is Double || rhs is Double) toDouble(current, expr.span) + toDouble(rhs, expr.span)
                else toLong(current, expr.span) + toLong(rhs, expr.span)
                "-=" -> toLong(current, expr.span) - toLong(rhs, expr.span)
                "*=" -> toLong(current, expr.span) * toLong(rhs, expr.span)
                "/=" -> toLong(current, expr.span) / toLong(rhs, expr.span)
                "%=" -> toLong(current, expr.span) % toLong(rhs, expr.span)
                else -> throw KodraRuntimeException("Unsupported assignment operator '${expr.op}'.", expr.span)
            }
            env.assign(ident.name, next)
            return next
        }

        @Suppress("UNCHECKED_CAST")
        private fun evalCall(expr: KodraLangExpr.Call, env: Env): Any? {
            val name = (expr.callee as? KodraLangExpr.Ident)?.name
            val args = expr.args.map { evalExpr(it, env) }
            if (name != null) {
                when (name) {
                    "assertTrue" -> {
                        val cond = isTruthy(args.getOrNull(0))
                        if (!cond) {
                            val msg = args.getOrNull(1)?.toString() ?: "Expected condition to be true."
                            throw TestAssertionException(msg, expr.span)
                        }
                        return true
                    }
                    "assertFalse" -> {
                        val cond = isTruthy(args.getOrNull(0))
                        if (cond) {
                            val msg = args.getOrNull(1)?.toString() ?: "Expected condition to be false."
                            throw TestAssertionException(msg, expr.span)
                        }
                        return true
                    }
                    "assertEq" -> {
                        val exp = args.getOrNull(0)
                        val act = args.getOrNull(1)
                        if (!valuesEqual(exp, act)) {
                            val custom = args.getOrNull(2)?.toString()?.let { "$it — " }.orEmpty()
                            throw TestAssertionException("${custom}expected <${stringify(exp)}> but got <${stringify(act)}>.", expr.span)
                        }
                        return true
                    }
                    "assertNeq" -> {
                        val a = args.getOrNull(0)
                        val b = args.getOrNull(1)
                        if (valuesEqual(a, b)) {
                            val msg = args.getOrNull(2)?.toString() ?: "Expected values not to equal <${stringify(a)}>."
                            throw TestAssertionException(msg, expr.span)
                        }
                        return true
                    }
                    "assertNull" -> {
                        val v = args.getOrNull(0)
                        if (v != null) throw TestAssertionException(args.getOrNull(1)?.toString() ?: "Expected null but got <${stringify(v)}>.", expr.span)
                        return true
                    }
                    "assertNotNull" -> {
                        val v = args.getOrNull(0)
                        if (v == null) throw TestAssertionException(args.getOrNull(1)?.toString() ?: "Expected non-null value.", expr.span)
                        return true
                    }
                    "fail" -> throw TestAssertionException(args.getOrNull(0)?.toString() ?: "Test failed explicitly.", expr.span)
                    "len" -> return when (val v = args.getOrNull(0)) {
                        is String -> v.length.toLong()
                        is Collection<*> -> v.size.toLong()
                        is Map<*, *> -> v.size.toLong()
                        else -> 0L
                    }
                    "abs" -> {
                        val v = args.getOrNull(0)
                        return if (v is Double) abs(v) else abs(toLong(v, expr.span))
                    }
                    "min" -> return minOf(toDouble(args.getOrNull(0), expr.span), toDouble(args.getOrNull(1), expr.span))
                        .let { if (args.getOrNull(0) is Long && args.getOrNull(1) is Long) it.toLong() else it }
                    "max" -> return maxOf(toDouble(args.getOrNull(0), expr.span), toDouble(args.getOrNull(1), expr.span))
                        .let { if (args.getOrNull(0) is Long && args.getOrNull(1) is Long) it.toLong() else it }
                    "toString" -> return stringify(args.getOrNull(0))
                    "toInt" -> return args.getOrNull(0)?.toString()?.toLongOrNull() ?: 0L
                    "trim" -> return stringify(args.getOrNull(0)).trim()
                    "upper" -> return stringify(args.getOrNull(0)).uppercase()
                    "lower" -> return stringify(args.getOrNull(0)).lowercase()
                    "contains" -> return stringify(args.getOrNull(0)).contains(stringify(args.getOrNull(1)))
                    "startsWith" -> return stringify(args.getOrNull(0)).startsWith(stringify(args.getOrNull(1)))
                    "endsWith" -> return stringify(args.getOrNull(0)).endsWith(stringify(args.getOrNull(1)))
                    "push" -> {
                        val list = args.getOrNull(0) as? MutableList<Any?>
                            ?: throw KodraRuntimeException("push() expects an array as first argument.", expr.span)
                        list.add(args.getOrNull(1))
                        return list.size.toLong()
                    }
                }
                functions[name]?.let { return invokeFunction(it, args, env) }
            }
            throw KodraRuntimeException("Unknown function '${name ?: expr.callee}'.", expr.span)
        }

        private fun isTruthy(v: Any?): Boolean = when (v) {
            null -> false
            is Boolean -> v
            is Long -> v != 0L
            is Double -> v != 0.0
            is String -> v.isNotEmpty()
            else -> true
        }

        private fun valuesEqual(a: Any?, b: Any?): Boolean = when {
            a == null && b == null -> true
            a == null || b == null -> false
            a is Number && b is Number -> a.toDouble() == b.toDouble()
            else -> a == b
        }

        private fun compare(a: Any?, b: Any?, span: SourceSpan?): Int = when {
            a is Number && b is Number -> a.toDouble().compareTo(b.toDouble())
            a is String && b is String -> a.compareTo(b)
            else -> throw KodraRuntimeException("Cannot compare '$a' and '$b'.", span)
        }

        private fun toLong(v: Any?, span: SourceSpan?): Long = when (v) {
            is Long -> v
            is Int -> v.toLong()
            is Double -> v.toLong()
            else -> throw KodraRuntimeException("Expected integer but got '${stringify(v)}'.", span)
        }

        private fun toDouble(v: Any?, span: SourceSpan?): Double = when (v) {
            is Number -> v.toDouble()
            else -> throw KodraRuntimeException("Expected number but got '${stringify(v)}'.", span)
        }

        private fun stringify(v: Any?): String = when (v) {
            null -> "null"
            is Double -> if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
            else -> v.toString()
        }
    }
}
