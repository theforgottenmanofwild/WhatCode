package com.whatcode.lsp

import com.whatcode.settings.TerminalSettings
import com.whatcode.settings.ValueStore

/** What an install job does to a server. */
enum class InstallOp { INSTALL, UPDATE, UNINSTALL, CHECK }

/**
 * The shell script that installs, updates or removes a server, run by `sh` inside the environment of a backend (the
 * built-in Linux or Termux). Everything is non-interactive. The script says what it is doing with lines that start with
 * `@@` (see [InstallProgress]) and only says `@@done` when the program really is there afterwards. No Android here.
 */
object InstallScripts {

    fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    private fun join(packages: List<String>) = packages.joinToString(" ") { quote(it) }

    /** True for a name with a version range, such as `typescript@6` (a scoped name's first `@` is not one). */
    private fun pinned(name: String) = name.lastIndexOf('@') > 0

    /** The package name without its version range. */
    private fun bare(name: String) = if (pinned(name)) name.substring(0, name.lastIndexOf('@')) else name

    /** Where programs from a GitHub release are put. */
    private fun binDir(backend: TerminalSettings.Backend) =
        if (backend == TerminalSettings.Backend.TERMUX) "\"\$PREFIX/bin\"" else "/usr/local/bin"

    /** What must be present before [kind] can work, installed quietly when it is not. */
    private fun prerequisites(kind: InstallKind, backend: TerminalSettings.Backend): String {
        val termux = backend == TerminalSettings.Backend.TERMUX
        fun need(check: String, apkPkgs: String, pkgPkgs: String) =
            if (termux) "command -v $check >/dev/null 2>&1 || pkg install -y $pkgPkgs\n"
            else "command -v $check >/dev/null 2>&1 || apk add --no-progress --no-cache $apkPkgs\n"
        return when (kind) {
            InstallKind.NPM -> need("npm", "nodejs npm", "nodejs")
            InstallKind.PIP -> need("pip", "python3 py3-pip", "python")
            InstallKind.GITHUB_RELEASE -> need("curl", "curl", "curl") + need("unzip", "unzip", "unzip")
            else -> ""
        }
    }

    private fun main(source: InstallSource, def: ServerDef, op: InstallOp, backend: TerminalSettings.Backend): String {
        val pk = join(source.packages)
        val termux = backend == TerminalSettings.Backend.TERMUX
        return when (source.kind) {
            InstallKind.APK -> when (op) {
                InstallOp.UNINSTALL -> "apk del --no-progress $pk\n"
                InstallOp.UPDATE -> "apk add --no-progress --no-cache -u $pk\n"
                else -> "apk add --no-progress --no-cache $pk\n"
            }
            InstallKind.PKG -> when (op) {
                InstallOp.UNINSTALL -> "DEBIAN_FRONTEND=noninteractive pkg uninstall -y $pk\n"
                else -> "DEBIAN_FRONTEND=noninteractive pkg install -y $pk\n"
            }
            InstallKind.NPM -> when (op) {
                InstallOp.UNINSTALL -> "npm uninstall -g --no-audit --no-fund --no-update-notifier " + join(source.packages.map { bare(it) }) + "\n"
                InstallOp.UPDATE -> "npm install -g --no-audit --no-fund --no-update-notifier --loglevel=http " + join(source.packages.map { if (pinned(it)) it else "$it@latest" }) + "\n"
                else -> "npm install -g --no-audit --no-fund --no-update-notifier --loglevel=http $pk\n"
            }
            InstallKind.PIP -> when (op) {
                InstallOp.UNINSTALL -> "pip uninstall -y --no-input --break-system-packages $pk\n"
                InstallOp.UPDATE -> "pip install --no-input --progress-bar off --break-system-packages -U $pk\n"
                else -> "pip install --no-input --progress-bar off --break-system-packages $pk\n"
            }
            InstallKind.GITHUB_RELEASE -> {
                val dir = binDir(backend)
                val repo = source.packages.first()
                val file = quote(def.binary)
                if (op == InstallOp.UNINSTALL) "rm -f $dir/$file\n" else
                    "ARCH=\$(uname -m)\n" +
                        "TMP=\$(mktemp -d)\n" +
                        "trap 'rm -rf \"\$TMP\"' EXIT\n" +
                        "ASSET=" + quote(source.asset).replace("{arch}", "'\"\$ARCH\"'") + "\n" +
                        "curl -fL -# -o \"\$TMP/asset.zip\" \"https://github.com/$repo/releases/latest/download/\$ASSET\"\n" +
                        "echo '@@stage Installing'\n" +
                        "unzip -o -q \"\$TMP/asset.zip\" -d \"\$TMP/x\"\n" +
                        "FOUND=\$(find \"\$TMP/x\" -type f -name $file | head -n 1)\n" +
                        "[ -n \"\$FOUND\" ] || { echo '@@fail not-in-archive'; exit 4; }\n" +
                        "mkdir -p $dir\n" +
                        "cp \"\$FOUND\" $dir/$file.new && chmod 755 $dir/$file.new && mv $dir/$file.new $dir/$file\n"
            }
        }.let { if (termux && source.kind == InstallKind.APK) "echo '@@fail wrong-source'; exit 5\n" else it }
    }

