package com.whatcode.editor.snippets

/**
 * Finding an Emmet abbreviation (see [HtmlAbbreviation] and [CssAbbreviation]) right before the cursor, for Tab to
 * expand: in HTML, XML and SVG anywhere, in .jsx and .tsx files only where markup can start (see [jsxPosition]), and
 * in CSS, SCSS and Less where a declaration can start. Plain logic, no Android.
 */
object Abbreviations {

    /** How far back the start of a CSS block is looked for, so Tab stays quick in a very big file. */
    private const val CSS_LOOK_BACK = 20_000

    /** The most lines, and the most characters in a line, of the preview [preview] gives. */
    const val PREVIEW_LINES = 8
    const val PREVIEW_WIDTH = 60

    /** An abbreviation that starts at [start] and ends at the cursor, and the snippet [body] it turns into. */
    class Hit(val start: Int, val body: String)

    /** The languages abbreviations work in. */
    fun isHtml(langName: String) = langName == "HTML"
    fun isXml(langName: String) = langName == "XML" || langName == "SVG"
    private fun isScript(langName: String) = langName == "JavaScript" || langName == "TypeScript"

    /** True for a file name whose JavaScript or TypeScript holds JSX. */
    fun isJsxFile(fileName: String): Boolean {
        val n = fileName.lowercase()
        return n.endsWith(".jsx") || n.endsWith(".tsx")
    }
    fun isCss(langName: String) = langName == "CSS" || langName == "SCSS" || langName == "Less"

    /**
     * The abbreviation before the cursor in a file of the language [langName], or null. Nothing may be selected.
     * [jsxFile] says the JavaScript or TypeScript file is a .jsx or .tsx one; in any other script nothing expands.
     * [cursor] says where the cursor goes in markup: the end of it, or its first empty place (CSS always keeps its one place).
     */
    fun trigger(
        t: CharSequence, selStart: Int, selEnd: Int, langName: String, jsxFile: Boolean = false,
        cursor: AbbreviationCursor = AbbreviationCursor.END,
    ): Hit? {
        if (selStart != selEnd || selStart <= 0 || selStart > t.length) return null
        // The abbreviation must end at the cursor: the next character is not part of a word.
        if (selStart < t.length && (t[selStart].isLetterOrDigit() || t[selStart] == '_')) return null
        return when {
            isHtml(langName) -> markup(t, selStart, HtmlAbbreviation.Syntax.HTML, cursor)
            isXml(langName) -> markup(t, selStart, HtmlAbbreviation.Syntax.XML, cursor)
            jsxFile && isScript(langName) -> markup(t, selStart, HtmlAbbreviation.Syntax.JSX, cursor)
            isCss(langName) -> css(t, selStart)
            else -> null
        }
    }

    /**
     * What Tab would put in, as plain lines for the small hint above the cursor, or null for no hint. In HTML, XML
     * and SVG a hint shows only where a tag can start (the start of a line or right after a tag), so a word of a
     * sentence that is also a tag name, such as "form" or "link", does not bring one up. A long preview is cut.
     */
    fun preview(
        t: CharSequence, selStart: Int, selEnd: Int, langName: String, jsxFile: Boolean = false,
        cursor: AbbreviationCursor = AbbreviationCursor.END,
    ): String? {
        val hit = trigger(t, selStart, selEnd, langName, jsxFile, cursor) ?: return null
        if ((isHtml(langName) || isXml(langName)) && !startsTag(t, hit.start)) return null
        val lines = SnippetBody.parse(hit.body, "", "  ").text.lines()
        val shown = lines.take(PREVIEW_LINES).map { if (it.length > PREVIEW_WIDTH) it.take(PREVIEW_WIDTH - 1) + "\u2026" else it }
        return (if (lines.size > PREVIEW_LINES) shown + "\u2026" else shown).joinToString("\n")
    }

    /** True if only indentation, or the end of a tag, comes before [pos] on its line. */
    private fun startsTag(t: CharSequence, pos: Int): Boolean {
        var i = pos - 1
        if (i >= 0 && t[i] == '>') return true
        while (i >= 0 && (t[i] == ' ' || t[i] == '\t')) i--
        return i < 0 || t[i] == '\n' || t[i] == '\r'
    }

