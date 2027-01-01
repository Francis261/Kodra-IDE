package com.kodra.ide.project

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

data class ProjectFileEntry(
    val relativePath: String,
    val name: String,
    val isDirectory: Boolean,
    val depth: Int,
    val sizeBytes: Long,
    val lastModified: Long
)

/**
 * Manages real on-device project files under app-specific storage (filesDir/kodra_projects).
 * Enforces strict path traversal guards so all operations stay inside the project sandbox.
 */
class ProjectFileManager(private val context: Context) {

    private val projectsRoot: File by lazy {
        File(context.filesDir, "kodra_projects").apply { mkdirs() }
    }

    val exportsRoot: File by lazy {
        File(context.filesDir, "kodra_exports").apply { mkdirs() }
    }

    fun projectDir(projectId: String): File {
        val safeId = projectId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(projectsRoot, safeId).apply { mkdirs() }
    }

    private fun resolveSafe(root: File, relativePath: String): File {
        val clean = relativePath.trimStart('/').replace('\\', '/')
        val candidate = File(root, clean).canonicalFile
        val rootCanonical = root.canonicalFile
        require(candidate.path == rootCanonical.path || candidate.path.startsWith(rootCanonical.path + File.separator)) {
            "Access denied outside project directory: $relativePath"
        }
        return candidate
    }

    suspend fun writeProjectFiles(projectId: String, files: Map<String, String>): String =
        withContext(Dispatchers.IO) {
            val dir = projectDir(projectId)
            // Ensure standard Kodra project directories exist
            com.kodra.ide.core.KodraFileFormats.STANDARD_DIRECTORIES.forEach { sub ->
                File(dir, sub).mkdirs()
            }
            files.forEach { (relPath, content) ->
                val target = resolveSafe(dir, relPath)
                target.parentFile?.mkdirs()
                target.writeText(content, Charsets.UTF_8)
            }
            dir.absolutePath
        }

    suspend fun listTree(projectId: String, filterQuery: String = ""): List<ProjectFileEntry> =
        withContext(Dispatchers.IO) {
            val root = projectDir(projectId)
            val entries = mutableListOf<ProjectFileEntry>()
            val q = filterQuery.trim().lowercase()

            fun walk(dir: File, depth: Int) {
                val children = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: return
                children.forEach { file ->
                    val rel = file.relativeTo(root).path.replace('\\', '/')
                    val matches = q.isEmpty() || rel.lowercase().contains(q)
                    if (file.isDirectory) {
                        if (q.isEmpty()) {
                            entries.add(ProjectFileEntry(rel, file.name, true, depth, 0L, file.lastModified()))
                        }
                        walk(file, if (q.isEmpty()) depth + 1 else 0)
                    } else if (matches) {
                        entries.add(ProjectFileEntry(rel, file.name, false, if (q.isEmpty()) depth else 0, file.length(), file.lastModified()))
                    }
                }
            }
            walk(root, 0)
            entries
        }

    suspend fun readAllSourceFiles(projectId: String): Map<String, String> = withContext(Dispatchers.IO) {
        val root = projectDir(projectId)
        val map = linkedMapOf<String, String>()
        root.walkTopDown()
            .filter { it.isFile && it.length() < 512_000L }
            .sortedBy { it.relativeTo(root).path }
            .forEach { file ->
                val rel = file.relativeTo(root).path.replace('\\', '/')
                map[rel] = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
            }
        map
    }

    suspend fun readFile(projectId: String, relativePath: String): String = withContext(Dispatchers.IO) {
        val f = resolveSafe(projectDir(projectId), relativePath)
        if (f.exists() && f.isFile) f.readText(Charsets.UTF_8) else ""
    }

    suspend fun writeFile(projectId: String, relativePath: String, content: String) = withContext(Dispatchers.IO) {
        val f = resolveSafe(projectDir(projectId), relativePath)
        f.parentFile?.mkdirs()
        f.writeText(content, Charsets.UTF_8)
    }

    suspend fun createFile(projectId: String, relativePath: String, initialContent: String = ""): Boolean =
        withContext(Dispatchers.IO) {
            val f = resolveSafe(projectDir(projectId), relativePath)
            if (f.exists()) return@withContext false
            f.parentFile?.mkdirs()
            f.writeText(initialContent, Charsets.UTF_8)
            true
        }

    suspend fun createFolder(projectId: String, relativePath: String): Boolean = withContext(Dispatchers.IO) {
        val f = resolveSafe(projectDir(projectId), relativePath)
        if (f.exists()) false else f.mkdirs()
    }

    suspend fun deleteEntry(projectId: String, relativePath: String): Boolean = withContext(Dispatchers.IO) {
        val f = resolveSafe(projectDir(projectId), relativePath)
        if (!f.exists()) false else f.deleteRecursively()
    }

    suspend fun renameEntry(projectId: String, relativePath: String, newName: String): String? =
        withContext(Dispatchers.IO) {
            val root = projectDir(projectId)
            val src = resolveSafe(root, relativePath)
            if (!src.exists() || newName.isBlank() || newName.contains('/') || newName.contains('\\')) return@withContext null
            val dest = File(src.parentFile, newName.trim())
            if (dest.exists()) return@withContext null
            if (src.renameTo(dest)) dest.relativeTo(root).path.replace('\\', '/') else null
        }

