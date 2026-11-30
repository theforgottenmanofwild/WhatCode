package com.whatcode.editor.snippets

/**
 * The abbreviations known from Emmet, for HTML, XML and JSX: `ul>li.item$*3` turns into a list of three items.
 * [expand] turns an abbreviation into the body of a snippet (see [SnippetBody]); the cursor ends at the end of it,
 * or, with `tabStops`, goes to the first empty attribute or element, and Tab moves on to the next one.
 * [wrap] puts the selected text inside one.
 * Plain logic, no Android.
 *
 *  - `tag`, `tag#id`, `tag.class.other`, `tag[attr=value other="two words"]`, `tag{text}`; with no tag name the tag is
 *    a div, or the child that suits the parent (li in a list, tr in a table, td in a row, option in a select, span in
 *    a paragraph). `{text}` on its own is text with no tag, and `br/` is a tag that closes itself.
 *  - `a>b` puts b in a, `a+b` puts b after a, and `a>b^c` climbs back up a level for c.
 *  - `li*3` makes three, and `$` in a name, a value or a text is the number of the copy (`$$` is 01, 02…, `$@-` counts
 *    down, `$@3` starts at 3, `$@-3` counts down from the third).
 *  - `(a+b)*2` repeats a group, `ul+` is a list with an item in it, and `!` is a whole HTML page.
 *  - Short names: `bq` is a blockquote, `a:link` a link to http://, `input:c` a checkbox, `link:css`, `meta:vp`, `btn:s`…
 *  - `lorem` and `lorem10` are filler text (see [EmmetLorem]).
 *
 * In HTML only tag names HTML has, and custom ones with a hyphen, are taken, so a word in a sentence is never turned
 * into a tag. XML takes every name. JSX writes `className` and `htmlFor`, closes empty tags like `<img />`, takes
 * component names that start with a capital, and `onClick={handler}` keeps its braces.
 *
 * An inline element (a, span, em…) that is the only thing in its parent stays on its line: `li>a` is
 * `<li><a href=""></a></li>`.
 */
object HtmlAbbreviation {

    /** The longest abbreviation that is read, and the most elements it may make. */
    const val MAX_LENGTH = 300
    const val MAX_ELEMENTS = 500
    private const val MAX_REPEAT = 100

    /** What kind of file the abbreviation is written in. */
    enum class Syntax { HTML, XML, JSX }

    private val TAGS = (
        "a abbr address area article aside audio b base bdi bdo blockquote body br button canvas caption cite code col " +
            "colgroup data datalist dd del details dfn dialog div dl dt em embed fieldset figcaption figure footer form h1 " +
            "h2 h3 h4 h5 h6 head header hgroup hr html i iframe img input ins kbd label legend li link main map mark menu " +
            "meta meter nav noscript object ol optgroup option output p param picture pre progress q rp rt ruby s samp " +
            "script search section select slot small source span strong style sub summary sup table tbody td template " +
            "textarea tfoot th thead time title tr track u ul var video wbr svg path circle rect g line polyline polygon"
        ).split(' ').toSet()

    private val VOID = "area base br col embed hr img input link meta param source track wbr".split(' ').toSet()

    /** Elements that stay on the line of their parent when they are its only content. */
    private val INLINE = (
        "a abbr acronym applet b basefont bdo big br button cite code dfn em font i img input iframe kbd label map " +
            "object q samp select small span strike strong sub sup textarea tt u var"
        ).split(' ').toSet()

    /** Short names for tags. */
    private val TAG_ALIASES = mapOf(
        "bq" to "blockquote", "fig" to "figure", "figc" to "figcaption", "ifr" to "iframe", "emb" to "embed",
        "obj" to "object", "cap" to "caption", "colg" to "colgroup", "fst" to "fieldset", "fset" to "fieldset",
        "btn" to "button", "optg" to "optgroup", "opt" to "option", "tarea" to "textarea", "adr" to "address",
        "str" to "strong", "art" to "article", "sect" to "section", "hdr" to "header", "ftr" to "footer",
        "dlg" to "dialog", "det" to "details", "leg" to "legend", "acr" to "abbr",
    )

