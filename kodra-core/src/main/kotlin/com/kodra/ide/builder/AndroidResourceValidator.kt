package com.kodra.ide.builder

import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan

/**
 * Pure-Kotlin preflight validator for generated and user-supplied Android `res/` files.
 * Catches invalid resource file names, malformed XML tags/entities, and bad hex colors
 * before invoking `aapt2` or exporting Gradle projects.
 */
object AndroidResourceValidator {

    private val RES_FILE_NAME_REGEX = Regex("^[a-z0-9_]+(\\.[a-z0-9_]+)?$")
    private val HEX_COLOR_REGEX = Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
    private val UNESCAPED_AMP_REGEX = Regex("&(?!(amp|lt|gt|quot|apos|#\\d+|#x[0-9a-fA-F]+);)")
    private val COLOR_ENTRY_REGEX = Regex("""<color\s+name="([^"]+)">([^<]*)</color>""")
    private val ENTRY_NAME_REGEX = Regex("""name="([^"]+)"""")

    fun validate(resources: Map<String, String>, diagnostics: DiagnosticBag): Boolean {
        val before = diagnostics.errors.size
        resources.forEach { (rawPath, content) ->
            val path = rawPath.replace('\\', '/').trimStart('/')
            val span = SourceSpan.unknown(path)
            if (!path.startsWith("res/")) return@forEach

            val segments = path.split('/')
            val fileName = segments.lastOrNull().orEmpty()
            if (segments.size < 3 || !RES_FILE_NAME_REGEX.matches(fileName)) {
                diagnostics.error(
                    code = "KDR1501",
                    stage = CompilerStage.BUILD,
                    message = "Invalid Android resource path or filename '$path'.",
                    span = span,
                    hint = "Use 'res/<type>/<lowercase_snake_case>.xml' (a-z, 0-9, underscores)."
                )
            }

            if (fileName.endsWith(".xml", ignoreCase = true)) {
                if (UNESCAPED_AMP_REGEX.containsMatchIn(content)) {
                    diagnostics.error(
                        code = "KDR1502",
                        stage = CompilerStage.BUILD,
                        message = "Unescaped '&' character found in Android XML resource '$path'.",
                        span = span,
                        hint = "Replace raw '&' with '&amp;'."
                    )
                }
                val openAngles = content.count { it == '<' }
                val closeAngles = content.count { it == '>' }
                if (openAngles == 0 || openAngles != closeAngles) {
                    diagnostics.error(
                        code = "KDR1503",
                        stage = CompilerStage.BUILD,
                        message = "Malformed XML angle brackets in Android resource '$path'.",
                        span = span
                    )
                }
                if (segments.getOrNull(1)?.startsWith("values") == true) {
                    COLOR_ENTRY_REGEX.findAll(content).forEach { m ->
                        val cName = m.groupValues[1]
                        val cVal = m.groupValues[2].trim()
                        if (!cVal.startsWith("@") && !HEX_COLOR_REGEX.matches(cVal)) {
                            diagnostics.error(
                                code = "KDR1504",
                                stage = CompilerStage.BUILD,
                                message = "Invalid hex color '$cVal' for resource '@color/$cName' in '$path'.",
                                span = span,
                                hint = "Use '#RRGGBB', '#AARRGGBB', or a '@color/...' reference."
                            )
                        }
                    }
                    val seenNames = mutableSetOf<String>()
                    ENTRY_NAME_REGEX.findAll(content).forEach { m ->
                        val name = m.groupValues[1]
                        if (!name.matches(Regex("^(?:[a-z][a-z0-9_]*:)?[a-zA-Z_][a-zA-Z0-9_.]*$"))) {
                            diagnostics.error(
                                code = "KDR1505",
                                stage = CompilerStage.BUILD,
                                message = "Invalid Android resource entry name '$name' in '$path'.",
                                span = span
                            )
                        }
                        if (segments.getOrNull(1) == "values" && !seenNames.add(name) && fileName.startsWith("strings")) {
                            diagnostics.warning(
                                code = "KDR1506",
                                stage = CompilerStage.BUILD,
                                message = "Duplicate resource name '$name' in '$path'.",
                                span = span
                            )
                        }
                    }
                }
            }
        }
        return diagnostics.errors.size == before
    }
}