    suspend fun copyEntry(projectId: String, srcRelative: String, destDirRelative: String): String? =
        withContext(Dispatchers.IO) {
            val root = projectDir(projectId)
            val src = resolveSafe(root, srcRelative)
            val destDir = if (destDirRelative.isBlank()) root else resolveSafe(root, destDirRelative)
            if (!src.exists() || !destDir.isDirectory) return@withContext null
            var target = File(destDir, src.name)
            var counter = 1
            while (target.exists()) {
                val base = src.nameWithoutExtension
                val ext = if (src.extension.isNotEmpty()) ".${src.extension}" else ""
                target = File(destDir, "${base}_copy$counter$ext")
                counter++
            }
            if (src.isDirectory) src.copyRecursively(target, overwrite = false) else src.copyTo(target, overwrite = false)
            target.relativeTo(root).path.replace('\\', '/')
        }

    suspend fun moveEntry(projectId: String, srcRelative: String, destDirRelative: String): String? =
        withContext(Dispatchers.IO) {
            val root = projectDir(projectId)
            val src = resolveSafe(root, srcRelative)
            val destDir = if (destDirRelative.isBlank()) root else resolveSafe(root, destDirRelative)
            if (!src.exists() || !destDir.isDirectory) return@withContext null
            val target = File(destDir, src.name)
            if (target.exists()) return@withContext null
            if (src.renameTo(target)) target.relativeTo(root).path.replace('\\', '/') else null
        }

    suspend fun deleteProjectFiles(projectId: String) = withContext(Dispatchers.IO) {
        projectDir(projectId).deleteRecursively()
    }

    /**
     * Imports either a single .kodra/.json file or a .zip project archive via SAF URI.
     */
    suspend fun importFromUri(projectId: String, uri: Uri): Pair<Int, String> = withContext(Dispatchers.IO) {
        val root = projectDir(projectId)
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: ""
        val nameGuess = uri.lastPathSegment ?: "imported.kod"
        var count = 0

        if (nameGuess.endsWith(com.kodra.ide.core.KodraFileFormats.PACKAGE_ARCHIVE_EXT, ignoreCase = true)) {
            val baseName = nameGuess.substringAfterLast('/').ifBlank { "package.kpkg" }
            val dest = resolveSafe(root, "packages/$baseName")
            dest.parentFile?.mkdirs()
            resolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(dest).use { out -> inp.copyTo(out) }
            } ?: return@withContext 0 to "Could not read selected package archive."
            return@withContext 1 to "Imported package archive ${dest.relativeTo(root).path}."
        } else if (mime.contains("zip") || nameGuess.endsWith(".zip", ignoreCase = true)) {
            resolver.openInputStream(uri)?.use { stream ->
                ZipInputStream(stream).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && count < 120) {
                            val safeName = entry.name.replace('\\', '/').trimStart('/')
                            if (!safeName.contains("..")) {
                                val dest = resolveSafe(root, safeName)
                                dest.parentFile?.mkdirs()
                                FileOutputStream(dest).use { out -> zis.copyTo(out) }
                                count++
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            return@withContext count to "Imported $count file(s) from ZIP archive."
        } else {
            val content = resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return@withContext 0 to "Could not read selected file."
            val cleanName = nameGuess.substringAfterLast('/')
            val lower = cleanName.lowercase()
            val targetRel = when {
                lower == com.kodra.ide.core.KodraFileFormats.MANIFEST_FILE -> com.kodra.ide.core.KodraFileFormats.MANIFEST_FILE
                lower == com.kodra.ide.core.KodraFileFormats.LOCKFILE_NAME || lower.endsWith(com.kodra.ide.core.KodraFileFormats.LOCKFILE_EXT) -> cleanName
                lower.endsWith(com.kodra.ide.core.KodraFileFormats.MODULE_MANIFEST_EXT) -> "modules/${cleanName.removeSuffix(com.kodra.ide.core.KodraFileFormats.MODULE_MANIFEST_EXT)}/$cleanName"
                lower.endsWith(com.kodra.ide.core.KodraFileFormats.SOURCE_EXT) -> "src/main/$cleanName"
                lower.endsWith(com.kodra.ide.core.KodraFileFormats.WORKSPACE_EXT) || lower.endsWith(".json") -> "screens/$cleanName"
                else -> "src/main/imported.kod"
            }
            val dest = resolveSafe(root, targetRel)
            dest.parentFile?.mkdirs()
            dest.writeText(content, Charsets.UTF_8)
            return@withContext 1 to "Imported ${dest.relativeTo(root).path}."
        }
    }

    suspend fun exportFileToUri(srcFile: File, targetUri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                srcFile.inputStream().use { inp -> inp.copyTo(out) }
            } != null
        }.getOrDefault(false)
    }

    fun formatTreeText(entries: List<ProjectFileEntry>): String = buildString {
        if (entries.isEmpty()) {
            append("(empty directory)")
            return@buildString
        }
        entries.forEach { e ->
            val indent = "  ".repeat(e.depth)
            val suffix = if (e.isDirectory) "/" else " (${e.sizeBytes} B)"
            appendLine("$indent${if (e.isDirectory) "▸ " else "  "}${e.name}$suffix")
        }
    }
}
