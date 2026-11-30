package com.whatcode.editor.snippets

/**
 * The filler text of the Emmet words `lorem` and `lipsum`: `p>lorem10` is a paragraph of ten words. There is no
 * chance in it, so the same abbreviation always gives the same text, and each copy of a repeated element gets other
 * words than the one before. Plain logic, no Android.
 */
object EmmetLorem {

    private val WORDS = (
        "lorem ipsum dolor sit amet consectetur adipisicing elit sed do eiusmod tempor incididunt ut labore et dolore " +
            "magna aliqua ut enim ad minim veniam quis nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo " +
            "consequat duis aute irure dolor in reprehenderit in voluptate velit esse cillum dolore eu fugiat nulla " +
            "pariatur excepteur sint occaecat cupidatat non proident sunt in culpa qui officia deserunt mollit anim id est laborum"
        ).split(' ')

    /** How many words the sentences have, one after the other. */
    private val LENGTHS = intArrayOf(8, 11, 9, 13, 10)

    /** How far the words of one copy start after the words of the one before. */
    private const val STEP = 13

    /** [count] words in sentences, for copy number [copy] (1 is the first). The first copy starts with "Lorem ipsum". */
    fun text(count: Int, copy: Int = 1): String {
        if (count <= 0) return ""
        val n = maxOf(copy, 1)
        val first = if (n == 1) 0 else ((n - 1) * STEP) % WORDS.size
        val sb = StringBuilder()
        var done = 0
        var sentence = 0
        while (done < count) {
            val length = minOf(LENGTHS[(sentence + n - 1) % LENGTHS.size], count - done)
            for (k in 0 until length) {
                var w = WORDS[(first + done + k) % WORDS.size]
                if (k == 0) w = w.replaceFirstChar { it.uppercaseChar() }
                if (k > 0) sb.append(' ')
                sb.append(w)
                if (length >= 11 && k == 5) sb.append(',')
            }
            sb.append('.')
            done += length
            sentence++
            if (done < count) sb.append(' ')
        }
        return sb.toString()
    }
}
