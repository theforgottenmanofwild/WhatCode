package com.whatcode.remote

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import org.bouncycastle.crypto.AsymmetricCipherKeyPair
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.generators.RSAKeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.RSAKeyGenerationParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.SecureRandom
import java.util.Base64

/** Making SSH keys and reading the ones that are imported. No Android here (unit tested). */
object SshKeys {

    enum class Type(val label: String) { ED25519("Ed25519"), RSA("RSA 4096") }

    /** A key ready to be saved: the private key file, and the line to put in `authorized_keys`. */
    class Key(val privateKey: ByteArray, val publicLine: String, val passphrase: String?) {
        override fun toString(): String = "Key(hidden)"
    }

    private const val MAX_FILE = 64 * 1024

    fun generate(type: Type, comment: String, random: SecureRandom = SecureRandom()): Key {
        val pair: AsymmetricCipherKeyPair = when (type) {
            Type.ED25519 -> Ed25519KeyPairGenerator().apply { init(Ed25519KeyGenerationParameters(random)) }.generateKeyPair()
            Type.RSA -> RSAKeyPairGenerator().apply {
                init(RSAKeyGenerationParameters(BigInteger.valueOf(65537), random, 4096, 112))
            }.generateKeyPair()
        }
        val header = if (type == Type.ED25519) "OPENSSH PRIVATE KEY" else "RSA PRIVATE KEY"
        val body = Base64.getMimeEncoder(70, "\n".toByteArray()).encodeToString(OpenSSHPrivateKeyUtil.encodePrivateKey(pair.private))
        val file = "-----BEGIN $header-----\n$body\n-----END $header-----\n"
        val blob = Base64.getEncoder().encodeToString(OpenSSHPublicKeyUtil.encodePublicKey(pair.public))
        val algorithm = if (type == Type.ED25519) "ssh-ed25519" else "ssh-rsa"
        return Key(file.toByteArray(Charsets.US_ASCII), publicLine(algorithm, blob, comment), null)
    }

    private fun publicLine(algorithm: String, blob: String, comment: String): String =
        "$algorithm $blob ${comment.replace(Regex("[\\r\\n]+"), " ").trim()}".trim()

    /** Reads a private key file. Throws [RemoteException] with words that say what is wrong with it. */
    fun import(data: ByteArray, passphrase: String?, comment: String): Key {
        fun problem(words: String): Nothing = throw RemoteException(FailureKind.KEY_PROBLEM, words)
        if (data.size > MAX_FILE) problem("This file is too big to be a private key.")
        val text = String(data, Charsets.ISO_8859_1)
        if (text.trimStart().startsWith("ssh-") || "BEGIN PUBLIC KEY" in text) {
            problem("This is a public key. Pick the private key, usually the file without .pub.")
        }
        val pair = try {
            KeyPair.load(JSch(), data.copyOf(), null)
        } catch (e: Exception) {
            problem("This file is not a private key that can be read.")
        }
        try {
            val locked = pair.isEncrypted
            if (locked) {
                if (passphrase.isNullOrEmpty()) problem("This key is locked with a passphrase. Type it.")
                if (!pair.decrypt(passphrase.toByteArray(Charsets.UTF_8))) problem("The passphrase is wrong.")
            }
            val blob = pair.publicKeyBlob ?: problem("This file is not a private key that can be read.")
            // The blob starts with the length and the name of the algorithm.
            val length = if (blob.size > 4) ((blob[2].toInt() and 0xFF) shl 8) or (blob[3].toInt() and 0xFF) else 0
            if (length <= 0 || length > blob.size - 4) problem("This file is not a private key that can be read.")
            val algorithm = String(blob, 4, length, Charsets.US_ASCII)
            return Key(data.copyOf(), publicLine(algorithm, Base64.getEncoder().encodeToString(blob), comment), passphrase.takeIf { locked })
        } finally {
            pair.dispose()
        }
    }

    /** The `SHA256:` fingerprint of a public key line, as `ssh-keygen -l` writes it; "" when the line is not one. */
    fun fingerprint(publicLine: String): String {
        val blob = publicLine.split(' ').getOrNull(1) ?: return ""
        return try {
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(blob))
            "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash)
        } catch (_: IllegalArgumentException) {
            ""
        }
    }
}
