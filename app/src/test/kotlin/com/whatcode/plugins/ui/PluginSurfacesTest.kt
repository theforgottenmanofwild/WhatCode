package com.whatcode.plugins.ui

import com.whatcode.lsp.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What plugins have put on screen: what is accepted, how much, and what goes when a plugin stops or loses a permission. */
class PluginSurfacesTest {

    private val todo = PluginRef("com.example.todo", "Todo")
    private val other = PluginRef("com.example.other", "Other")

    private fun obj(json: String): Any? = Json.parse(json)

    private fun panel(id: String, title: String = "Title") = """{"id":"$id","title":"$title","body":{"type":"column","children":["hi"]}}"""

    private class Sink : SurfaceSink {
        val opened = ArrayList<Pair<String, String>>()
        val posted = ArrayList<Any?>()
        var pageOpen = true
        override fun open(plugin: String, screen: String) {
            opened.add(plugin to screen)
        }

        override fun toPage(plugin: String, screen: String, data: Any?): Boolean {
            posted.add(data)
            return pageOpen
        }
    }

    // ------------------------------------------------------------------ panels

    @Test
    fun aPanelIsListedWithThePluginThatMadeIt() {
        val s = PluginSurfaces()
        assertNull(s.setPanel(todo, obj(panel("main", "Todos"))))
        val listed = s.panels().single()
        assertEquals("Todo", listed.plugin.name)
        assertEquals("Todos", listed.item.title)
        assertEquals("plugins", listed.item.icon)
        assertNotNull(s.panel(todo.id, "main"))
        assertNull(s.panel(other.id, "main"))
    }

    @Test
    fun aPanelThatIsMadeAgainIsReplaced() {
        val s = PluginSurfaces()
        s.setPanel(todo, obj(panel("main", "One")))
        s.setPanel(todo, obj(panel("main", "Two")))
        assertEquals(listOf("Two"), s.panels().map { it.item.title })
    }

    @Test
    fun aPanelThatCannotBeUsedChangesNothingAndSaysWhy() {
        val s = PluginSurfaces()
        val before = s.version
        assertTrue(s.setPanel(todo, "text")!!.contains("object"))
        assertTrue(s.setPanel(todo, obj("""{"id":"a b","title":"T","body":"x"}"""))!!.contains("\"id\""))
        assertTrue(s.setPanel(todo, obj("""{"id":"a","title":"","body":"x"}"""))!!.contains("title"))
        assertTrue(s.setPanel(todo, obj("""{"id":"a","title":"T","icon":"nonesuch","body":"x"}"""))!!.contains("icon"))
        assertTrue(s.setPanel(todo, obj("""{"id":"a","title":"T","body":{"type":"gizmo"}}"""))!!.startsWith("body.type"))
        assertTrue(s.panels().isEmpty())
        assertEquals(before, s.version)
    }

    @Test
    fun aPluginCanHaveOnlySoManyPanels() {
        val s = PluginSurfaces()
        for (i in 1..PluginSurfaces.MAX_PANELS) assertNull(s.setPanel(todo, obj(panel("p$i"))))
        assertTrue(s.setPanel(todo, obj(panel("extra")))!!.contains("up to ${PluginSurfaces.MAX_PANELS}"))
        // Replacing one that is there is not making a new one, and another plugin has its own allowance.
        assertNull(s.setPanel(todo, obj(panel("p1", "New"))))
        assertNull(s.setPanel(other, obj(panel("p1"))))
        assertTrue(s.removePanel(todo, "p2"))
        assertNull(s.setPanel(todo, obj(panel("extra"))))
    }

    // ------------------------------------------------------------------ screens

