package com.whatcode.plugins.ui

import com.whatcode.ui.Icon

/** How strongly a piece of text or an icon is drawn: the colours are the app's own, a plugin never names one. */
enum class Tone(val key: String) {
    DEFAULT("default"),
    MUTED("muted"),
    ACCENT("accent"),
    DANGER("danger"),
    SUCCESS("success");

    companion object {
        fun of(key: String?): Tone? = values().firstOrNull { it.key == key }
    }
}

enum class TextStyle(val key: String) {
    BODY("body"),
    TITLE("title"),
    HEADING("heading"),
    CAPTION("caption"),
    CODE("code");

    companion object {
        fun of(key: String?): TextStyle? = values().firstOrNull { it.key == key }
    }
}

enum class ButtonKind(val key: String) {
    NORMAL("normal"),
    PRIMARY("primary"),
    DANGER("danger");

    companion object {
        fun of(key: String?): ButtonKind? = values().firstOrNull { it.key == key }
    }
}

/** One piece of a plugin's screen or panel. The app draws it with its own theme and icons. */
sealed class UiNode

class UiBox(val kind: Kind, val children: List<UiNode>, val gap: Int) : UiNode() {
    enum class Kind(val key: String) { COLUMN("column"), ROW("row"), CARD("card") }
}

class UiText(val text: String, val style: TextStyle, val tone: Tone) : UiNode()

class UiIcon(val icon: String, val tone: Tone, val label: String) : UiNode()

class UiButton(val label: String, val action: String, val icon: String?, val kind: ButtonKind, val enabled: Boolean) : UiNode()

/** A field the person types in. [action] is told when the person presses Done. Its value goes to the plugin with every action. */
class UiInput(val id: String, val label: String, val value: String, val hint: String, val lines: Int, val action: String?) : UiNode()

class UiSwitch(val id: String, val label: String, val value: Boolean, val action: String?) : UiNode()

class UiOption(val value: String, val label: String)

class UiChoice(val id: String, val label: String, val options: List<UiOption>, val value: String, val action: String?) : UiNode()

class UiItem(val id: String, val title: String, val subtitle: String, val icon: String?, val action: String?)

class UiList(val items: List<UiItem>) : UiNode()

/** One entry of a [UiTree]. [expanded] is whether its [children] show at first; the person's own opening and closing wins after that. */
class UiTreeNode(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: String?,
    val action: String?,
    val expanded: Boolean,
    val children: List<UiTreeNode>,
)

/** A list whose entries hold other entries, which the person opens and closes. */
class UiTree(val nodes: List<UiTreeNode>) : UiNode()

/** A bar; [value] is 0 to 1, or null when it is not known how far it is. */
class UiProgress(val value: Double?, val label: String) : UiNode()

object UiDivider : UiNode()

class UiSpacer(val size: Int) : UiNode()

/** What a plugin's screen or panel shows. */
class UiDocument(val body: UiNode) {

    /** The fields of the document, by id, with the value each starts with: text for an input or a choice, a boolean for a switch. */
    fun fields(): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        fun walk(n: UiNode) {
            when (n) {
                is UiBox -> n.children.forEach { walk(it) }
                is UiInput -> out[n.id] = n.value
                is UiSwitch -> out[n.id] = n.value
                is UiChoice -> out[n.id] = n.value
                else -> Unit
            }
        }
        walk(body)
        return out
    }
}

/** A document, or why the plugin's description of one cannot be used (with where in it the trouble is). */
class UiParsed(val document: UiDocument?, val error: String? = null)

/**
 * Reads what a plugin describes as its screen: nested objects with a `type` of `column`, `row`, `card`, `text`, `icon`,
 * `button`, `input`, `switch`, `choice`, `list`, `tree`, `progress`, `divider` or `spacer`. A plain string stands for a text.
 * It comes from a plugin, so nothing in it is trusted: the number of pieces, how deep they nest and how long any text
 * is are capped, every icon must be one the app has, every action and field has a short plain name, and a colour can
 * never be named, only a [Tone]. The error names the place, like `body.children[2].action`. No Android here (unit tested).
 */
object UiParser {

