package com.whatcode.plugins

import com.whatcode.lsp.Json
import com.whatcode.plugins.data.PluginData
import com.whatcode.plugins.data.PluginSaved
import com.whatcode.plugins.runtime.LimitChoices
import com.whatcode.plugins.web.SemVer
import java.io.File
import java.io.InputStream
import java.util.UUID

/**
 * Where a plugin was installed from: a GitHub repository (`owner/name`) with the tag that was taken, or the address of
 * a zip. A plugin from a file has none.
 */
data class PluginOrigin(
    val repo: String? = null,
    val url: String? = null,
    val ref: String? = null,
    /** The folder a developer loads the plugin from; it is read again when a file in it is saved. */
    val dev: String? = null,
) {
    /** The same for every version from one place; updates are taken only from the place the plugin came from. */
    val place: String? get() = repo?.lowercase() ?: url ?: dev
}

/**
 * What the person has decided about an installed plugin. [slackOff] holds the slack permissions that are switched
 * off, [firstUse] the risky permissions that have been approved on their first use, [limits] the limits they changed.
 */
data class PluginState(
    val version: String,
    val enabled: Boolean = true,
    val slackOff: Set<String> = emptySet(),
    val firstUse: Set<String> = emptySet(),
    val limits: LimitChoices = LimitChoices(),
    /** When the plugin was first installed; it keeps this through updates. 0 for one installed before this was kept. */
    val installedAt: Long = 0,
    val origin: PluginOrigin? = null,
    /** Stay on this version: no update is looked for. */
    val pinned: Boolean = false,
    /** The tag of a newer version that waits to be asked for. */
    val available: String? = null,
    /** A version the person turned down, which is not offered again. */
    val skipped: String? = null,
    /** Goes up every time files are put in place, so that a plugin whose files changed under the same version starts afresh. */
    val revision: Long = 0,
)

/** A plugin that is installed: its manifest, the person's decisions and the folder of the version that runs. */
class InstalledPlugin(val manifest: PluginManifest, val state: PluginState, val dir: File)

/** A zip that has been read and checked and waits for the person to approve it. */
class StagedPlugin(
    val token: String,
    val manifest: PluginManifest,
    val dir: File,
    val replaces: InstalledPlugin?,
    val origin: PluginOrigin? = null,
    /** Installing it keeps the plugin on this version. */
    val pin: Boolean = false,
    /** True while [dir] holds only the source, which has to be built before there is anything to install. */
    val build: Boolean = false,
) {
    /** True when this version is not the one that is installed. */
    val isUpdate: Boolean get() = replaces != null
}

/** A staged plugin, or why the file cannot be installed. */
class StageResult(val staged: StagedPlugin?, val error: String? = null)

/**
 * The folder that holds the plugins, and everything that can be done to it. Each plugin has a folder named by its id,
 * with `state.json` (the person's decisions) and `versions/<version>/` (its files, kept when a newer version is
 * installed). Files are checked and unpacked into `.staging/` first and move into place only after the person has
 * approved them. The app owns this folder; a plugin never gets a path into it. No Android here (unit tested).
 */
class PluginStore(private val root: File, private val now: () -> Long = System::currentTimeMillis) {

    private val staging get() = File(root, STAGING)

    // ------------------------------------------------------------------ reading

    /** Every installed plugin that can still be read, by name. A folder that cannot be read is left out. */
    fun list(): List<InstalledPlugin> {
        val dirs = root.listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: return emptyList()
        return dirs.mapNotNull { load(it) }.sortedWith(compareBy({ it.manifest.name.lowercase() }, { it.manifest.id }))
    }

    fun get(id: String): InstalledPlugin? = if (validId(id)) load(File(root, id)) else null

    private fun load(dir: File): InstalledPlugin? {
        val state = readState(File(dir, STATE)) ?: return null
        val version = File(dir, "versions/${state.version}")
        val manifestFile = File(version, PluginManifestFile.NAME)
        if (!manifestFile.isFile || manifestFile.length() > PluginManifestFile.MAX_BYTES) return null
        val manifest = PluginManifestFile.parse(manifestFile.readText()).manifest ?: return null
        if (manifest.id != dir.name) return null
        return InstalledPlugin(manifest, state, version)
    }

    // ------------------------------------------------------------------ what plugins saved

