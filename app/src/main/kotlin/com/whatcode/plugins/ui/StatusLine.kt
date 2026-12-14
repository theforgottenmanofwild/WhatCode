package com.whatcode.plugins.ui

/**
 * Puts the status items of plugins after the status bar's own text. The bar is one line of text, so a tone cannot be a
 * colour (a plugin never names one, and no colour is safe on every accent): it is a mark in front of the text instead.
 * An item with an action gets a place that can be tapped. No Android here (unit tested).
 */
object StatusLine {

    /** Where an item is in the text, with a little room on both sides for a finger. */
    class Spot(val range: IntRange, val plugin: String, val item: String, val action: String)

    class Laid(val text: String, val spots: List<Spot>)

    const val SEPARATOR = "  \u00B7  "

    fun mark(tone: Tone): String = when (tone) {
        Tone.DANGER -> "\u26A0 "
        Tone.SUCCESS -> "\u2713 "
        Tone.ACCENT -> "\u25CF "
        else -> ""
    }

    /** [head] is the bar's own text; the items follow it, the ones of higher priority first (see PluginSurfaces.statusItems). */
    fun lay(head: String, items: List<Surface<PluginStatusItem>>): Laid {
        val out = StringBuilder(head)
        val spots = ArrayList<Spot>()
        for (s in items) {
            val i = s.item
            out.append(SEPARATOR)
            val start = out.length
            out.append(mark(i.tone)).append(i.text)
            if (i.action != null) spots.add(Spot((start - 1)..(out.length), s.plugin.id, i.id, i.action))
        }
        return Laid(out.toString(), spots)
    }

    /** The item tapped at [offset] of the text, or null. */
    fun hit(spots: List<Spot>, offset: Int): Spot? = spots.firstOrNull { offset in it.range }
}