    @Test
    fun aScreenIsABodyOrAPageButNotBoth() {
        val s = PluginSurfaces()
        assertNull(s.setScreen(todo, obj("""{"id":"a","title":"A","body":"hello"}""")))
        assertNull(s.setScreen(todo, obj("""{"id":"b","title":"B","page":"ui/main.html"}""")))
        assertTrue(s.setScreen(todo, obj("""{"id":"c","title":"C","body":"x","page":"ui/main.html"}"""))!!.contains("not both"))
        assertTrue(s.setScreen(todo, obj("""{"id":"d","title":"D"}"""))!!.startsWith("body"))
        assertNotNull(s.screen(todo.id, "a")!!.document)
        assertNull(s.screen(todo.id, "a")!!.page)
        assertEquals("ui/main.html", s.screen(todo.id, "b")!!.page)
        assertNull(s.screen(todo.id, "b")!!.document)
        assertEquals("Todo", s.pluginName(todo.id))
    }

    @Test
    fun aPageMustBeAnHtmlFileInsideThePlugin() {
        val s = PluginSurfaces()
        for (page in listOf("../x.html", "/x.html", "a//b.html", "main.js", "a\\\\b.html", "")) {
            val e = s.setScreen(todo, obj("""{"id":"a","title":"A","page":"$page"}"""))
            assertTrue("$page should be refused", e != null && e.contains("page"))
        }
        assertNull(s.screen(todo.id, "a"))
        assertTrue(s.setScreen(todo, obj("""{"id":"a","title":"A","page":5}"""))!!.contains("page"))
    }

    @Test
    fun aPluginCanHaveOnlySoManyScreens() {
        val s = PluginSurfaces()
        for (i in 1..PluginSurfaces.MAX_SCREENS) assertNull(s.setScreen(todo, obj("""{"id":"s$i","title":"S","body":"x"}""")))
        assertTrue(s.setScreen(todo, obj("""{"id":"extra","title":"S","body":"x"}"""))!!.contains("up to"))
    }

    // ------------------------------------------------------------------ keys and status

    @Test
    fun aKeyHasALabelOfAFewLettersOrAnIcon() {
        val s = PluginSurfaces()
        assertNull(s.setKey(todo, obj("""{"id":"t","label":"TODO","description":"Find todos"}""")))
        assertNull(s.setKey(todo, obj("""{"id":"i","icon":"find","description":"Search","action":"search"}""")))
        assertTrue(s.setKey(todo, obj("""{"id":"n","description":"x"}"""))!!.contains("label"))
        assertTrue(s.setKey(todo, obj("""{"id":"l","label":"TOOLONG","description":"x"}"""))!!.contains("6"))
        assertTrue(s.setKey(todo, obj("""{"id":"d","label":"A"}"""))!!.contains("description"))
        assertTrue(s.setKey(todo, obj("""{"id":"x","icon":"nonesuch","description":"x"}"""))!!.contains("icon"))
        val keys = s.keys().map { it.item }
        assertEquals(listOf("t", "i"), keys.map { it.id })
        // The action is the id unless the plugin says another.
        assertEquals(listOf("t", "search"), keys.map { it.action })
    }

    @Test
    fun aPluginCanHaveOnlySoManyKeysAndStatusItems() {
        val s = PluginSurfaces()
        for (i in 1..PluginSurfaces.MAX_KEYS) assertNull(s.setKey(todo, obj("""{"id":"k$i","label":"K","description":"d"}""")))
        assertTrue(s.setKey(todo, obj("""{"id":"extra","label":"K","description":"d"}"""))!!.contains("up to"))
        for (i in 1..PluginSurfaces.MAX_STATUS) assertNull(s.setStatus(todo, obj("""{"id":"s$i","text":"t"}""")))
        assertTrue(s.setStatus(todo, obj("""{"id":"extra","text":"t"}"""))!!.contains("up to"))
    }

