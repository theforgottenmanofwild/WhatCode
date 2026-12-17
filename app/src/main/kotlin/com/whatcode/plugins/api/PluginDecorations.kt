package com.whatcode.plugins.api

/** A stretch of text to colour behind its letters. [kind] is one of [Decoration.KINDS]. */
class Highlight(val start: Int, val end: Int, val kind: String)

/** A mark beside the line numbers for the line that holds [offset]. */
class GutterMark(val offset: Int, val kind: String)

/** A short note after the end of the line that holds [offset]. */
class LineNote(val offset: Int, val text: String, val kind: String)

/** What one plugin put on one file under one key. */
class DecorationSet(val highlights: List<Highlight>, val gutter: List<GutterMark>, val notes: List<LineNote>) {
    val isEmpty: Boolean get() = highlights.isEmpty() && gutter.isEmpty() && notes.isEmpty()
}

/** What a plugin has put on a file, with its name, which is shown with every note. */
class DecorationLayer(val plugin: String, val pluginName: String, val key: String, val set: DecorationSet)

object Decoration {
    /** The colours a plugin can name. The app picks the shade, so that a plugin cannot draw what the app does not. */
    val KINDS = listOf("info", "success", "warning", "error", "accent")
    const val DEFAULT_KIND = "info"
}

/**
 * What plugins draw on the open files: highlights, marks beside the line numbers and notes after lines. Places are
 * offsets of the text, and they move with it as it is edited (see [edited]); a plugin that wants them somewhere else
 * puts them again. Safe to use from any thread. No Android here (unit tested).
 */
class PluginDecorations {

    private val lock = Any()
    private var layers: Map<Long, List<DecorationLayer>> = emptyMap()

    /** Called after anything changed, on whatever thread changed it; the screen draws again. */
    @Volatile
    var onChange: (() -> Unit)? = null

    /** The layers of [file], in the order they were first put. */
    fun of(file: Long): List<DecorationLayer> = synchronized(lock) { layers[file].orEmpty() }

    /** True while any file has something drawn on it. */
    val any: Boolean get() = synchronized(lock) { layers.isNotEmpty() }

    /** Puts [set] under [key] of [plugin] on [file] in place of what was there; an empty set takes it away. */
    fun put(plugin: String, pluginName: String, file: Long, key: String, set: DecorationSet): String? {
        synchronized(lock) {
            val now = layers[file].orEmpty()
            val others = now.filterNot { it.plugin == plugin && it.key == key }
            if (!set.isEmpty && others.count { it.plugin == plugin } >= MAX_KEYS) {
                return "A plugin can draw under at most $MAX_KEYS keys on one file."
            }
            val index = now.indexOfFirst { it.plugin == plugin && it.key == key }
            val next = when {
                set.isEmpty -> others
                index >= 0 -> now.toMutableList().also { it[index] = DecorationLayer(plugin, pluginName, key, set) }
                else -> others + DecorationLayer(plugin, pluginName, key, set)
            }
            layers = if (next.isEmpty()) layers - file else layers + (file to next)
        }
        onChange?.invoke()
        return null
    }

    /** Takes away what [plugin] drew under [key] on [file], or everything it drew there when [key] is null. */
    fun clear(plugin: String, file: Long, key: String?) = change {
        val now = layers[file] ?: return@change false
        val next = now.filterNot { it.plugin == plugin && (key == null || it.key == key) }
        if (next.size == now.size) return@change false
        layers = if (next.isEmpty()) layers - file else layers + (file to next)
        true
    }

    /** Takes away everything [plugin] drew, on every file: it stopped, was switched off or lost its permission. */
    fun clearPlugin(plugin: String) = change {
        val next = layers.mapValues { (_, list) -> list.filterNot { it.plugin == plugin } }.filterValues { it.isNotEmpty() }
        if (next.size == layers.size && next.all { (f, l) -> l.size == layers[f]!!.size }) return@change false
        layers = next
        true
    }

    /** Takes away what [plugin] drew on files other than [only]: its permission reaches only the file being edited. */
    fun clearOutside(plugin: String, only: Long) = change {
        val next = layers.mapValues { (file, list) -> if (file == only) list else list.filterNot { it.plugin == plugin } }
            .filterValues { it.isNotEmpty() }
        if (next.size == layers.size && next.all { (f, l) -> l.size == layers[f]!!.size }) return@change false
        layers = next
        true
    }

    /** The file was closed, or read again from its file: what was drawn on it no longer fits. */
    fun clearFile(file: Long) = change {
        if (file !in layers) return@change false
        layers = layers - file
        true
    }

    /** Forgets the files that are not among [open]: they were closed. */
    fun retain(open: Set<Long>) = change {
        if (layers.keys.all { it in open }) return@change false
        layers = layers.filterKeys { it in open }
        true
    }

    /** [removed] characters at [at] of [file] became [added]: the places after it move along, and those it ate go. */
    fun edited(file: Long, at: Int, removed: Int, added: Int) = change {
        val list = layers[file] ?: return@change false
        fun move(p: Int): Int = when {
            p <= at -> p
            p >= at + removed -> p + added - removed
            else -> at
        }
        val next = list.mapNotNull { layer ->
            val s = layer.set
            val set = DecorationSet(
                s.highlights.mapNotNull { h ->
                    val a = move(h.start)
                    val b = move(h.end)
                    if (b > a) Highlight(a, b, h.kind) else null
                },
                s.gutter.map { GutterMark(move(it.offset), it.kind) },
                s.notes.map { LineNote(move(it.offset), it.text, it.kind) },
            )
            if (set.isEmpty) null else DecorationLayer(layer.plugin, layer.pluginName, layer.key, set)
        }
        layers = if (next.isEmpty()) layers - file else layers + (file to next)
        true
    }

    private inline fun change(block: () -> Boolean) {
        val changed = synchronized(lock) { block() }
        if (changed) onChange?.invoke()
    }

    companion object {
        const val MAX_KEYS = 20
    }
}
