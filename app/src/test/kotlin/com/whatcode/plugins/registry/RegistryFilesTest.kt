package com.whatcode.plugins.registry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading the files of a registry, which come from outside: what is accepted, left out, cut, and refused. */
class RegistryFilesTest {

    private fun failure(block: () -> Unit): String = assertThrows(RegistryException::class.java) { block() }.message.orEmpty()

    private val minimal =
        """{"format":1,"count":1,"entries":[{"file":"entries/0001.json","first":"com.a.b","count":1}],""" +
            """"search":{"prefixLength":2,"prefixes":{"ab":["search/ab-1.json"]}},"versions":"versions/"}"""

    private fun index(from: String, to: String): String {
        assertTrue(from, minimal.contains(from))
        return minimal.replace(from, to)
    }

    private fun plugin(id: String = "com.a.b", repo: String = "a/b", name: String = "Name", more: String = "") =
        """{"id":"$id","repo":"$repo","name":"$name"$more}"""

    private fun file(vararg plugins: String) = """{"format":1,"plugins":[${plugins.joinToString(",")}]}"""

    // ---- the top-level file

    @Test
    fun theTopLevelFileOfTheGeneratorIsRead() {
        val index = RegistryFiles.index(SampleRegistry.text("index.json")!!)
        assertEquals(7, index.count)
        assertEquals(listOf("entries/0001.json", "entries/0002.json", "entries/0003.json"), index.entryFiles.map { it.file })
        assertEquals(listOf("com.a.todo-lens", "com.d.git-blame", "com.g.old-helper"), index.entryFiles.map { it.first })
        assertEquals(listOf("search/co-1.json", "search/co-2.json"), index.searchFiles["co"])
        assertEquals(listOf("search/x65e5-672c-1.json"), index.searchFiles["日本"])
        assertEquals("Read files", index.permissionTitles["fs.read"])
        assertEquals(29, index.permissionTitles.size)
        assertEquals("versions/", index.versionsFolder)
    }

    @Test
    fun anIdIsFoundInTheEntryFileThatStartsAtOrBeforeIt() {
        val index = RegistryFiles.index(SampleRegistry.text("index.json")!!)
        assertEquals("entries/0001.json", index.fileFor("com.a.todo-lens")?.file)
        assertEquals("entries/0001.json", index.fileFor("com.c.night-theme")?.file)
        assertEquals("entries/0002.json", index.fileFor("com.e.todo-board")?.file)
        assertEquals("entries/0003.json", index.fileFor("com.zzz.last")?.file)
        assertNull("before the first id of the first file", index.fileFor("com.a.aaa"))
    }

    @Test
    fun aNewerFormatSaysThatTheAppMustBeUpdated() {
        assertTrue(failure { RegistryFiles.index(index("\"format\":1", "\"format\":2")) }.contains("Update WhatCode"))
        assertTrue(failure { RegistryFiles.index(index("\"prefixLength\":2", "\"prefixLength\":3")) }.contains("newer version of WhatCode"))
    }

    @Test
    fun whatIsNotARegistryFileIsRefusedWithWords() {
        for (text in listOf("", "nope", "[]", "{}", """{"format":"1"}""", """{"format":0}""", "null", "1")) {
            val message = failure { RegistryFiles.index(text) }
            assertTrue("'$text' gave '$message'", message.contains("not valid JSON") || message.contains("not a plugin list file"))
        }
        assertEquals(7, RegistryFiles.index("\uFEFF" + SampleRegistry.text("index.json")).count)
    }

    @Test
    fun aFileThatIsNotInTheFolderItBelongsToIsRefused() {
        for (bad in listOf("entries/../x.json", "search/0001.json", "entries/0001.txt", "https://example.com/0001.json", "entries/a/b.json", "/entries/0001.json")) {
            assertTrue(bad, failure { RegistryFiles.index(index("entries/0001.json", bad)) }.contains("it should not"))
        }
        for (bad in listOf("versions", "Versions/", "../", "versions/x/", "http://x/")) {
            assertTrue(bad, failure { RegistryFiles.index(index("\"versions/\"", "\"$bad\"")) }.contains("not readable"))
        }
    }