    /** Asks whether a newer version exists; prints `@@outdated yes` or `@@outdated no`. */
    private fun check(source: InstallSource, backend: TerminalSettings.Backend): String {
        val pk = join(source.packages)
        return when (source.kind) {
            InstallKind.APK -> "if apk version -q -l '<' $pk 2>/dev/null | grep -q .; then echo '@@outdated yes'; else echo '@@outdated no'; fi\n"
            InstallKind.PKG -> "if apt list --upgradable 2>/dev/null | grep -q ${quote("^" + source.packages.first() + "/")}; then echo '@@outdated yes'; else echo '@@outdated no'; fi\n"
            InstallKind.NPM -> {
                // A pinned package is "outdated" when what is installed is outside its range (a TypeScript 7 left by an
                // older install), never because a newer major exists.
                val free = source.packages.filter { !pinned(it) }
                val sb = StringBuilder("OUT=no\n")
                if (free.isNotEmpty()) sb.append("if [ -n \"\$(npm outdated -g --parseable ${join(free)} 2>/dev/null)\" ]; then OUT=yes; fi\n")
                for (name in source.packages.filter { pinned(it) }) sb.append("npm ls -g --depth=0 ${quote(name)} >/dev/null 2>&1 || OUT=yes\n")
                sb.append("echo \"@@outdated \$OUT\"\n").toString()
            }
            InstallKind.PIP -> "if pip list --outdated --no-input --disable-pip-version-check 2>/dev/null | grep -qi ${quote(source.packages.first())}; then echo '@@outdated yes'; else echo '@@outdated no'; fi\n"
            InstallKind.GITHUB_RELEASE -> "echo '@@outdated no'\n"
        }
    }

    fun script(def: ServerDef, source: InstallSource, op: InstallOp, backend: TerminalSettings.Backend): String {
        val sb = StringBuilder("set -e\n")
        if (op == InstallOp.CHECK) {
            sb.append(check(source, backend)).append("echo '@@done'\n")
            return sb.toString()
        }
        if (op != InstallOp.UNINSTALL) {
            sb.append("echo '@@stage Downloading'\n")
            sb.append(prerequisites(source.kind, backend))
        } else {
            sb.append("echo '@@stage Installing'\n")
        }
        sb.append(main(source, def, op, backend))
        sb.append("echo '@@stage Finishing'\n")
        if (op == InstallOp.UNINSTALL) {
            sb.append("if command -v ${quote(def.binary)} >/dev/null 2>&1; then echo '@@fail still-there'; exit 3; fi\n")
        } else {
            sb.append("command -v ${quote(def.binary)} >/dev/null 2>&1 || { echo '@@fail missing-binary'; exit 3; }\n")
        }
        sb.append("echo '@@done'\n")
        return sb.toString()
    }
}

/**
 * Follows the output of an install script and says where it is: a short stage line and, only when the output gives
 * real numbers (a download's percentage, the count of packages apk has done), a fraction. Otherwise the fraction is
 * null and the bar is indeterminate. A percentage is never made up.
 */
class InstallProgress {
    var stage: String = "Downloading…"
        private set
    var fraction: Float? = null
        private set
    var failCode: String? = null
        private set
    var done: Boolean = false
        private set
    /** `yes` or `no` from a check, null when none was printed. */
    var outdated: Boolean? = null
        private set

    private val pending = StringBuilder()

    /** Takes the next part of the output; lines are split on a newline or a carriage return (curl redraws its bar that way). */
    fun feed(text: String) {
        pending.append(text)
        var start = 0
        for (i in 0 until pending.length) {
            val c = pending[i]
            if (c == '\n' || c == '\r') {
                line(pending.substring(start, i))
                start = i + 1
            }
        }
        pending.delete(0, start)
        // A bar drawn without a line end still holds a percentage worth reading.
        if (pending.isNotEmpty()) percent(pending.toString())
    }

    fun finish() {
        if (pending.isNotEmpty()) line(pending.toString())
        pending.setLength(0)
    }

