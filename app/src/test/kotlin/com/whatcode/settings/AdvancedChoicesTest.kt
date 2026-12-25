package com.whatcode.settings

import com.whatcode.adaptive.WindowSize
import com.whatcode.debug.DebugAdapter
import com.whatcode.lsp.LspTuning
import com.whatcode.plugins.runtime.LimitChoices
import com.whatcode.plugins.runtime.PluginCaps
import com.whatcode.plugins.runtime.PluginLimits
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class AdvancedChoicesTest {

    @After fun restoreWidths() {
        WindowSize.widths = WindowSize.Widths()
    }

    @Test fun defaultsMatchWhatIsUsedBeforeAnythingIsRead() {
        val lsp = LspTuning()
        assertEquals(Tweaks.LSP_MAX_CHARS.default, lsp.maxChars)
        assertEquals(Tweaks.LSP_SEND.default.toLong(), lsp.sendMs)
        assertEquals(Tweaks.LSP_CRASH_WINDOW.default * 1000L, lsp.crashWindowMs)
        val widths = WindowSize.Widths()
        assertEquals(Tweaks.SPLIT_FROM.default, widths.splitFrom)
        assertEquals(Tweaks.DOCK_FROM.default, widths.dockFrom)
        val caps = PluginCaps()
        assertEquals(Tweaks.PLUGIN_STACK.default, caps.stackKb)
        assertEquals(Tweaks.PLUGIN_MAX_TIME.default, caps.timeMs)
        assertEquals(Tweaks.PLUGIN_MAX_MEMORY.default, caps.memoryMb)
        assertEquals(Tweaks.PLUGIN_MAX_CALLS.default, caps.callsPerSecond)
    }

    @Test fun changedWidthsAreUsedAndTheNarrowestSidebarWins() {
        WindowSize.widths = WindowSize.Widths(splitFrom = 480, dockFrom = 700, dockMin = 400, dockMax = 300, dockPercent = 20)
        assertEquals(true, WindowSize.canSplit(480))
        assertEquals(true, WindowSize.docksSidebar(700, allowed = true))
        assertEquals(400, WindowSize.dockWidthDp(1000))
    }

    @Test fun eachDebuggerGetsItsOwnExceptionFilters() {
        assertEquals(listOf("uncaught"), DebugAdapter.PYTHON.exceptionFilters(Tweaks.BREAK_UNCAUGHT))
        assertEquals(listOf("raised", "uncaught"), DebugAdapter.PYTHON.exceptionFilters(Tweaks.BREAK_ALL))
        assertEquals(listOf("all", "uncaught"), DebugAdapter.NODE.exceptionFilters(Tweaks.BREAK_ALL))
        assertEquals(emptyList<String>(), DebugAdapter.NODE.exceptionFilters(Tweaks.BREAK_NONE))
    }

    @Test fun aHigherCapAllowsAHigherPluginLimit() {
        val choice = LimitChoices(memoryMb = 512)
        assertEquals(PluginLimits.DEFAULT.memoryMb, choice.resolve().memoryMb)
        val limits = choice.resolve(PluginCaps(memoryMb = 512, stackKb = 1024))
        assertEquals(512, limits.memoryMb)
        assertEquals(1024 * 1024L, limits.stackBytes)
    }
}