    /** A short name that also brings attributes with it, such as `a:link`. */
    private class Alias(val tag: String, val attrs: List<Pair<String, String>>)

    private fun alias(tag: String, vararg attrs: Pair<String, String>) = Alias(tag, attrs.toList())

    private val ALIASES: Map<String, Alias> = HashMap<String, Alias>().apply {
        put("a:link", alias("a", "href" to "http://"))
        put("a:mail", alias("a", "href" to "mailto:"))
        put("a:tel", alias("a", "href" to "tel:+"))
        put("link:css", alias("link", "rel" to "stylesheet", "href" to "style.css"))
        put("link:print", alias("link", "rel" to "stylesheet", "href" to "print.css", "media" to "print"))
        put("link:favicon", alias("link", "rel" to "shortcut icon", "type" to "image/x-icon", "href" to "favicon.ico"))
        put("link:touch", alias("link", "rel" to "apple-touch-icon", "href" to "favicon.png"))
        put("link:rss", alias("link", "rel" to "alternate", "type" to "application/rss+xml", "title" to "RSS", "href" to "rss.xml"))
        put("link:atom", alias("link", "rel" to "alternate", "type" to "application/atom+xml", "title" to "Atom", "href" to "atom.xml"))
        put("script:src", alias("script", "src" to ""))
        put("meta:utf", alias("meta", "http-equiv" to "Content-Type", "content" to "text/html;charset=UTF-8"))
        put("meta:vp", alias("meta", "name" to "viewport", "content" to "width=device-width, initial-scale=1.0"))
        put("meta:compat", alias("meta", "http-equiv" to "X-UA-Compatible", "content" to "IE=edge"))
        put("form:get", alias("form", "action" to "", "method" to "get"))
        put("form:post", alias("form", "action" to "", "method" to "post"))
        for (p in listOf("btn", "button")) {
            put("$p:s", alias("button", "type" to "submit"))
            put("$p:r", alias("button", "type" to "reset"))
            put("$p:b", alias("button", "type" to "button"))
        }
        fun input(type: String, names: List<String>, vararg rest: Pair<String, String>) {
            for (n in names) put("input:$n", alias("input", "type" to type, *rest))
        }
        input("hidden", listOf("hidden", "h"), "name" to "")
        for (t in listOf("text", "search", "email", "url", "password", "datetime", "date", "datetime-local", "month", "week", "time", "tel", "number", "color", "range")) {
            input(t, listOf(t), "name" to "", "id" to "")
        }
        input("text", listOf("t"), "name" to "", "id" to "")
        input("password", listOf("p"), "name" to "", "id" to "")
        input("checkbox", listOf("checkbox", "c"), "name" to "", "id" to "")
        input("radio", listOf("radio", "r"), "name" to "", "id" to "")
        input("file", listOf("file", "f"), "name" to "", "id" to "")
        input("submit", listOf("submit", "s"), "value" to "")
        input("image", listOf("image", "i"), "src" to "", "alt" to "")
        input("button", listOf("button", "b"), "value" to "")
        input("reset", listOf("reset"), "value" to "")
    }

    /** Attributes an element gets when none of them is written. */
    private val DEFAULT_ATTRS = mapOf(
        "a" to listOf("href" to ""),
        "img" to listOf("src" to "", "alt" to ""),
        "input" to listOf("type" to "text"),
        "label" to listOf("for" to ""),
        "form" to listOf("action" to ""),
        "link" to listOf("rel" to "stylesheet", "href" to ""),
        "iframe" to listOf("src" to ""),
        "source" to listOf("src" to ""),
        "meta" to listOf("name" to "", "content" to ""),
        "option" to listOf("value" to ""),
        "select" to listOf("name" to "", "id" to ""),
        "textarea" to listOf("name" to "", "id" to "", "cols" to "30", "rows" to "10"),
    )