    private fun line(raw: String) {
        val l = raw.trim()
        if (l.isEmpty()) return
        when {
            l.startsWith("@@stage ") -> {
                stage = l.removePrefix("@@stage ").trim().let { if (it.endsWith("…")) it else "$it…" }
                fraction = null
            }
            l.startsWith("@@fail") -> failCode = l.removePrefix("@@fail").trim().ifEmpty { "failed" }
            l == "@@done" -> done = true
            l.startsWith("@@outdated ") -> outdated = l.endsWith("yes")
            else -> {
                APK_STEP.find(l)?.let {
                    val n = it.groupValues[1].toInt()
                    val m = it.groupValues[2].toInt()
                    if (m > 0 && n <= m) {
                        stage = "Installing…"
                        fraction = n.toFloat() / m
                    }
                    return
                }
                if (l.startsWith("Installing collected packages")) { stage = "Installing…"; fraction = null; return }
                if (l.startsWith("Downloading ") || l.startsWith("Collecting ") || l.contains("http fetch")) { if (!stage.startsWith("Finishing")) stage = "Downloading…"; return }
                if (l.startsWith("added ") || l.startsWith("changed ") || l.startsWith("Successfully installed")) { stage = "Finishing…"; fraction = null; return }
                percent(l)
            }
        }
    }

    private fun percent(l: String) {
        val m = PERCENT.findAll(l).lastOrNull() ?: return
        val p = m.groupValues[1].toFloatOrNull() ?: return
        if (p in 0f..100f && stage.startsWith("Downloading")) fraction = p / 100f
    }

    private companion object {
        val APK_STEP = Regex("""^\((\d+)/(\d+)\)\s+(?:Installing|Upgrading|Purging)\b""")
        val PERCENT = Regex("""(\d{1,3}(?:\.\d)?)\s*%""")
    }
}

/** Turns a failed install's output into a short sentence a person can act on. */
object InstallErrors {

    fun explain(failCode: String?, log: String, exitCode: Int?): String {
        when (failCode) {
            "missing-binary" -> return "The install finished but the program is missing, so it was not marked as installed."
            "not-in-archive" -> return "The download did not contain the program."
            "wrong-source" -> return "This server cannot be installed this way here."
            "still-there" -> return "The program is still there after removing it."
        }
        val l = log.lowercase()
        return when {
            "no space left" in l || "enospc" in l -> "There is not enough free space on the device."
            "could not resolve" in l || "enotfound" in l || "temporary failure in name resolution" in l ||
                "network is unreachable" in l || "etimedout" in l || "econnrefused" in l || "connection timed out" in l ||
                "failed to establish a new connection" in l || "unable to fetch" in l -> "No connection to the download server. Check the internet and try again."
            "unable to select packages" in l || "no matching package" in l || "unable to locate package" in l ||
                "404" in l && "not found" in l || "e404" in l || "no matching distribution" in l -> "This server is not available for this device."
            "permission denied" in l || "eacces" in l -> "The app is not allowed to write there."
            exitCode == null -> "The install was stopped."
            else -> "The install failed (code $exitCode). Copy the log to see why."
        }
    }
}

/**
 * What the app records about installs. The truth about "installed" needs two things: the record says the install
 * finished, and the program is really there. An install that was cut short (the app was killed, the job failed) leaves
 * no "installed" record, so a half installed server is never shown or used as installed. No Android here.
 */
class InstallState(private val store: ValueStore, private val scope: String = "") {

    /** The record of one environment: a server installed in the built-in Linux is not thereby installed in Termux. */
    fun forBackend(backend: TerminalSettings.Backend): InstallState =
        InstallState(store, if (backend == TerminalSettings.Backend.TERMUX) "termux." else "")

    enum class State { NOT_INSTALLED, INSTALLING, INSTALLED, UPDATE_AVAILABLE }

    private fun key(id: String) = "install.$scope$id"
    private fun outdatedKey(id: String) = "outdated.$scope$id"

    fun record(id: String): String? = store.get(key(id)) as? String

    fun markInstalling(id: String) = store.put(key(id), INSTALLING)

    fun markInstalled(id: String) {
        store.put(key(id), INSTALLED)
        store.put(outdatedKey(id), null)
    }

    fun clear(id: String) {
        store.put(key(id), null)
        store.put(outdatedKey(id), null)
    }

    fun setOutdated(id: String, outdated: Boolean) = store.put(outdatedKey(id), if (outdated) true else null)

    /** Forgets installs that were running when the app died: they never finished. Returns the ids. */
    fun recover(ids: Collection<String>): List<String> = ids.filter { record(it) == INSTALLING }.onEach { clear(it) }

    fun state(id: String, binaryPresent: Boolean, running: Boolean): State = when {
        running -> State.INSTALLING
        record(id) != INSTALLED || !binaryPresent -> State.NOT_INSTALLED
        store.get(outdatedKey(id)) == true -> State.UPDATE_AVAILABLE
        else -> State.INSTALLED
    }

    private companion object {
        const val INSTALLING = "installing"
        const val INSTALLED = "installed"
    }
}
