package com.whatcode.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugAdapterTest {

    @Test
    fun picksTheDebuggerByTheFileName() {
        assertEquals(DebugAdapter.PYTHON, DebugAdapter.forFile("/a/b.py"))
        assertEquals(DebugAdapter.NODE, DebugAdapter.forFile("/a/b.MJS"))
        assertNull(DebugAdapter.forFile("/a.py/readme"))
        assertNull(DebugAdapter.forFile("/a/b.ts"))
    }

    @Test
    fun readsThePortNodeListensOn() {
        assertEquals(41234, DebugAdapter.port("Debug server listening at 127.0.0.1:41234\r"))
        assertNull(DebugAdapter.port("Something else 127.0.0.1:41234"))
    }

    @Test
    fun startsTheProgramInItsFolder() {
        for (adapter in DebugAdapter.values()) {
            val config = adapter.launch("/p/main", "/p")
            assertEquals("/p/main", config["program"])
            assertEquals("/p", config["cwd"])
        }
        assertEquals("pwa-node", DebugAdapter.NODE.launch("/p/a.js", "/p")["type"])
    }

    @Test
    fun checksTheNodeDownloadBeforeUnpackingIt() {
        val script = DebugAdapter.NODE.installScript(termux = true)
        assertTrue(script.startsWith("set -e\n"))
        assertTrue(script.indexOf("sha256sum -c") in 0 until script.indexOf("tar xzf"))
    }

    @Test
    fun usesThePackageManagerOfTheEnvironment() {
        assertTrue("pkg install -y python" in DebugAdapter.PYTHON.installScript(termux = true))
        assertTrue("apk add" in DebugAdapter.PYTHON.installScript(termux = false))
    }

    @Test
    fun uninstallRemovesOnlyTheDebugger() {
        assertTrue(DebugAdapter.NODE.removeScript().endsWith("/js-debug\""))
        assertTrue(DebugAdapter.PYTHON.removeScript().endsWith(" debugpy"))
    }
}