    /** The storage and setting values of the plugin [id], which must be a valid id. */
    fun data(id: String): PluginData {
        require(validId(id))
        return PluginData.of(File(root, id))
    }

    /** Data restored from a backup for plugins that are not installed, waiting for the plugin. */
    private fun parked(id: String) = File(File(root, RESTORED), id)

    /**
     * What a backup holds, by plugin: every installed plugin, also one that saved nothing (so that restoring clears
     * what was saved since), and what is waiting for a plugin that is not installed.
     */
    fun saved(): Map<String, PluginSaved> {
        val out = sortedMapOf<String, PluginSaved>()
        for (plugin in list()) out[plugin.manifest.id] = data(plugin.manifest.id).snapshot()
        File(root, RESTORED).listFiles { f -> f.isDirectory && validId(f.name) }.orEmpty().forEach { dir ->
            if (dir.name !in out) {
                val waiting = PluginData.of(dir).snapshot()
                if (!waiting.isEmpty) out[dir.name] = waiting
            }
        }
        return out
    }

    /**
     * Puts what a backup holds in place of what is saved, for each plugin it mentions. For a plugin that is not
     * installed it is kept aside and handed over when the plugin is installed, after the usual review. What came
     * [fromSync] is marked, and is not handed to a plugin that can run programs.
     */
    fun restore(all: Map<String, PluginSaved>, fromSync: Boolean = false) = synchronized(LOCK) {
        for ((id, saved) in all) {
            if (!validId(id)) continue
            val installed = get(id) != null
            val data = if (installed) data(id) else PluginData.of(parked(id))
            data.replace(saved)
            data.flush()
            if (!installed) {
                val mark = File(parked(id), FROM_SYNC)
                if (fromSync && !saved.isEmpty) mark.createNewFile() else mark.delete()
            }
        }
    }

    /** Hands what was waiting for [id] to the plugin that has just been installed, when it has no data of its own. */
    private fun adopt(manifest: PluginManifest) {
        val id = manifest.id
        val from = parked(id)
        val file = File(from, PluginData.FILE)
        val to = File(File(root, id), PluginData.FILE)
        PluginData.forget(from)
        val refused = manifest.runsPrograms && File(from, FROM_SYNC).exists()
        if (!refused && file.isFile && !to.exists() && !file.renameTo(to)) file.copyTo(to)
        from.deleteRecursively()
    }

    // ------------------------------------------------------------------ installing

    /** Reads and checks a zip and puts its files in the staging folder. Nothing is installed yet. */
    fun stage(input: InputStream, origin: PluginOrigin? = null, pin: Boolean = false): StageResult {
        val read = PluginZip.read(input)
        val pack = read.pack ?: return StageResult(null, read.error)
        return stagePack(pack, origin, pin)
    }

    /**
     * Keeps a package that has been read and checked, as [stage] keeps a zip. A plugin loaded from a developer's folder
     * may have the version that is installed, since its files change while its version does not.
     */
    fun stagePack(pack: PluginPackage, origin: PluginOrigin?, pin: Boolean = false): StageResult {
        val existing = get(pack.manifest.id)
        if (existing != null && existing.manifest.version == pack.manifest.version && origin?.dev == null) {
            return StageResult(null, "Version ${pack.manifest.version} of ${existing.manifest.name} is already installed.")
        }
        val token = UUID.randomUUID().toString()
        val dir = File(staging, token)
        try {
            for ((path, bytes) in pack.files) {
                val target = File(dir, path)
                target.parentFile?.mkdirs()
                target.writeBytes(bytes)
            }
        } catch (e: java.io.IOException) {
            dir.deleteRecursively()
            return StageResult(null, "The plugin could not be unpacked: ${e.message ?: e.javaClass.simpleName}")
        }
        writeNote(sidecar(dir), origin, pin, build = false)
        return StageResult(StagedPlugin(token, pack.manifest, dir, existing, origin, pin))
    }

