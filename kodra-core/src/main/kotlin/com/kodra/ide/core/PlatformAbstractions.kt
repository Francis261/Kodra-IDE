package com.kodra.ide.core

import com.kodra.ide.compiler.CompilationSnapshot

/**
 * Pure-Kotlin platform abstraction contracts for Kodra IDE.
 *
 * Isolates workspace I/O, compiler execution, and build targets from Android APIs
 * so the same Kodra compiler frontend, IR optimizer, and code generators can be
 * hosted on JVM Desktop (Compose Multiplatform / CLI) without source changes.
 */
interface ProjectWorkspaceStore {
    fun listFiles(projectId: String): List<String>
    fun readFile(projectId: String, relativePath: String): String?
    fun writeFile(projectId: String, relativePath: String, content: String)
    fun deleteFile(projectId: String, relativePath: String): Boolean
}

interface CompilerBackend {
    val backendId: String
    val displayName: String
    fun compile(files: Map<String, String>, optimize: Boolean = true): CompilationSnapshot
}

data class BuildArtifactDescriptor(
    val targetId: String,
    val displayName: String,
    val outputExtension: String,
    val supportedHostPlatforms: Set<String>
)

interface BuildExecutionTarget {
    val descriptor: BuildArtifactDescriptor
    suspend fun build(
        projectId: String,
        files: Map<String, String>,
        optimize: Boolean = true,
        onLog: (String) -> Unit = {}
    ): Result<String>
}
