package com.whatcode.plugins.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {

    @Test
    fun versionsAreOrderedAsSemanticVersioningOrdersThem() {
        val ordered = listOf("0.9.9", "1.0.0-alpha", "1.0.0-alpha.2", "1.0.0-alpha.10", "1.0.0-beta", "1.0.0", "v1.0.1", "1.2.0", "1.10.0", "2.0.0")
        assertEquals(ordered, ordered.reversed().sortedBy { SemVer.of(it)!! })
        assertEquals(SemVer.of("v1.2.3"), SemVer.of("1.2.3+build.5"))
    }

    @Test
    fun whatIsNotAVersionIsNeverNewer() {
        assertNull(SemVer.of("latest"))
        assertNull(SemVer.of("1.2"))
        assertNull(SemVer.of("1.2.3.4"))
        assertTrue(SemVer.newer("1.0.1", "1.0.0"))
        assertTrue(!SemVer.newer("nightly", "1.0.0") && !SemVer.newer("1.0.1", "nightly"))
        assertTrue(!SemVer.newer("1.0.0", "1.0.0"))
    }

    @Test
    fun releasesAndTagsAreListedOnceNewestFirstWithOtherTagsLast() {
        val releases = listOf(RepoVersion("v1.0.0", isRelease = true), RepoVersion("v1.1.0", isRelease = true))
        val all = RepoVersions.merge(releases, listOf("docs", "v1.1.0", "v2.0.0", "v1.0.0", "v0.1.0"))
        assertEquals(listOf("v2.0.0", "v1.1.0", "v1.0.0", "v0.1.0", "docs"), all.map { it.tag })
        assertEquals(listOf(false, true, true, false, false), all.map { it.isRelease })
    }

    @Test
    fun theNewestIsTheHighestFullReleaseAndNeverAPreRelease() {
        val all = RepoVersions.merge(
            listOf(
                RepoVersion("v1.0.0", isRelease = true),
                RepoVersion("v1.1.0", isRelease = true),
                RepoVersion("v2.0.0-rc.1", isRelease = true, prerelease = true),
            ),
            listOf("v3.0.0"),
        )
        assertEquals("v1.1.0", RepoVersions.latest(all)?.tag)
        assertNull(RepoVersions.latest(listOf(RepoVersion("v2.0.0-rc.1", isRelease = true, prerelease = true))))
    }

    @Test
    fun withoutReleasesTheNewestTagWithoutASuffixIsTaken() {
        val all = RepoVersions.merge(emptyList(), listOf("v1.0.0", "v1.2.0", "v1.3.0-beta", "old"))
        assertEquals("v1.2.0", RepoVersions.latest(all)?.tag)
        assertNull(RepoVersions.latest(RepoVersions.merge(emptyList(), listOf("old"))))
    }
}
