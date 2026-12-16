package com.whatcode.plugins.web

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PluginAboutTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val github = FakeGitHub()
    private val about = PluginAbout(RepoClient(github))
    private val repo = github.repo
    private val raw = "https://raw.githubusercontent.com/octo/todo-lens"
    private val api = "https://api.github.com/repos/octo/todo-lens"

    @Test
    fun theInstalledFileIsUsedWithoutAskingGitHub() {
        val dir: File = folder.newFolder()
        File(dir, "Readme.md").writeText("# Local")
        assertEquals("# Local", about.markdown(AboutPage.README, repo, "v1", dir))
        assertTrue(github.asked.isEmpty())
    }

    @Test
    fun theReadmeIsReadAtTheInstalledTag() {
        github.put("$raw/refs/tags/v1/README.md", "# Tagged")
        assertEquals("# Tagged", about.markdown(AboutPage.README, repo, "v1", null))
    }

    @Test
    fun releaseNotesStandInForAMissingChangelog() {
        github.put("$api/releases?per_page=30", """[{"tag_name":"v2","body":"Faster."},{"tag_name":"v1","body":""}]""")
        assertEquals("## v2\n\nFaster.", about.markdown(AboutPage.CHANGELOG, repo, null, null))
    }

    @Test
    fun contributorsLeaveOutBots() {
        github.put("$api/contributors?per_page=100", """[{"login":"ana","contributions":1,"type":"User"},{"login":"ci","type":"Bot"}]""")
        assertEquals("- [ana](https://github.com/ana) · 1 commit", about.markdown(AboutPage.CONTRIBUTORS, repo, null, null))
    }

    @Test
    fun picturesAndTagsAreTakenOutButCodeIsKept() {
        github.put("$raw/HEAD/README.md", "<!-- x --><p align=\"center\">[![build](https://a/b.svg)](https://ci)</p>\n[Guide](./docs/g.md) `<div>`\n```\n<br>\n```")
        assertEquals(
            "[build](https://ci)\n[Guide](https://github.com/octo/todo-lens/blob/HEAD/docs/g.md) `<div>`\n```\n<br>\n```",
            about.markdown(AboutPage.README, repo, null, null),
        )
    }

    @Test
    fun whatIsMissingIsSaid() {
        assertEquals("This plugin has no readme.", about.markdown(AboutPage.README, repo, null, null))
        assertEquals("This plugin did not come from a repository.", about.markdown(AboutPage.CONTRIBUTORS, null, null, null))
    }
}
