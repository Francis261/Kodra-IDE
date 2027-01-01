package com.kodra.ide.builder

import com.kodra.ide.compiler.ir.IrApp
import java.security.MessageDigest

/**
 * Deterministic inputs that uniquely identify an Android APK/bundle build artifact.
 */
data class AndroidBuildCacheKey(
    val packageName: String,
    val buildMode: String, // DEBUG | RELEASE
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int,
    val targetSdk: Int,
    val irJson: String,
    val resources: Map<String, String>
)

data class AndroidBuildCacheState(
    val fingerprint: String,
    val outputPath: String,
    val outputSha256: String,
    val outputSizeBytes: Long,
    val builtAtMs: Long
)

/**
 * Pure-Kotlin SHA-256 build cache validator shared by the on-device APK builder
 * and desktop/CI tests.
 */
object AndroidBuildCache {

    const val CACHE_VERSION = "1"
    const val INDEX_FILE_NAME = "build_cache.index"

    fun computeFingerprint(ir: IrApp, buildMode: String, targetSdk: Int, irJson: String, resources: Map<String, String>): String =
        computeFingerprint(
            AndroidBuildCacheKey(
                packageName = ir.packageName,
                buildMode = buildMode.uppercase(),
                versionCode = ir.versionCode,
                versionName = ir.versionName,
                minSdk = ir.minSdk,
                targetSdk = targetSdk,
                irJson = irJson,
                resources = resources
            )
        )

    fun computeFingerprint(key: AndroidBuildCacheKey): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun feed(label: String, value: String) {
            digest.update(label.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
            digest.update(value.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
        }
        feed("CACHE_VERSION", CACHE_VERSION)
        feed("PACKAGE", key.packageName)
        feed("MODE", key.buildMode.uppercase())
        feed("VERSION_CODE", key.versionCode.toString())
        feed("VERSION_NAME", key.versionName)
        feed("MIN_SDK", key.minSdk.toString())
        feed("TARGET_SDK", key.targetSdk.toString())
        feed("IR_JSON", key.irJson)
        key.resources.keys.sorted().forEach { path ->
            feed("RES:$path", key.resources.getValue(path))
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Returns true only if the stored fingerprint matches [currentFingerprint] and the
     * output artifact still exists on disk with the expected SHA-256 digest.
     */
    fun canReuse(
        currentFingerprint: String,
        cached: AndroidBuildCacheState?,
        actualOutputSha256: String?
    ): Boolean {
        if (cached == null || actualOutputSha256.isNullOrBlank()) return false
        return cached.fingerprint == currentFingerprint &&
            cached.outputSha256.equals(actualOutputSha256, ignoreCase = true)
    }

    fun serialize(state: AndroidBuildCacheState): String = buildString {
        appendLine("version=$CACHE_VERSION")
        appendLine("fingerprint=${state.fingerprint}")
        appendLine("outputPath=${state.outputPath}")
        appendLine("outputSha256=${state.outputSha256}")
        appendLine("outputSizeBytes=${state.outputSizeBytes}")
        appendLine("builtAtMs=${state.builtAtMs}")
    }

    fun deserialize(text: String): AndroidBuildCacheState? {
        val kv = linkedMapOf<String, String>()
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
            .forEach { line ->
                val k = line.substringBefore('=').trim()
                val v = line.substringAfter('=').trim()
                kv[k] = v
            }
        if (kv["version"] != CACHE_VERSION) return null
        val fp = kv["fingerprint"]?.takeIf { it.isNotBlank() } ?: return null
        val path = kv["outputPath"]?.takeIf { it.isNotBlank() } ?: return null
        val sha = kv["outputSha256"]?.takeIf { it.isNotBlank() } ?: return null
        val size = kv["outputSizeBytes"]?.toLongOrNull() ?: 0L
        val builtAt = kv["builtAtMs"]?.toLongOrNull() ?: 0L
        return AndroidBuildCacheState(
            fingerprint = fp,
            outputPath = path,
            outputSha256 = sha,
            outputSizeBytes = size,
            builtAtMs = builtAt
        )
    }
}