    /** What `ul+`, `table+` and the like put inside. */
    private val DEFAULT_KIDS = mapOf(
        "ul" to "li", "ol" to "li", "menu" to "li", "select" to "option", "optgroup" to "option",
        "datalist" to "option", "table" to "tr>td", "tbody" to "tr>td", "tfoot" to "tr>td", "thead" to "tr>th",
        "tr" to "td", "colgroup" to "col", "dl" to "dt+dd",
    )

    private val LOREM = Regex("(lorem|lipsum)(\\d*)")

    /** The page `!` makes. */
    private const val PAGE = "<!DOCTYPE html>\n<html lang=\"\${1:en}\">\n<head>\n\t<meta charset=\"UTF-8\">\n" +
        "\t<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n\t<title>\${2:Document}</title>\n" +
        "</head>\n<body>\n\t\$0\n</body>\n</html>"

    private class Node(
        var tag: String?,
        var id: String?,
        var classes: List<String>,
        var attrs: List<Pair<String, String?>>,
        var text: String?,
        /** Text with no tag around it. */
        val textOnly: Boolean = false,
        /** The number of words of a `lorem`. */
        val lorem: Int? = null,
        val selfClose: Boolean = false,
        /** The attributes a short name such as `a:link` brings. */
        var base: List<Pair<String, String>> = emptyList(),
    ) {
        val children = ArrayList<Node>()
        var index = 0
        var total = 0

        /** The selected line this copy wraps (see [wrap]), and whether it takes the line if no `$#` is used. */
        var line: String? = null
        var inject = false

        val isText: Boolean get() = textOnly || lorem != null

        fun copy(number: Int?, total: Int): Node {
            fun n(s: String?) = if (number == null || s == null) s else numbered(s, number, total)
            val c = Node(
                tag?.let { n(it) }, n(id), classes.map { n(it)!! }, attrs.map { it.first to n(it.second) }, n(text),
                textOnly, lorem, selfClose, base.map { it.first to n(it.second)!! },
            )
            c.index = number ?: index
            c.total = if (number != null) total else this.total
            c.line = line
            c.inject = inject
            for (k in children) c.children.add(k.copy(number, total))
            return c
        }
    }

    private class Fail : Exception()

    /** The snippet body for [abbr], or null if it is not an abbreviation this understands. */
    fun expand(abbr: String, syntax: Syntax = Syntax.HTML, tabStops: Boolean = false): String? {
        if (abbr.isEmpty() || abbr.length > MAX_LENGTH) return null
        if (syntax == Syntax.HTML) {
            if (abbr == "!" || abbr == "html:5") return PAGE
            if (abbr == "!!!") return "<!DOCTYPE html>"
        }
        return try {
            val p = Parser(abbr, syntax, null)
            val nodes = p.top()
            if (p.count > MAX_ELEMENTS || nodes.isEmpty()) return null
            render(nodes, syntax, tabStops)
        } catch (_: Fail) {
            null
        }
    }

    /**
     * The snippet body of [abbr] with the selected text [selected] put into it: in the last, innermost element, or in
     * each `$#` of the abbreviation. With `*` and no number (`ul>li*`), each line of the selection gets its own copy.
     * Null if [abbr] is not an abbreviation or nothing is selected.
     */
    fun wrap(abbr: String, selected: String, syntax: Syntax = Syntax.HTML, tabStops: Boolean = false): String? {
        val lines = selected.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (abbr.isEmpty() || abbr.length > MAX_LENGTH || lines.isEmpty()) return null
        return try {
            val p = Parser(abbr, syntax, lines)
            val nodes = p.top()
            if (p.count > MAX_ELEMENTS || nodes.isEmpty()) return null
            p.finish(nodes)
            render(nodes, syntax, tabStops)
        } catch (_: Fail) {
            null
        }
    }

