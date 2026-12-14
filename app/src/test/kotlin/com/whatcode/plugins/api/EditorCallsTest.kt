package com.whatcode.plugins.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The open files of a test: text in memory in place of an editor. */
class FakeSurface : EditorSurface {
    val open = mutableListOf<PluginFile>()
    val texts = HashMap<Long, String>()
    val selections = HashMap<Long, Pair<Int, Int>>()
    val versions = HashMap<Long, Long>()
    var active = 1L
    val edits = mutableListOf<List<TextSpan>>()

    fun add(id: Long, name: String, text: String, readOnly: Boolean = false) {
        open.add(PluginFile(id, name, "/p/$name", "Python", readOnly = readOnly))
        texts[id] = text
        selections[id] = 0 to 0
        versions[id] = 1
    }

    override fun files() = open.toList()
    override fun activeId() = active
    override fun text(id: Long) = texts[id]
    override fun selection(id: Long) = selections[id]
    override fun version(id: Long) = versions[id] ?: -1

    override fun edit(id: Long, spans: List<TextSpan>, anchor: Int, head: Int, plugin: String): Boolean {
        val out = StringBuilder(texts.getValue(id))
        for (s in spans.asReversed()) out.replace(s.start, s.end, s.text)
        texts[id] = out.toString()
        selections[id] = anchor to head
        versions[id] = versions.getValue(id) + 1
        edits.add(spans)
        return true
    }

    override fun select(id: Long, anchor: Int, head: Int): Boolean {
        selections[id] = anchor to head
        return true
    }
}

class EditorCallsTest {

    private val surface = FakeSurface().apply {
        add(1, "a.py", "one\ntwo\n")
        add(2, "b.py", "secret")
    }

    private fun run(method: String, args: Map<String, Any?> = emptyMap(), wide: Boolean = false) =
        EditorCalls.run(method, args, wide, surface, "p")

    private fun value(result: ApiResult) = (result as ApiResult.Ok).value as Map<*, *>

    private fun code(result: ApiResult) = (result as ApiResult.Err).code

    private fun edit(start: Long, end: Long, text: String) = mapOf("start" to start, "end" to end, "text" to text)

    @Test
    fun everyCallNamesThePermissionItNeeds() {
        assertEquals("editor.read", EditorCalls.permission("editor.getText"))
        assertEquals("editor.edit", EditorCalls.permission("editor.setSelection"))
        assertNull(EditorCalls.permission("editor.delete"))
    }

    @Test
    fun aNarrowScopeReachesOnlyTheFileBeingEdited() {
        assertEquals("one\ntwo\n", value(run("editor.getText"))["text"])
        assertEquals("one\ntwo\n", value(run("editor.getText", mapOf("file" to 1L)))["text"])
        val other = run("editor.getText", mapOf("file" to 2L)) as ApiResult.Err
        assertEquals(ApiError.PERMISSION_DENIED, other.code)
        assertEquals("editor.read", other.permission)
        // A file that is not open is refused the same way, so it says nothing about what else is open.
        assertEquals(ApiError.PERMISSION_DENIED, code(run("editor.getText", mapOf("file" to 99L))))
        assertEquals(ApiError.PERMISSION_DENIED, code(run("editor.getOpenFiles")))
        assertEquals(ApiError.PERMISSION_DENIED, code(run("editor.edit", mapOf("file" to 2L, "edits" to listOf(edit(0, 0, "x"))))))
        assertEquals("secret", surface.texts[2])
    }

    @Test
    fun theWideScopeReachesEveryOpenFile() {
        assertEquals("secret", value(run("editor.getText", mapOf("file" to 2L), wide = true))["text"])
        val files = (run("editor.getOpenFiles", wide = true) as ApiResult.Ok).value as List<*>
        assertEquals(listOf(true, false), files.map { (it as Map<*, *>)["active"] })
        assertEquals(ApiError.UNAVAILABLE, code(run("editor.getText", mapOf("file" to 99L), wide = true)))
    }

