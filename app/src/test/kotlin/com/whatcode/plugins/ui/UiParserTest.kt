package com.whatcode.plugins.ui

import com.whatcode.lsp.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a plugin may describe as its screen, and what is refused with a message that says where. */
class UiParserTest {

    private fun parse(json: String): UiParsed = UiParser.parse(Json.parse(json))

    private fun bad(json: String): String {
        val p = parse(json)
        assertNull("it should be refused: $json", p.document)
        return p.error!!
    }

    private fun column(vararg children: String) = """{"type":"column","children":[${children.joinToString(",")}]}"""

    @Test
    fun aPlainStringIsAText() {
        val body = parse("\"hello\"").document!!.body as UiText
        assertEquals("hello", body.text)
        assertEquals(TextStyle.BODY, body.style)
        assertEquals(Tone.DEFAULT, body.tone)
    }

    @Test
    fun everyKindOfPieceIsRead() {
        val doc = parse(
            column(
                """{"type":"text","text":"Todos","style":"title","tone":"accent"}""",
                """{"type":"icon","icon":"files","tone":"muted","label":"Files"}""",
                """{"type":"button","label":"Go","action":"go","icon":"find","kind":"primary"}""",
                """{"type":"input","id":"name","label":"Name","value":"a","hint":"Type","lines":3,"action":"done"}""",
                """{"type":"switch","id":"on","label":"On","value":true}""",
                """{"type":"choice","id":"mode","options":["a",{"value":"b","label":"Bee"}],"value":"b"}""",
                """{"type":"list","items":[{"id":"first","title":"One","subtitle":"x","action":"open"},{"title":"Two"}]}""",
                """{"type":"progress","value":0.5,"label":"Half"}""",
                """{"type":"divider"}""",
                """{"type":"spacer","size":20}""",
                """{"type":"card","children":["inside"]}""",
            ),
        ).document!!
        val kids = (doc.body as UiBox).children
        assertEquals(11, kids.size)
        assertEquals(TextStyle.TITLE, (kids[0] as UiText).style)
        assertEquals(Tone.ACCENT, (kids[0] as UiText).tone)
        assertEquals("files", (kids[1] as UiIcon).icon)
        val button = kids[2] as UiButton
        assertEquals("go", button.action)
        assertEquals(ButtonKind.PRIMARY, button.kind)
        assertTrue(button.enabled)
        val input = kids[3] as UiInput
        assertEquals(3, input.lines)
        assertEquals("done", input.action)
        assertTrue((kids[4] as UiSwitch).value)
        val choice = kids[5] as UiChoice
        assertEquals(listOf("a", "b"), choice.options.map { it.value })
        assertEquals("Bee", choice.options[1].label)
        val list = kids[6] as UiList
        assertEquals("first", list.items[0].id)
        assertEquals("1", list.items[1].id)
        assertEquals(0.5, (kids[7] as UiProgress).value!!, 0.0)
        assertEquals(UiDivider, kids[8])
        assertEquals(20, (kids[9] as UiSpacer).size)
        assertEquals(UiBox.Kind.CARD, (kids[10] as UiBox).kind)
    }

    @Test
    fun theFieldsOfADocumentAreListedWithTheirStartingValues() {
        val doc = parse(
            column(
                """{"type":"input","id":"name","value":"a"}""",
                """{"type":"card","children":[{"type":"switch","id":"on","label":"On","value":true}]}""",
                """{"type":"choice","id":"mode","options":["x","y"]}""",
            ),
        ).document!!
        assertEquals(mapOf<String, Any>("name" to "a", "on" to true, "mode" to "x"), doc.fields())
    }

    @Test
    fun aColourCanNeverBeNamed() {
        val text = parse("""{"type":"text","text":"x","color":"#ff0000","style":"body"}""").document!!.body as UiText
        assertEquals(Tone.DEFAULT, text.tone)
        assertTrue(bad("""{"type":"text","text":"x","tone":"#ff0000"}""").contains("body.tone"))
    }