    @Test
    fun entryFilesMustBeInOrderOfTheirFirstIds() {
        val one = """[{"file":"entries/0001.json","first":"com.a.b","count":1}]"""
        val back = """[{"file":"entries/0001.json","first":"com.b.b","count":1},{"file":"entries/0002.json","first":"com.a.a","count":1}]"""
        assertTrue(failure { RegistryFiles.index(index(one, back)) }.contains("not in order"))
        val same = """[{"file":"entries/0001.json","first":"com.a.a","count":1},{"file":"entries/0002.json","first":"com.a.a","count":1}]"""
        assertTrue(failure { RegistryFiles.index(index(one, same)) }.contains("not in order"))
        assertTrue(failure { RegistryFiles.index(index("\"first\":\"com.a.b\"", "\"first\":\"Not An Id\"")) }.contains("not readable"))
    }

    @Test
    fun searchFilesOfOtherFoldersAndPrefixesOfOtherLengthsAreDropped() {
        val text = index(
            """"ab":["search/ab-1.json"]""",
            """"ab":["search/ab-1.json","entries/0001.json","search/../x.json",5,null],"abc":["search/abc-1.json"],"a":["search/a-1.json"]""",
        )
        val found = RegistryFiles.index(text).searchFiles
        assertEquals(setOf("ab"), found.keys)
        assertEquals(listOf("search/ab-1.json"), found["ab"])
    }

    @Test
    fun theNumbersOfTheTopLevelFileAreCapped() {
        assertEquals(10_000_000, RegistryFiles.index(index("\"count\":1,\"entries", "\"count\":99999999999999,\"entries")).count)
        assertEquals(0, RegistryFiles.index(index("\"count\":1,\"entries", "\"count\":-5,\"entries")).count)
        val big = minimal.replace("\"first\":\"com.a.b\",\"count\":1", "\"first\":\"com.a.b\",\"count\":5000000")
        assertEquals(1_000, RegistryFiles.index(big).entryFiles[0].count)
    }

    // ---- files of entries

    @Test
    fun theEntriesOfTheGeneratorAreRead() {
        val plugins = RegistryFiles.entries(SampleRegistry.text("entries/0001.json")!!)
        assertEquals(listOf("com.a.todo-lens", "com.b.word-count", "com.c.night-theme"), plugins.map { it.id })
        val lens = plugins[0]
        assertEquals("a/todo-lens", lens.repo.slug)
        assertEquals("Todo Lens", lens.name)
        assertEquals("Ana", lens.author)
        assertEquals(listOf("todo", "lint"), lens.tags)
        assertEquals("1.2.0", lens.version)
        assertEquals("v1.2.0", lens.tag)
        assertFalse(lens.stale)
        assertFalse(lens.builds)
        assertEquals(listOf("editor.read", "ui.commands"), lens.permissions.map { it.name })
        assertEquals(listOf("open"), lens.permissions[0].scope)
        assertTrue(lens.permissions[0].strong)
        assertFalse(lens.permissions[0].optional)
        assertTrue("a slack permission can be turned off", plugins[1].permissions[0].optional)
        assertTrue(RegistryFiles.entries(SampleRegistry.text("entries/0002.json")!!)[0].builds)
        assertTrue(RegistryFiles.entries(SampleRegistry.text("entries/0003.json")!!)[0].stale)
    }

    @Test
    fun anEntryThatDoesNotFitIsLeftOutAndTheOthersStay() {
        val text = file(
            plugin(),
            plugin(id = "Bad Id"),
            plugin(id = "com.a.c", repo = "not a repo"),
            plugin(id = "com.a.d", repo = "https://evil.example/x/y"),
            plugin(id = "com.a.e", repo = "a/e", name = ""),
            plugin(id = "com.a.f", repo = "a/f", name = "\\u0000\\u202E"),
            "5", "\"text\"", "null", "[]", "{}",
        )
        assertEquals(listOf("com.a.b"), RegistryFiles.entries(text).map { it.id })
    }

