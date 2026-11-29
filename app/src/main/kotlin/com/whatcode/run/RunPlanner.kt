package com.whatcode.run

import java.util.Locale

/** One more thing the person can do in a project: install, build, test... */
data class Task(val label: String, val command: String)

/** What the Run button does for the open file. */
sealed class RunPlan {
    /** The buffer is shown in the in-app preview (Markdown, or an HTML or SVG text that has no file yet). */
    data class Preview(val kind: Kind) : RunPlan()

    /** The file is shown in the in-app web view, served from [root] so that its own files (styles, scripts, images) load. */
    data class Site(val root: String, val relative: String) : RunPlan()

    /** A command to run in the terminal in [dir]. [key] says what the person's answer is remembered for. */
    data class Command(
        val dir: String, val command: String, val why: String, val key: String, val tasks: List<Task>,
    ) : RunPlan()

    /** No command could be worked out: the person types one. */
    data class Ask(val dir: String, val why: String, val key: String, val tasks: List<Task>) : RunPlan()

    /** There is nothing to run yet: the text is not in a file, and it is not a page. */
    object NeedsSave : RunPlan()

    enum class Kind { HTML, MARKDOWN, SVG }
}

/** The folders and files the planner looks at, so that it can be tested without a phone. */
interface ProjectFiles {
    /** The names inside [dir], or null when it cannot be read. */
    fun names(dir: String): Set<String>?

    /** The start of the text of [path], or null. */
    fun read(path: String): String?
}

/**
 * Works out what Run should do for the open file: show a page, run a command in the terminal, or ask. It only
 * suggests: the person sees the command, can change it, and what they choose is remembered for the project.
 * No Android here (unit tested).
 */
object RunPlanner {

    /** Files that mark the top of a project, in the order they are looked for. */
    private val MARKERS = listOf(
        "package.json", "go.mod", "Cargo.toml", "manage.py", "pom.xml", "build.gradle", "build.gradle.kts",
        "pyproject.toml", "requirements.txt", "CMakeLists.txt", "Makefile", "composer.json",
    )

    private const val MAX_LEVELS = 8

    fun plan(fileName: String, filePath: String?, files: ProjectFiles?, workspaceRoot: String?): RunPlan {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val page = when (ext) {
            "md", "markdown" -> RunPlan.Kind.MARKDOWN
            "html", "htm" -> RunPlan.Kind.HTML
            "svg" -> RunPlan.Kind.SVG
            else -> null
        }
        if (filePath == null || files == null) {
            return if (page != null) RunPlan.Preview(page) else RunPlan.NeedsSave
        }
        if (page == RunPlan.Kind.MARKDOWN) return RunPlan.Preview(page)

        val dir = filePath.substringBeforeLast('/', "").ifEmpty { "/" }
        val root = projectRoot(dir, workspaceRoot, files)
        val project = detect(root, files)

        if (page != null) {
            // The start page of a project that has its own dev server is run by that server.
            val servedByProject = fileName == "index.html" && dir == root && project?.devServer == true && project.run != null
            if (!servedByProject) {
                val siteRoot = workspaceRoot?.takeIf { inside(it, filePath) } ?: root
                return RunPlan.Site(siteRoot, relative(siteRoot, filePath))
            }
        }

        val single = if (page == null) singleFile(ext, fileName, dir, project) else null
        val tasks = project?.tasks.orEmpty()
        if (single != null) return RunPlan.Command(single.dir, single.command, single.why, filePath, tasks)
        if (project?.run != null) return RunPlan.Command(root, project.run, project.why, root, tasks)
        val why = if (project != null) "This ${project.kind} project has no run command I can find."
        else "I cannot tell how to run this file."
        return RunPlan.Ask(root, why, root, tasks)
    }

    /** Where the project starts: the first folder going up from [dir] that holds a marker file. */
    fun projectRoot(dir: String, workspaceRoot: String?, files: ProjectFiles): String {
        val bound = workspaceRoot?.takeIf { inside(it, "$dir/x") }
        var at = dir
        var level = 0
        while (level <= MAX_LEVELS) {
            val names = files.names(at)
            if (names != null && MARKERS.any { it in names }) return at
            if (at == bound || at == "/" || at.isEmpty()) break
            at = at.substringBeforeLast('/', "").ifEmpty { "/" }
            level++
        }
        return dir
    }

    private fun inside(folder: String, path: String): Boolean = path.startsWith(folder.trimEnd('/') + "/")

