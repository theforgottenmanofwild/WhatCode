package com.whatcode.tasks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TasksFileTest {

    private fun one(task: String) = TasksFile.parse("""{"tasks":[$task]}""")

    @Test
    fun theTemplateCanBeRead() {
        val parsed = TasksFile.parse(TasksFile.TEMPLATE)
        assertNull(parsed.error)
        assertEquals(2, parsed.tasks.size)
        assertTrue(parsed.tasks[1].background)
        assertEquals(listOf(Matcher.Named("gcc")), parsed.tasks[1].matchers)
    }

    @Test
    fun whatIsLeftOutHasADefault() {
        val t = one("""{"name":" a ","command":"make"}""").tasks.single()
        assertEquals(ProjectTask("a", "make"), t)
    }

    @Test
    fun aCustomMatcherNamesItsGroups() {
        val t = one("""{"name":"a","command":"c","matcher":{"pattern":"(.+) at (\\d+)","file":1,"line":2}}""").tasks.single()
        assertEquals(listOf(Matcher.Custom("(.+) at (\\d+)", 1, 2)), t.matchers)
    }

    @Test
    fun matchersCanBeAListOrNone() {
        assertEquals(2, one("""{"name":"a","command":"c","matcher":["gcc","go"]}""").tasks.single().matchers.size)
        assertTrue(one("""{"name":"a","command":"c","matcher":"none"}""").tasks.single().matchers.isEmpty())
    }

    @Test
    fun mistakesAreSaidAndNothingIsRun() {
        val bad = listOf(
            "not json",
            """{"other":[]}""",
            """{"tasks":[1]}""",
            """{"tasks":[{"command":"c"}]}""",
            """{"tasks":[{"name":"a"}]}""",
            """{"tasks":[{"name":"a","command":"c","cwd":"/etc"}]}""",
            """{"tasks":[{"name":"a","command":"c","cwd":"x/../.."}]}""",
            """{"tasks":[{"name":"a","command":"c","run":"later"}]}""",
            """{"tasks":[{"name":"a","command":"c","matcher":"cobol"}]}""",
            """{"tasks":[{"name":"a","command":"c","matcher":{"pattern":"(","file":1,"line":1}}]}""",
            """{"tasks":[{"name":"a","command":"c","matcher":{"pattern":"(a)","file":1,"line":2}}]}""",
            """{"tasks":[{"name":"a","command":"c"},{"name":"a","command":"d"}]}""",
        )
        for (text in bad) {
            val parsed = TasksFile.parse(text)
            assertNotNull(text, parsed.error)
            assertTrue(parsed.tasks.isEmpty())
        }
    }

    @Test
    fun tasksOfAnAlreadyParsedListAreReadTheSameWay() {
        val list = com.whatcode.lsp.Json.parse("""[{"name":"a","command":"make"},{"name":"b","command":"x","run":"background"}]""") as List<*>
        val parsed = TasksFile.fromList(list)
        assertNull(parsed.error)
        assertEquals(listOf("a", "b"), parsed.tasks.map { it.name })
        assertTrue(parsed.tasks[1].background)
    }

    @Test
    fun aBadListGivesAnErrorAndNoTasks() {
        for (text in listOf("""[{"name":"a"}]""", """["x"]""", """[{"name":"a","command":"c"},{"name":"a","command":"d"}]""")) {
            val parsed = TasksFile.fromList(com.whatcode.lsp.Json.parse(text) as List<*>)
            assertNotNull(text, parsed.error)
            assertTrue(parsed.tasks.isEmpty())
        }
    }
}
