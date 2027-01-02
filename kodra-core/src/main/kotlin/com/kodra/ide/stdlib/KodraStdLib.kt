package com.kodra.ide.stdlib

import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.parser.JsonNode
import com.kodra.ide.compiler.parser.JsonParser
import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.core.PlatformCapability
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

data class StdLibModuleSpec(
    val id: String,
    val description: String,
    val platforms: Set<KodraPlatform>,
    val requiredCapabilities: Set<PlatformCapability>,
    val exports: List<String>
)

/**
 * Canonical catalog of all 16 modular Kodra standard library modules.
 * Pure platform-neutral metadata shared by compiler, IDE, CLI, and docs.
 */
object KodraStdLibCatalog {
    private val ALL = setOf(KodraPlatform.ANDROID, KodraPlatform.IOS)

    val modules: List<StdLibModuleSpec> = listOf(
        StdLibModuleSpec("std.core", "Core primitives, assertions, Option/Result helpers", ALL, emptySet(), listOf("require", "coalesce", "identity")),
        StdLibModuleSpec("std.collections", "Immutable & mutable list, map, set utilities", ALL, emptySet(), listOf("distinct", "chunked", "groupBy", "partition")),
        StdLibModuleSpec("std.math", "Numeric math, clamping, statistics", ALL, emptySet(), listOf("abs", "min", "max", "clamp", "pow", "sqrt", "floor", "ceil", "mean")),
        StdLibModuleSpec("std.string", "String formatting, casing, trimming, splitting", ALL, emptySet(), listOf("trim", "upper", "lower", "split", "join", "contains", "replace")),
        StdLibModuleSpec("std.io", "Bounded stream reading and line formatting", ALL, emptySet(), listOf("readBounded", "formatLine")),
        StdLibModuleSpec("std.fs", "Root-confined sandboxed file read/write/list", ALL, setOf(PlatformCapability.STORAGE), listOf("readText", "writeText", "exists", "list", "delete")),
        StdLibModuleSpec("std.net", "URL validation and safe scheme allowlisting", ALL, setOf(PlatformCapability.NETWORKING), listOf("parseHttpUrl", "isAllowedHttpUrl")),
        StdLibModuleSpec("std.http", "Bounded HTTP/HTTPS client requests", ALL, setOf(PlatformCapability.NETWORKING), listOf("get", "postJson")),
        StdLibModuleSpec("std.json", "RFC-8259 JSON parsing and escaping", ALL, emptySet(), listOf("parse", "escape", "isValid")),
        StdLibModuleSpec("std.time", "UTC timestamps, epoch millis, and elapsed duration", ALL, emptySet(), listOf("nowEpochMs", "nowIsoUtc", "elapsedMs")),
        StdLibModuleSpec("std.crypto", "Audited JDK SHA-256/512, HMAC-SHA256, SecureRandom & Base64", ALL, emptySet(), listOf("sha256Hex", "sha512Hex", "hmacSha256Hex", "randomBytes", "constantTimeEquals", "base64Encode", "base64Decode")),
        StdLibModuleSpec("std.async", "Timeout-guarded asynchronous task execution", ALL, emptySet(), listOf("withTimeout")),
        StdLibModuleSpec("std.concurrent", "Thread-safe atomic counter and bounded execution helpers", ALL, emptySet(), listOf("runParallel")),
        StdLibModuleSpec("std.database", "Platform SQLite abstraction contract (Android SQLite / iOS SQLite3)", ALL, setOf(PlatformCapability.SQLITE), listOf("open", "execute", "query")),
        StdLibModuleSpec("std.logging", "Structured leveled logger with secret redaction helper", ALL, emptySet(), listOf("info", "warn", "error", "redact")),
        StdLibModuleSpec("std.testing", "Assertions for Kodra test runner integration", ALL, emptySet(), listOf("assertEq", "assertTrue", "assertFalse", "assertNotNull"))
    )

    fun find(moduleId: String): StdLibModuleSpec? = modules.firstOrNull { it.id == moduleId }
}

/**
 * Pure-Kotlin/JVM runtime implementations backing Kodra's standard library modules.
 * Zero third-party dependencies; uses audited JDK cryptography and strict path confinement.
 */
object KodraStdCrypto {
    private val rng = SecureRandom()

    fun sha256Hex(bytes: ByteArray): String = digestHex("SHA-256", bytes)
    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(StandardCharsets.UTF_8))

    fun sha512Hex(bytes: ByteArray): String = digestHex("SHA-512", bytes)
    fun sha512Hex(text: String): String = sha512Hex(text.toByteArray(StandardCharsets.UTF_8))

    fun hmacSha256Hex(keyBytes: ByteArray, data: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        return toHex(mac.doFinal(data))
    }

    fun randomBytes(count: Int): ByteArray {
        require(count in 1..4096) { "randomBytes count must be in 1..4096." }
        return ByteArray(count).also { rng.nextBytes(it) }
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun base64Encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    fun base64Decode(encoded: String): ByteArray = Base64.getDecoder().decode(encoded)

    private fun digestHex(algorithm: String, bytes: ByteArray): String =
        toHex(MessageDigest.getInstance(algorithm).digest(bytes))

    private fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}

