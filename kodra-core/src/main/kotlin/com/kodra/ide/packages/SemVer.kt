package com.kodra.ide.packages

/**
 * Semantic Versioning 2.0.0 parser, comparator, and range matcher.
 * Pure Kotlin — zero Android or third-party dependencies.
 */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: List<String> = emptyList(),
    val buildMetadata: String? = null
) : Comparable<SemVer> {

    val isPreRelease: Boolean get() = preRelease.isNotEmpty()

    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        // Stable version has higher precedence than any pre-release version.
        if (preRelease.isEmpty() && other.preRelease.isEmpty()) return 0
        if (preRelease.isEmpty()) return 1
        if (other.preRelease.isEmpty()) return -1

        val len = minOf(preRelease.size, other.preRelease.size)
        for (i in 0 until len) {
            val a = preRelease[i]
            val b = other.preRelease[i]
            if (a == b) continue
            val aNum = a.toLongOrNull()
            val bNum = b.toLongOrNull()
            return when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1 // Numeric identifiers always have lower precedence than non-numeric.
                bNum != null -> 1
                else -> a.compareTo(b)
            }
        }
        return preRelease.size.compareTo(other.preRelease.size)
    }

    override fun toString(): String = buildString {
        append("$major.$minor.$patch")
        if (preRelease.isNotEmpty()) append('-').append(preRelease.joinToString("."))
        if (!buildMetadata.isNullOrEmpty()) append('+').append(buildMetadata)
    }

    companion object {
        private val SEMVER_REGEX = Regex(
            """^v?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?(?:\+([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?$"""
        )

        fun parse(raw: String): SemVer? {
            val m = SEMVER_REGEX.matchEntire(raw.trim()) ?: return null
            val major = m.groupValues[1].toIntOrNull() ?: return null
            val minor = m.groupValues[2].toIntOrNull() ?: return null
            val patch = m.groupValues[3].toIntOrNull() ?: return null
            val pre = m.groupValues[4].takeIf { it.isNotEmpty() }?.split('.') ?: emptyList()
            val build = m.groupValues[5].takeIf { it.isNotEmpty() }
            return SemVer(major, minor, patch, pre, build)
        }
    }
}

/**
 * SemVer constraint supporting exact (`1.2.3`), caret (`^1.2.3`), tilde (`~1.2.3`),
 * comparators (`>=`, `<=`, `>`, `<`, `=`), wildcards (`*`, `1.x`, `1.2.x`),
 * whitespace-separated AND clauses, and `||`-separated OR alternatives.
 */
class SemVerRange private constructor(
    val raw: String,
    private val alternatives: List<List<ComparatorClause>>
) {
    private enum class Op { EQ, NE, GT, GTE, LT, LTE }
    private data class ComparatorClause(val op: Op, val target: SemVer)

    fun matches(version: SemVer): Boolean {
        val includePreRelease = alternatives.any { clauses ->
            clauses.any { it.target.isPreRelease && it.target.major == version.major && it.target.minor == version.minor && it.target.patch == version.patch }
        }
        return alternatives.any { clauses ->
            if (clauses.isEmpty()) {
                // Wildcard "*" matches stable versions unless explicit pre-release is requested.
                return@any !version.isPreRelease
            }
            if (version.isPreRelease && !includePreRelease) return@any false
            clauses.all { clause ->
                val cmp = version.compareTo(clause.target)
                when (clause.op) {
                    Op.EQ -> cmp == 0
                    Op.NE -> cmp != 0
                    Op.GT -> cmp > 0
                    Op.GTE -> cmp >= 0
                    Op.LT -> cmp < 0
                    Op.LTE -> cmp <= 0
                }
            }
        }
    }

    override fun toString(): String = raw

    companion object {
        fun parse(raw: String): SemVerRange? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val orParts = trimmed.split("||").map { it.trim() }
            if (orParts.any { it.isEmpty() }) return null

            val alternatives = mutableListOf<List<ComparatorClause>>()
            for (part in orParts) {
                val parsed = parseAndClauses(part) ?: return null
                alternatives.add(parsed)
            }
            return SemVerRange(trimmed, alternatives)
        }

        private fun parseAndClauses(expr: String): List<ComparatorClause>? {
            if (expr == "*" || expr.equals("any", ignoreCase = true) || expr.equals("x", ignoreCase = true)) {
                return emptyList()
            }
            val tokens = expr.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val out = mutableListOf<ComparatorClause>()
            for (tok in tokens) {
                when {
                    tok == "*" || tok.equals("x", ignoreCase = true) -> Unit
                    tok.startsWith("^") -> {
                        val v = SemVer.parse(tok.substring(1)) ?: return null
                        out.add(ComparatorClause(Op.GTE, v))
                        val upper = when {
                            v.major > 0 -> SemVer(v.major + 1, 0, 0)
                            v.minor > 0 -> SemVer(0, v.minor + 1, 0)
                            else -> SemVer(0, 0, v.patch + 1)
                        }
                        out.add(ComparatorClause(Op.LT, upper))
                    }
                    tok.startsWith("~") -> {
                        val v = SemVer.parse(tok.substring(1)) ?: return null
                        out.add(ComparatorClause(Op.GTE, v))
                        out.add(ComparatorClause(Op.LT, SemVer(v.major, v.minor + 1, 0)))
                    }
                    tok.matches(Regex("""^\d+\.[xX*](?:\.[xX*])?$""")) -> {
                        val maj = tok.substringBefore('.').toIntOrNull() ?: return null
                        out.add(ComparatorClause(Op.GTE, SemVer(maj, 0, 0)))
                        out.add(ComparatorClause(Op.LT, SemVer(maj + 1, 0, 0)))
                    }
                    tok.matches(Regex("""^\d+\.\d+\.[xX*]$""")) -> {
                        val parts = tok.split('.')
                        val maj = parts[0].toIntOrNull() ?: return null
                        val min = parts[1].toIntOrNull() ?: return null
                        out.add(ComparatorClause(Op.GTE, SemVer(maj, min, 0)))
                        out.add(ComparatorClause(Op.LT, SemVer(maj, min + 1, 0)))
                    }
                    tok.startsWith(">=") -> {
                        val v = SemVer.parse(tok.substring(2)) ?: return null
                        out.add(ComparatorClause(Op.GTE, v))
                    }
                    tok.startsWith("<=") -> {
                        val v = SemVer.parse(tok.substring(2)) ?: return null
                        out.add(ComparatorClause(Op.LTE, v))
                    }
                    tok.startsWith("!=") -> {
                        val v = SemVer.parse(tok.substring(2)) ?: return null
                        out.add(ComparatorClause(Op.NE, v))
                    }
                    tok.startsWith(">") -> {
                        val v = SemVer.parse(tok.substring(1)) ?: return null
                        out.add(ComparatorClause(Op.GT, v))
                    }
                    tok.startsWith("<") -> {
                        val v = SemVer.parse(tok.substring(1)) ?: return null
                        out.add(ComparatorClause(Op.LT, v))
                    }
                    tok.startsWith("=") -> {
                        val v = SemVer.parse(tok.substring(1)) ?: return null
                        out.add(ComparatorClause(Op.EQ, v))
                    }
                    else -> {
                        val v = SemVer.parse(tok) ?: return null
                        out.add(ComparatorClause(Op.EQ, v))
                    }
                }
            }
            return out
        }
    }
}