    @Test
    fun statusItemsAreShownByPriority() {
        val s = PluginSurfaces()
        s.setStatus(todo, obj("""{"id":"a","text":"low","priority":-5}"""))
        s.setStatus(other, obj("""{"id":"b","text":"mid"}"""))
        s.setStatus(todo, obj("""{"id":"c","text":"high","priority":50,"tone":"danger","tooltip":"Look","action":"fix"}"""))
        assertEquals(listOf("high", "mid", "low"), s.statusItems().map { it.item.text })
        val high = s.statusItems().first().item
        assertEquals(Tone.DANGER, high.tone)
        assertEquals("fix", high.action)
        assertEquals("Look", high.tooltip)
    }

    @Test
    fun aStatusItemIsKeptShortAndPlain() {
        val s = PluginSurfaces()
        assertTrue(s.setStatus(todo, obj("""{"id":"a","text":""}"""))!!.contains("text"))
        assertTrue(s.setStatus(todo, obj("""{"id":"a","text":"${"x".repeat(41)}"}"""))!!.contains("${PluginSurfaces.MAX_STATUS_TEXT}"))
        assertTrue(s.setStatus(todo, obj("""{"id":"a","text":"t","tone":"red"}"""))!!.contains("tone"))
        assertTrue(s.setStatus(todo, obj("""{"id":"a","text":"t","priority":1000}"""))!!.contains("priority"))
        assertTrue(s.setStatus(todo, obj("""{"id":"a","text":"t","priority":1.5}"""))!!.contains("priority"))
        assertTrue(s.setStatus(todo, obj("""{"id":"a","text":"t","action":"has space"}"""))!!.contains("action"))
        assertTrue(s.statusItems().isEmpty())
    }

    // ------------------------------------------------------------------ changes

    @Test
    fun everyChangeIsToldAndCounted() {
        var told = 0
        var heard = 0
        val s = PluginSurfaces { told++ }
        s.listen { heard++ }
        val v0 = s.version
        s.setPanel(todo, obj(panel("a")))
        s.setStatus(todo, obj("""{"id":"x","text":"t"}"""))
        assertEquals(2, told)
        assertEquals(2, heard)
        assertEquals(v0 + 2, s.version)
        // Taking away what is not there is no change.
        assertFalse(s.removePanel(todo, "nonesuch"))
        assertFalse(s.removeKey(other, "nonesuch"))
        assertEquals(2, told)
        assertTrue(s.removePanel(todo, "a"))
        assertEquals(3, told)
    }

    @Test
    fun whenAPluginStopsEverythingItShowedGoes() {
        val s = PluginSurfaces()
        s.setPanel(todo, obj(panel("a")))
        s.setScreen(todo, obj("""{"id":"s","title":"S","body":"x"}"""))
        s.setKey(todo, obj("""{"id":"k","label":"K","description":"d"}"""))
        s.setStatus(todo, obj("""{"id":"t","text":"t"}"""))
        s.setPanel(other, obj(panel("a")))
        var told = 0
        s.listen { told++ }
        s.clear(todo.id)
        assertEquals(1, told)
        assertEquals(listOf(other.id), s.panels().map { it.plugin.id })
        assertTrue(s.keys().isEmpty() && s.statusItems().isEmpty())
        assertNull(s.screen(todo.id, "s"))
        // A plugin that showed nothing is no change.
        s.clear(todo.id)
        assertEquals(1, told)
    }

    @Test
    fun aSwitchedOffPermissionTakesAwayWhatItAllowed() {
        val s = PluginSurfaces()
        fun fill() {
            s.setPanel(todo, obj(panel("a")))
            s.setScreen(todo, obj("""{"id":"body","title":"S","body":"x"}"""))
            s.setScreen(todo, obj("""{"id":"page","title":"P","page":"ui/main.html"}"""))
            s.setKey(todo, obj("""{"id":"k","label":"K","description":"d"}"""))
            s.setStatus(todo, obj("""{"id":"t","text":"t"}"""))
        }
        fill()
        s.keep(todo.id, panels = true, pages = true, keys = true, status = true)
        assertNotNull(s.screen(todo.id, "page"))
        // No web pages: only the pages go.
        s.keep(todo.id, panels = true, pages = false, keys = true, status = true)
        assertNull(s.screen(todo.id, "page"))
        assertNotNull(s.screen(todo.id, "body"))
        assertEquals(1, s.panels().size)
        // No panels: the panels and the screens drawn by the app go, and a page cannot stay either.
        fill()
        s.keep(todo.id, panels = false, pages = true, keys = true, status = true)
        assertTrue(s.panels().isEmpty())
        assertNull(s.screen(todo.id, "body"))
        assertNull(s.screen(todo.id, "page"))
        assertEquals(1, s.keys().size)
        s.keep(todo.id, panels = false, pages = false, keys = false, status = false)
        assertTrue(s.keys().isEmpty() && s.statusItems().isEmpty())
        assertFalse(s.exists(todo.id, "key", "k"))
    }

