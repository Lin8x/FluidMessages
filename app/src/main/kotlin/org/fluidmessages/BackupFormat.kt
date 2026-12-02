package org.fluidmessages

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.MemoryLimitException
import org.tukaani.xz.XZ
import org.tukaani.xz.XZInputStream
import org.tukaani.xz.XZOutputStream

/**
 * The .fmb file around a backup's JSON (Backup.java builds and restores the JSON itself, which this never changes).
 *
 * FMB1, read forever: "FMB1", a flag byte (0 plain, otherwise encrypted), then salt 16, nonce 12, and
 * AES-256-GCM(gzip(JSON)) with a PBKDF2-HMAC-SHA256 key (600 000 rounds), or gzip(JSON).
 *
 * FMB2, written now: a 16-byte header, then salt 16 and nonce 12 when encrypted.
 *   0 "FMB2" | 4 version 2 | 5 compression (1 gzip, 2 xz) | 6 encryption (0 none, 1 AES-256-GCM)
 *   | 7 key derivation (0 none, 1 PBKDF2-HMAC-SHA256, 2 Argon2id v1.3) | 8 memory in KiB or PBKDF2 rounds (uint32)
 *   | 12 Argon2id time cost | 13 Argon2id parallelism | 14 reserved, 0 (2 bytes)
 * Encrypted, AES-256-GCM seals the compressed JSON with every header byte (all 44) as associated data, so a changed
 * header doesn't open. Plain, the compressed JSON is followed by SHA-256(header and payload) to catch damage.
 *
 * The same layout is written and read by FluidMessages Web (settings.js) and scripts/make-fmb-vectors.
 * Deriving the key takes a few seconds and 64 to 256 MiB, so callers run this off the main thread.
 */
object BackupFormat {
    const val MAX = 64 * 1024 * 1024
    // Readers refuse more than this, so a crafted file can't use up the phone's memory or keep it busy for minutes.
    const val ARGON2_MAX_MEMORY = 1024 * 1024
    const val ARGON2_MAX_TIME = 20
    const val ARGON2_MAX_PARALLEL = 8
    const val PBKDF2_MAX = 10_000_000
    private const val V1 = 0x464D4231
    private const val V2 = 0x464D4232
    private const val HEADER = 16
    private const val SEALED_HEADER = HEADER + 16 + 12
    private const val TAG = 16
    // Enough for any xz preset (preset 9 needs 65 MiB to read); a file asking for more isn't one this app made.
    private const val XZ_MEMORY_KIB = 72 * 1024

    /** Why a file didn't open, in the words people see. */
    enum class Problem(val words: String) {
        NOT_BACKUP("This is not a FluidMessages backup."),
        NEWER("This backup is from a newer version of FluidMessages."),
        UNSAFE("This backup asks for more memory or time to unlock than FluidMessages allows, so it wasn’t opened. The file may be damaged."),
        DAMAGED("This file is damaged."),
        PASSWORD("That password isn’t right, or the file is damaged."),
        NEEDS_PASSWORD("This backup has a password. Enter it to open the backup."),
        TOO_LARGE("This backup is too large."),
    }

    class Failure(val problem: Problem, cause: Throwable? = null) : IOException(problem.words, cause)

    enum class Compression(val code: Int) { GZIP(1), XZ(2) }

    /** How the key comes from the password. For PBKDF2, [memory] holds the rounds. */
    data class Key(val kind: Int, val memory: Int, val time: Int, val parallel: Int) {
        companion object {
            const val PBKDF2_KIND = 1
            const val ARGON2ID_KIND = 2
            @JvmField val ARGON2ID = Key(ARGON2ID_KIND, 64 * 1024, 3, 1)
            @JvmField val PBKDF2 = Key(PBKDF2_KIND, 600_000, 0, 0)
        }
    }

    /** The defaults: xz, and Argon2id with 64 MiB, 3 passes, 1 lane. The phone asks for more memory when it has it (Backup.java). */
    data class Choice(val compression: Compression = Compression.XZ, val key: Key = Key.ARGON2ID)

