package com.whatcode.plugins.registry

import com.whatcode.plugins.PluginReview
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.web.GitHubRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a plugin list says about a plugin: the sentence, the lines and the byline. */
class RegistryEntryTest {

    private val titles = RegistryFiles.index(SampleRegistry.text("index.json")!!).permissionTitles

    private fun entry(id: String): RegistryEntry =
        listOf("entries/0001.json", "entries/0002.json", "entries/0003.json")
            .flatMap { RegistryFiles.entries(SampleRegistry.text(it)!!) }
            .first { it.id == id }

    private fun bare(builds: Boolean, vararg permissions: RegistryPermission) = RegistryEntry(
        "com.a.b", GitHubRepo("a", "b"), "B", "", "", emptyList(), "1.0.0", "v1.0.0", permissions.toList(), builds, stale = false,
    )

    @Test
    fun theSentenceIsTheOneTheReviewStartsWith() {
        assertEquals("It asks for 2 permissions, 1 with a strong warning.", entry("com.a.todo-lens").permissionSummary())
        assertEquals("It asks for no permissions.", entry("com.f.kanji-tools").permissionSummary())
        assertEquals("It asks for 3 permissions, 1 with a strong warning.", entry("com.e.todo-board").permissionSummary())
        assertEquals("It asks for 1 permission, none with a strong warning.", entry("com.c.night-theme").permissionSummary())
        assertEquals("It asks for no permissions.", PluginReview.summaryOf(0, 0))
        assertEquals("It asks for 1 permission, none with a strong warning.", PluginReview.summaryOf(1, 0))
        assertEquals("It asks for 1 permission, 1 with a strong warning.", PluginReview.summaryOf(1, 1))
        assertEquals("It asks for 4 permissions, 3 with a strong warning.", PluginReview.summaryOf(4, 3))
    }

    @Test
    fun theSummaryAndTheReviewSaySameSentenceForTheSamePlugin() {
        val review = PluginReview.of(
            PluginTestData.parsed(
                PluginTestData.manifest(
                    permissions = """[{"name":"editor.read","scope":"open","mode":"strict","reason":"r"},{"name":"ui.commands","mode":"strict","reason":"r"}]""",
                    extra = ""","commands":[{"id":"a","title":"A"}]""",
                ),
            ),
        )
        assertEquals(entry("com.a.todo-lens").permissionSummary(), review.summary())
    }

    @Test
    fun aPluginBuiltOnTheDeviceRunsCommandsEvenWhenItDoesNotSaySo() {
        val plain = bare(builds = true)
        assertEquals(1, plain.permissionCount)
        assertEquals(1, plain.strongCount)
        assertEquals("It asks for 1 permission, 1 with a strong warning.", plain.permissionSummary())
        val line = plain.permissionLines(titles).single()
        assertTrue(line.strong)
        assertEquals("Run commands: to build it from its source", line.text)

        // One that asks for it already is not counted twice (the sample has Git Blame, which is built).
        val blame = entry("com.d.git-blame")
        assertTrue(blame.builds)
        assertEquals(1, blame.permissionCount)
        assertEquals(listOf("Run commands: git"), blame.permissionLines(titles).map { it.text })
    }

    @Test
    fun theLinesNameWhatIsAskedForWithTheStrongOnesFirst() {
        val board = entry("com.e.todo-board").permissionLines(titles)
        assertEquals(listOf("Use the internet: api.example.com", "Read files: project", "Add panels and screens"), board.map { it.text })
        assertEquals(listOf(true, false, false), board.map { it.strong })
        assertEquals(listOf("Read open files: open", "Add commands"), entry("com.a.todo-lens").permissionLines(titles).map { it.text })
        assertEquals("a name the list has no title for is shown as it is", listOf("x.y"), bare(false, RegistryPermission("x.y", emptyList(), strong = false, optional = false)).permissionLines(emptyMap()).map { it.text })
    }

    @Test
    fun theBylineNamesTheAuthorAndTheVersion() {
        assertEquals("Ana · version 1.2.0", entry("com.a.todo-lens").byline())
        assertEquals("version 1.0.0", bare(false).byline())
    }

    @Test
    fun aVersionTellsWhatIsSpecialAboutIt() {
        val newest = RegistryVersion("v2.0.0", release = true, prerelease = false, date = "2026-12-01")
        assertEquals(listOf("newest", "2026-12-01"), newest.marks("v2.0.0"))
        assertEquals(listOf("2026-12-01"), newest.marks("v3.0.0"))
        assertEquals(listOf("pre-release"), RegistryVersion("v3.0.0-rc.1", release = true, prerelease = true, date = null).marks(null))
        assertEquals(listOf("tag"), RegistryVersion("v1.0.0", release = false, prerelease = false, date = null).marks("v2.0.0"))
        assertFalse(RegistryVersion("v1.0.0", release = true, prerelease = false, date = null).marks(null).contains("newest"))
    }
}
