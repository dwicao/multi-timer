package com.dwicao.multitimer.updater

/** Minimal semantic-version handling for `vMAJOR.MINOR.PATCH` release tags. Pure Kotlin, JVM-testable. */
object Version {

    data class Semver(val major: Int, val minor: Int, val patch: Int) :
        Comparable<Semver> {
        override fun compareTo(other: Semver): Int =
            compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
    }

    /** Parse `1.2.3`, `v1.2.3`, or `1.2.3-anything` (suffix ignored). Null when malformed. */
    fun parse(raw: String): Semver? {
        val core = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
            .substringBefore("+")
        val parts = core.split(".")
        if (parts.size != 3) return null
        val nums = parts.map { it.toIntOrNull() ?: return null }
        if (nums.any { it < 0 }) return null
        return Semver(nums[0], nums[1], nums[2])
    }

    /** True when [remote] is a valid semver strictly greater than [current]. */
    fun isNewer(remote: String, current: String): Boolean {
        val r = parse(remote) ?: return false
        val c = parse(current) ?: return false
        return r > c
    }
}