    private fun markup(t: CharSequence, cursor: Int, syntax: HtmlAbbreviation.Syntax, place: AbbreviationCursor): Hit? {
        // Back over the abbreviation. White space only ends it outside {text} and [attributes].
        var start = cursor
        var braces = 0
        var brackets = 0
        val limit = maxOf(0, cursor - HtmlAbbreviation.MAX_LENGTH)
        while (start > limit) {
            val c = t[start - 1]
            if (c == '\n' || c == '\r') break
            when (c) {
                '}' -> braces++
                '{' -> if (braces > 0) braces-- else return null
                ']' -> brackets++
                '[' -> if (brackets > 0) brackets-- else return null
            }
            if (braces == 0 && brackets == 0 && (c == ' ' || c == '\t' || c == '<')) break
            start--
        }
        if (start == cursor || braces != 0 || brackets != 0) return null
        var abbr = t.subSequence(start, cursor).toString()
        // Right after the end of a tag, such as <p>ul>li, the abbreviation starts after that tag.
        if (start > 0 && t[start - 1] == '<') {
            val gt = abbr.indexOf('>')
            if (gt < 0) return null
            start += gt + 1
            abbr = abbr.substring(gt + 1)
        } else {
            // The end of a tag that has attributes: <div class="a">ul
            val quoted = maxOf(abbr.lastIndexOf("\">"), abbr.lastIndexOf("'>"))
            if (quoted >= 0 && !abbr.startsWith("[") && abbr.indexOf('[').let { it < 0 || it > quoted }) {
                start += quoted + 2
                abbr = abbr.substring(quoted + 2)
            }
        }
        if (abbr.isEmpty() || insideTag(t, start)) return null
        if (syntax == HtmlAbbreviation.Syntax.JSX && !jsxPosition(t, start)) return null
        val body = HtmlAbbreviation.expand(abbr, syntax, place == AbbreviationCursor.STOPS) ?: return null
        return Hit(start, body)
    }

    /**
     * True if markup can start at [pos] in a script: at the start of a line, or after `(`, `>`, `=`, `?`, `:`, `&`,
     * `|` or the word `return`. So `i` in `for (let i = 0; i` is a variable, and `i` after `return ` is a tag.
     */
    private fun jsxPosition(t: CharSequence, pos: Int): Boolean {
        var i = pos - 1
        while (i >= 0 && (t[i] == ' ' || t[i] == '\t')) i--
        if (i < 0 || t[i] == '\n' || t[i] == '\r') return true
        if (t[i] in "(>=?:&|") return true
        return i >= 5 && t.subSequence(i - 5, i + 1).toString() == "return" &&
            (i == 5 || !(t[i - 6].isLetterOrDigit() || t[i - 6] == '_'))
    }

    /** True if [pos] is inside a tag, such as between the attributes of `<a href="x" |`. */
    private fun insideTag(t: CharSequence, pos: Int): Boolean {
        var i = pos - 1
        val limit = maxOf(0, pos - 2000)
        while (i >= limit) {
            when (t[i]) {
                '>' -> return false
                '<' -> return true
            }
            i--
        }
        return false
    }

    private fun css(t: CharSequence, cursor: Int): Hit? {
        var start = cursor
        while (start > 0 && start > cursor - 40) {
            val c = t[start - 1]
            if (c.isLetterOrDigit() || c == '-' || c == '.' || c == '#' || c == ':') start-- else break
        }
        if (start == cursor) return null
        // Only where a declaration can start: after the indentation, a { or a ;
        var b = start - 1
        while (b >= 0 && (t[b] == ' ' || t[b] == '\t')) b--
        if (b >= 0 && t[b] != '\n' && t[b] != '\r' && t[b] != '{' && t[b] != ';') return null
        if (!insideBlock(t, start)) return null
        val body = CssAbbreviation.expand(t.subSequence(start, cursor).toString()) ?: return null
        return Hit(start, body)
    }

    /** True if [pos] is inside a { } block, found by looking back no further than [CSS_LOOK_BACK] characters. */
    private fun insideBlock(t: CharSequence, pos: Int): Boolean {
        var depth = 0
        var i = pos - 1
        val limit = maxOf(0, pos - CSS_LOOK_BACK)
        while (i >= limit) {
            when (t[i]) {
                '}' -> depth++
                '{' -> if (depth == 0) return true else depth--
            }
            i--
        }
        return false
    }
}
