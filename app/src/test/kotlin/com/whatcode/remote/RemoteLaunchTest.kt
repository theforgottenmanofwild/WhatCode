package com.whatcode.remote

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteLaunchTest {
    @Test fun theUsualCommandIsQuotedWordByWord() {
        assertEquals("'gopls'", RemoteLaunch.program(listOf("gopls"), ""))
        assertEquals("'tsserver' '--stdio'", RemoteLaunch.program(listOf("tsserver", "--stdio"), "  "))
    }

    @Test fun aTypedCommandIsUsedAsTyped() {
        assertEquals("~/go/bin/gopls serve", RemoteLaunch.program(listOf("gopls"), " ~/go/bin/gopls serve "))
    }

    @Test fun theChannelRunsTheProgramInTheProjectUnderTheLoginShell() {
        assertEquals(
            "exec \"\${SHELL:-/bin/sh}\" -lc 'cd '\\''/srv/app'\\'' && exec '\\''gopls'\\'''",
            RemoteLaunch.execCommand("/srv/app", "'gopls'"),
        )
        assertEquals(
            "exec \"\${SHELL:-/bin/sh}\" -lc 'cd '\\''/srv/app'\\'' && FOO=1 gopls'",
            RemoteLaunch.execCommand("/srv/app", "FOO=1 gopls", replace = false),
        )
    }

    @Test fun aFolderWithAQuoteOrADollarStaysOneWord() {
        val command = RemoteLaunch.execCommand("/srv/it's \$HOME", "'gopls'")
        // The shell that reads this gets one script in single quotes; no part of the folder is left outside quotes.
        assertEquals(
            "exec \"\${SHELL:-/bin/sh}\" -lc 'cd '\\''/srv/it'\\''\\'\\'''\\''s \$HOME'\\'' && exec '\\''gopls'\\'''",
            command,
        )
    }

    @Test fun theLookupAsksTheLoginShellForTheProgram() {
        assertEquals("exec \"\${SHELL:-/bin/sh}\" -lc 'command -v '\\''gopls'\\'''", RemoteLaunch.lookupCommand("gopls"))
    }

    @Test fun theProgramToLookForIsTheFirstWordOfAPlainCommand() {
        assertEquals("gopls", RemoteLaunch.programWord(listOf("gopls", "serve"), ""))
        assertEquals("pyright-langserver", RemoteLaunch.programWord(listOf("x"), " pyright-langserver --stdio "))
        assertEquals("/opt/ls/bin/ls", RemoteLaunch.programWord(listOf("x"), "/opt/ls/bin/ls -x"))
        assertNull(RemoteLaunch.programWord(listOf("x"), "FOO=1 gopls"))
        assertNull(RemoteLaunch.programWord(listOf("x"), "\$HOME/bin/gopls"))
        assertNull(RemoteLaunch.programWord(listOf("x"), "~/go/bin/gopls"))
        assertNull(RemoteLaunch.programWord(listOf("x"), "gopls | tee log"))
        assertNull(RemoteLaunch.programWord(emptyList(), ""))
    }

    @Test fun theMissingProgramSaysWhatToDo() {
        val text = RemoteLaunch.missing("gopls", "build box")
        assertEquals(true, text.startsWith("gopls is not installed on build box"))
        assertEquals(true, "Language servers on a server" in text)
    }

    @Test fun aTerminalTypesCdAndEnter() {
        assertArrayEquals("cd '/srv/my app'\r".toByteArray(), RemoteLaunch.enterFolder("/srv/my app"))
        assertArrayEquals("cd '/a'\\''b'\r".toByteArray(), RemoteLaunch.enterFolder("/a'b"))
    }

    @Test fun aFolderThatCannotBeTypedSafelyIsRefused() {
        assertNull(RemoteLaunch.enterFolder(""))
        assertNull(RemoteLaunch.enterFolder("/a\nrm -rf /"))
        assertNull(RemoteLaunch.enterFolder("/a\u0003b"))
    }
}
