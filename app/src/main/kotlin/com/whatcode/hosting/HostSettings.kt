package com.whatcode.hosting

import com.whatcode.remote.SecretLock
import com.whatcode.settings.ValueStore

/**
 * The choices for GitHub and GitLab. [values] may be part of a settings backup; [secrets] never is. A token is locked
 * together with the host it was typed for and is only given back for that host, so changing the GitLab address (by
 * hand or by importing settings) never sends it somewhere else. No Android here (unit tested).
 */
class HostSettings(private val values: ValueStore, private val secrets: ValueStore, private val lock: SecretLock) {

    /** Off until the person turns it on: nothing is sent before that. */
    var enabled: Boolean
        get() = values.get(ENABLED) as? Boolean ?: false
        set(v) = values.put(ENABLED, v)

    var gitlabHost: String
        get() = (values.get(GITLAB_HOST) as? String)?.takeIf(HostProject::isHost) ?: HostProject.GITLAB_DEFAULT
        set(v) = values.put(GITLAB_HOST, v.takeIf(HostProject::isHost))

    /** Turns the two services off and goes back to gitlab.com. Tokens stay, each tied to the address it was typed for. */
    fun reset() {
        values.put(ENABLED, null)
        values.put(GITLAB_HOST, null)
    }

    private fun hostOf(provider: Provider): String = if (provider == Provider.GITHUB) "github.com" else gitlabHost.lowercase()

    private fun key(provider: Provider) = "hosting.token." + provider.name.lowercase()

    fun setToken(provider: Provider, token: String?) {
        val clean = token?.trim().orEmpty()
        val saved = if (clean.isEmpty()) null else lock.lock("${hostOf(provider)}\n$clean".toByteArray(Charsets.UTF_8))
        secrets.put(key(provider), saved)
    }

    /** The token for [provider] at its present host, or null. */
    fun token(provider: Provider): String? {
        val locked = secrets.get(key(provider)) as? String ?: return null
        val plain = lock.open(locked)?.toString(Charsets.UTF_8) ?: return null
        return if (plain.substringBefore('\n') == hostOf(provider)) plain.substringAfter('\n') else null
    }

    companion object {
        const val FILE = "hosting"
        const val ENABLED = "enabled"
        const val GITLAB_HOST = "gitlab_host"
    }
}