    /**
     * Keeps the source of a plugin that has to be built, with its `plugin.json`, so that the person can read what it
     * asks for and the command that builds it before anything runs.
     */
    fun stageSource(sourceZip: ByteArray, manifest: ByteArray, origin: PluginOrigin?, pin: Boolean): StageResult {
        if (manifest.size > PluginManifestFile.MAX_BYTES) return StageResult(null, "${PluginManifestFile.NAME} is too long.")
        val parsed = PluginManifestFile.parse(String(manifest, Charsets.UTF_8))
        val m = parsed.manifest ?: return StageResult(null, "${PluginManifestFile.NAME}: ${parsed.error}")
        val existing = get(m.id)
        if (existing != null && existing.manifest.version == m.version) {
            return StageResult(null, "Version ${m.version} of ${existing.manifest.name} is already installed.")
        }
        val token = UUID.randomUUID().toString()
        val dir = File(staging, token)
        dir.mkdirs()
        File(dir, PluginManifestFile.NAME).writeBytes(manifest)
        File(dir, SOURCE).writeBytes(sourceZip)
        writeNote(sidecar(dir), origin, pin, build = true)
        return StageResult(StagedPlugin(token, m, dir, existing, origin, pin, build = true))
    }

    /** The source kept by [stageSource]. */
    fun source(token: String): ByteArray? = staged(token)?.takeIf { it.build }?.let { File(it.dir, SOURCE).readBytes() }

    /** A staged plugin by the token that [stage] gave, or null when there is none (or the token is not one of ours). */
    fun staged(token: String): StagedPlugin? {
        if (!TOKEN.matches(token)) return null
        val dir = File(staging, token)
        val manifest = File(dir, PluginManifestFile.NAME).takeIf { it.isFile }?.let { PluginManifestFile.parse(it.readText()).manifest } ?: return null
        val note = readNote(sidecar(dir))
        return StagedPlugin(
            token, manifest, dir, get(manifest.id), origin(note?.get("origin")),
            note?.get("pin") == true, note?.get("build") == true,
        )
    }

    /**
     * Installs a staged plugin, with the slack permissions in [slackOff] switched off. A plugin that is already
     * installed is replaced by this version; its older versions stay. Returns null when the token is not a staged plugin.
     */
    fun commit(token: String, slackOff: Set<String>): InstalledPlugin? = synchronized(LOCK) {
        val staged = staged(token)?.takeIf { !it.build } ?: return null
        val manifest = staged.manifest
        val pluginDir = File(root, manifest.id)
        val target = File(pluginDir, "versions/${manifest.version}")
        val old = staged.replaces
        target.parentFile?.mkdirs()
        if (target.exists()) target.deleteRecursively()
        if (!staged.dir.renameTo(target)) {
            staged.dir.copyRecursively(target, overwrite = true)
            staged.dir.deleteRecursively()
        }
        val slack = manifest.permissions.filter { it.mode == PermissionMode.SLACK && it.name in slackOff }.map { it.name }.toSet()
        // What was approved on first use stays approved for a permission that is declared exactly as before, as long
        // as the code still comes from the same place.
        val kept = old?.takeIf { it.state.origin?.place == staged.origin?.place }?.let { o ->
            o.state.firstUse.filter { name ->
                val before = o.manifest.permission(name)
                val after = manifest.permission(name)
                before != null && after != null && before.scope == after.scope && before.mode == after.mode
            }.toSet()
        }.orEmpty()
        val state = PluginState(
            manifest.version, old?.state?.enabled ?: true, slack, kept, old?.state?.limits ?: LimitChoices(), old?.state?.installedAt ?: now(),
            origin = staged.origin, pinned = staged.pin, revision = (old?.state?.revision ?: 0) + 1,
        )
        writeState(pluginDir, state)
        sidecar(staged.dir).delete()
        dropPending(manifest.id)
        if (old == null) adopt(manifest)
        return InstalledPlugin(manifest, state, target)
    }

    fun discard(token: String) {
        if (!TOKEN.matches(token)) return
        File(staging, token).deleteRecursively()
        sidecar(File(staging, token)).delete()
    }

    // ------------------------------------------------------------------ an update that waits for approval

    private fun pendingDir(id: String) = File(File(root, PENDING), id)

    /** Keeps a staged update until the person has looked at it; the installed version goes on running. */
    fun hold(token: String): Boolean = synchronized(LOCK) {
        val staged = staged(token)?.takeIf { !it.build } ?: return false
        val to = pendingDir(staged.manifest.id)
        dropPending(staged.manifest.id)
        to.parentFile?.mkdirs()
        if (!staged.dir.renameTo(to)) return false
        sidecar(staged.dir).renameTo(sidecar(to))
        true
    }

