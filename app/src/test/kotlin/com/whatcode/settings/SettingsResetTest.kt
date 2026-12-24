package com.whatcode.settings

import com.whatcode.assistant.AssistantSettings
import com.whatcode.lsp.LspServerSettings
import com.whatcode.remote.RemoteDevSettings
import com.whatcode.settings.sync.SyncSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsResetTest {

    private class MapStore : ValueStore {
        val map = HashMap<String, Any>()
        override fun get(key: String): Any? = map[key]
        override fun put(key: String, value: Any?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    @Test fun resetsOneLanguageServerOnly() {
        val store = MapStore()
        val s = LspServerSettings(store)
        for (id in listOf("a", "b")) {
            s.setEnabled(id, false)
            s.setStartTimeoutSeconds(id, 90)
            assertTrue(s.setInitOptions(id, "{}"))
            s.setFeature(id, LspServerSettings.Feature.HOVER, false)
        }
        s.reset("a")
        assertTrue(store.map.keys.none { it.startsWith("server.a.") })
        assertEquals(4, store.map.keys.count { it.startsWith("server.b.") })
    }

    @Test fun resetsOneRemoteConnectionOnly() {
        val s = RemoteDevSettings(MapStore())
        for (c in listOf("one", "two")) {
            s.setServerOn(c, "gopls", true)
            assertTrue(s.setCommand(c, "gopls", "/opt/gopls"))
        }
        s.reset("one", listOf("gopls"))
        assertFalse(s.serverOn("one", "gopls"))
        assertEquals("", s.command("one", "gopls"))
        assertTrue(s.serverOn("two", "gopls"))
        assertEquals("/opt/gopls", s.command("two", "gopls"))
    }

    @Test fun resetsSync() {
        val store = MapStore()
        val s = SyncSettings(store)
        s.enabled = true
        s.reset()
        assertTrue(store.map.isEmpty())
        assertFalse(s.enabled)
    }

    @Test fun checksModelNames() {
        assertTrue(AssistantSettings.isModel("a-model:1"))
        assertFalse(AssistantSettings.isModel("two words"))
        assertFalse(AssistantSettings.isModel(""))
        assertFalse(AssistantSettings.isModel("x".repeat(AssistantSettings.MAX_MODEL + 1)))
    }

    @Test fun checksTheExtractFolder() {
        assertNull(ApkSettings.extractFolderProblem(""))
        assertNotNull(ApkSettings.extractFolderProblem("relative/path"))
        assertNotNull(ApkSettings.extractFolderProblem("/" + "x".repeat(2000)))
        val file = File.createTempFile("extract", ".txt")
        try {
            assertNull(ApkSettings.extractFolderProblem(file.parentFile!!.path + "/not-there-yet"))
            assertNotNull(ApkSettings.extractFolderProblem(file.path))
            assertNotNull(ApkSettings.extractFolderProblem(file.path + "/below"))
        } finally {
            file.delete()
        }
    }
}
