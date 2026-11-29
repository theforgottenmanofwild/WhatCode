package com.whatcode.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunPlannerTest {

    /** A phone's folders as a map: each folder to its entries, each file to its text. */
    private class Fake(val folders: Map<String, Set<String>>, val texts: Map<String, String> = emptyMap()) : ProjectFiles {
        override fun names(dir: String): Set<String>? = folders[dir]
        override fun read(path: String): String? = texts[path]
    }

    private fun plan(name: String, path: String?, fake: Fake?, root: String? = null) = RunPlanner.plan(name, path, fake, root)

    private fun command(p: RunPlan) = p as RunPlan.Command

    @Test
    fun markdownIsPreviewedFromTheBuffer() {
        assertEquals(RunPlan.Preview(RunPlan.Kind.MARKDOWN), plan("README.md", "/p/README.md", Fake(mapOf("/p" to setOf("README.md")))))
        assertEquals(RunPlan.Preview(RunPlan.Kind.MARKDOWN), plan("notes.md", null, null))
    }

    @Test
    fun anUnsavedPageIsPreviewedAndOtherTextNeedsSaving() {
        assertEquals(RunPlan.Preview(RunPlan.Kind.HTML), plan("untitled.html", null, null))
        assertEquals(RunPlan.Preview(RunPlan.Kind.SVG), plan("a.svg", null, null))
        assertEquals(RunPlan.NeedsSave, plan("untitled.py", null, null))
    }

    @Test
    fun aPageIsServedFromItsFolderSoItsOwnFilesLoad() {
        val fake = Fake(mapOf("/p/site" to setOf("index.html", "app.css")))
        assertEquals(RunPlan.Site("/p/site", "index.html"), plan("index.html", "/p/site/index.html", fake))
    }

    @Test
    fun aPageInsideTheOpenFolderIsServedFromTheFolder() {
        val fake = Fake(mapOf("/p/site/pages" to setOf("a.html"), "/p/site" to setOf("css"), "/p" to setOf("site")))
        assertEquals(RunPlan.Site("/p", "site/pages/a.html"), plan("a.html", "/p/site/pages/a.html", fake, root = "/p"))
    }

    @Test
    fun theStartPageOfAProjectWithADevServerRunsThroughIt() {
        val fake = Fake(
            mapOf("/app" to setOf("index.html", "package.json", "src", "node_modules")),
            mapOf("/app/package.json" to """{"scripts": {"dev": "vite", "build": "vite build"}}"""),
        )
        val p = command(plan("index.html", "/app/index.html", fake))
        assertEquals("npm run dev", p.command)
        assertEquals("/app", p.dir)
    }

    @Test
    fun otherPagesOfThatProjectStillOpenInTheWebView() {
        val fake = Fake(
            mapOf("/app" to setOf("about.html", "package.json")),
            mapOf("/app/package.json" to """{"scripts": {"dev": "vite"}}"""),
        )
        assertTrue(plan("about.html", "/app/about.html", fake) is RunPlan.Site)
    }

    @Test
    fun nodeProjectsUseTheDevScriptAndInstallFirstWhenThereAreNoPackages() {
        val fake = Fake(
            mapOf("/app" to setOf("package.json", "src"), "/app/src" to setOf("App.jsx")),
            mapOf("/app/package.json" to """{"name":"x","scripts":{"start":"react-scripts start","test":"jest","build":"x"}}"""),
        )
        val p = command(plan("App.jsx", "/app/src/App.jsx", fake))
        assertEquals("npm install && npm start", p.command)
        assertEquals("/app", p.dir)
        assertEquals("/app", p.key)
        assertEquals(listOf("Install packages", "Build", "Test"), p.tasks.map { it.label })
        assertEquals("npm test", p.tasks.first { it.label == "Test" }.command)
    }

    @Test
    fun theLockFileChoosesThePackageManager() {
        val text = mapOf("/a/package.json" to """{"scripts":{"dev":"vite","build":"vite build"}}""")
        assertEquals("pnpm dev", command(plan("x.tsx", "/a/x.tsx", Fake(mapOf("/a" to setOf("package.json", "pnpm-lock.yaml", "node_modules")), text))).command)
        assertEquals("yarn dev", command(plan("x.tsx", "/a/x.tsx", Fake(mapOf("/a" to setOf("package.json", "yarn.lock", "node_modules")), text))).command)
        assertEquals("bun run dev", command(plan("x.tsx", "/a/x.tsx", Fake(mapOf("/a" to setOf("package.json", "bun.lockb", "node_modules")), text))).command)
    }

    @Test
    fun aPlainScriptInANodeFolderWithoutAServerRunsWithNode() {
        val fake = Fake(mapOf("/n" to setOf("package.json", "tool.js", "node_modules")), mapOf("/n/package.json" to """{"name":"tool"}"""))
        val p = command(plan("tool.js", "/n/tool.js", fake))
        assertEquals("node 'tool.js'", p.command)
        assertEquals("/n", p.dir)
    }

    @Test
    fun aNodeFileOfAProjectWithADevServerRunsTheProject() {
        val fake = Fake(
            mapOf("/app" to setOf("package.json", "node_modules"), "/app/src" to setOf("main.js")),
            mapOf("/app/package.json" to """{"scripts":{"dev":"vite"}}"""),
        )
        assertEquals("npm run dev", command(plan("main.js", "/app/src/main.js", fake)).command)
    }

    @Test
    fun goUsesRunDotInAModuleAndTheFileOtherwise() {
        val module = Fake(mapOf("/g" to setOf("go.mod", "main.go")))
        val p = command(plan("main.go", "/g/main.go", module))
        assertEquals("go run .", p.command)
        assertEquals("/g", p.dir)
        assertEquals(listOf("Build", "Test", "Vet", "Tidy modules"), p.tasks.map { it.label })

        val loose = Fake(mapOf("/g" to setOf("hello.go")))
        assertEquals("go run 'hello.go'", command(plan("hello.go", "/g/hello.go", loose)).command)
    }

    @Test
    fun scriptsRunWithTheirOwnProgram() {
        fun run(name: String) = command(plan(name, "/s/$name", Fake(mapOf("/s" to setOf(name))))).command
        assertEquals("python3 'a.py'", run("a.py"))
        assertEquals("node 'a.js'", run("a.js"))
        assertEquals("npx tsx 'a.ts'", run("a.ts"))
        assertEquals("bash 'a.sh'", run("a.sh"))
        assertEquals("ruby 'a.rb'", run("a.rb"))
        assertEquals("php 'a.php'", run("a.php"))
        assertEquals("java 'A.java'", run("A.java"))
        assertEquals("""clang 'a.c' -o "${'$'}TMPDIR/wcrun" && "${'$'}TMPDIR/wcrun"""", run("a.c"))
        assertEquals("""clang++ 'a.cpp' -o "${'$'}TMPDIR/wcrun" && "${'$'}TMPDIR/wcrun"""", run("a.cpp"))
    }

    @Test
    fun aNameWithAQuoteOrADashIsQuoted() {
        val tricky = command(plan("it's.py", "/s/it's.py", Fake(mapOf("/s" to setOf("it's.py")))))
        assertEquals("python3 'it'\\''s.py'", tricky.command)
        val dash = command(plan("-x.py", "/s/-x.py", Fake(mapOf("/s" to setOf("-x.py")))))
        assertEquals("python3 './-x.py'", dash.command)
    }

    @Test
    fun rustProjectsUseCargoAndLooseFilesUseRustc() {
        val cargo = Fake(mapOf("/r" to setOf("Cargo.toml"), "/r/src" to setOf("main.rs")))
        assertEquals("cargo run", command(plan("main.rs", "/r/src/main.rs", cargo)).command)
        val loose = Fake(mapOf("/r" to setOf("x.rs")))
        assertTrue(command(plan("x.rs", "/r/x.rs", loose)).command.startsWith("rustc 'x.rs'"))
    }

    @Test
    fun djangoProjectsStartTheirServer() {
        val fake = Fake(mapOf("/d" to setOf("manage.py", "app"), "/d/app" to setOf("views.py")))
        assertEquals("python3 manage.py runserver", command(plan("views.py", "/d/app/views.py", fake)).command)
    }

    @Test
    fun mavenHasNoRunCommandSoTheAppAsksButOffersTheBuildTasks() {
        val fake = Fake(mapOf("/m" to setOf("pom.xml"), "/m/src" to setOf("Main.kt")))
        val p = plan("Main.kt", "/m/src/Main.kt", fake)
        assertTrue(p is RunPlan.Ask)
        p as RunPlan.Ask
        assertEquals("/m", p.dir)
        assertTrue(p.tasks.any { it.command == "mvn package" })
    }

    @Test
    fun gradleApplicationsRunAndAndroidAppsOnlyBuild() {
        val app = Fake(
            mapOf("/g" to setOf("build.gradle.kts", "gradlew"), "/g/src" to setOf("Main.java")),
            mapOf("/g/build.gradle.kts" to "plugins { application }"),
        )
        assertEquals("./gradlew run", command(plan("Main.java", "/g/src/Main.java", app)).command)
        val android = Fake(
            mapOf("/a" to setOf("build.gradle.kts", "gradlew"), "/a/src" to setOf("Main.kt")),
            mapOf("/a/build.gradle.kts" to """plugins { id("com.android.application") }"""),
        )
        val p = plan("Main.kt", "/a/src/Main.kt", android) as RunPlan.Ask
        assertTrue(p.tasks.any { it.command == "./gradlew assembleDebug" })
    }

    @Test
    fun makefilesRunOnlyWhenThereIsARunTarget() {
        val with = Fake(mapOf("/k" to setOf("Makefile")), mapOf("/k/Makefile" to "all:\n\techo\nrun:\n\t./a\n"))
        assertEquals("make run", command(plan("notes.txt", "/k/notes.txt", with)).command)
        val without = Fake(mapOf("/k" to setOf("Makefile")), mapOf("/k/Makefile" to "all:\n\techo\ntest:\n\t./t\n"))
        val p = plan("notes.txt", "/k/notes.txt", without) as RunPlan.Ask
        assertEquals(listOf("Build", "Test"), p.tasks.map { it.label })
    }

    @Test
    fun anUnknownFileAsksTheUser() {
        val p = plan("data.bin", "/x/data.bin", Fake(mapOf("/x" to setOf("data.bin"))))
        assertTrue(p is RunPlan.Ask)
        assertEquals("/x", (p as RunPlan.Ask).dir)
    }

    @Test
    fun theProjectIsFoundWhileGoingUpButNotBeyondTheOpenFolder() {
        val fake = Fake(mapOf("/w/proj" to setOf("go.mod"), "/w/proj/cmd/tool" to setOf("main.go"), "/w/proj/cmd" to setOf("tool"), "/w" to setOf("proj", "Makefile")))
        assertEquals("/w/proj", RunPlanner.projectRoot("/w/proj/cmd/tool", "/w/proj", fake))
        // Bounded by the open folder: the Makefile above it is not the project.
        val bounded = Fake(mapOf("/w/proj/src" to setOf("a.txt"), "/w/proj" to setOf("src"), "/w" to setOf("Makefile")))
        assertEquals("/w/proj/src", RunPlanner.projectRoot("/w/proj/src", "/w/proj", bounded))
    }

    @Test
    fun scriptsAreReadFromThePackageFile() {
        val text = """{"name":"a","scripts":{"dev":"vite","build":"vite build","nested":"echo {x}"},"dependencies":{"scripts":"1"}}"""
        assertEquals(setOf("dev", "build", "nested"), RunPlanner.scripts(text))
        assertEquals(emptySet<String>(), RunPlanner.scripts("{}"))
        assertEquals(emptySet<String>(), RunPlanner.scripts("""{"scripts": {}}"""))
    }
}