    @Test
    fun theErrorSaysWhereTheTroubleIs() {
        assertTrue(bad(column("\"ok\"", """{"type":"gizmo"}""")).startsWith("body.children[1].type"))
        assertTrue(bad(column("""{"type":"button","label":"Go"}""")).startsWith("body.children[0].action"))
        assertTrue(bad("""{"text":"x"}""").startsWith("body.type"))
        assertTrue(bad("5").startsWith("body"))
        assertTrue(bad(column("""{"type":"icon","icon":"nonesuch"}""")).contains("no icon called"))
        assertTrue(bad(column("""{"type":"progress","value":2}""")).contains("0 to 1"))
        assertTrue(bad(column("""{"type":"spacer","size":1000}""")).contains("body.children[0].size"))
        assertTrue(bad(column("""{"type":"button","label":"Go","action":"has space"}""")).contains("body.children[0].action"))
    }

    @Test
    fun twoFieldsCannotShareAnId() {
        val e = bad(column("""{"type":"input","id":"a"}""", """{"type":"switch","id":"a","label":"x"}"""))
        assertTrue(e, e.contains("used by another field"))
    }

    @Test
    fun aChoiceNeedsOptionsAndAValueThatIsOneOfThem() {
        assertTrue(bad("""{"type":"choice","id":"c","options":[]}""").contains("options"))
        assertTrue(bad("""{"type":"choice","id":"c","options":["a","a"]}""").contains("same value"))
        assertTrue(bad("""{"type":"choice","id":"c","options":["a"],"value":"z"}""").contains("not one of the options"))
    }

    @Test
    fun aListNeedsDistinctItemIds() {
        assertTrue(bad("""{"type":"list","items":[{"id":"a","title":"x"},{"id":"a","title":"y"}]}""").contains("used by another entry"))
    }

    @Test
    fun aTreeHoldsEntriesThatHoldEntries() {
        val tree = parse(
            """{"type":"tree","nodes":[
                {"id":"src","title":"src","icon":"folder","expanded":true,"children":[
                    {"id":"main","title":"Main.kt","subtitle":"12 KB","action":"open"},
                    {"title":"util","children":[{"title":"Strings.kt"}]}]},
                {"title":"README.md"}]}""",
        ).document!!.body as UiTree
        assertEquals(listOf("src", "1"), tree.nodes.map { it.id })
        val src = tree.nodes[0]
        assertTrue(src.expanded)
        assertEquals("folder", src.icon)
        assertEquals(listOf("main", "0.1"), src.children.map { it.id })
        assertEquals("open", src.children[0].action)
        assertEquals("12 KB", src.children[0].subtitle)
        assertFalse(src.children[1].expanded)
        assertEquals("0.1.0", src.children[1].children[0].id)
        assertTrue(tree.nodes[1].children.isEmpty())
    }

    @Test
    fun aTreeIsCheckedLikeAList() {
        assertTrue(bad("""{"type":"tree"}""").contains("body.nodes"))
        assertTrue(bad("""{"type":"tree","nodes":["x"]}""").contains("body.nodes[0]"))
        assertTrue(bad("""{"type":"tree","nodes":[{"title":"a","children":"x"}]}""").contains("body.nodes[0].children"))
        assertTrue(bad("""{"type":"tree","nodes":[{"title":"a","icon":"nonesuch"}]}""").contains("no icon called"))
        assertTrue(bad("""{"type":"tree","nodes":[{"title":"a","action":"has space"}]}""").contains("body.nodes[0].action"))
        val twice = bad("""{"type":"tree","nodes":[{"id":"a","title":"x"},{"title":"y","children":[{"id":"a","title":"z"}]}]}""")
        assertTrue(twice, twice.contains("used by another entry"))
    }

    @Test
    fun aTreeHasALimitedDepthAndEveryEntryCountsAsAPiece() {
        fun deep(levels: Int): String = if (levels == 1) """{"title":"leaf"}""" else """{"title":"n","children":[${deep(levels - 1)}]}"""
        fun tree(levels: Int) = """{"type":"tree","nodes":[${deep(levels)}]}"""
        val deepest = parse(tree(UiParser.MAX_TREE_DEPTH))
        assertNotNull(deepest.error, deepest.document)
        assertTrue(bad(tree(UiParser.MAX_TREE_DEPTH + 1)).contains("deeper than ${UiParser.MAX_TREE_DEPTH}"))
        val entries = (1..UiParser.MAX_ITEMS).joinToString(",") { """{"title":"t"}""" }
        val many = """{"type":"tree","nodes":[$entries]}"""
        assertNotNull(parse(many).document)
        assertTrue(bad(column(many, many)).contains("pieces"))
        val tooMany = """{"type":"tree","nodes":[$entries,{"title":"one more"}]}"""
        assertTrue(bad(tooMany).contains("more than ${UiParser.MAX_ITEMS} entries"))
    }