    fun relative(root: String, path: String): String = path.removePrefix(root.trimEnd('/')).trimStart('/')

    // ------------------------------------------------------------------ a project

    private class Project(
        val kind: String, val run: String?, val why: String, val tasks: List<Task>, val devServer: Boolean = false,
    )

    private fun detect(root: String, files: ProjectFiles): Project? {
        val names = files.names(root) ?: return null
        return when {
            "package.json" in names -> node(root, names, files)
            "go.mod" in names -> Project(
                "Go", "go run .", "Found go.mod: runs the Go program in this folder.",
                listOf(Task("Build", "go build ./..."), Task("Test", "go test ./..."), Task("Vet", "go vet ./..."), Task("Tidy modules", "go mod tidy")),
            )
            "Cargo.toml" in names -> Project(
                "Rust", "cargo run", "Found Cargo.toml.",
                listOf(Task("Build", "cargo build"), Task("Test", "cargo test"), Task("Check", "cargo check"), Task("Format", "cargo fmt")),
            )
            "manage.py" in names -> Project(
                "Django", "python3 manage.py runserver", "Found manage.py: starts the Django server.",
                listOf(Task("Migrate", "python3 manage.py migrate"), Task("Test", "python3 manage.py test")),
            )
            "pom.xml" in names -> Project(
                "Maven", null, "", listOf(Task("Build", "mvn package"), Task("Test", "mvn test"), Task("Clean", "mvn clean")),
            )
            "build.gradle" in names || "build.gradle.kts" in names -> gradle(root, names, files)
            "composer.json" in names || "index.php" in names -> Project(
                "PHP", if ("index.php" in names) "php -S localhost:8000" else null,
                "Starts PHP's built-in server on port 8000.", emptyList(),
            )
            "CMakeLists.txt" in names -> Project(
                "CMake", null, "",
                listOf(Task("Configure", "cmake -B build"), Task("Build", "cmake --build build")),
            )
            "Makefile" in names -> make(root, files)
            "pyproject.toml" in names || "requirements.txt" in names || names.any { it.endsWith(".py") } -> python(names)
            else -> null
        }
    }

