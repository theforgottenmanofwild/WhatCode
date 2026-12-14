package com.whatcode.plugins.registry

import com.whatcode.plugins.web.RepoClient

/**
 * Where the public plugin registry is: the `data/` folder of the registry repository on GitHub, as GitHub serves its
 * raw files. A registry repository of another name or owner is one constant away.
 */
object RegistryAddress {
    const val BASE = "https://raw.githubusercontent.com/theforgottenmanofwild/whatcode-plugins/main/data/"
}

/**
 * The files of a registry over https, read the way the app reads everything for plugins ([RepoClient]: no redirect
 * leaves GitHub, answers are capped, nothing secret is sent). Only a path the registry's own files can name is asked
 * for; anything else is refused before a request is made.
 */
class HttpsRegistry(private val client: RepoClient, private val base: String = RegistryAddress.BASE) : RegistrySource {

    init {
        require(base.startsWith("https://") && base.endsWith("/")) { "A registry address is an https folder." }
    }

    override fun get(path: String, maxBytes: Int): ByteArray {
        if (!PATH.matches(path) || path.contains("..")) throw RegistryException("The plugin list asked for a file it should not.")
        return client.download(base + path, maxBytes)
    }

    private companion object {
        val PATH = Regex("""[a-z]{1,20}/[A-Za-z0-9][A-Za-z0-9._-]{0,80}\.json|index\.json""")
    }
}
