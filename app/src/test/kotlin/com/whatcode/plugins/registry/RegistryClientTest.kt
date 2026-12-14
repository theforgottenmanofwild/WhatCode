package com.whatcode.plugins.registry

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Searching a registry while asking for as little of it as possible. */
class RegistryClientTest {

    private val registry = SampleRegistry()
    private var clock = 1_000_000L
    private val client = RegistryClient(registry) { clock }

    private fun ids(r: RegistryResults) = r.entries.map { it.id }

    private fun failure(block: () -> Unit): String = assertThrows(RegistryException::class.java) { block() }.message.orEmpty()

    @Test
    fun aSearchReadsTheIndexTheWordFilesOfWhatWasTypedAndOnlyTheEntryFilesThatHoldWhatItFound() {
        val found = client.search("todo")
        // Todo Board comes first: the word counts as much in both names, and the names are put in order.
        assertEquals(listOf("com.e.todo-board", "com.a.todo-lens"), ids(found))
        assertEquals(listOf("index.json", "search/to-1.json", "entries/0001.json", "entries/0002.json"), registry.asked)
        assertFalse(found.truncated)
        assertEquals("Use the internet", found.permissionTitles["net.fetch"])
    }

    @Test
    fun everyWordMustBeThereAndAWordTypedSoFarMatchesTheStartOfAWord() {
        assertEquals(listOf("com.a.todo-lens"), ids(client.search("todo lens")))
        assertEquals(listOf("com.a.todo-lens"), ids(client.search("TODO len")))
        assertEquals(listOf("com.b.word-count"), ids(client.search("word count")))
        assertEquals(listOf("com.b.word-count"), ids(client.search("cou")))
        assertEquals(emptyList<String>(), ids(client.search("todo word")))
        assertEquals(emptyList<String>(), ids(client.search("zzzz")))
    }

    @Test
    fun aPrefixWithSeveralFilesReadsAllOfThem() {
        client.search("count")
        assertEquals(listOf("index.json", "search/co-1.json", "search/co-2.json", "entries/0001.json"), registry.asked)
    }

    @Test
    fun anAnswerStopsAtTheFirstWordThatMatchesNothingWithoutReadingEntries() {
        assertEquals(emptyList<String>(), ids(client.search("zzzz todo")))
        assertEquals(listOf("index.json"), registry.asked)
        registry.asked.clear()
        assertEquals(emptyList<String>(), ids(client.search("todo xx")))
        assertTrue("no entry file is read for an empty answer", registry.asked.none { it.startsWith("entries/") })
    }

    @Test
    fun wordsOfOtherScriptsAreFoundThroughTheirOwnFile() {
        val found = client.search("日本語")
        assertEquals(listOf("com.f.kanji-tools"), ids(found))
        assertEquals("日本語ツール", found.entries[0].name)
        assertTrue(registry.asked.contains("search/x65e5-672c-1.json"))
    }

    @Test
    fun aSearchWithNothingToSearchForAsksForNothing() {
        assertEquals(0, client.search("").entries.size)
        assertEquals(0, client.search("a - b").entries.size)
        assertEquals(emptyList<String>(), registry.asked)
    }

    @Test
    fun whatWasReadIsKeptSoASecondSearchAsksForLess() {
        client.search("todo")
        registry.asked.clear()
        assertEquals(listOf("com.e.todo-board", "com.a.todo-lens"), ids(client.search("todo")))
        assertEquals(emptyList<String>(), registry.asked)
        client.search("lens")
        assertEquals("only the word file of the new word is read", listOf("search/le-1.json"), registry.asked)
    }

    @Test
    fun theIndexIsReadAgainAfterTenMinutesAndWhenForgotten() {
        client.search("todo")
        registry.asked.clear()
        clock += 9 * 60_000
        client.search("todo")
        assertEquals(emptyList<String>(), registry.asked)
        clock += 2 * 60_000
        client.search("todo")
        assertEquals("index.json", registry.asked.first())
        registry.asked.clear()
        client.forget()
        client.search("todo")
        assertEquals("index.json", registry.asked.first())
    }

    @Test
    fun browsingReadsTheIndexAndTheFirstFileOfEntriesInTheOrderOfTheirNames() {
        val found = client.browse()
        assertEquals(listOf("com.c.night-theme", "com.a.todo-lens", "com.b.word-count"), ids(found))
        assertTrue("there are more files", found.truncated)
        assertEquals(listOf("index.json", "entries/0001.json"), registry.asked)
    }

