package com.whatcode.plugins.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/** What `editor.open`, `goToLine`, `save`, `decorate` and `undecorate` accept, without the engine. */
class NavigateDecorateTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var project: File
    private lateinit var closed: File
    private val done = ArrayList<String>()

    private val screen = object : NavigateSurface {
        override fun open(file: File, line: Int, column: Int): Boolean = done.add("open ${file.name} $line:$column")
        override fun goTo(line: Int, column: Int): Boolean = done.add("go $line:$column")
        override fun save(): String? {
            done.add("save")
            return null
        }
    }

    @Before
    fun setUp() {
        project = folder.newFolder("project")
        closed = folder.newFolder("kept")
        File(project, "a.txt").writeText("one\ntwo\n")
        File(folder.root, "secret").writeText("s")
        Files.createSymbolicLink(File(project, "out").toPath(), File(folder.root, "secret").toPath())
    }

    private fun run(method: String, args: Map<String, Any?>) = NavigateCalls.run(method, args, project.path, closed, screen)

    private fun code(r: ApiResult) = (r as? ApiResult.Err)?.code ?: "ok"

    @Test
    fun aFileOfTheProjectOpensAtThePlaceAsked() {
        assertEquals("ok", code(run("editor.open", mapOf("path" to "a.txt", "line" to 2L, "column" to 3L))))
        assertEquals("ok", code(run("editor.goToLine", mapOf("line" to 4L))))
        assertEquals("ok", code(run("editor.save", emptyMap())))
        assertEquals(listOf("open a.txt 2:3", "go 4:1", "save"), done)
    }

    @Test
    fun nothingOutsideTheProjectOpens() {
        assertEquals(ApiError.PERMISSION_DENIED, code(run("editor.open", mapOf("path" to "../secret"))))
        assertEquals(ApiError.PERMISSION_DENIED, code(run("editor.open", mapOf("path" to "out"))))
        assertEquals(ApiError.INVALID_ARGUMENT, code(run("editor.open", mapOf("path" to "a.txt", "line" to 0L))))
        assertTrue(done.isEmpty())
    }

    @Test
    fun aPlaceIsHeldInsideItsLine() {
        assertEquals(4, NavigateCalls.offsetOf("one\ntwo\n", 2, 1))
        assertEquals(7, NavigateCalls.offsetOf("one\ntwo\n", 2, 99))
        assertEquals(8, NavigateCalls.offsetOf("one\ntwo\n", 99, 1))
    }

    private val store = PluginDecorations()
    private val surface = FakeSurface().apply {
        add(1, "a.py", "hello\nworld")
        add(2, "b.py", "other\nmore")
    }

    private fun draw(args: Map<String, Any?>, wide: Boolean = false) =
        DecorateCalls.run("editor.decorate", args, wide, surface, "p", "P", store)

    @Test
    fun marksAreKeptForTheFileTheScopeReaches() {
        val marks = mapOf(
            "key" to "k",
            "highlights" to listOf(mapOf("start" to 0L, "end" to 5L)),
            "gutter" to listOf(mapOf("line" to 2L, "kind" to "error")),
            "notes" to listOf(mapOf("line" to 2L, "text" to "look\nhere")),
        )
        assertEquals("ok", code(draw(marks)))
        val set = store.of(1).single().set
        assertEquals(6, set.gutter.single().offset)
        assertEquals("look here", set.notes.single().text)
        assertEquals(ApiError.PERMISSION_DENIED, code(draw(marks + ("file" to 2L))))
        assertEquals(ApiError.PERMISSION_DENIED, code(draw(marks + ("file" to 9L))))
        assertEquals("ok", code(draw(marks + ("file" to 2L), wide = true)))
        assertEquals(ApiError.STALE, code(draw(marks + ("version" to 99L))))
        assertEquals(ApiError.INVALID_ARGUMENT, code(draw(marks + ("highlights" to listOf(mapOf("start" to 3L, "end" to 99L))))))
    }

    @Test
    fun marksMoveWithTheTextAndGoWithTheFile() {
        draw(mapOf("key" to "k", "highlights" to listOf(mapOf("start" to 2L, "end" to 5L))))
        store.edited(1, 0, 0, 3)
        assertEquals(5, store.of(1).single().set.highlights.single().start)
        store.edited(1, 0, 20, 0)
        assertTrue(store.of(1).isEmpty())
        draw(mapOf("key" to "k", "gutter" to listOf(mapOf("line" to 1L))))
        store.retain(setOf(2L))
        assertTrue(store.of(1).isEmpty())
    }

    @Test
    fun aPluginDrawsUnderALimitedNumberOfKeys() {
        val one = mapOf("gutter" to listOf(mapOf("line" to 1L)))
        repeat(PluginDecorations.MAX_KEYS) { assertEquals("ok", code(draw(one + ("key" to "k$it")))) }
        assertEquals(ApiError.QUOTA_EXCEEDED, code(draw(one + ("key" to "more"))))
        store.clearPlugin("p")
        assertTrue(!store.any)
        assertNull(store.of(1).firstOrNull())
        assertNotNull(store)
    }
}