    /** A new FMB2 file holding [json]. An empty [password] makes a plain file with a SHA-256 check at the end. */
    @JvmStatic
    @JvmOverloads
    fun encode(json: ByteArray, password: String, choice: Choice = Choice(), random: SecureRandom = SecureRandom()): ByteArray {
        if (json.size > MAX) throw Failure(Problem.TOO_LARGE)
        val packed = compress(json, choice.compression)
        if (packed.size > MAX) throw Failure(Problem.TOO_LARGE)
        val encrypted = password.isNotEmpty()
        val key = choice.key
        val header = ByteBuffer.allocate(if (encrypted) SEALED_HEADER else HEADER)
            .putInt(V2).put(2).put(choice.compression.code.toByte()).put((if (encrypted) 1 else 0).toByte())
            .put((if (encrypted) key.kind else 0).toByte()).putInt(if (encrypted) key.memory else 0)
            .put((if (encrypted) key.time else 0).toByte()).put((if (encrypted) key.parallel else 0).toByte()).putShort(0)
        if (!encrypted) {
            val bytes = header.array()
            val digest = MessageDigest.getInstance("SHA-256").run { update(bytes); update(packed); digest() }
            return ByteArrayOutputStream(bytes.size + packed.size + digest.size).apply {
                write(bytes); write(packed); write(digest)
            }.toByteArray()
        }
        checkKey(key)
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        val bytes = header.put(salt).put(nonce).array()
        val cipher = cipher(Cipher.ENCRYPT_MODE, derive(password, salt, key), nonce)
        cipher.updateAAD(bytes)
        val sealed = cipher.doFinal(packed)
        return bytes + sealed
    }

    /** The JSON inside an FMB1 or FMB2 file, or [Failure] saying why it didn't open. */
    @JvmStatic
    fun decode(file: ByteArray, password: String): ByteArray {
        if (file.size >= 4) when (ByteBuffer.wrap(file, 0, 4).int) {
            V1 -> return decodeV1(file, password)
            V2 -> return decodeV2(file, password)
        }
        if (file.size >= 4 && file[0] == 'F'.code.toByte() && file[1] == 'M'.code.toByte() && file[2] == 'B'.code.toByte()
            && file[3] in '3'.code.toByte()..'9'.code.toByte()) throw Failure(Problem.NEWER)
        throw Failure(Problem.NOT_BACKUP)
    }

    /** Reads a whole backup file, refusing one larger than any backup can be. */
    @JvmStatic
    fun readFile(input: InputStream): ByteArray {
        val bytes = input.readNBytes(MAX + 1024)
        if (bytes.size == MAX + 1024 && input.read() != -1) throw Failure(Problem.TOO_LARGE)
        return bytes
    }

    private fun decodeV1(file: ByteArray, password: String): ByteArray {
        if (file.size < 5) throw Failure(Problem.DAMAGED)
        if (file[4].toInt() == 0) {
            if (file.size - 5 > MAX) throw Failure(Problem.TOO_LARGE)
            return decompress(file.copyOfRange(5, file.size), Compression.GZIP)
        }
        if (file.size < 5 + 28 + TAG) throw Failure(Problem.DAMAGED)
        if (file.size - 33 > MAX) throw Failure(Problem.TOO_LARGE)
        if (password.isEmpty()) throw Failure(Problem.NEEDS_PASSWORD)
        val cipher = cipher(Cipher.DECRYPT_MODE, derive(password, file.copyOfRange(5, 21), Key.PBKDF2), file.copyOfRange(21, 33))
        return decompress(open(cipher, file, 33), Compression.GZIP)
    }

