package com.whatcode.remote

import com.whatcode.lsp.LspCatalog
import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteDevSettingsTest {
    private val values = HashMap<String, Any?>()
    private val settings = RemoteDevSettings(object : ValueStore {
        override fun get(key: String): Any? = values[key]
        override fun put(key: String, value: Any?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    })
    private val c1 = "6f1c2b1e-0d1a-4d37-9a53-3f2c1d8e9a10"
    private val c2 = "0a5c6d0f-77b1-4c4f-8f0e-2d9a4b7c1e22"

    @Test fun everythingIsOffAndEmptyAtFirst() {
        assertFalse(settings.serverOn(c1, "gopls"))
        assertEquals("", settings.command(c1, "gopls"))
        assertTrue(values.isEmpty())
    }

    @Test fun aSwitchBelongsToOneServerOnOneConnection() {
        settings.setServerOn(c1, "gopls", true)
        assertTrue(settings.serverOn(c1, "gopls"))
        assertFalse(settings.serverOn(c2, "gopls"))
        assertFalse(settings.serverOn(c1, "clangd"))
        settings.setServerOn(c1, "gopls", false)
        assertTrue(values.isEmpty())
    }

    @Test fun aCommandIsOneLineOfText() {
        assertTrue(settings.setCommand(c1, "gopls", "  ~/go/bin/gopls serve  "))
        assertEquals("~/go/bin/gopls serve", settings.command(c1, "gopls"))
        assertFalse(settings.setCommand(c1, "gopls", "a\nb"))
        assertFalse(settings.setCommand(c1, "gopls", "x".repeat(301)))
        assertEquals("~/go/bin/gopls serve", settings.command(c1, "gopls"))
        assertTrue(settings.setCommand(c1, "gopls", "   "))
        assertEquals("", settings.command(c1, "gopls"))
    }

    @Test fun namesThatCouldMakeAStrangeKeyAreRefused() {
        settings.setServerOn("a.b", "gopls", true)
        settings.setServerOn(c1, "go pls", true)
        assertFalse(settings.setCommand("", "gopls", "x"))
        assertTrue(values.isEmpty())
        assertFalse(settings.serverOn("a.b", "gopls"))
    }

    @Test fun aSavedCommandThatIsNotOneLineIsNotGivenBack() {
        values[RemoteDevSettings.key(c1, "gopls", "cmd")] = "a\nb"
        assertEquals("", settings.command(c1, "gopls"))
    }

    @Test fun theKeysOfTheBackupAreOnlyOurOwn() {
        assertTrue(RemoteDevSettings.isSwitchKey(RemoteDevSettings.key(c1, "gopls", "on")))
        assertTrue(RemoteDevSettings.isCommandKey(RemoteDevSettings.key(c1, "gopls", "cmd")))
        assertFalse(RemoteDevSettings.isSwitchKey(RemoteDevSettings.key(c1, "gopls", "cmd")))
        assertFalse(RemoteDevSettings.isCommandKey("srv..gopls.cmd"))
        assertFalse(RemoteDevSettings.isSwitchKey("gopls.on"))
        assertFalse(RemoteDevSettings.isSwitchKey("srv.$c1.on"))
        assertFalse(RemoteDevSettings.isSwitchKey("srv.a b.gopls.on"))
    }

    @Test fun everyServerOfTheCatalogCanBeSwitchedOn() {
        for (def in LspCatalog.all) {
            settings.setServerOn(c1, def.id, true)
            assertTrue(def.id, settings.serverOn(c1, def.id))
            assertTrue(def.id, RemoteDevSettings.isSwitchKey(RemoteDevSettings.key(c1, def.id, "on")))
        }
    }
}