    private fun node(root: String, names: Set<String>, files: ProjectFiles): Project {
        val text = files.read("$root/package.json").orEmpty()
        val scripts = scripts(text)
        val runner = when {
            "pnpm-lock.yaml" in names -> "pnpm"
            "yarn.lock" in names -> "yarn"
            "bun.lockb" in names || "bun.lock" in names -> "bun"
            else -> "npm"
        }
        fun script(name: String) = when (runner) {
            "npm" -> if (name == "start" || name == "test") "npm $name" else "npm run $name"
            "bun" -> "bun run $name"
            else -> "$runner $name"
        }
        val install = "$runner install"
        val tasks = buildList {
            add(Task("Install packages", install))
            if ("build" in scripts) add(Task("Build", script("build")))
            if ("test" in scripts) add(Task("Test", script("test")))
            if ("lint" in scripts) add(Task("Lint", script("lint")))
            if ("preview" in scripts) add(Task("Preview the build", script("preview")))
        }
        val chosen = listOf("dev", "start", "serve").firstOrNull { it in scripts }
        val prefix = if ("node_modules" !in names) "$install && " else ""
        if (chosen != null) {
            val why = "Found package.json with a \"$chosen\" script" +
                (if (prefix.isNotEmpty()) ", and no node_modules yet, so the packages are installed first." else ".")
            return Project("Node", prefix + script(chosen), why, tasks, devServer = true)
        }
        val main = Regex("\"main\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1)
            ?: listOf("index.js", "server.js", "app.js", "main.js").firstOrNull { it in names }
        if (main != null && !main.contains('"')) {
            return Project("Node", "node " + ShellQuote.relative(main), "Found package.json with main \"$main\".", tasks)
        }
        return Project("Node", null, "", tasks)
    }

    private fun gradle(root: String, names: Set<String>, files: ProjectFiles): Project {
        val build = files.read("$root/" + if ("build.gradle.kts" in names) "build.gradle.kts" else "build.gradle").orEmpty()
        val wrapper = if ("gradlew" in names) "./gradlew" else "gradle"
        val android = "com.android.application" in build
        val tasks = buildList {
            add(Task("Build", "$wrapper build"))
            add(Task("Test", "$wrapper test"))
            if (android) add(Task("Build the debug app", "$wrapper assembleDebug"))
            add(Task("Clean", "$wrapper clean"))
        }
        val runs = !android && (Regex("""\bapplication\b""").containsMatchIn(build))
        return Project("Gradle", if (runs) "$wrapper run" else null, if (runs) "Found the application plugin in the Gradle build." else "", tasks)
    }

    private fun make(root: String, files: ProjectFiles): Project {
        val text = files.read("$root/Makefile").orEmpty()
        val tasks = buildList {
            add(Task("Build", "make"))
            if (Regex("(?m)^test\\s*:").containsMatchIn(text)) add(Task("Test", "make test"))
            if (Regex("(?m)^clean\\s*:").containsMatchIn(text)) add(Task("Clean", "make clean"))
        }
        val run = if (Regex("(?m)^run\\s*:").containsMatchIn(text)) "make run" else null
        return Project("Make", run, if (run != null) "Found a \"run\" target in the Makefile." else "", tasks)
    }

    private fun python(names: Set<String>): Project {
        val entry = listOf("main.py", "app.py", "run.py", "__main__.py").firstOrNull { it in names }
        val tasks = buildList {
            if ("requirements.txt" in names) add(Task("Install requirements", "pip install -r requirements.txt"))
            else if ("pyproject.toml" in names) add(Task("Install the project", "pip install -e ."))
            if ("tests" in names || "test" in names || "pytest.ini" in names) add(Task("Test", "python3 -m pytest"))
        }
        return Project("Python", entry?.let { "python3 " + ShellQuote.relative(it) }, "Found $entry.", tasks)
    }

    /** The names and values in the "scripts" object of a package.json. */
    internal fun scripts(packageJson: String): Set<String> {
        val start = Regex("\"scripts\"\\s*:\\s*\\{").find(packageJson) ?: return emptySet()
        var depth = 1
        var i = start.range.last + 1
        val begin = i
        while (i < packageJson.length && depth > 0) {
            when (packageJson[i]) {
                '{' -> depth++
                '}' -> depth--
            }
            i++
        }
        val body = packageJson.substring(begin, maxOf(begin, i - 1))
        return Regex("\"([^\"]+)\"\\s*:\\s*\"").findAll(body).map { it.groupValues[1] }.toSet()
    }

    // ------------------------------------------------------------------ a single file

    private class Single(val dir: String, val command: String, val why: String)

    private fun singleFile(ext: String, name: String, dir: String, project: Project?): Single? {
        val file = ShellQuote.relative(name)
        fun here(command: String, why: String) = Single(dir, command, why)
        val build = "\"\$TMPDIR/wcrun\""
        return when (ext) {
            "py" -> if (project?.kind == "Django") null else here("python3 $file", "Runs this file with Python.")
            "js", "mjs", "cjs" -> if (project?.devServer == true) null else here("node $file", "Runs this file with Node.")
            "ts", "mts" -> if (project?.devServer == true) null else here("npx tsx $file", "Runs this TypeScript file with tsx (npx fetches it the first time).")
            "jsx", "tsx", "vue", "svelte", "css", "scss", "json" -> null
            "go" -> if (project?.kind == "Go") Single(dir, "go run .", "Runs the Go package in this folder.")
            else here("go run $file", "Runs this file with Go.")
            "sh", "bash" -> here("bash $file", "Runs this script with bash.")
            "rb" -> here("ruby $file", "Runs this file with Ruby.")
            "php" -> here("php $file", "Runs this file with PHP.")
            "lua" -> here("lua $file", "Runs this file with Lua.")
            "pl" -> here("perl $file", "Runs this file with Perl.")
            "r" -> here("Rscript $file", "Runs this file with R.")
            "jl" -> here("julia $file", "Runs this file with Julia.")
            "dart" -> here("dart run $file", "Runs this file with Dart.")
            "java" -> if (project != null && project.run != null) null else here("java $file", "Runs this single-file Java program.")
            "rs" -> if (project?.kind == "Rust") null
            else here("rustc $file -o $build && $build", "Builds this file with rustc, then runs it.")
            "c" -> if (project?.kind == "CMake") null
            else here("clang $file -o $build && $build", "Builds this file with clang, then runs it.")
            "cpp", "cc", "cxx" -> if (project?.kind == "CMake") null
            else here("clang++ $file -o $build && $build", "Builds this file with clang++, then runs it.")
            else -> null
        }
    }
}
