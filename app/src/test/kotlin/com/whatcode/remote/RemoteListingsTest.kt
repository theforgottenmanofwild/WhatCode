package com.whatcode.remote

import com.whatcode.lsp.LspRoots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteListingsTest {
    private var clock = 0L
    private val reads = mutableListOf<String>()
    private val tree = mapOf(
        "/srv/app/src" to setOf("a.py"),
        "/srv/app" to setOf("src", "pyproject.toml"),
        "/srv" to setOf("app"),
        "/" to setOf("srv"),
    )
    private val listings = RemoteListings({ dir ->
        reads.add(dir)
        if (dir == "/srv/broken") throw java.io.IOException("no") else tree[dir]
    }, { clock })

    @Test fun readsEveryFolderUpToTheOpenFolder() {
        assertEquals(3, listings.load("/srv/app/src/a.py", "/srv"))
        assertEquals(listOf("/srv/app/src", "/srv/app", "/srv"), reads)
        assertEquals(setOf("src", "pyproject.toml"), listings.names("/srv/app"))
        assertNull(listings.names("/"))
    }

    @Test fun withoutAnOpenFolderItGoesToTheTop() {
        listings.load("/srv/app/a.py", null)
        assertEquals(listOf("/srv/app", "/srv", "/"), reads)
    }

    @Test fun whatWasReadIsNotReadAgainForAMinute() {
        listings.load("/srv/app/src/a.py", "/srv")
        reads.clear()
        assertEquals(0, listings.load("/srv/app/src/b.py", "/srv"))
        clock = 59_000
        assertEquals(0, listings.load("/srv/app/src/b.py", "/srv"))
        clock = 61_000
        assertEquals(3, listings.load("/srv/app/src/b.py", "/srv"))
    }

    @Test fun aFolderThatCannotBeReadCountsAsEmpty() {
        assertEquals(1, listings.load("/srv/broken/a.py", "/srv/broken"))
        assertEquals(emptySet<String>(), listings.names("/srv/broken"))
    }

    @Test fun clearForgetsEverything() {
        listings.load("/srv/app/a.py", "/srv/app")
        listings.clear()
        assertNull(listings.names("/srv/app"))
    }

    @Test fun theRootOfAFileIsFoundFromWhatWasRead() {
        listings.load("/srv/app/src/a.py", "/srv")
        val roots = LspRoots({ listings.names(it) }, "/srv")
        assertEquals("/srv/app", roots.rootFor("/srv/app/src/a.py", listOf("pyproject.toml")))
        assertNull(roots.rootFor("/srv/app/src/a.py", listOf("go.mod")))
    }
}
