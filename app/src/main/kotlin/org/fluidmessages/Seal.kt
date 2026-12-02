package org.fluidmessages

import com.google.crypto.tink.subtle.XChaCha20Poly1305
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/**
 * The phone's building blocks for stored data, passcodes, and FM2 texts, all from audited libraries:
 * XChaCha20-Poly1305 from Google's Tink (24-byte random nonces, so random nonces never repeat in practice) and
 * Argon2id v1.3 from Bouncy Castle. Nothing here is plain Android so the JVM tests run the very same code.
 *
 * Every stored form names its algorithm and settings, so a later version can change them and still read these.
 */
object Seal {
    const val KEY = 32
    const val NONCE = 24
    const val TAG = 16
    private val random = SecureRandom()

    /** nonce (24) ‖ ciphertext ‖ tag (16). [aad] is checked but not stored: a value moved to another place won't open. */
    @JvmStatic fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray = XChaCha20Poly1305(key).encrypt(plain, aad)

    /** The original bytes; throws GeneralSecurityException if the key, [aad], or any byte is wrong. */
    @JvmStatic fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray = XChaCha20Poly1305(key).decrypt(sealed, aad)

    @JvmStatic fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)

    /** Argon2id settings: memory in KiB, passes, lanes. */
    data class Stretch(val memory: Int, val time: Int, val parallel: Int) {
        override fun toString() = "$memory\$$time\$$parallel"

        companion object {
            /** Passcodes and the private folder: RFC 9106's second recommendation (64 MiB, 3 passes), under a second. */
            @JvmField val CODE = Stretch(64 * 1024, 3, 1)
            /** FM2 texts: both phones must use the same, so this never changes for FM2. */
            @JvmField val TEXTS = Stretch(64 * 1024, 3, 1)
            // A stored value asking for more is refused, so damaged settings can't use up the phone's memory.
            const val MAX_MEMORY = 1024 * 1024
            const val MAX_TIME = 20
            const val MAX_PARALLEL = 8

            /**
             * Backups: as much memory as this app may use, up to 256 MiB (a third of the app's memory limit, at least
             * 64 MiB), with fewer passes when there's more memory.
             */
            @JvmStatic fun forBackups(maxHeapBytes: Long): Stretch {
                val kib = (maxHeapBytes / 3 / 1024).coerceIn(64L * 1024, 256L * 1024).toInt() / 1024 * 1024
                return Stretch(kib, if (kib >= 256 * 1024) 2 else 3, 1)
            }

            @JvmStatic fun parse(text: String): Stretch? {
                val parts = text.split('$')
                if (parts.size != 3) return null
                val value = Stretch(parts[0].toIntOrNull() ?: return null, parts[1].toIntOrNull() ?: return null, parts[2].toIntOrNull() ?: return null)
                return value.takeIf { it.usable() }
            }
        }

        fun usable() = memory in 8 * parallel..MAX_MEMORY && time in 1..MAX_TIME && parallel in 1..MAX_PARALLEL
    }

    /** A 32-byte key from a passcode. The password bytes are wiped afterwards. */
    @JvmStatic @JvmOverloads fun argon2id(secret: String, salt: ByteArray, stretch: Stretch, length: Int = KEY): ByteArray {
        require(stretch.usable()) { "Unusable Argon2id settings" }
        val bytes = secret.toByteArray(Charsets.UTF_8)
        try {
            val generator = Argon2BytesGenerator()
            generator.init(Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withSalt(salt).withMemoryAsKB(stretch.memory).withIterations(stretch.time).withParallelism(stretch.parallel).build())
            return ByteArray(length).also { generator.generateBytes(bytes, it) }
        } finally {
            bytes.fill(0)
        }
    }

    private val b64 = Base64.getEncoder().withoutPadding()
    private val unb64 = Base64.getDecoder()

    /** "a2$memory$time$lanes$salt$hash": a passcode check that names how it was made. */
    @JvmStatic @JvmOverloads fun hashCode(code: String, stretch: Stretch = Stretch.CODE): String {
        val salt = randomBytes(16)
        val hash = argon2id(code, salt, stretch)
        try { return "a2\$$stretch\$" + b64.encodeToString(salt) + "$" + b64.encodeToString(hash) } finally { hash.fill(0) }
    }

    /** Whether [stored] is in this version's form (so a match with an older form should be saved again in this one). */
    @JvmStatic fun currentCode(stored: String) = stored.startsWith("a2\$" + Stretch.CODE + "$")

    /** Checks a passcode against [hashCode]'s form, in constant time. False for any other form. */
    @JvmStatic fun checkCode(stored: String, code: String): Boolean {
        val parts = stored.split('$')
        if (parts.size != 6 || parts[0] != "a2") return false
        val stretch = Stretch.parse(parts[1] + "$" + parts[2] + "$" + parts[3]) ?: return false
        return try {
            val expected = unb64.decode(parts[5])
            if (expected.size !in 16..64) return false
            val actual = argon2id(code, unb64.decode(parts[4]), stretch, expected.size)
            try { MessageDigest.isEqual(actual, expected) } finally { actual.fill(0) }
        } catch (error: IllegalArgumentException) { false }
    }
}

/**
 * FM2 texts (SmsCrypto.java has the whole format): the part after "FM2:", before Base64, is a 4-byte key id and
 * XChaCha20-Poly1305 with "FM2" and the key id as associated data, under Argon2id of the shared key.
 */
object TextSeal {
    private val salt = "FluidMessages SMS 2".toByteArray(Charsets.US_ASCII)
    private val keys = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    /** Argon2id takes most of a second, so each shared key is worked out once per run. */
    private fun key(sharedKey: String) = keys.getOrPut(sharedKey) { Seal.argon2id(sharedKey, salt, Seal.Stretch.TEXTS) }

    private fun keyId(key: ByteArray): ByteArray {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal("FluidMessages key id 2".toByteArray(Charsets.US_ASCII)).copyOf(4)
    }

    private fun aad(id: ByteArray) = "FM2".toByteArray(Charsets.US_ASCII) + id

    @JvmStatic fun seal(sharedKey: String, inner: ByteArray): ByteArray {
        val key = key(sharedKey)
        val id = keyId(key)
        return id + Seal.seal(key, inner, aad(id))
    }

    /** The inside, or null when this key isn't the one it was sealed with or anything was changed. */
    @JvmStatic fun open(sharedKey: String, blob: ByteArray): ByteArray? {
        if (blob.size < 4 + Seal.NONCE + Seal.TAG) return null
        val key = key(sharedKey)
        val id = blob.copyOf(4)
        if (!MessageDigest.isEqual(keyId(key), id)) return null
        return try { Seal.open(key, blob.copyOfRange(4, blob.size), aad(id)) } catch (error: java.security.GeneralSecurityException) { null }
    }
}