    const val MAX_NODES = 400
    const val MAX_DEPTH = 10
    const val MAX_TEXT = 4000
    const val MAX_LABEL = 120
    const val MAX_ITEMS = 300
    const val MAX_OPTIONS = 60
    const val MAX_GAP = 32
    const val MAX_SPACER = 96
    const val MAX_LINES = 12

    private val NAME = Regex("""[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}""")

    /** Every `type` a piece of a screen can have. The TypeScript definitions list the same, and a test checks both. */
    val TYPES = listOf("column", "row", "card", "text", "icon", "button", "input", "switch", "choice", "list", "tree", "progress", "divider", "spacer")

    /** How many levels of entries a tree may have. */
    const val MAX_TREE_DEPTH = 8

    /** The names of the icons a plugin may use: the icons of the app, in lower case. */
    val ICONS: Set<String> by lazy { Icon.values().map { it.name.lowercase() }.toSet() }

    private class Bad(message: String) : Exception(message)

    private class State {
        var nodes = 0
        val fields = HashSet<String>()
    }

    /** A title of a panel, screen, key or status item, or an error for the plugin. */
    fun title(value: Any?, what: String, max: Int = MAX_LABEL, required: Boolean = true): String {
        val s = (value as? String)?.let { clean(it, multiline = false) }?.trim()
        if (s == null || (required && s.isEmpty())) throw IllegalArgumentException("\"$what\" must be text.")
        if (s.length > max) throw IllegalArgumentException("\"$what\" can have up to $max characters.")
        return s
    }

    fun parse(value: Any?): UiParsed = try {
        UiParsed(UiDocument(node(value, "body", 0, State())))
    } catch (e: Bad) {
        UiParsed(null, e.message)
    }

    /** Text as it is shown: line breaks and tabs stay (when [multiline]), other control characters and the marks that turn text round go. */
    fun clean(s: String, multiline: Boolean = true): String {
        if (s.none { it < ' ' || it == '\u007F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\u200E' || it == '\u200F' }) return s
        val sb = StringBuilder(s.length)
        for (c in s) {
            val drop = (c < ' ' && !(multiline && (c == '\n' || c == '\t'))) || c == '\u007F' || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' || c == '\u200E' || c == '\u200F'
            if (!drop) sb.append(c)
        }
        return sb.toString()
    }