    @Test
    fun aListLongerThanThereIsRoomForSaysSoAndShowsTheBestMatches() {
        val many = (1..70).map { "com.x.p%02d".format(it) }
        val big = RegistryClient({ path, _ ->
            when (path) {
                "index.json" ->
                    """{"format":1,"count":70,"entries":[{"file":"entries/0001.json","first":"${many.first()}","count":70}],""" +
                        """"search":{"prefixLength":2,"prefixes":{"bu":["search/bu-1.json"]}},"versions":"versions/"}"""
                "search/bu-1.json" -> """{"format":1,"prefix":"bu","tokens":{"bulk":[${many.joinToString(",") { "\"$it\"" }}]}}"""
                "entries/0001.json" -> """{"format":1,"plugins":[${many.joinToString(",") { """{"id":"$it","repo":"x/${it.takeLast(3)}","name":"Plugin ${it.takeLast(2)}","tags":["bulk"]}""" }}]}"""
                else -> throw IOException("Not found.")
            }.toByteArray()
        })
        val found = big.search("bulk")
        assertEquals(RegistryClient.RESULT_LIMIT, found.entries.size)
        assertTrue(found.truncated)
        assertEquals("Plugin 01", found.entries.first().name)
    }

    @Test
    fun aPluginWhoseRepositoryCouldNotBeReadIsMarked() {
        val found = client.search("helper")
        assertEquals(listOf("com.g.old-helper"), ids(found))
        assertTrue(found.entries[0].stale)
        assertEquals(listOf("index.json", "search/he-1.json", "entries/0003.json"), registry.asked)
    }

    @Test
    fun theVersionsOfAPluginAreReadWhenItIsOpened() {
        val lens = client.search("lens").entries.single()
        registry.asked.clear()
        val versions = client.versions(lens)
        assertEquals(listOf("v2.0.0-beta.1", "v1.2.0", "v1.1.0"), versions.map { it.tag })
        assertEquals(listOf("versions/com.a.todo-lens.json"), registry.asked)
        assertEquals(listOf("pre-release", "2026-12-01"), versions[0].marks(lens.tag))
        assertEquals(listOf("newest", "2026-11-20"), versions[1].marks(lens.tag))
        val blame = client.search("blame").entries.single()
        assertEquals(listOf("tag"), client.versions(blame)[0].marks(blame.tag).filter { it != "newest" })
    }

    @Test
    fun noNetworkSaysSoAndTheNextTryAsksAgain() {
        registry.offline = true
        assertTrue(failure { client.search("todo") }.startsWith("The plugin list could not be read. No network."))
        assertTrue(failure { client.browse() }.contains("No network."))
        registry.offline = false
        assertEquals(2, client.search("todo").entries.size)
    }

    @Test
    fun aFileThatCannotBeReadIsAnErrorWithWordsNotACrash() {
        val broken = RegistryClient({ path, _ -> (if (path == "index.json") SampleRegistry.text(path)!! else "{ not json").toByteArray() })
        assertTrue(failure { broken.search("todo") }.contains("not valid JSON"))
        val wrongPlace = RegistryClient({ path, _ ->
            (if (path == "search/to-1.json") SampleRegistry.text("search/te-1.json")!! else SampleRegistry.text(path)!!).toByteArray()
        })
        assertEquals("a word file for another prefix holds nothing", emptyList<String>(), wrongPlace.search("todo").entries.map { it.id })
        val swapped = RegistryClient({ path, _ ->
            (if (path == "versions/com.a.todo-lens.json") SampleRegistry.text("versions/com.d.git-blame.json")!! else SampleRegistry.text(path)!!).toByteArray()
        })
        val lens = swapped.search("lens").entries.single()
        assertTrue(failure { swapped.versions(lens) }.contains("another plugin"))
    }

    @Test
    fun aFileLargerThanTheCapIsRefusedBeforeItIsUsed() {
        val cap = RegistryFiles.MAX_FILE_BYTES
        val seen = ArrayList<Int>()
        val big = RegistryClient({ path, maxBytes ->
            seen.add(maxBytes)
            if (path == "index.json") throw IOException("The file is too large.")
            ByteArray(0)
        })
        assertTrue(failure { big.search("todo") }.contains("too large"))
        assertEquals(listOf(cap), seen)
    }

    @Test
    fun aRegistryNewerThanTheAppSaysToUpdate() {
        val newer = RegistryClient({ _, _ -> """{"format":2}""".toByteArray() })
        assertTrue(failure { newer.search("todo") }.contains("Update WhatCode"))
    }
}
