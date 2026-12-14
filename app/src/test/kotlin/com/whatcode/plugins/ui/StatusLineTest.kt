package com.whatcode.plugins.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusLineTest {

    private val ref = PluginRef("p.one", "One")

    private fun item(id: String, text: String, tone: Tone = Tone.DEFAULT, action: String? = null) =
        Surface(ref, PluginStatusItem(id, text, "", tone, action, 0))

    @Test
    fun noItemsLeavesTheTextAlone() {
        val laid = StatusLine.lay("Ln 1, Col 1", emptyList())
        assertEquals("Ln 1, Col 1", laid.text)
        assertTrue(laid.spots.isEmpty())
    }

    @Test
    fun itemsFollowTheHeadWithAMarkForTheirTone() {
        val laid = StatusLine.lay("Ln 1", listOf(item("a", "3 todos"), item("b", "failed", Tone.DANGER), item("c", "ok", Tone.SUCCESS), item("d", "on", Tone.ACCENT), item("e", "quiet", Tone.MUTED)))
        assertEquals("Ln 1  \u00B7  3 todos  \u00B7  \u26A0 failed  \u00B7  \u2713 ok  \u00B7  \u25CF on  \u00B7  quiet", laid.text)
    }

    @Test
    fun onlyAnItemWithAnActionCanBeTapped() {
        val laid = StatusLine.lay("Ln 1", listOf(item("a", "plain"), item("b", "tap me", action = "go")))
        assertEquals(1, laid.spots.size)
        val spot = laid.spots[0]
        assertEquals("b", spot.item)
        assertEquals("go", spot.action)
        assertEquals("p.one", spot.plugin)
        val at = laid.text.indexOf("tap me")
        assertEquals(spot, StatusLine.hit(laid.spots, at))
        assertEquals(spot, StatusLine.hit(laid.spots, at + "tap me".length - 1))
        assertNull(StatusLine.hit(laid.spots, laid.text.indexOf("plain")))
        assertNull(StatusLine.hit(laid.spots, 0))
    }
}