    @Test
    fun theNumberOfPiecesIsCapped() {
        val many = { n: Int -> column(*Array(n) { "\"x\"" }) }
        assertNotNull(parse(many(UiParser.MAX_NODES - 1)).document)
        assertTrue(bad(many(UiParser.MAX_NODES)).contains("more than ${UiParser.MAX_NODES} pieces"))
    }

    @Test
    fun theListsItemsCountAsPieces() {
        val items = (1..UiParser.MAX_ITEMS).joinToString(",") { """{"id":"i$it","title":"t"}""" }
        val list = """{"type":"list","items":[$items]}"""
        assertNotNull(parse(list).document)
        assertTrue(bad(column(list, list)).contains("pieces"))
    }

    @Test
    fun theNestingIsCapped() {
        fun nest(n: Int): String = if (n == 1) column() else column(nest(n - 1))
        assertNotNull(parse(nest(UiParser.MAX_DEPTH + 1)).document)
        assertTrue(bad(nest(UiParser.MAX_DEPTH + 2)).contains("nested"))
    }

    @Test
    fun textIsCappedAndCleaned() {
        assertTrue(bad("\"" + "x".repeat(UiParser.MAX_TEXT + 1) + "\"").contains("longer than"))
        assertEquals("ab", UiParser.clean("a\u202Eb"))
        assertEquals("a\nb\tc", UiParser.clean("a\nb\tc"))
        assertEquals("ab", UiParser.clean("a\nb", multiline = false))
        assertEquals("a b", UiParser.clean("a b"))
        val label = (parse(column("""{"type":"button","label":"A\nB","action":"x"}""")).document!!.body as UiBox).children[0] as UiButton
        assertEquals("AB", label.label)
    }

    @Test
    fun theIconsAreTheAppsOwn() {
        assertTrue("plugins" in UiParser.ICONS)
        assertTrue("files" in UiParser.ICONS)
        assertFalse("nonesuch" in UiParser.ICONS)
        // Written in any case.
        assertEquals("files", ((parse(column("""{"type":"icon","icon":"FILES"}""")).document!!.body as UiBox).children[0] as UiIcon).icon)
    }

    @Test
    fun aTitleIsOneShortLineOfText() {
        assertEquals("Hello", UiParser.title(" Hello ", "title"))
        assertEquals("AB", UiParser.title("A\nB", "title"))
        for (v in listOf<Any?>(null, 5, "", "  ")) {
            try {
                UiParser.title(v, "title")
                throw AssertionError("$v should be refused")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains("title"))
            }
        }
        try {
            UiParser.title("x".repeat(200), "title")
            throw AssertionError("too long")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("120"))
        }
        assertEquals("", UiParser.title("", "label", 6, required = false))
    }

    @Test
    fun whatThePersonTypedSurvivesADrawingUnlessThePluginGaveANewValue() {
        val v = UiValues()
        fun doc(name: String, on: Boolean) = parse(
            column("""{"type":"input","id":"name","value":"$name"}""", """{"type":"switch","id":"on","label":"x","value":$on}"""),
        ).document!!
        v.show(doc("a", false))
        assertEquals("a", v["name"])
        v.set("name", "typed")
        v.set("on", true)
        // Drawn again with the same values from the plugin: what was typed stays.
        v.show(doc("a", false))
        assertEquals("typed", v["name"])
        assertEquals(true, v["on"])
        // The plugin gives the name a new value of its own: that wins, the other field keeps what was set.
        v.show(doc("b", false))
        assertEquals("b", v["name"])
        assertEquals(true, v["on"])
        // A field that is gone is forgotten, and an unknown field cannot be made up.
        v.show(parse(column("""{"type":"input","id":"name","value":"b"}""")).document!!)
        assertNull(v["on"])
        v.set("ghost", "x")
        assertNull(v["ghost"])
        assertEquals(mapOf<String, Any>("name" to "b"), v.snapshot())
    }

    @Test
    fun aValueOfTheWrongKindIsNotAccepted() {
        val v = UiValues()
        v.show(parse(column("""{"type":"input","id":"name"}""")).document!!)
        v.set("name", "x".repeat(10_001))
        assertEquals("", v["name"])
        assertFalse(UiParser.fieldValueOk(5))
        assertTrue(UiParser.fieldValueOk(true))
    }
}
