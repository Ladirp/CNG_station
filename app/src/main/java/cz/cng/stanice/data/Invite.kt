package cz.cng.stanice.data

import kotlinx.serialization.Serializable
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class Access(val repo: String, val token: String)

class Invitation(val link: String, val code: String)

/**
 * Invitation for another phone. The link carries the access to the backup encrypted by a code
 * that is passed on separately, so the link alone opens nothing.
 */
object Invite {
    const val PAGE = "https://ladirp.github.io/CNG_station/"
    const val SCHEME = "cngstanice"
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private const val ROUNDS = 200_000
    private val random = SecureRandom()
    private val payload = Regex("""#p=([A-Za-z0-9_-]{60,})""")

    fun create(access: Access): Invitation {
        val code = (1..8).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(code, salt), GCMParameterSpec(128, iv)) }
        val data = salt + iv + c.doFinal(json.encodeToString(Access.serializer(), access).toByteArray())
        return Invitation(PAGE + "#p=" + Base64.getUrlEncoder().withoutPadding().encodeToString(data), code.chunked(4).joinToString("-"))
    }

    /** Finds the invitation in a link or in a whole pasted message. */
    fun find(text: String): String? = payload.find(text)?.groupValues?.get(1)

    /** Returns null when the code does not fit. */
    fun open(payload: String, code: String): Access? = try {
        val raw = Base64.getUrlDecoder().decode(payload)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(normalize(code), raw.copyOfRange(0, 16)), GCMParameterSpec(128, raw, 16, 12))
        json.decodeFromString<Access>(String(c.doFinal(raw, 28, raw.size - 28)))
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    fun normalize(code: String) = code.uppercase().filter { it.isLetterOrDigit() }

    private fun key(code: String, salt: ByteArray) = SecretKeySpec(
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(code.toCharArray(), salt, ROUNDS, 256)).encoded, "AES",
    )
}
