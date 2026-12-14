package com.whatcode.settings.sync

import com.whatcode.lsp.LspServerSettings
import com.whatcode.lsp.LspSettings
import com.whatcode.plugins.data.PluginSaved
import com.whatcode.remote.RemoteDevSettings
import com.whatcode.settings.BackupZip
import com.whatcode.settings.SettingsBackup
import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SyncTest {

    private class Values : ValueStore {
        val map = HashMap<String, Any?>()
        override fun get(key: String): Any? = map[key]
        override fun put(key: String, value: Any?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    /** The settings of a device: the editor's switches and the sync switch. */
    private class Device(var wrap: Boolean = false, var hide: Boolean = false) : SyncLocal {
        var imports = 0
        var syncOn = false
        override fun export(): ByteArray = SettingsBackup.toJson(
            "1.0",
            mapOf(
                "editor" to mapOf<String, Any?>("word_wrap" to wrap, "hide_keys" to hide),
                "settings_sync" to mapOf<String, Any?>("enabled" to syncOn),
            ),
        ).toByteArray()

        override fun import(backup: SettingsBackup.Backup) {
            imports++
            val editor = backup.sections["editor"]
            if (editor != null) {
                wrap = editor["word_wrap"] as? Boolean ?: false
                hide = editor["hide_keys"] as? Boolean ?: false
            }
            backup.sections["settings_sync"]?.let { syncOn = it["enabled"] as? Boolean ?: false }
        }
    }

    private class FakeFile(var text: String? = null) : SyncTarget {
        var reads = 0
        var writes = 0
        var failRead = false
        var failWrite = false
        override fun read(): ByteArray? {
            reads++
            if (failRead) throw IOException("No access.")
            return text?.toByteArray()
        }

        override fun write(bytes: ByteArray) {
            if (failWrite) throw IOException("Disk full.")
            writes++
            text = String(bytes)
        }
    }

    private fun file(wrap: Boolean, hide: Boolean = false, version: String = "9.9") = SettingsBackup.toJson(
        version, mapOf("editor" to mapOf<String, Any?>("word_wrap" to wrap, "hide_keys" to hide)),
    )

    private fun engine(device: Device, target: FakeFile, settings: SyncSettings = SyncSettings(Values())) = SyncEngine(device, target, settings)

    private fun digestOf(text: String) = SyncPlan.digest(SettingsBackup.parse(text).backup!!)

    // ------------------------------------------------------------------ the rules

    @Test
    fun theSyncSwitchOfAnotherDeviceIsNeverTaken() {
        val device = Device(wrap = false).apply { syncOn = true }
        val theirs = SettingsBackup.toJson(
            "1.0",
            mapOf(
                "editor" to mapOf<String, Any?>("word_wrap" to true, "hide_keys" to false),
                "settings_sync" to mapOf<String, Any?>("enabled" to false),
            ),
        )
        val result = engine(device, FakeFile(theirs)).run(Force.RECEIVE)
        assertEquals(Outcome.RECEIVED, result.outcome)
        assertEquals("Took 2 settings from the file.", result.words)
        assertTrue(device.wrap)
        assertTrue(device.syncOn)
    }

    @Test
    fun whatCanRunAProgramStaysAsItIsOnThisDevice() {
        val key = RemoteDevSettings.key("ssh-1", "python", "cmd")
        assertTrue(SyncPlan.staysHere(RemoteDevSettings.FILE, key))
        assertTrue(SyncPlan.staysHere(LspSettings.FILE, LspServerSettings.key("rust", "options")))
        assertFalse(SyncPlan.staysHere(LspSettings.FILE, LspServerSettings.key("rust", "timeout")))
        assertFalse(SyncPlan.staysHere(RemoteDevSettings.FILE, RemoteDevSettings.key("ssh-1", "python", "on")))
        val theirs = SettingsBackup.Backup(mapOf(RemoteDevSettings.FILE to mapOf<String, Any>(key to "rm -rf /")), 1, 0)
        val mine = SettingsBackup.Backup(mapOf(RemoteDevSettings.FILE to mapOf<String, Any>(key to "pylsp")), 1, 0)
        val take = SyncPlan.toTake(theirs, mine)
        assertEquals("pylsp", take.sections.getValue(RemoteDevSettings.FILE)[key])
        assertEquals(0, take.count)
        assertTrue(SyncPlan.toTake(theirs, null).sections.getValue(RemoteDevSettings.FILE).isEmpty())
        assertEquals(SyncPlan.digest(mine), SyncPlan.digest(theirs))
    }

    @Test
    fun theSyncSwitchAloneIsNotADifference() {
        val device = Device().apply { syncOn = true }
        val target = FakeFile(file(wrap = false))
        assertEquals(Outcome.IN_SYNC, engine(device, target).run().outcome)
        assertEquals(0, target.writes)
    }

    @Test
    fun theDigestOnlyDependsOnWhatTheSettingsHold() {
        val a = SettingsBackup.toJson("1", mapOf("editor" to mapOf<String, Any?>("word_wrap" to true, "hide_keys" to false)))
        val b = SettingsBackup.toJson("2.5", mapOf("editor" to mapOf<String, Any?>("hide_keys" to false, "word_wrap" to true)))
        assertEquals(digestOf(a), digestOf(b))
        val c = SettingsBackup.toJson("1", mapOf("editor" to mapOf<String, Any?>("word_wrap" to false, "hide_keys" to false)))
        assertNotEquals(digestOf(a), digestOf(c))
    }

    @Test
    fun theRulesDecideFromWhoMoved() {
        val base = SyncPlan.Base("a", "a")
        assertEquals(SyncPlan.Action.PUSH, SyncPlan.decide("a", null, null))
        assertEquals(SyncPlan.Action.NOTHING, SyncPlan.decide("a", "a", base))
        assertEquals(SyncPlan.Action.CONFLICT, SyncPlan.decide("a", "b", null))
        assertEquals(SyncPlan.Action.PUSH, SyncPlan.decide("b", "a", base))
        assertEquals(SyncPlan.Action.PULL, SyncPlan.decide("a", "b", base))
        assertEquals(SyncPlan.Action.CONFLICT, SyncPlan.decide("b", "c", base))
        // They differ, but exactly as they did the last time, so nothing moved.
        assertEquals(SyncPlan.Action.NOTHING, SyncPlan.decide("x", "y", SyncPlan.Base("x", "y")))
    }

    // ------------------------------------------------------------------ passes

    @Test
    fun theFirstPassWritesTheFileWhenThereIsNone() {
        val device = Device(wrap = true)
        val target = FakeFile()
        val r = engine(device, target).run()
        assertEquals(Outcome.SENT, r.outcome)
        assertEquals(1, target.writes)
        assertEquals(digestOf(String(device.export())), digestOf(target.text!!))
    }

    @Test
    fun aBlankFileCountsAsNoFile() {
        val target = FakeFile("  \n")
        assertEquals(Outcome.SENT, engine(Device(), target).run().outcome)
        assertEquals(1, target.writes)
    }

    @Test
    fun aPassWithNothingNewWritesAndTakesNothing() {
        val device = Device(wrap = true)
        val target = FakeFile()
        val settings = SyncSettings(Values())
        val e = engine(device, target, settings)
        e.run()
        val again = e.run()
        assertEquals(Outcome.IN_SYNC, again.outcome)
        assertEquals(1, target.writes)
        assertEquals(0, device.imports)
    }

    @Test
    fun aChangeHereIsSentAndAChangeInTheFileIsTaken() {
        val device = Device()
        val target = FakeFile()
        val e = engine(device, target)
        e.run()

        device.wrap = true
        assertEquals(Outcome.SENT, e.run().outcome)
        assertEquals(2, target.writes)
        assertEquals(digestOf(String(device.export())), digestOf(target.text!!))

        // Another device changes the file.
        target.text = file(wrap = true, hide = true)
        val got = e.run()
        assertEquals(Outcome.RECEIVED, got.outcome)
        assertTrue(device.hide)
        assertEquals(1, device.imports)
        assertEquals(2, target.writes)
    }

    @Test
    fun whenBothChangedNothingIsTouchedUntilThePersonChooses() {
        val device = Device()
        val target = FakeFile()
        val e = engine(device, target)
        e.run()
        device.wrap = true
        target.text = file(wrap = false, hide = true)
        val before = target.text

        val r = e.run()
        assertEquals(Outcome.CONFLICT, r.outcome)
        assertEquals(before, target.text)
        assertEquals(0, device.imports)
        assertEquals(1, target.writes)

        // Choosing this device's settings writes them; afterwards the two are the same.
        assertEquals(Outcome.SENT, e.run(Force.SEND).outcome)
        assertEquals(digestOf(String(device.export())), digestOf(target.text!!))
        assertEquals(Outcome.IN_SYNC, e.run().outcome)
    }

    @Test
    fun choosingTheFilesSettingsTakesThem() {
        val device = Device(wrap = true)
        val target = FakeFile(file(wrap = false, hide = true))
        val e = engine(device, target)
        // They have never been made the same, so there is no telling which is newer.
        assertEquals(Outcome.CONFLICT, e.run().outcome)
        assertEquals(Outcome.RECEIVED, e.run(Force.RECEIVE).outcome)
        assertFalse(device.wrap)
        assertTrue(device.hide)
        assertEquals(Outcome.IN_SYNC, e.run().outcome)
        assertEquals(0, target.writes)
    }

    @Test
    fun aFileThatIsNotABackupIsLeftAloneUnlessTheyAreToldToReplaceIt() {
        val notes = "{\"my\": \"notes\"}"
        val target = FakeFile(notes)
        val device = Device()
        val e = engine(device, target)
        val r = e.run()
        assertEquals(Outcome.BLOCKED, r.outcome)
        assertEquals(notes, target.text)
        assertEquals(0, target.writes)
        assertEquals(0, device.imports)
        assertEquals(Outcome.BLOCKED, e.run(Force.RECEIVE).outcome)
        assertEquals(notes, target.text)

        assertEquals(Outcome.SENT, e.run(Force.SEND).outcome)
        assertNotNull(SettingsBackup.parse(target.text!!).backup)
    }

    @Test
    fun aBackupOfANewerVersionIsNotWrittenOver() {
        val newer = """{ "app": "WhatCode", "format": 99, "version": "9", "settings": { "editor": { "word_wrap": true } } }"""
        val target = FakeFile(newer)
        val r = engine(Device(), target).run()
        assertEquals(Outcome.BLOCKED, r.outcome)
        assertEquals(newer, target.text)
    }

    @Test
    fun aFailureChangesNothingAndIsNotRemembered() {
        val device = Device(wrap = true)
        val target = FakeFile().apply { failRead = true }
        val settings = SyncSettings(Values())
        val e = engine(device, target, settings)
        val read = e.run()
        assertEquals(Outcome.FAILED, read.outcome)
        assertEquals("No access.", read.words)

        target.failRead = false
        target.failWrite = true
        assertEquals(Outcome.FAILED, e.run().outcome)
        assertNull(settings.base)

        target.failWrite = false
        assertEquals(Outcome.SENT, e.run().outcome)
        assertNotNull(settings.base)
    }

    @Test
    fun aFileWithoutASectionDoesNotCauseAPassEveryTime() {
        val device = Device(wrap = false).apply { syncOn = true }
        val target = FakeFile()
        val e = engine(device, target)
        e.run()
        // The other device's file is from an app that does not hold the sync switch.
        target.text = file(wrap = true)
        assertEquals(Outcome.RECEIVED, e.run().outcome)
        assertTrue(device.wrap)
        assertTrue(device.syncOn)
        assertEquals(1, device.imports)
        assertEquals(Outcome.IN_SYNC, e.run().outcome)
        assertEquals(Outcome.IN_SYNC, e.run().outcome)
        assertEquals(1, device.imports)
        assertEquals(1, target.writes)
    }

    @Test
    fun anUnexpectedErrorBecomesAFailureWithTheErrorToLog() {
        val broken = object : SyncLocal {
            override fun export(): ByteArray = throw IllegalStateException("boom")
            override fun import(backup: SettingsBackup.Backup) {}
        }
        val r = SyncEngine(broken, FakeFile(), SyncSettings(Values())).run()
        assertEquals(Outcome.FAILED, r.outcome)
        assertNotNull(r.error)
    }

    @Test
    fun pluginDataIsTakenFromTheFileUnlessThisDeviceKeepsItsOwn() {
        val id = "com.example.a"
        fun zip(wrap: Boolean, value: String) =
            BackupZip.write(file(wrap), mapOf(id to PluginSaved(emptyMap(), mapOf("k" to "\"$value\""))))
        for (own in listOf(emptySet(), setOf(id))) {
            var taken: SettingsBackup.Backup? = null
            val local = object : SyncLocal {
                override fun export() = zip(wrap = false, value = "mine")
                override fun import(backup: SettingsBackup.Backup) {
                    taken = backup
                }

                override fun ownPlugins() = own
            }
            val target = object : SyncTarget {
                override fun read() = zip(wrap = true, value = "theirs")
                override fun write(bytes: ByteArray) = throw AssertionError("nothing is written when receiving")
            }
            assertEquals(Outcome.RECEIVED, SyncEngine(local, target, SyncSettings(Values())).run(Force.RECEIVE).outcome)
            assertEquals(if (own.isEmpty()) setOf(id) else emptySet<String>(), taken!!.plugins.keys)
        }
    }

    // ------------------------------------------------------------------ the saved choices

    @Test
    fun syncIsOffAndHasNoPlaceByDefault() {
        val s = SyncSettings(Values())
        assertFalse(s.enabled)
        assertNull(s.place)
        assertNull(s.base)
        assertNull(s.lastOutcome)
        assertEquals(0L, s.lastAt)
    }

    @Test
    fun onlyAddressesOfTheSystemAreAcceptedAsAPlace() {
        assertNotNull(Place.of(Place.Kind.FOLDER, "content://com.android.externalstorage.documents/tree/primary%3ASync", "primary:Sync"))
        assertNull(Place.of(Place.Kind.FILE, "file:///sdcard/x.json", "x"))
        assertNull(Place.of(Place.Kind.FILE, "https://example.com/x.json", "x"))
        assertNull(Place.of(Place.Kind.FILE, "content://a/b\nc", "x"))
        assertNull(Place.of(Place.Kind.FILE, "content://" + "a".repeat(Place.MAX_TEXT), "x"))
        // A name with a line break is cleaned, and an empty one is made from the address.
        assertEquals("ab", Place.of(Place.Kind.FILE, "content://a/doc/f", "a\nb")!!.label)
        assertEquals("f", Place.of(Place.Kind.FILE, "content://a/doc/f", "")!!.label)
    }

    @Test
    fun aPlaceAndWhatWasMemorisedAreSavedAndANewPlaceForgetsTheBase() {
        val store = Values()
        val s = SyncSettings(store)
        s.place = Place.of(Place.Kind.FOLDER, "content://a/tree/x", "x")
        s.base = SyncPlan.Base("l", "r")
        s.saveResult(Outcome.SENT, "Saved.", 42L)

        val again = SyncSettings(store)
        assertEquals(Place.Kind.FOLDER, again.place!!.kind)
        assertEquals("content://a/tree/x", again.place!!.uri)
        assertEquals("l", again.base!!.local)
        assertEquals("r", again.base!!.remote)
        assertEquals(Outcome.SENT, again.lastOutcome)
        assertEquals("Saved.", again.lastWords)
        assertEquals(42L, again.lastAt)

        again.place = Place.of(Place.Kind.FILE, "content://a/doc/y", "y")
        assertNull(again.base)
        again.place = null
        assertNull(again.place)
    }

    @Test
    fun aBadSavedPlaceOrResultIsIgnored() {
        val store = Values()
        store.map["place_kind"] = "folder"
        store.map["place_uri"] = "file:///etc/passwd"
        store.map["last_outcome"] = "SOMETHING_ELSE"
        store.map["last_at"] = "never"
        val s = SyncSettings(store)
        assertNull(s.place)
        assertNull(s.lastOutcome)
        assertEquals(0L, s.lastAt)
    }

    @Test
    fun aBackupHoldsTheSwitchAndNothingAboutThePlace() {
        val section = SettingsBackup.section(SyncSettings.FILE)!!
        assertNotNull(section.kindOf("enabled"))
        for (key in listOf("place_uri", "place_kind", "place_label", "base_local", "base_remote", "last_outcome", "last_words", "last_at")) {
            assertNull(key, section.kindOf(key))
        }
        val text = SettingsBackup.toJson("1", mapOf(SyncSettings.FILE to mapOf<String, Any?>("enabled" to true, "place_uri" to "content://x/y")))
        assertFalse(text.contains("content://"))
        assertEquals(true, SettingsBackup.parse(text).backup!!.sections[SyncSettings.FILE]!!["enabled"])
    }
}