    /** The update of [id] that waits, or null. */
    fun pending(id: String): PluginManifest? {
        if (!validId(id)) return null
        val file = File(pendingDir(id), PluginManifestFile.NAME).takeIf { it.isFile } ?: return null
        return PluginManifestFile.parse(file.readText()).manifest
    }

    /** A copy of the waiting update to review; turning the review down leaves the update waiting. */
    fun openPending(id: String): String? = synchronized(LOCK) {
        if (pending(id) == null) return null
        val token = UUID.randomUUID().toString()
        val dir = File(staging, token)
        pendingDir(id).copyRecursively(dir)
        sidecar(pendingDir(id)).takeIf { it.isFile }?.copyTo(sidecar(dir))
        token
    }

    /** Turns the waiting or available version of [id] down. */
    fun skip(id: String, version: String) {
        dropPending(id)
        change(id) { it.copy(skipped = version, available = null) }
    }

    /** Throws away the update of [id] that waits, if there is one. */
    fun dropPending(id: String) {
        if (!validId(id)) return
        pendingDir(id).deleteRecursively()
        sidecar(pendingDir(id)).delete()
    }

    // ------------------------------------------------------------------ going back

    /** The other versions of [id] that are still on the device, newest first. */
    fun kept(id: String): List<String> {
        val plugin = get(id) ?: return emptyList()
        return File(File(root, id), "versions").listFiles { f -> f.isDirectory && f.name != plugin.state.version }
            .orEmpty().map { it.name }.sortedByDescending { SemVer.of(it) }
    }

    /** A kept version, ready to be reviewed again. Installing it keeps the plugin there. */
    fun stageKept(id: String, version: String): StageResult {
        val plugin = get(id)
        if (plugin == null || version !in kept(id)) return StageResult(null, "That version is not on this device.")
        val token = UUID.randomUUID().toString()
        val dir = File(staging, token)
        File(File(root, id), "versions/$version").copyRecursively(dir)
        val origin = plugin.state.origin?.copy(ref = null)
        writeNote(sidecar(dir), origin, pin = true, build = false)
        return staged(token)?.takeIf { it.manifest.id == id }?.let { StageResult(it) }
            ?: StageResult(null, "That version can no longer be read.")
    }

    fun setPinned(id: String, pinned: Boolean): Boolean = change(id) { it.copy(pinned = pinned) }

    /**
     * Stops reading the plugin from its developer's folder: what is installed stays, as if it came from a file, and the
     * update that waited for a review (which came from the folder) is thrown away.
     */
    fun detach(id: String): Boolean {
        val plugin = get(id) ?: return false
        if (plugin.state.origin?.dev == null) return false
        dropPending(id)
        return change(id) { it.copy(origin = null) }
    }

    fun setAvailable(id: String, ref: String?): Boolean = change(id) { it.copy(available = ref) }

    // ------------------------------------------------------------------ the note beside a staged folder

    private fun sidecar(dir: File) = File(dir.parentFile, dir.name + ".json")

    private fun originMap(o: PluginOrigin) = buildMap<String, Any> {
        o.repo?.let { put("repo", it) }
        o.url?.let { put("url", it) }
        o.ref?.let { put("ref", it) }
        o.dev?.let { put("dev", it) }
    }

    private fun origin(v: Any?): PluginOrigin? {
        val m = v as? Map<*, *> ?: return null
        return PluginOrigin(m["repo"] as? String, m["url"] as? String, m["ref"] as? String, m["dev"] as? String).takeIf { it.place != null }
    }

    private fun writeNote(file: File, origin: PluginOrigin?, pin: Boolean, build: Boolean) {
        file.writeText(Json.write(buildMap<String, Any> {
            origin?.let { put("origin", originMap(it)) }
            put("pin", pin)
            put("build", build)
        }))
    }

    private fun readNote(file: File): Map<*, *>? {
        if (!file.isFile || file.length() > MAX_STATE_BYTES) return null
        return try {
            Json.parse(file.readText()) as? Map<*, *>
        } catch (e: Json.ParseException) {
            null
        }
    }

    /** Removes staged plugins that were never approved or turned down, older than [maxAgeMillis]. */
    fun clearOldStaging(maxAgeMillis: Long = 60L * 60 * 1000) {
        staging.listFiles()?.forEach { if (now() - it.lastModified() > maxAgeMillis) it.deleteRecursively() }
    }

    // ------------------------------------------------------------------ the person's choices

    fun setEnabled(id: String, enabled: Boolean): Boolean = change(id) { it.copy(enabled = enabled) }