    private fun decodeV2(file: ByteArray, password: String): ByteArray {
        if (file.size < HEADER) throw Failure(Problem.DAMAGED)
        val header = ByteBuffer.wrap(file, 0, HEADER)
        header.int
        val version = header.get().toInt() and 0xFF
        val compressionCode = header.get().toInt() and 0xFF
        val encryption = header.get().toInt() and 0xFF
        val kind = header.get().toInt() and 0xFF
        val memory = header.int.toLong() and 0xFFFFFFFFL
        val time = header.get().toInt() and 0xFF
        val parallel = header.get().toInt() and 0xFF
        val reserved = header.short.toInt()
        val compression = Compression.entries.firstOrNull { it.code == compressionCode }
        if (version != 2 || compression == null || encryption > 1 || kind > Key.ARGON2ID_KIND || reserved != 0) {
            throw Failure(Problem.NEWER)
        }
        if (encryption == 0) {
            if (kind != 0 || memory != 0L || time != 0 || parallel != 0) throw Failure(Problem.DAMAGED)
            if (file.size < HEADER + 32) throw Failure(Problem.DAMAGED)
            if (file.size - HEADER - 32 > MAX) throw Failure(Problem.TOO_LARGE)
            val end = file.size - 32
            val digest = MessageDigest.getInstance("SHA-256").run { update(file, 0, end); digest() }
            if (!MessageDigest.isEqual(digest, file.copyOfRange(end, file.size))) throw Failure(Problem.DAMAGED)
            return decompress(file.copyOfRange(HEADER, end), compression)
        }
        if (kind == 0) throw Failure(Problem.DAMAGED)
        // A memory or round count past Int.MAX_VALUE is far over the limits, so it's refused as one.
        val key = Key(kind, memory.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), time, parallel)
        checkKey(key)
        if (file.size < SEALED_HEADER + TAG) throw Failure(Problem.DAMAGED)
        if (file.size - SEALED_HEADER > MAX + TAG) throw Failure(Problem.TOO_LARGE)
        if (password.isEmpty()) throw Failure(Problem.NEEDS_PASSWORD)
        val cipher = cipher(Cipher.DECRYPT_MODE, derive(password, file.copyOfRange(16, 32), key), file.copyOfRange(32, 44))
        cipher.updateAAD(file, 0, SEALED_HEADER)
        return decompress(open(cipher, file, SEALED_HEADER), compression)
    }

    /** Refuses key settings that would take too much memory or time before any work is done, and impossible ones. */
    private fun checkKey(key: Key) {
        when (key.kind) {
            Key.ARGON2ID_KIND -> {
                if (key.memory > ARGON2_MAX_MEMORY || key.time > ARGON2_MAX_TIME || key.parallel > ARGON2_MAX_PARALLEL) {
                    throw Failure(Problem.UNSAFE)
                }
                if (key.time < 1 || key.parallel < 1 || key.memory < 8 * key.parallel) throw Failure(Problem.DAMAGED)
            }
            Key.PBKDF2_KIND -> {
                if (key.memory > PBKDF2_MAX) throw Failure(Problem.UNSAFE)
                if (key.memory < 1 || key.time != 0 || key.parallel != 0) throw Failure(Problem.DAMAGED)
            }
            else -> throw Failure(Problem.NEWER)
        }
    }

    private fun open(cipher: Cipher, file: ByteArray, offset: Int): ByteArray = try {
        cipher.doFinal(file, offset, file.size - offset)
    } catch (error: AEADBadTagException) {
        throw Failure(Problem.PASSWORD, error)
    } catch (error: GeneralSecurityException) {
        throw Failure(Problem.PASSWORD, error)
    }

    private fun derive(password: String, salt: ByteArray, key: Key): ByteArray {
        if (key.kind == Key.PBKDF2_KIND) {
            val spec = PBEKeySpec(password.toCharArray(), salt, key.memory, 256)
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }
        val secret = password.toByteArray(Charsets.UTF_8)
        try {
            val generator = Argon2BytesGenerator()
            generator.init(Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withSalt(salt).withMemoryAsKB(key.memory).withIterations(key.time).withParallelism(key.parallel).build())
            return ByteArray(32).also { generator.generateBytes(secret, it) }
        } finally {
            secret.fill(0)
        }
    }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray): Cipher = try {
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)) }
    } finally {
        key.fill(0)
    }

    private fun compress(json: ByteArray, compression: Compression): ByteArray {
        val output = ByteArrayOutputStream()
        when (compression) {
            Compression.GZIP -> GZIPOutputStream(output).use { it.write(json) }
            Compression.XZ -> XZOutputStream(output, LZMA2Options(6), XZ.CHECK_CRC64).use { it.write(json) }
        }
        return output.toByteArray()
    }

    private fun decompress(packed: ByteArray, compression: Compression): ByteArray {
        val json = try {
            val input = ByteArrayInputStream(packed)
            when (compression) {
                Compression.GZIP -> GZIPInputStream(input)
                Compression.XZ -> XZInputStream(input, XZ_MEMORY_KIB)
            }.use { it.readNBytes(MAX + 1) }
        } catch (error: MemoryLimitException) {
            throw Failure(Problem.UNSAFE, error)
        } catch (error: IOException) {
            throw Failure(Problem.DAMAGED, error)
        } catch (error: RuntimeException) {
            throw Failure(Problem.DAMAGED, error)
        }
        if (json.size > MAX) throw Failure(Problem.TOO_LARGE)
        return json
    }
}