object KodraStdMath {
    fun clamp(value: Double, minVal: Double, maxVal: Double): Double = value.coerceIn(min(minVal, maxVal), max(minVal, maxVal))
    fun mean(values: List<Double>): Double = if (values.isEmpty()) 0.0 else values.sum() / values.size
    fun pow(base: Double, exp: Double): Double = base.pow(exp)
    fun sqrt(v: Double): Double = kotlin.math.sqrt(v)
    fun abs(v: Double): Double = abs(v)
    fun floor(v: Double): Double = floor(v)
    fun ceil(v: Double): Double = ceil(v)
}

object KodraStdCollections {
    fun <T> distinctOrdered(items: List<T>): List<T> = items.distinct()
    fun <T> chunked(items: List<T>, size: Int): List<List<T>> {
        require(size > 0) { "Chunk size must be positive." }
        return items.chunked(size)
    }
}

object KodraStdJson {
    fun parse(json: String, file: String = "<json>"): Pair<JsonNode?, List<String>> {
        val diag = DiagnosticBag()
        val node = JsonParser(file, json, diag).parse()
        return node to diag.errors.map { "${it.code}: ${it.message}" }
    }

    fun isValid(json: String): Boolean = parse(json).let { (node, errs) -> node != null && errs.isEmpty() }

    fun escape(raw: String): String = buildString(raw.length + 4) {
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
    }
}

object KodraStdTime {
    fun nowEpochMs(): Long = System.currentTimeMillis()
    fun nowIsoUtc(): String = Instant.now().toString()
    inline fun <T> measureMs(block: () -> T): Pair<T, Long> {
        val t0 = System.nanoTime()
        val res = block()
        return res to ((System.nanoTime() - t0) / 1_000_000L)
    }
}

object KodraStdLogging {
    private val SECRET_KEY_REGEX = Regex("""(?i)(password|token|secret|api[_-]?key|authorization)\s*[:=]\s*([^\s,;]+)""")

    fun redact(message: String): String =
        SECRET_KEY_REGEX.replace(message) { "${it.groupValues[1]}=[REDACTED]" }
}

/**
 * Root-confined sandbox filesystem helper for `std.fs`.
 * Rejects path traversal (`..`), absolute paths, and escapes outside [rootDir].
 */
class KodraStdFs(rootDir: File) {
    private val canonicalRoot: File = rootDir.canonicalFile.apply { mkdirs() }

    private fun resolveSafe(relativePath: String): File {
        val norm = relativePath.replace('\\', '/').trim()
        require(norm.isNotEmpty() && !norm.startsWith("/") && norm.split('/').none { it == ".." }) {
            "Unsafe path rejected: '$relativePath'"
        }
        val target = File(canonicalRoot, norm).canonicalFile
        val prefix = canonicalRoot.path.trimEnd(File.separatorChar) + File.separator
        if (!target.path.startsWith(prefix) && target != canonicalRoot) {
            throw SecurityException("Path escapes sandbox root: '$relativePath'")
        }
        return target
    }

    fun writeText(relativePath: String, content: String) {
        val target = resolveSafe(relativePath)
        target.parentFile?.mkdirs()
        target.writeText(content, StandardCharsets.UTF_8)
    }

    fun readText(relativePath: String): String = resolveSafe(relativePath).readText(StandardCharsets.UTF_8)
    fun exists(relativePath: String): Boolean = resolveSafe(relativePath).exists()
    fun delete(relativePath: String): Boolean = resolveSafe(relativePath).let { if (it.exists()) it.delete() else false }
    fun list(relativeDir: String = "."): List<String> {
        val dir = if (relativeDir == ".") canonicalRoot else resolveSafe(relativeDir)
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles().orEmpty().map { it.name }.sorted()
    }
}

object KodraStdNet {
    fun isAllowedHttpUrl(rawUrl: String): Boolean = runCatching {
        val uri = URI(rawUrl.trim())
        val scheme = uri.scheme?.lowercase()
        (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }.getOrDefault(false)

    fun httpGet(
        rawUrl: String,
        timeoutMs: Int = 5_000,
        maxBytes: Int = 4 * 1024 * 1024
    ): Pair<Int, String> {
        require(isAllowedHttpUrl(rawUrl)) { "Only http/https URLs with valid hosts are permitted." }
        val conn = URI(rawUrl.trim()).toURL().openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = false
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = stream?.let { readBounded(it, maxBytes).toString(StandardCharsets.UTF_8) }.orEmpty()
            return code to body
        } finally {
            conn.disconnect()
        }
    }

    private fun readBounded(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) throw SecurityException("HTTP response exceeded max limit ($maxBytes bytes).")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}

object KodraStdAsync {
    fun <T> withTimeout(timeoutMs: Long, block: () -> T): T {
        val exec = Executors.newSingleThreadExecutor()
        return try {
            val future = exec.submit(Callable(block))
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } finally {
            exec.shutdownNow()
        }
    }
}
