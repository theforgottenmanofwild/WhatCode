package com.whatcode.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedFallbackTest {

    private val feed = """
        <feed>
          <entry>
            <link rel="alternate" type="text/html" href="https://github.com/o/r/releases/tag/nightly"/>
            <title>Nightly 0.0.6-nightly.120</title>
          </entry>
          <entry>
            <link rel="alternate" type="text/html" href="https://github.com/o/r/releases/tag/v0.0.5-rc1"/>
            <title>v0.0.5-rc1</title>
          </entry>
          <entry>
            <link rel="alternate" type="text/html" href="https://github.com/o/r/releases/tag/v0.0.5"/>
            <title>WhatCode 0.0.5</title>
          </entry>
          <entry>
            <link rel="alternate" type="text/html" href="https://github.com/o/r/releases/tag/v0.0.4"/>
            <title>WhatCode 0.0.4</title>
          </entry>
        </feed>
    """.trimIndent()

    @Test
    fun nightlyComesFromTheNightlyEntry() {
        val r = releaseFromFeed(feed, "o/r", Channel.NIGHTLY)!!
        assertEquals("0.0.6-nightly.120", r.versionName)
        assertEquals(120, r.build)
        assertEquals("https://github.com/o/r/releases/download/nightly/WhatCode-nightly.apk", r.apkUrl)
        assertEquals("https://github.com/o/r/releases/download/nightly/WhatCode-nightly.apk.sha256", r.sha256Url)
    }

    @Test
    fun stableSkipsNightlyAndPreReleaseTags() {
        val r = releaseFromFeed(feed, "o/r", Channel.STABLE)!!
        assertEquals("0.0.5", r.versionName)
        assertEquals(-1, r.build)
        assertEquals("https://github.com/o/r/releases/download/v0.0.5/WhatCode.apk", r.apkUrl)
    }

    @Test
    fun noMatchingEntryGivesNull() {
        assertNull(releaseFromFeed("<feed></feed>", "o/r", Channel.STABLE))
        assertNull(releaseFromFeed(feed.replace("nightly", "other"), "o/r", Channel.NIGHTLY))
    }

    @Test
    fun rateLimitMessageSaysWhenItResets() {
        assertTrue(RateLimitedException(0L).message!!.contains("Try again"))
        assertTrue(RateLimitedException(System.currentTimeMillis() + 60_000).message!!.contains("resets at"))
    }
}
