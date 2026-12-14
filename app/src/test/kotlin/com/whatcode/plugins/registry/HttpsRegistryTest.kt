package com.whatcode.plugins.registry

import com.whatcode.plugins.web.FakeGitHub
import com.whatcode.plugins.web.RepoClient
import com.whatcode.plugins.web.WebResponse
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading a registry's files over https: only the files its own folders can hold, only from where it lives. */
class HttpsRegistryTest {

    private val web = FakeGitHub()
    private val registry = HttpsRegistry(RepoClient(web))
    private val base = RegistryAddress.BASE

    @Test
    fun theRegistryLivesInTheDataFolderOfItsRepositoryOnRawGitHub() {
        assertEquals("https://raw.githubusercontent.com/theforgottenmanofwild/whatcode-plugins/main/data/", base)
        web.put("${base}index.json", "{}")
        web.put("${base}search/x65e5-672c-1.json", "{}")
        web.put("${base}versions/com.a.todo-lens.json", "[]")
        assertArrayEquals("{}".toByteArray(), registry.get("index.json", 100))
        registry.get("search/x65e5-672c-1.json", 100)
        registry.get("versions/com.a.todo-lens.json", 100)
        assertEquals(3, web.asked.size)
        assertTrue(web.asked.all { it.startsWith(base) })
    }

    @Test
    fun aPathTheRegistryCouldNotNameIsRefusedBeforeAnyRequest() {
        for (path in listOf(
            "", "/index.json", "../index.json", "entries/../index.json", "entries/..%2Findex.json", "index.json?x=1", "index.json#x",
            "entries/0001.txt", "entries//0001.json", "Entries/0001.json", "entries/.hidden.json", "https://evil.example/x.json",
            "entries/0001.json/", "a/b/c.json", "entries/" + "a".repeat(90) + ".json", "entries/a b.json", "entries\\0001.json",
        )) {
            val e = assertThrows(path, RegistryException::class.java) { registry.get(path, 100) }
            assertTrue(path, e.message.orEmpty().contains("should not"))
        }
        assertEquals("nothing was asked for", emptyList<String>(), web.asked)
    }

    @Test
    fun aRegistryAddressIsAnHttpsFolder() {
        for (bad in listOf("http://example.com/data/", "https://example.com/data", "file:///data/", "")) {
            assertThrows(bad, IllegalArgumentException::class.java) { HttpsRegistry(RepoClient(web), bad) }
        }
        HttpsRegistry(RepoClient(web), "https://example.com/data/")
    }

    @Test
    fun aMissingFileAndAnOfflinePhoneAreErrorsWithWords() {
        val missing = assertThrows(IOException::class.java) { registry.get("index.json", 100) }
        assertTrue(missing.message.orEmpty().contains("Not found"))
        web.offline = true
        assertEquals("No network.", assertThrows(IOException::class.java) { registry.get("index.json", 100) }.message)
    }

    @Test
    fun aFileLargerThanTheCapIsRefused() {
        web.put("${base}index.json", ByteArray(101))
        val e = assertThrows(IOException::class.java) { registry.get("index.json", 100) }
        assertTrue(e.message.orEmpty().contains("too large"))
    }

    @Test
    fun aRedirectToAnotherSiteIsNotFollowed() {
        web.answers["${base}index.json"] = WebResponse(302, ByteArray(0), "https://evil.example/index.json")
        val e = assertThrows(IOException::class.java) { registry.get("index.json", 100) }
        assertTrue(e.message.orEmpty().contains("another site"))
        assertEquals(listOf("${base}index.json"), web.asked)
    }
}
