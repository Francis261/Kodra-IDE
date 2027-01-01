package com.kodra.cli

import com.kodra.ide.core.KodraFileFormats
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Safe filesystem helpers for the standalone Kodra CLI.
 * Enforces project-root confinement and atomic file writes so interrupted builds never corrupt source files.
 */
object CliProjectIo {

    private val IGNORED_DIRS = setOf("build", "exports", ".git", ".gradle", ".kodra-cache", "node_modules")
    private val TEXT_EXTS = setOf("kod", "kodra", "kmod", "klock", "kbind", "json", "xml", "md", "txt", "yml", "yaml")

    fun readProjectFiles(root: File): Map<String, String> {
        if (!root.exists() || !root.isDirectory) return emptyMap()
        val files = linkedMapOf<String, String>()
        root.walkTopDown()
            .onEnter { dir -> dir == root || dir.name !in IGNORED_DIRS }
            .filter { it.isFile && (it.extension.lowercase() in TEXT_EXTS || it.name == "kodra.lock") }
            .sortedBy { it.path }
            .forEach { file ->
                val rel = file.relativeTo(root).path.replace('\\', '/')
                files[rel] = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
            }
        return files
    }

    fun writeAtomic(root: File, relativePath: String, content: String) {
        val target = resolveSafe(root, relativePath)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, ".${target.name}.tmp.${System.nanoTime()}")
        tmp.writeText(content, Charsets.UTF_8)
        Files.move(
            tmp.toPath(),
            target.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE
        )
    }

    fun resolveSafe(root: File, relativePath: String): File {
        val norm = relativePath.replace('\\', '/').trimStart('/')
        if (norm.split('/').any { it == ".." }) {
            throw SecurityException("Refusing unsafe path traversal: '$relativePath'")
        }
        val rootCanon = root.canonicalFile
        val resolved = File(rootCanon, norm).canonicalFile
        if (!resolved.path.startsWith(rootCanon.path + File.separator) && resolved != rootCanon) {
            throw SecurityException("Path escapes project root: '$relativePath'")
        }
        return resolved
    }

    fun scaffoldProject(targetDir: File, rawName: String) {
        targetDir.mkdirs()
        KodraFileFormats.STANDARD_DIRECTORIES.forEach { dir ->
            File(targetDir, dir).mkdirs()
        }
        val displayName = rawName.trim().ifBlank { "KodraApp" }
        val pkgSegment = displayName.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "kodraapp" }

        writeAtomic(
            targetDir,
            "kodra.json",
            """
            {
              "kodra": { "version": "1.4" },
              "name": "$pkgSegment",
              "version": "1.0.0",
              "platforms": ["android", "ios"],
              "app": {
                "name": "$displayName",
                "package": "com.example.$pkgSegment",
                "startScreen": "home"
              },
              "android": {
                "minSdk": 24,
                "targetSdk": 35
              },
              "ios": {
                "bundleId": "com.example.$pkgSegment",
                "deploymentTarget": "16.0"
              },
              "dependencies": {}
            }
            """.trimIndent() + "\n"
        )

        writeAtomic(
            targetDir,
            "src/main/home.kod",
            """
            state count: int = 0

            fn increment() {
                count += 1
                toast("Updated")
            }

            screen Home {
                Column {
                    Heading("$displayName")
                    Text("Cross-platform Kodra app")
                    Button("Increment") {
                        increment()
                    }
                }
            }
            """.trimIndent() + "\n"
        )
    }

    fun computeTreeDigest(files: Map<String, String>): String {
        val md = MessageDigest.getInstance("SHA-256")
        files.entries.sortedBy { it.key }.forEach { (k, v) ->
            md.update(k.toByteArray(Charsets.UTF_8))
            md.update(0.toByte())
            md.update(v.toByteArray(Charsets.UTF_8))
            md.update(0.toByte())
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