    private fun validTag(tag: String, syntax: Syntax): Boolean = when (syntax) {
        Syntax.XML -> tag[0].isLetter() || tag[0] == '_'
        Syntax.JSX -> tag in TAGS || '-' in tag || tag[0].isUpperCase()
        Syntax.HTML -> tag in TAGS || '-' in tag
    }

    /** Puts [n] in place of each run of `$` in [s], with zeros in front up to the length of the run. */
    private fun numbered(s: String, n: Int, total: Int): String {
        if ('$' !in s) return s
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] != '$') {
                sb.append(s[i++])
                continue
            }
            // `$#` is where the selected text goes when wrapping.
            if (i + 1 < s.length && s[i + 1] == '#') {
                sb.append("$#")
                i += 2
                continue
            }
            var j = i
            while (j < s.length && s[j] == '$') j++
            val width = j - i
            var reverse = false
            var base = 1
            if (j < s.length && s[j] == '@') {
                var k = j + 1
                if (k < s.length && s[k] == '-') {
                    reverse = true
                    k++
                }
                val digits = k
                while (k < s.length && s[k].isDigit()) k++
                if (k > digits) base = s.substring(digits, k).toIntOrNull() ?: 1
                j = k
            }
            val value = if (reverse) base + total - n else base + n - 1
            sb.append(value.toString().padStart(width, '0'))
            i = j
        }
        return sb.toString()
    }

    private fun size(n: Node): Int = 1 + n.children.sumOf { size(it) }

    private fun lastLeaf(n: Node): Node {
        var x = n
        while (x.children.isNotEmpty()) x = x.children.last()
        return x
    }

    /** Puts [v] in place of each `$#` in [n] and what is in it. Returns true if there was one. */
    private fun replaceMarker(n: Node, v: String): Boolean {
        var hit = false
        fun r(s: String?): String? {
            if (s == null || !s.contains("$#")) return s
            hit = true
            return s.replace("$#", v)
        }
        n.text = r(n.text)
        n.id = r(n.id)
        n.classes = n.classes.map { r(it)!! }
        n.attrs = n.attrs.map { it.first to r(it.second) }
        n.base = n.base.map { it.first to r(it.second)!! }
        for (c in n.children) if (replaceMarker(c, v)) hit = true
        return hit
    }

    private class Parser(val s: String, val syntax: Syntax, val wrapLines: List<String>?) {
        var pos = 0
        var count = 0
        private var implicitUsed = false

        fun top(): List<Node> {
            val out = ArrayList<Node>()
            var (nodes, climb) = seq()
            out.addAll(nodes)
            // Climbing past the top goes on at the top.
            while (climb > 0 && pos < s.length) {
                val more = seq()
                out.addAll(more.first)
                climb = more.second
            }
            if (pos != s.length) throw Fail()
            return out
        }

        /** After [top], when wrapping: puts the selected text where it belongs. */
        fun finish(nodes: List<Node>) {
            val lines = wrapLines ?: return
            if (implicitUsed) {
                fun walk(n: Node) {
                    val line = n.line
                    if (line != null && !replaceMarker(n, line) && n.inject) lastLeaf(n).text = line
                    for (c in n.children) walk(c)
                }
                for (n in nodes) walk(n)
                return
            }
            var replaced = false
            for (n in nodes) if (replaceMarker(n, lines.joinToString(" "))) replaced = true
            if (!replaced) lastLeaf(nodes.last()).text = lines.joinToString("\n")
        }

        private fun peek(): Char? = if (pos < s.length) s[pos] else null

        /** A run of terms joined by `+`, `>` and `^`. Returns the nodes and how many levels are still to climb. */
        private fun seq(): Pair<List<Node>, Int> {
            val out = ArrayList<Node>()
            var last = term()
            out.addAll(last)
            while (true) {
                when (peek()) {
                    '+' -> {
                        pos++
                        if (peek() == null || peek() == ')') {
                            // `ul+`: the list with an item in it.
                            for (n in last) expandDefaults(n)
                            continue
                        }
                        last = term()
                        out.addAll(last)
                    }
                    '>' -> {
                        pos++
                        val (kids, climb) = seq()
                        for (parent in last) attach(parent, kids)
                        if (climb > 1) return out to climb - 1
                        if (climb == 1) {
                            last = term()
                            out.addAll(last)
                        }
                    }
                    '^' -> {
                        var k = 0
                        while (peek() == '^') {
                            pos++
                            k++
                        }
                        return out to k
                    }
                    else -> return out to 0
                }
            }
        }

        private fun expandDefaults(n: Node) {
            val tag = n.tag ?: throw Fail()
            val spec = DEFAULT_KIDS[tag] ?: throw Fail()
            attach(n, Parser(spec, syntax, null).top())
        }

        /** Puts copies of [kids] into [parent]; a `$` left in them is the number of the parent's copy. */
        private fun attach(parent: Node, kids: List<Node>) {
            for (k in kids) {
                count += size(k)
                if (count > MAX_ELEMENTS) throw Fail()
                parent.children.add(k.copy(if (parent.index > 0) parent.index else null, parent.total))
            }
        }

        /** One element or a group in brackets, repeated if `*N` follows. */
        private fun term(): List<Node> {
            val base: List<Node> = if (peek() == '(') {
                pos++
                val (inner, _) = seq()
                if (peek() != ')') throw Fail()
                pos++
                inner
            } else {
                listOf(element())
            }
            if (peek() != '*') return base
            pos++
            val start = pos
            while (peek()?.isDigit() == true) pos++
            if (pos == start) {
                // `*` with no number: a copy for each selected line, and only when wrapping.
                val lines = wrapLines ?: throw Fail()
                val out = ArrayList<Node>()
                for ((i, line) in lines.withIndex()) {
                    val copies = base.map { it.copy(i + 1, lines.size) }
                    for (c in copies) c.line = line
                    copies.last().inject = true
                    out.addAll(copies)
                }
                implicitUsed = true
                count += out.sumOf { size(it) }
                if (count > MAX_ELEMENTS) throw Fail()
                return out
            }
            if (pos - start > 3) throw Fail()
            val times = s.substring(start, pos).toInt()
            if (times < 1 || times > MAX_REPEAT) throw Fail()
            val out = ArrayList<Node>()
            for (i in 1..times) for (b in base) out.add(b.copy(i, times))
            count += out.sumOf { size(it) }
            if (count > MAX_ELEMENTS) throw Fail()
            return out
        }

        private fun element(): Node {
            val tok = name()
            if (tok != null) {
                val m = LOREM.matchEntire(tok)
                if (m != null) {
                    val words = m.groupValues[2].ifEmpty { "30" }.toIntOrNull() ?: throw Fail()
                    count++
                    return Node(null, null, emptyList(), emptyList(), null, lorem = words.coerceIn(1, 500))
                }
            }
            var tag = tok
            var base: List<Pair<String, String>> = emptyList()
            if (tag != null && syntax != Syntax.XML) {
                val a = ALIASES[tag]
                val short = TAG_ALIASES[tag]
                if (a != null) {
                    base = a.attrs
                    tag = a.tag
                } else if (short != null) {
                    tag = short
                }
            }
            if (tag != null && '$' !in tag && !validTag(tag, syntax)) throw Fail()
            var id: String? = null
            val classes = ArrayList<String>()
            val attrs = ArrayList<Pair<String, String?>>()
            var text: String? = null
            var selfClose = false
            loop@ while (true) {
                when (peek()) {
                    '#' -> {
                        pos++
                        id = name() ?: throw Fail()
                    }
                    '.' -> {
                        pos++
                        classes.add(name() ?: throw Fail())
                    }
                    '[' -> {
                        pos++
                        attrs.addAll(attributes())
                    }
                    '{' -> {
                        if (text != null) throw Fail()
                        pos++
                        text = braced()
                    }
                    '/' -> {
                        pos++
                        selfClose = true
                        break@loop
                    }
                    else -> break@loop
                }
            }
            // [class=a b] and [id=x] are the same as .a.b and #x.
            val rest = ArrayList<Pair<String, String?>>()
            for (a in attrs) {
                when (a.first) {
                    "class" -> a.second?.split(' ')?.filter { it.isNotEmpty() }?.let { classes.addAll(it) }
                    "id" -> if (id == null) id = a.second
                    else -> rest.add(a)
                }
            }
            val textOnly = tag == null && id == null && classes.isEmpty() && rest.isEmpty()
            if (textOnly && text == null) throw Fail()
            count++
            return Node(tag, id, classes, rest, text, textOnly = textOnly, selfClose = selfClose, base = base)
        }

        /** A tag, id or class name, with the `$` signs of numbering. */
        private fun name(): String? {
            val start = pos
            while (pos < s.length && (s[pos].isLetterOrDigit() || s[pos] in "-_:$@")) pos++
            return if (pos == start) null else s.substring(start, pos)
        }

        /** The text of `{...}`; braces inside it must come in pairs. */
        private fun braced(): String {
            val sb = StringBuilder()
            var depth = 0
            while (pos < s.length) {
                val c = s[pos]
                if (c == '{') depth++
                if (c == '}') {
                    if (depth == 0) break
                    depth--
                }
                sb.append(c)
                pos++
            }
            if (pos >= s.length) throw Fail()
            pos++
            return sb.toString()
        }

        private fun attributes(): List<Pair<String, String?>> {
            val out = ArrayList<Pair<String, String?>>()
            while (true) {
                while (peek() == ' ') pos++
                if (peek() == ']') {
                    pos++
                    return out
                }
                val key = name() ?: throw Fail()
                if (peek() != '=') {
                    out.add(key to null)
                    continue
                }
                pos++
                val q = peek()
                val value = if (q == '"' || q == '\'') {
                    pos++
                    val start = pos
                    while (pos < s.length && s[pos] != q) pos++
                    if (pos >= s.length) throw Fail()
                    s.substring(start, pos).also { pos++ }
                } else if (q == '{') {
                    // {expression} in JSX, with its braces and anything inside them.
                    val start = pos
                    var depth = 0
                    while (pos < s.length) {
                        if (s[pos] == '{') depth++
                        if (s[pos] == '}') {
                            depth--
                            if (depth == 0) {
                                pos++
                                break
                            }
                        }
                        pos++
                    }
                    if (depth != 0) throw Fail()
                    s.substring(start, pos)
                } else {
                    val start = pos
                    while (pos < s.length && s[pos] != ' ' && s[pos] != ']') pos++
                    s.substring(start, pos)
                }
                out.add(key to value)
            }
        }
    }

    // ------------------------------------------------------------------ writing it out

    private fun render(nodes: List<Node>, syntax: Syntax, tabStops: Boolean): String {
        // By default the cursor ends at the end of the whole text, so an empty element or attribute has no tab stop.
        // With [tabStops] each empty attribute and empty element is a place to fill in, numbered in the order written.
        var stop = 0
        fun next() = if (tabStops) "\${" + (++stop) + "}" else ""
        fun esc(v: String) = v.replace("\\", "\\\\").replace("$", "\\$").replace("}", "\\}")
        val xml = syntax == Syntax.XML
        val jsx = syntax == Syntax.JSX

        fun tagOf(n: Node, parent: String?): String {
            val t = n.tag
            if (t != null) {
                if (!validTag(t, syntax)) throw Fail()
                return t
            }
            return when {
                parent == "ul" || parent == "ol" || parent == "menu" -> "li"
                parent == "table" || parent == "tbody" || parent == "thead" || parent == "tfoot" -> "tr"
                parent == "tr" -> "td"
                parent == "select" || parent == "datalist" || parent == "optgroup" -> "option"
                parent == "colgroup" -> "col"
                !xml && parent != null && (parent in INLINE || parent == "p") -> "span"
                else -> "div"
            }
        }

        fun textOf(n: Node): String? = if (n.lorem != null) EmmetLorem.text(n.lorem, maxOf(1, n.index)) else n.text

        /** True if what is inside [n] fits on the line of its opening tag. */
        fun flat(n: Node, tag: String): Boolean {
            if (n.children.isEmpty()) return textOf(n)?.contains('\n') != true
            if (n.children.size != 1 || n.text != null) return false
            val c = n.children[0]
            if (c.isText) return textOf(c)?.contains('\n') != true
            val ct = tagOf(c, tag)
            return !xml && ct in INLINE && flat(c, ct)
        }

        fun attrName(k: String) = if (jsx) when (k) {
            "class" -> "className"
            "for" -> "htmlFor"
            else -> k
        } else k

        fun open(n: Node, tag: String, closed: Boolean): String {
            val sb = StringBuilder("<").append(tag)
            if (n.id != null) sb.append(" id=\"").append(esc(n.id!!)).append('"')
            if (n.classes.isNotEmpty()) {
                sb.append(' ').append(attrName("class")).append("=\"").append(esc(n.classes.joinToString(" "))).append('"')
            }
            // The attributes that come with the tag, then the written ones, which take the place of one of the same name.
            val written = ArrayList<Pair<String, String>>()
            written.addAll(if (n.base.isNotEmpty()) n.base else if (xml) emptyList() else DEFAULT_ATTRS[tag] ?: emptyList())
            for ((k, v) in n.attrs) {
                val at = written.indexOfFirst { it.first == k }
                if (at >= 0) written[at] = k to (v ?: "") else written.add(k to (v ?: ""))
            }
            for ((k, v) in written) {
                sb.append(' ').append(attrName(k))
                if (jsx && v.length > 1 && v.startsWith("{") && v.endsWith("}")) {
                    sb.append('=').append(esc(v))
                } else {
                    sb.append("=\"").append(if (v.isEmpty()) next() else esc(v)).append('"')
                }
            }
            if (closed) sb.append(if (xml) "/>" else " />") else sb.append('>')
            return sb.toString()
        }

        fun write(n: Node, parent: String?, sb: StringBuilder, indent: String) {
            if (n.isText) {
                sb.append(esc(textOf(n) ?: ""))
                return
            }
            val tag = tagOf(n, parent)
            val void = !xml && tag in VOID
            val closed = n.selfClose || (jsx && void)
            sb.append(open(n, tag, closed))
            if ((closed || void) && n.children.isEmpty() && n.text == null) return
            val t = n.text
            when {
                n.children.isEmpty() -> {
                    if (t == null) {
                        sb.append(next())
                    } else if ('\n' in t) {
                        for (line in t.split('\n')) sb.append('\n').append(indent).append('\t').append(esc(line))
                        sb.append('\n').append(indent)
                    } else {
                        sb.append(esc(t))
                    }
                }
                flat(n, tag) -> write(n.children[0], tag, sb, indent)
                else -> {
                    if (t != null) sb.append('\n').append(indent).append('\t').append(esc(t))
                    for (c in n.children) {
                        sb.append('\n').append(indent).append('\t')
                        write(c, tag, sb, "$indent\t")
                    }
                    sb.append('\n').append(indent)
                }
            }
            sb.append("</").append(tag).append('>')
        }

        val sb = StringBuilder()
        for ((i, n) in nodes.withIndex()) {
            if (i > 0) sb.append('\n')
            write(n, null, sb, "")
        }
        return sb.toString()
    }
}
