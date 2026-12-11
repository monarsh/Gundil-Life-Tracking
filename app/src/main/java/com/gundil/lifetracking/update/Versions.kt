package com.gundil.lifetracking.update

/**
 * Semantic version (semver.org) compare, with pre-release parts:
 * 1.0.0-alpha.9 < 1.0.0-alpha.10 < 1.0.0-beta.1 < 1.0.0.
 */
data class SemVer(val major: Int, val minor: Int, val patch: Int, val pre: List<String>) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        compareValues(major, other.major).let { if (it != 0) return it }
        compareValues(minor, other.minor).let { if (it != 0) return it }
        compareValues(patch, other.patch).let { if (it != 0) return it }
        if (pre.isEmpty() || other.pre.isEmpty()) return compareValues(other.pre.isEmpty(), pre.isEmpty()).let { -it }
        for (i in 0 until minOf(pre.size, other.pre.size)) {
            val a = pre[i]; val b = other.pre[i]
            val an = a.toIntOrNull(); val bn = b.toIntOrNull()
            val c = when {
                an != null && bn != null -> an.compareTo(bn)
                an != null -> -1          // numeric parts sort before text parts
                bn != null -> 1
                else -> a.compareTo(b)
            }
            if (c != 0) return c
        }
        return pre.size.compareTo(other.pre.size)
    }

    val isPreRelease: Boolean get() = pre.isNotEmpty()

    override fun toString() = "$major.$minor.$patch" + if (pre.isEmpty()) "" else "-" + pre.joinToString(".")

    companion object {
        private val RX = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+.*)?$""")

        fun parse(text: String): SemVer? {
            val m = RX.matchEntire(text.trim()) ?: return null
            val (a, b, c, p) = m.destructured
            return SemVer(a.toInt(), b.toInt(), c.toInt(), if (p.isEmpty()) emptyList() else p.split('.'))
        }
    }
}
