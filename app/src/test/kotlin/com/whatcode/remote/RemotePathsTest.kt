package com.whatcode.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemotePathsTest {

    @Test
    fun joinsAndSplitsPaths() {
        assertEquals("/a/b", RemotePaths.child("/a", "b"))
        assertEquals("/b", RemotePaths.child("/", "b"))
        assertEquals("/a", RemotePaths.parent("/a/b"))
        assertEquals("/", RemotePaths.parent("/a"))
        assertNull(RemotePaths.parent("/"))
        assertEquals("b", RemotePaths.name("/a/b/"))
        assertEquals("/", RemotePaths.name("/"))
    }

    @Test
    fun normalizesPaths() {
        assertEquals("/a/c", RemotePaths.normalize("/a/b/../c/./"))
        assertEquals("/", RemotePaths.normalize("/../.."))
        assertEquals("/home/me/x", RemotePaths.normalize("x", "/home/me"))
        assertEquals("/a/b", RemotePaths.normalize("//a///b"))
    }

    @Test
    fun checksNames() {
        assertNull(RemotePaths.nameProblem("notes.txt"))
        assertNotNull(RemotePaths.nameProblem(""))
        assertNotNull(RemotePaths.nameProblem(".."))
        assertNotNull(RemotePaths.nameProblem("a/b"))
        assertNotNull(RemotePaths.nameProblem("a\nb"))
    }

    @Test
    fun knowsWhenAPathIsInsideAFolder() {
        assertTrue(RemotePaths.isInside("/a/b", "/a"))
        assertTrue(RemotePaths.isInside("/a", "/a"))
        assertFalse(RemotePaths.isInside("/ab", "/a"))
        assertTrue(RemotePaths.isInside("/anything", "/"))
    }

    @Test
    fun makesCrumbs() {
        val c = RemotePaths.crumbs("/home/me")
        assertEquals(listOf("/", "home", "me"), c.map { it.label })
        assertEquals(listOf("/", "/home", "/home/me"), c.map { it.path })
    }

    @Test
    fun namesCopies() {
        assertEquals("a.txt", RemotePaths.copyName("a.txt", emptySet()))
        assertEquals("a (1).txt", RemotePaths.copyName("a.txt", setOf("a.txt")))
        assertEquals("a (2).txt", RemotePaths.copyName("a.txt", setOf("a.txt", "a (1).txt")))
        assertEquals(".env (1)", RemotePaths.copyName(".env", setOf(".env")))
    }
}