    @Test
    fun aLateTapIsRecognisedByWhatIsStillOnScreen() {
        val s = PluginSurfaces()
        s.setPanel(todo, obj(panel("a")))
        s.setKey(todo, obj("""{"id":"k","label":"K","description":"d"}"""))
        assertTrue(s.exists(todo.id, "panel", "a"))
        assertTrue(s.exists(todo.id, "key", "k"))
        assertFalse(s.exists(todo.id, "key", "a"))
        assertFalse(s.exists(todo.id, "gizmo", "a"))
        assertFalse(s.exists(other.id, "panel", "a"))
        s.removePanel(todo, "a")
        assertFalse(s.exists(todo.id, "panel", "a"))
    }

    // ------------------------------------------------------------------ asking the screen

    @Test
    fun openingAScreenNeedsThatScreenAndAPlaceToShowIt() {
        val s = PluginSurfaces()
        s.setScreen(todo, obj("""{"id":"a","title":"A","body":"x"}"""))
        assertTrue(s.requestOpen(todo.id, "nonesuch")!!.contains("no screen"))
        assertTrue(s.requestOpen(todo.id, "a")!!.contains("no screen to open"))
        val sink = Sink()
        s.sink = sink
        assertNull(s.requestOpen(todo.id, "a"))
        assertEquals(listOf(todo.id to "a"), sink.opened)
        // Another plugin's screen is not reachable by its name.
        assertTrue(s.requestOpen(other.id, "a")!!.contains("no screen"))
    }

    @Test
    fun aPageGetsMessagesOnlyWhileItIsOpenAndOnlyOfASensibleSize() {
        val s = PluginSurfaces()
        s.setScreen(todo, obj("""{"id":"drawn","title":"A","body":"x"}"""))
        s.setScreen(todo, obj("""{"id":"page","title":"P","page":"ui/main.html"}"""))
        assertTrue(s.postToPage(todo.id, "page", "hi")!!.contains("not open"))
        val sink = Sink()
        s.sink = sink
        assertNull(s.postToPage(todo.id, "page", mapOf("n" to 1)))
        assertEquals(listOf<Any?>(mapOf("n" to 1)), sink.posted)
        assertTrue(s.postToPage(todo.id, "drawn", "hi")!!.contains("not a page"))
        assertTrue(s.postToPage(todo.id, "nonesuch", "hi")!!.contains("no screen"))
        sink.pageOpen = false
        assertTrue(s.postToPage(todo.id, "page", "hi")!!.contains("not open"))
        sink.pageOpen = true
        val big = "x".repeat(WebPagePolicy.MAX_MESSAGE_CHARS)
        assertTrue(s.postToPage(todo.id, "page", big)!!.contains("longer than"))
        assertEquals(2, sink.posted.size)
    }

    @Test
    fun `a listener that left is not told of later changes`() {
        val surfaces = PluginSurfaces()
        var told = 0
        val listener: () -> Unit = { told++ }
        surfaces.listen(listener)
        assertNull(surfaces.setPanel(todo, obj(panel("a"))))
        surfaces.unlisten(listener)
        assertNull(surfaces.setPanel(todo, obj(panel("b"))))
        assertEquals(1, told)
    }
}
