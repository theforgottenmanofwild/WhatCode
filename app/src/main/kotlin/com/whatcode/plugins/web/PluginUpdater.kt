package com.whatcode.plugins.web

import com.whatcode.plugins.PluginManifestFile
import com.whatcode.plugins.PluginOrigin
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginZip
import com.whatcode.plugins.SourceKind
import com.whatcode.plugins.StageResult
import java.io.IOException

/**
 * Gets one version of a repository's plugin into the store's staging folder, ready for the review. A release is taken
 * from its zip (or the repository's files at its tag when it offers none); a plugin that is built from source gets
 * only its source here, so that nothing runs before the person has read the command. No Android here (unit tested).
 */
object PluginFetch {

    /** A plugin's zip, with room for what is not a file of the plugin. */
    const val MAX_ZIP = PluginZip.MAX_TOTAL_BYTES + 2 * 1024 * 1024

    /** [version] null means the default branch. */
    fun stage(client: RepoClient, store: PluginStore, repo: GitHubRepo, version: RepoVersion?, pin: Boolean): StageResult {
        val ref = version?.tag
        val manifest = client.manifest(repo, ref)
        val origin = PluginOrigin(repo = repo.slug, ref = ref)
        if (manifest.source.kind == SourceKind.BUILD) {
            val zip = client.sourceZip(repo, ref, PluginBuilder.MAX_SOURCE_ZIP)
            val file = PluginBuilder.sourceFiles(zip)[PluginManifestFile.NAME]
                ?: return StageResult(null, "The source has no ${PluginManifestFile.NAME} at its top.")
            return store.stageSource(zip, file, origin, pin)
        }
        val bytes = version?.assetUrl?.let { client.download(it, MAX_ZIP) } ?: client.sourceZip(repo, ref, MAX_ZIP)
        val result = store.stage(bytes.inputStream(), origin, pin)
        val staged = result.staged ?: return result
        if (staged.manifest.id == manifest.id) return result
        store.discard(staged.token)
        return StageResult(null, "The download holds ${staged.manifest.id}, but the repository says it is ${manifest.id}.")
    }
}

/**
 * What looking for an update of one plugin came to. [retryAt] is set (0 when unknown, else epoch milliseconds) only
 * when GitHub's request limit stopped the look: the update is not lost, it is queued and looked for again later.
 */
class UpdateOutcome(val id: String, val name: String, val kind: Kind, val detail: String, val retryAt: Long = NOT_LIMITED) {
    val limited: Boolean get() = retryAt != NOT_LIMITED

    companion object {
        const val NOT_LIMITED = -1L
    }

    enum class Kind {
        /** The new version is installed. */
        UPDATED,

        /** It asks for more, so it waits for the person. */
        WAITING,

        /** There is one, which is only fetched when asked for. */
        AVAILABLE,
        FAILED,
    }
}

/**
 * Looks for a newer version of an installed plugin, at the place it was installed from. One that asks for nothing more
 * is installed; one that does is kept waiting while the old version goes on running. A plugin built from source, or
 * whose developer turned updating off, is only reported. A pinned plugin is left alone. No Android here (unit tested).
 */
class PluginUpdater(private val store: PluginStore, private val client: RepoClient) {

    fun check(id: String): UpdateOutcome? {
        val plugin = store.get(id) ?: return null
        val origin = plugin.state.origin ?: return null
        val repo = origin.repo?.let(PluginLinks::repo) ?: return null
        if (plugin.state.pinned) return null
        val name = plugin.manifest.name
        fun outcome(kind: UpdateOutcome.Kind, detail: String) = UpdateOutcome(id, name, kind, detail)
        try {
            val latest = RepoVersions.latest(client.versions(repo)) ?: return null
            val remote = client.manifest(repo, latest.tag)
            if (remote.id != id) return outcome(UpdateOutcome.Kind.FAILED, "${repo.slug} now holds a different plugin.")
            val now = plugin.manifest.version
            val turnedDown = plugin.state.skipped?.let { SemVer.of(it) == SemVer.of(remote.version) } == true
            if (!SemVer.newer(remote.version, now) || turnedDown) {
                if (plugin.state.available != null) store.setAvailable(id, null)
                return null
            }
            if (store.pending(id)?.version == remote.version) return null
            if (!plugin.manifest.autoUpdate || remote.source.kind == SourceKind.BUILD) {
                if (plugin.state.available == latest.tag) return null
                store.setAvailable(id, latest.tag)
                return outcome(UpdateOutcome.Kind.AVAILABLE, remote.version)
            }
            val result = PluginFetch.stage(client, store, repo, latest, pin = false)
            val staged = result.staged ?: return outcome(UpdateOutcome.Kind.FAILED, result.error.orEmpty())
            // Looked at again: the person may have changed something while the download ran.
            val current = store.get(id)
            val moved = current == null || current.manifest.version != now || current.state.origin != origin || current.state.pinned
            if (moved || staged.build || staged.manifest.id != id || !SemVer.newer(staged.manifest.version, now)) {
                store.discard(staged.token)
                return null
            }
            if (UpdateRules.asksForMore(current!!.manifest, staged.manifest)) {
                if (!store.hold(staged.token)) return outcome(UpdateOutcome.Kind.FAILED, "The update could not be kept.")
                return outcome(UpdateOutcome.Kind.WAITING, staged.manifest.version)
            }
            store.commit(staged.token, current.state.slackOff) ?: return outcome(UpdateOutcome.Kind.FAILED, "The update could not be installed.")
            return outcome(UpdateOutcome.Kind.UPDATED, staged.manifest.version)
        } catch (e: RateLimitedException) {
            return UpdateOutcome(id, name, UpdateOutcome.Kind.FAILED, "GitHub's request limit is used up. It will look again by itself later.", e.retryAt)
        } catch (e: IOException) {
            return outcome(UpdateOutcome.Kind.FAILED, e.message ?: e.javaClass.simpleName)
        }
    }
}