    @Test
    fun textFromOutsideIsCleanedAndEveryListIsCapped() {
        val tags = (1..30).joinToString(",") { "\"tag$it\"" }
        val scope = (1..40).joinToString(",") { "\"s$it\"" }
        val permissions = (1..60).joinToString(",") { """{"name":"p$it","scope":[$scope],"strong":true,"mode":"slack"}""" } +
            """,{"name":"${"x".repeat(100)}"}"""
        val entry = RegistryFiles.entries(
            file(
                plugin(
                    name = "A\\u0000\\nB\\u202Ec",
                    more = ""","description":"${"word ".repeat(300)}","author":"${"a".repeat(300)}","tags":[$tags],"permissions":[$permissions],"version":"1.0.0","tag":"v1 2","build":true""",
                ),
            ),
        ).single()
        assertEquals("A B c", entry.name)
        assertEquals(500, entry.description.length)
        assertEquals(80, entry.author.length)
        assertEquals(10, entry.tags.size)
        assertEquals(40, entry.permissions.size)
        assertEquals(20, entry.permissions[0].scope.size)
        assertNull("a tag with a space is not one", entry.tag)
        assertTrue(entry.builds)
    }

    @Test
    fun aFileOfEntriesOfTheWrongKindOrFormatIsRefused() {
        assertTrue(failure { RegistryFiles.entries("""{"format":2,"plugins":[]}""") }.contains("Update WhatCode"))
        assertTrue(failure { RegistryFiles.entries("{") }.contains("not valid JSON"))
        assertEquals(emptyList<RegistryEntry>(), RegistryFiles.entries("""{"format":1}"""))
        assertEquals(emptyList<RegistryEntry>(), RegistryFiles.entries("""{"format":1,"plugins":"x"}"""))
    }

    // ---- files of words

    @Test
    fun aFileOfWordsHoldsOnlyTheIdsOfPluginsAndOnlyForItsOwnPrefix() {
        val co = RegistryFiles.words(SampleRegistry.text("search/co-1.json")!!, "co")
        assertEquals(listOf("com.c.night-theme"), co["code"])
        assertEquals(7, co["com"]?.size)
        assertEquals("a file put in the wrong place holds nothing", emptyMap<String, List<String>>(), RegistryFiles.words(SampleRegistry.text("search/co-1.json")!!, "to"))
        val text = """{"format":1,"prefix":"ab","tokens":{"abc":["com.a.b","BAD",5,null,"x"],"abd":"x"}}"""
        assertEquals(mapOf("abc" to listOf("com.a.b"), "abd" to emptyList<String>()), RegistryFiles.words(text, "ab"))
        assertEquals(emptyMap<String, List<String>>(), RegistryFiles.words("""{"format":1,"prefix":"ab"}""", "ab"))
        assertTrue(failure { RegistryFiles.words("""{"format":9,"prefix":"ab","tokens":{}}""", "ab") }.contains("Update WhatCode"))
    }

    // ---- files of versions

    @Test
    fun theVersionsOfThePluginAreRead() {
        val lens = RegistryFiles.versions(SampleRegistry.text("versions/com.a.todo-lens.json")!!, "com.a.todo-lens")
        assertEquals(listOf("v2.0.0-beta.1", "v1.2.0", "v1.1.0"), lens.map { it.tag })
        assertTrue(lens[0].prerelease)
        assertTrue(lens[0].release)
        assertEquals("2026-12-01", lens[0].date)
        assertFalse(lens[1].prerelease)
        val blame = RegistryFiles.versions(SampleRegistry.text("versions/com.d.git-blame.json")!!, "com.d.git-blame")
        assertEquals(listOf("v0.3.0", "v0.2.0"), blame.map { it.tag })
        assertFalse("a tag without a release", blame[0].release)
        assertNull(blame[0].date)
    }

    @Test
    fun aFileOfVersionsForAnotherPluginIsRefusedAndBadVersionsAreLeftOut() {
        val text = SampleRegistry.text("versions/com.a.todo-lens.json")!!
        assertTrue(failure { RegistryFiles.versions(text, "com.b.word-count") }.contains("another plugin"))
        val odd = """{"format":1,"id":"com.a.b","versions":[{"tag":"a b"},{"tag":""},{"tag":"../x"},{"tag":"v1/","release":true},
            {"tag":"v1","date":"yesterday"},{"tag":"v2","date":"2026-01-02","release":true},5,"x",null,{"tag":5}]}"""
        val found = RegistryFiles.versions(odd, "com.a.b")
        assertEquals(listOf("v1", "v2"), found.map { it.tag })
        assertNull(found[0].date)
        assertEquals("2026-01-02", found[1].date)
        val many = """{"format":1,"id":"com.a.b","versions":[${(1..500).joinToString(",") { """{"tag":"v$it"}""" }}]}"""
        assertEquals(300, RegistryFiles.versions(many, "com.a.b").size)
    }
}
