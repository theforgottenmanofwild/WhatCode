package com.whatcode.plugins.web

/** A version such as 1.2.0 or v2.0.0-beta.1, ordered as semantic versioning orders them. */
class SemVer private constructor(private val numbers: List<Long>, val pre: String) : Comparable<SemVer> {

    override fun compareTo(other: SemVer): Int {
        for (i in 0..2) numbers[i].compareTo(other.numbers[i]).let { if (it != 0) return it }
        // A version with a suffix comes before the same one without.
        if (pre.isEmpty() || other.pre.isEmpty()) return other.pre.length.coerceAtMost(1) - pre.length.coerceAtMost(1)
        val a = pre.split('.')
        val b = other.pre.split('.')
        for (i in 0 until minOf(a.size, b.size)) {
            val x = a[i].toLongOrNull()
            val y = b[i].toLongOrNull()
            val c = when {
                x != null && y != null -> x.compareTo(y)
                x != null -> -1
                y != null -> 1
                else -> a[i].compareTo(b[i])
            }
            if (c != 0) return c
        }
        return a.size.compareTo(b.size)
    }

    override fun equals(other: Any?): Boolean = other is SemVer && compareTo(other) == 0

    override fun hashCode(): Int = 31 * numbers.hashCode() + pre.hashCode()

    companion object {
        private val SHAPE = Regex("""v?(\d{1,9})\.(\d{1,9})\.(\d{1,9})(?:-([0-9A-Za-z.-]{1,30}))?(?:\+[0-9A-Za-z.-]{1,30})?""")

        fun of(text: String): SemVer? {
            val m = SHAPE.matchEntire(text) ?: return null
            return SemVer(m.groupValues.subList(1, 4).map { it.toLong() }, m.groupValues[4])
        }

        /** Whether [a] is a later version than [b]; false when either is not a version. */
        fun newer(a: String, b: String): Boolean {
            val x = of(a) ?: return false
            val y = of(b) ?: return false
            return x > y
        }
    }
}

/** A release or tag of a plugin's repository. [assetUrl] is the zip a release offers, when it has one. */
data class RepoVersion(
    val tag: String,
    val title: String = tag,
    val isRelease: Boolean = false,
    val prerelease: Boolean = false,
    val assetUrl: String? = null,
) {
    val version: SemVer? get() = SemVer.of(tag)
}

object RepoVersions {

    /** Releases and the tags that have no release, newest first; tags that are not versions come after those that are. */
    fun merge(releases: List<RepoVersion>, tags: List<String>): List<RepoVersion> {
        val released = releases.map { it.tag }.toSet()
        val all = releases + tags.filter { it !in released }.map { RepoVersion(it) }
        val (numbered, other) = all.distinctBy { it.tag }.partition { it.version != null }
        return numbered.sortedByDescending { it.version } + other
    }

    /**
     * The version an install or update takes unless another is chosen: the highest full release, or in a repository
     * with no releases at all, the highest tag that is a version without a suffix.
     */
    fun latest(all: List<RepoVersion>): RepoVersion? {
        val releases = all.filter { it.isRelease }
        val from = if (releases.isEmpty()) all.filter { it.version?.pre == "" } else releases.filter { !it.prerelease }
        return from.filter { it.version != null }.maxByOrNull { it.version!! } ?: from.firstOrNull()
    }
}
