package com.dwicao.multitimer.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTest {
    @Test
    fun parsesPlainAndPrefixedTags() {
        assertEquals(Version.Semver(1, 2, 3), Version.parse("1.2.3"))
        assertEquals(Version.Semver(1, 2, 3), Version.parse("v1.2.3"))
        assertEquals(Version.Semver(0, 0, 1), Version.parse("V0.0.1"))
        assertEquals(Version.Semver(1, 2, 3), Version.parse("1.2.3-beta.1"))
        assertNotNull(Version.parse("10.20.30"))
    }

    @Test
    fun rejectsMalformedVersions() {
        assertNull(Version.parse(""))
        assertNull(Version.parse("1.2"))
        assertNull(Version.parse("1.2.3.4"))
        assertNull(Version.parse("a.b.c"))
        assertNull(Version.parse("1.-2.3"))
        assertNull(Version.parse("latest"))
    }

    @Test
    fun comparesSemverOrdering() {
        assertTrue(Version.parse("1.2.0")!! > Version.parse("1.1.0")!!)
        assertTrue(Version.parse("1.1.1")!! > Version.parse("1.1.0")!!)
        assertTrue(Version.parse("2.0.0")!! > Version.parse("1.9.9")!!)
        assertTrue(Version.parse("1.10.0")!! > Version.parse("1.9.0")!!)
        assertEquals(0, Version.parse("1.1.0")!!.compareTo(Version.parse("v1.1.0")!!))
    }

    @Test
    fun isNewerOnlyWhenStrictlyGreaterAndValid() {
        assertTrue(Version.isNewer("1.2.0", "1.1.0"))
        assertTrue(Version.isNewer("v1.2.0", "1.1.9"))
        assertFalse(Version.isNewer("1.1.0", "1.1.0"))
        assertFalse(Version.isNewer("1.0.9", "1.1.0"))
        assertFalse(Version.isNewer("not-a-version", "1.1.0"))
        assertFalse(Version.isNewer("1.2.0", "not-a-version"))
    }
}
