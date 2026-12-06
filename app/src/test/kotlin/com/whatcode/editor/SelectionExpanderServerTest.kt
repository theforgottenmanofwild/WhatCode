package com.whatcode.editor

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The steps that a language server adds to the "expand selection" key: they take their place among the built-in steps,
 * and one that cannot be a step (it does not enclose the selection, or lies outside the text) is left out.
 */
class SelectionExpanderServerTest {

    private val kotlin = Highlighter.languageFor("Main.kt")
    private val text = "val m = max(a, b) + 1"
    private val at = text.indexOf("a,")
    private val call = SelectionExpander.Range(text.indexOf("max"), text.indexOf(" + 1"))

    /** Every selection reached from the cursor at [from] by pressing the key until nothing is left, as the text each selects. */
    private fun steps(vararg server: SelectionExpander.Range, from: Int = at): List<String> {
        val e = SelectionExpander()
        var a = from
        var b = from
        val out = ArrayList<String>()
        while (true) {
            val next = e.expand(text, a, b, kotlin, { false }, server.toList()) ?: return out
            a = next.start
            b = next.end
            out.add(text.substring(a, b))
        }
    }

    @Test
    fun withoutAServerTheStepsAreTheBuiltInOnes() {
        assertEquals(listOf("a", "a, b", "(a, b)", "val m = max(a, b) + 1"), steps())
    }

    @Test
    fun aStepOfAServerIsTakenWhereItIsTheSmallestBiggerOne() {
        assertEquals(listOf("a", "a, b", "(a, b)", "max(a, b)", "val m = max(a, b) + 1"), steps(call))
    }

    @Test
    fun theStepsAreTakenInOrderWhateverOrderTheServerListsThem() {
        val statement = SelectionExpander.Range(0, text.length)
        val arg = SelectionExpander.Range(text.indexOf("a,"), text.indexOf("a,") + 4)
        assertEquals(steps(call, statement, arg), steps(statement, arg, call))
        assertEquals(steps(call), steps(arg, call, statement))
    }

    @Test
    fun aStepThatDoesNotEncloseTheSelectionOrLiesOutsideTheTextIsLeftOut() {
        // Beside the cursor, past the end of the text, upside down, before the start: none of them can be a step.
        val bad = arrayOf(
            SelectionExpander.Range(0, 3), SelectionExpander.Range(5, 500),
            SelectionExpander.Range(9, 4), SelectionExpander.Range(-3, 6),
        )
        assertEquals(steps(), steps(*bad))
    }

    @Test
    fun aStepThatSaysWhatABuiltInStepSaysChangesNothing() {
        val inside = SelectionExpander.Range(text.indexOf("a, b"), text.indexOf("a, b") + 4)
        assertEquals(steps(), steps(inside, SelectionExpander.Range(0, text.length)))
    }

    @Test
    fun shrinkingGoesBackThroughTheStepsOfAServerToo() {
        val e = SelectionExpander()
        var now = SelectionExpander.Range(at, at)
        val taken = arrayListOf(now)
        while (true) {
            now = e.expand(text, now.start, now.end, kotlin, { false }, listOf(call)) ?: break
            taken.add(now)
        }
        assertEquals(true, call in taken)
        // Back to where it began, one step at a time.
        var back = taken.last()
        for (i in taken.size - 2 downTo 0) {
            back = e.shrink(back.start, back.end)!!
            assertEquals(taken[i], back)
        }
    }

    @Test
    fun aSelectionThatIsAlreadyInsideAStepOfAServerGrowsToIt() {
        // The key pressed again after the person selected the argument list by hand.
        val e = SelectionExpander()
        val args = text.indexOf("a, b")
        val next = e.expand(text, args, args + 4, kotlin, { false }, listOf(call))!!
        assertEquals("(a, b)", text.substring(next.start, next.end))
        val after = e.expand(text, next.start, next.end, kotlin, { false }, listOf(call))!!
        assertEquals("max(a, b)", text.substring(after.start, after.end))
    }
}