    private fun node(v: Any?, path: String, depth: Int, st: State): UiNode {
        if (depth > MAX_DEPTH) throw Bad("$path: the pieces are nested more than $MAX_DEPTH deep.")
        if (++st.nodes > MAX_NODES) throw Bad("$path: there are more than $MAX_NODES pieces.")
        if (v is String) return UiText(text(v, path, MAX_TEXT), TextStyle.BODY, Tone.DEFAULT)
        val m = v as? Map<*, *> ?: throw Bad("$path: it must be an object with a \"type\", or text.")
        return when (val type = m["type"] as? String ?: throw Bad("$path.type: it is missing.")) {
            "column", "row", "card" -> {
                val kind = UiBox.Kind.values().first { it.key == type }
                val list = (m["children"] ?: emptyList<Any?>()) as? List<*> ?: throw Bad("$path.children: it must be a list.")
                val gap = int(m, "gap", path, 0, MAX_GAP, if (kind == UiBox.Kind.CARD) 6 else 8)
                UiBox(kind, list.mapIndexed { i, c -> node(c, "$path.children[$i]", depth + 1, st) }, gap)
            }
            "text" -> UiText(
                text(m["text"], "$path.text", MAX_TEXT),
                TextStyle.of((m["style"] ?: "body") as? String) ?: throw Bad("$path.style: it is body, title, heading, caption or code."),
                tone(m, path),
            )
            "icon" -> UiIcon(icon(m["icon"], "$path.icon"), tone(m, path), label(m, "label", path, ""))
            "button" -> UiButton(
                label(m, "label", path, null),
                name(m["action"], "$path.action"),
                m["icon"]?.let { icon(it, "$path.icon") },
                ButtonKind.of((m["kind"] ?: "normal") as? String) ?: throw Bad("$path.kind: it is normal, primary or danger."),
                bool(m, "enabled", path, true),
            )
            "input" -> {
                val id = field(m, path, st)
                val lines = int(m, "lines", path, 1, MAX_LINES, 1)
                UiInput(id, label(m, "label", path, ""), text(m["value"] ?: "", "$path.value", 10_000), label(m, "hint", path, ""), lines, m["action"]?.let { name(it, "$path.action") })
            }
            "switch" -> UiSwitch(field(m, path, st), label(m, "label", path, null), bool(m, "value", path, false), m["action"]?.let { name(it, "$path.action") })
            "choice" -> {
                val id = field(m, path, st)
                val raw = m["options"] as? List<*> ?: throw Bad("$path.options: it must be a list.")
                if (raw.isEmpty() || raw.size > MAX_OPTIONS) throw Bad("$path.options: it must have 1 to $MAX_OPTIONS entries.")
                val options = raw.mapIndexed { i, o ->
                    val p = "$path.options[$i]"
                    when (o) {
                        is String -> UiOption(text(o, p, MAX_LABEL), text(o, p, MAX_LABEL))
                        is Map<*, *> -> UiOption(text(o["value"], "$p.value", MAX_LABEL), label(o, "label", p, null))
                        else -> throw Bad("$p: it must be text or an object with a value and a label.")
                    }
                }
                if (options.map { it.value }.toSet().size != options.size) throw Bad("$path.options: two of them have the same value.")
                val value = (m["value"] as? String) ?: options.first().value
                if (options.none { it.value == value }) throw Bad("$path.value: it is not one of the options.")
                UiChoice(id, label(m, "label", path, ""), options, value, m["action"]?.let { name(it, "$path.action") })
            }
            "list" -> {
                val raw = m["items"] as? List<*> ?: throw Bad("$path.items: it must be a list.")
                if (raw.size > MAX_ITEMS) throw Bad("$path.items: it has more than $MAX_ITEMS entries.")
                if (st.nodes + raw.size > MAX_NODES) throw Bad("$path: there are more than $MAX_NODES pieces.")
                st.nodes += raw.size
                val seen = HashSet<String>()
                UiList(
                    raw.mapIndexed { i, o ->
                        val p = "$path.items[$i]"
                        val item = o as? Map<*, *> ?: throw Bad("$p: it must be an object.")
                        val id = name(item["id"] ?: i.toString(), "$p.id")
                        if (!seen.add(id)) throw Bad("$p.id: \"$id\" is used by another entry.")
                        UiItem(id, label(item, "title", p, null), text(item["subtitle"] ?: "", "$p.subtitle", MAX_LABEL * 2), item["icon"]?.let { icon(it, "$p.icon") }, item["action"]?.let { name(it, "$p.action") })
                    },
                )
            }
            "tree" -> {
                val raw = m["nodes"] as? List<*> ?: throw Bad("$path.nodes: it must be a list.")
                val seen = HashSet<String>()
                var count = 0
                fun branch(list: List<*>, p: String, level: Int, trail: String): List<UiTreeNode> {
                    if (list.isNotEmpty() && level > MAX_TREE_DEPTH) throw Bad("$p: the tree is deeper than $MAX_TREE_DEPTH levels.")
                    return list.mapIndexed { i, o ->
                        val q = "$p[$i]"
                        val item = o as? Map<*, *> ?: throw Bad("$q: it must be an object.")
                        if (++count > MAX_ITEMS) throw Bad("$path.nodes: it has more than $MAX_ITEMS entries in all.")
                        val id = name(item["id"] ?: "$trail$i", "$q.id")
                        if (!seen.add(id)) throw Bad("$q.id: \"$id\" is used by another entry.")
                        val kids = (item["children"] ?: emptyList<Any?>()) as? List<*> ?: throw Bad("$q.children: it must be a list.")
                        UiTreeNode(
                            id,
                            label(item, "title", q, null),
                            text(item["subtitle"] ?: "", "$q.subtitle", MAX_LABEL * 2),
                            item["icon"]?.let { icon(it, "$q.icon") },
                            item["action"]?.let { name(it, "$q.action") },
                            bool(item, "expanded", q, false),
                            branch(kids, "$q.children", level + 1, "$trail$i."),
                        )
                    }
                }
                val nodes = branch(raw, "$path.nodes", 1, "")
                st.nodes += count
                if (st.nodes > MAX_NODES) throw Bad("$path: there are more than $MAX_NODES pieces.")
                UiTree(nodes)
            }
            "progress" -> {
                val value = when (val n = m["value"]) {
                    null -> null
                    is Number -> n.toDouble().takeIf { it in 0.0..1.0 } ?: throw Bad("$path.value: it is from 0 to 1, or left out.")
                    else -> throw Bad("$path.value: it is from 0 to 1, or left out.")
                }
                UiProgress(value, label(m, "label", path, ""))
            }
            "divider" -> UiDivider
            "spacer" -> UiSpacer(int(m, "size", path, 0, MAX_SPACER, 12))
            else -> throw Bad("$path.type: there is no piece called \"${type.take(30)}\".")
        }
    }