    /** Switches a slack permission on or off. A strict permission or one the plugin does not declare is left alone. */
    fun setSlack(id: String, permission: String, on: Boolean): Boolean {
        val plugin = get(id) ?: return false
        if (plugin.manifest.permission(permission)?.mode != PermissionMode.SLACK) return false
        return change(id) { it.copy(slackOff = if (on) it.slackOff - permission else it.slackOff + permission) }
    }

    /** Records that the person approved a risky permission when the plugin first used it. */
    fun approveFirstUse(id: String, permission: String): Boolean {
        val plugin = get(id) ?: return false
        if (plugin.manifest.permission(permission) == null) return false
        return change(id) { it.copy(firstUse = it.firstUse + permission) }
    }

    fun setLimits(id: String, limits: LimitChoices): Boolean = change(id) { it.copy(limits = limits) }

    /** Takes the plugin and everything of it away. */
    fun remove(id: String): Boolean {
        if (!validId(id)) return false
        val dir = File(root, id)
        PluginData.forget(dir)
        PluginData.forget(parked(id))
        parked(id).deleteRecursively()
        dropPending(id)
        return dir.isDirectory && dir.deleteRecursively()
    }

    /** One change at a time, in every store: the screens and the running plugins both write here. */
    private fun change(id: String, edit: (PluginState) -> PluginState): Boolean = synchronized(LOCK) {
        val plugin = get(id) ?: return false
        writeState(File(root, id), edit(plugin.state))
        true
    }

    // ------------------------------------------------------------------ the state file

    private fun writeState(pluginDir: File, state: PluginState) {
        pluginDir.mkdirs()
        val json = Json.write(
            listOfNotNull(
                state.origin?.let { "origin" to originMap(it) },
                state.available?.let { "available" to it },
                state.skipped?.let { "skipped" to it },
            ).toMap() + mapOf(
                "pinned" to state.pinned,
                "revision" to state.revision,
                "format" to STATE_FORMAT,
                "version" to state.version,
                "installedAt" to state.installedAt,
                "enabled" to state.enabled,
                "slackOff" to state.slackOff.sorted(),
                "firstUse" to state.firstUse.sorted(),
                "limits" to buildMap<String, Any> {
                    state.limits.timeMs?.let { put("timeMs", it) }
                    state.limits.memoryMb?.let { put("memoryMb", it) }
                    state.limits.callsPerSecond?.let { put("callsPerSecond", it) }
                },
            ),
        )
        val tmp = File(pluginDir, "$STATE.tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(File(pluginDir, STATE))) {
            File(pluginDir, STATE).writeText(json)
            tmp.delete()
        }
    }

    private fun readState(file: File): PluginState? {
        if (!file.isFile || file.length() > MAX_STATE_BYTES) return null
        val m = try {
            Json.parse(file.readText()) as? Map<*, *>
        } catch (e: Json.ParseException) {
            null
        } ?: return null
        val version = m["version"] as? String ?: return null
        fun names(key: String) = (m[key] as? List<*>)?.filterIsInstance<String>()?.toSet().orEmpty()
        val saved = m["limits"] as? Map<*, *>
        fun number(key: String) = (saved?.get(key) as? Long)?.takeIf { it in 0..Int.MAX_VALUE }?.toInt()
        val limits = LimitChoices(number("timeMs"), number("memoryMb"), number("callsPerSecond"))
        val installedAt = (m["installedAt"] as? Long)?.coerceAtLeast(0) ?: 0
        return PluginState(
            version, m["enabled"] as? Boolean ?: true, names("slackOff"), names("firstUse"), limits, installedAt,
            origin(m["origin"]), m["pinned"] == true, m["available"] as? String, m["skipped"] as? String,
            (m["revision"] as? Long)?.coerceAtLeast(0) ?: 0,
        )
    }

    companion object {
        private val LOCK = Any()
        const val STATE = "state.json"
        const val STAGING = ".staging"
        const val PENDING = ".pending"
        private const val SOURCE = "source.zip"
        const val RESTORED = ".restored"
        private const val FROM_SYNC = "from-sync"
        private const val STATE_FORMAT = 1L
        private const val MAX_STATE_BYTES = 64 * 1024L
        private val TOKEN = Regex("""[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}""")

        fun validId(id: String) = PluginManifestFile.validId(id)
    }
}