    @Test
    fun editsAreMadeTogetherAndTheCursorMovesWithThem() {
        surface.selections[1] = 4 to 4
        val result = value(run("editor.edit", mapOf("edits" to listOf(edit(4, 7, "2"), edit(0, 3, "first")))))
        assertEquals("first\n2\n", surface.texts[1])
        assertEquals(2L, result["version"])
        assertEquals(8, result["length"])
        assertEquals(6 to 6, surface.selections[1])
    }

    @Test
    fun editsThatTouchAreJoinedAndEditsThatOverlapAreRefused() {
        run("editor.edit", mapOf("edits" to listOf(edit(0, 1, "O"), edit(1, 2, "N"), edit(2, 2, "-"))))
        assertEquals("ON-e\ntwo\n", surface.texts[1])
        assertEquals(1, surface.edits.single().size)
        assertEquals(ApiError.INVALID_ARGUMENT, code(run("editor.edit", mapOf("edits" to listOf(edit(0, 3, ""), edit(2, 4, ""))))))
    }

    @Test
    fun wrongArgumentsChangeNothing() {
        for (edits in listOf<Any?>(null, emptyList<Any>(), listOf("x"), listOf(edit(3, 1, "")), listOf(edit(0, 100, "")), listOf(mapOf("start" to 0L)), listOf(mapOf("start" to 0.5, "text" to "x")))) {
            assertEquals("$edits", ApiError.INVALID_ARGUMENT, code(run("editor.edit", mapOf("edits" to edits))))
        }
        assertEquals("one\ntwo\n", surface.texts[1])
    }

    @Test
    fun anEditForOlderTextIsTurnedAway() {
        surface.versions[1] = 5
        assertEquals(ApiError.STALE, code(run("editor.edit", mapOf("version" to 4L, "edits" to listOf(edit(0, 0, "x"))))))
        run("editor.edit", mapOf("version" to 5L, "edits" to listOf(edit(0, 0, "x"))))
        assertEquals("xone\ntwo\n", surface.texts[1])
    }

    @Test
    fun aReadOnlyFileCanBeSelectedInButNotChanged() {
        surface.add(3, "c.py", "abc", readOnly = true)
        surface.active = 3
        assertEquals(ApiError.READ_ONLY, code(run("editor.edit", mapOf("edits" to listOf(edit(0, 0, "x"))))))
        assertEquals(ApiError.READ_ONLY, code(run("editor.replaceSelection", mapOf("text" to "x"))))
        run("editor.setSelection", mapOf("start" to 1L, "end" to 3L))
        assertEquals(1 to 3, surface.selections[3])
    }

    @Test
    fun theSelectionIsReadWithItsLineAndColumn() {
        surface.selections[1] = 6 to 4
        val s = value(run("editor.getSelection"))
        assertEquals(4, s["start"])
        assertEquals(6, s["end"])
        assertEquals("tw", s["text"])
        assertEquals(2, s["line"])
        assertEquals(1, s["column"])
    }

    @Test
    fun replacingTheSelectionPutsTheCursorAfterTheNewText() {
        surface.selections[1] = 3 to 0
        run("editor.replaceSelection", mapOf("text" to "uno"))
        assertEquals("uno\ntwo\n", surface.texts[1])
        assertEquals(3 to 3, surface.selections[1])
    }

    @Test
    fun textPutInAtTheCursorGoesBeforeIt() {
        val spans = listOf(TextSpan(2, 2, "ab"))
        assertEquals(1, EditorCalls.map(1, spans))
        assertEquals(4, EditorCalls.map(2, spans))
        assertEquals(2, EditorCalls.map(2, listOf(TextSpan(2, 5, "z"))))
        assertEquals(3, EditorCalls.map(4, listOf(TextSpan(2, 5, "z"))))
    }
}