    private fun text(v: Any?, path: String, max: Int): String {
        val s = v as? String ?: throw Bad("$path: it must be text.")
        val clean = clean(s)
        if (clean.length > max) throw Bad("$path: it is longer than $max characters.")
        return clean
    }

    private fun label(m: Map<*, *>, key: String, path: String, default: String?): String {
        val v = m[key] ?: return default ?: throw Bad("$path.$key: it is missing.")
        val s = clean(v as? String ?: throw Bad("$path.$key: it must be text."), multiline = false).trim()
        if (s.length > MAX_LABEL) throw Bad("$path.$key: it is longer than $MAX_LABEL characters.")
        if (default == null && s.isEmpty()) throw Bad("$path.$key: it is empty.")
        return s
    }

    private fun name(v: Any?, path: String): String {
        val s = (v as? String)?.trim() ?: throw Bad("$path: it must be a short name of letters, digits and . _ : -")
        if (!NAME.matches(s)) throw Bad("$path: it must be a short name of letters, digits and . _ : -")
        return s
    }

    private fun field(m: Map<*, *>, path: String, st: State): String {
        val id = name(m["id"], "$path.id")
        if (!st.fields.add(id)) throw Bad("$path.id: \"$id\" is used by another field.")
        return id
    }

    private fun icon(v: Any?, path: String): String {
        val s = (v as? String)?.lowercase() ?: throw Bad("$path: it must be the name of an icon.")
        if (s !in ICONS) throw Bad("$path: there is no icon called \"${s.take(30)}\".")
        return s
    }

    private fun tone(m: Map<*, *>, path: String): Tone =
        Tone.of((m["tone"] ?: "default") as? String) ?: throw Bad("$path.tone: it is default, muted, accent, danger or success.")

    private fun bool(m: Map<*, *>, key: String, path: String, default: Boolean): Boolean = when (val v = m[key]) {
        null -> default
        is Boolean -> v
        else -> throw Bad("$path.$key: it is true or false.")
    }

    private fun int(m: Map<*, *>, key: String, path: String, min: Int, max: Int, default: Int): Int {
        val v = m[key] ?: return default
        val n = (v as? Number)?.toDouble()?.takeIf { it == Math.floor(it) } ?: throw Bad("$path.$key: it must be a whole number from $min to $max.")
        if (n < min || n > max) throw Bad("$path.$key: it must be a whole number from $min to $max.")
        return n.toInt()
    }

    /** The checks of a field's value from the app: it keeps what the plugin may be told to the kinds of the document. */
    fun fieldValueOk(value: Any?): Boolean = value is Boolean || (value is String && value.length <= 10_000)
}

/**
 * What the person has typed and chosen in the fields of a document that is on screen. A document drawn again keeps
 * it, unless the plugin gave a field a new value of its own, which then wins.
 */
class UiValues {
    private val values = LinkedHashMap<String, Any>()
    private var given: Map<String, Any> = emptyMap()

    /** [document] is about to be drawn (again). */
    fun show(document: UiDocument) {
        val now = document.fields()
        for ((id, v) in now) if (given[id] != v || id !in values) values[id] = v
        values.keys.retainAll(now.keys)
        given = now
    }

    operator fun get(id: String): Any? = values[id]

    fun set(id: String, value: Any) {
        if (id in values && UiParser.fieldValueOk(value)) values[id] = value
    }

    /** What is sent to the plugin with an action. */
    fun snapshot(): Map<String, Any> = LinkedHashMap(values)
}
