package org.fluidmessages

import java.nio.ByteBuffer
import java.security.SecureRandom
import org.fluidmessages.BackupFormat.Choice
import org.fluidmessages.BackupFormat.Compression
import org.fluidmessages.BackupFormat.Failure
import org.fluidmessages.BackupFormat.Key
import org.fluidmessages.BackupFormat.Problem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupFormatTest {
    private val password = "correct horse battery staple"
    // Fictional content only, with accents and an emoji so the text survives as UTF-8.
    private val json = """{"version":1,"categories":1,"sms":[{"address":"+12025550188","body":"Fixture: the café opens at nine ☀️","date":1700000000000,"type":1,"read":1,"sentAt":0}]}"""
        .toByteArray(Charsets.UTF_8)
    // Small Argon2id settings keep most round trips quick; one test uses the phone's real ones.
    private val quickArgon = Key(Key.ARGON2ID_KIND, 256, 2, 1)
    private val kinds = mapOf("damaged" to Problem.DAMAGED, "newer" to Problem.NEWER, "unsafe" to Problem.UNSAFE,
        "password" to Problem.PASSWORD, "needs-password" to Problem.NEEDS_PASSWORD, "not-backup" to Problem.NOT_BACKUP,
        "too-large" to Problem.TOO_LARGE)

    private fun resource(name: String) = javaClass.getResource("/fmb-vectors/$name")!!.readBytes()

    private fun problem(file: ByteArray, secret: String): Problem? = try {
        BackupFormat.decode(file, secret)
        null
    } catch (error: Failure) {
        error.problem
    }

    @Test
    fun readsEverySharedVector() {
        // The same files scripts/backup-format-test opens with FluidMessages Web's reader (made by scripts/make-fmb-vectors).
        val content = resource("content.json")
        val rows = resource("manifest.tsv").toString(Charsets.UTF_8).lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(rows.size >= 20)
        val opened = mutableListOf<String>()
        for (row in rows) {
            val (name, secret, expected) = row.split("\t")
            val file = resource(name)
            if (expected == "ok") {
                assertArrayEquals(name, content, BackupFormat.decode(file, secret))
                opened += name
            } else {
                assertEquals(name, kinds.getValue(expected), problem(file, secret))
            }
        }
        assertTrue(opened.containsAll(listOf("v1-encrypted.fmb", "v1-plain.fmb", "v2-xz-argon2id.fmb", "v2-gzip-argon2id.fmb",
            "v2-gzip-pbkdf2.fmb", "v2-xz-plain.fmb")))
    }

    @Test
    fun writesTheDefaultLayout() {
        val file = BackupFormat.encode(json, password)
        val header = ByteBuffer.wrap(file)
        assertEquals(0x464D4232, header.int)
        assertEquals(2, header.get().toInt())
        assertEquals(2, header.get().toInt()) // xz
        assertEquals(1, header.get().toInt()) // AES-256-GCM
        assertEquals(2, header.get().toInt()) // Argon2id
        assertEquals(65536, header.int)
        assertEquals(3, header.get().toInt())
        assertEquals(1, header.get().toInt())
        assertEquals(0, header.short.toInt())
        assertArrayEquals(json, BackupFormat.decode(file, password))
        assertEquals(Problem.PASSWORD, problem(file, "not the password"))
    }

    @Test
    fun plainBackupsEndWithAChecksum() {
        val file = BackupFormat.encode(json, "")
        assertEquals(listOf<Byte>(2, 2, 0, 0), file.slice(4..7))
        assertTrue(file.copyOfRange(8, 16).all { it.toInt() == 0 })
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(file.copyOfRange(0, file.size - 32))
        assertArrayEquals(digest, file.copyOfRange(file.size - 32, file.size))
        assertArrayEquals(json, BackupFormat.decode(file, ""))
        assertArrayEquals("a password isn't needed for a plain file", json, BackupFormat.decode(file, password))
    }

    @Test
    fun roundTripsEveryVariant() {
        for (compression in Compression.entries) {
            for (key in listOf(quickArgon, Key(Key.PBKDF2_KIND, 1000, 0, 0))) {
                val choice = Choice(compression, key)
                val file = BackupFormat.encode(json, password, choice)
                assertEquals(compression.code, file[5].toInt())
                assertEquals(key.kind, file[7].toInt())
                assertArrayEquals("$choice", json, BackupFormat.decode(file, password))
            }
            val plain = BackupFormat.encode(json, "", Choice(compression))
            assertArrayEquals(json, BackupFormat.decode(plain, ""))
        }
        // The web's choice: gzip with the full Argon2id settings.
        val web = BackupFormat.encode(json, password, Choice(Compression.GZIP, Key.ARGON2ID))
        assertArrayEquals(json, BackupFormat.decode(web, password))
    }

    @Test
    fun saltAndNonceAreFreshEachTime() {
        val choice = Choice(Compression.GZIP, quickArgon)
        val first = BackupFormat.encode(json, password, choice)
        val second = BackupFormat.encode(json, password, choice, SecureRandom())
        assertTrue(!first.copyOfRange(16, 44).contentEquals(second.copyOfRange(16, 44)))
    }

    @Test
    fun anyChangedByteFailsToOpen() {
        val sealed = BackupFormat.encode(json, password, Choice(Compression.XZ, quickArgon))
        // Every header byte, the salt, the nonce, the ciphertext, and the tag.
        for (offset in sealed.indices) {
            val changed = sealed.copyOf().also { it[offset] = (it[offset].toInt() xor 0x01).toByte() }
            val result = problem(changed, password)
            assertTrue("byte $offset opened after a change", result != null)
        }
        // Compression gzip ⇄ xz is still a valid header: only the associated data catches it.
        val swapped = sealed.copyOf().also { it[5] = 1 }
        assertEquals(Problem.PASSWORD, problem(swapped, password))
        val plain = BackupFormat.encode(json, "", Choice(Compression.XZ))
        for (offset in plain.indices) {
            val changed = plain.copyOf().also { it[offset] = (it[offset].toInt() xor 0x01).toByte() }
            assertTrue("plain byte $offset opened after a change", problem(changed, "") != null)
        }
    }

    @Test
    fun truncatedFilesFail() {
        val sealed = BackupFormat.encode(json, password, Choice(Compression.GZIP, quickArgon))
        val plain = BackupFormat.encode(json, "", Choice(Compression.XZ))
        for (length in listOf(0, 3, 4, 5, 15, 16, 43, 44, 59, sealed.size - 1)) {
            assertTrue("sealed cut to $length", problem(sealed.copyOf(length), password) != null)
        }
        for (length in listOf(16, 47, 48, plain.size - 1)) {
            assertEquals("plain cut to $length", Problem.DAMAGED, problem(plain.copyOf(length), ""))
        }
        assertEquals(Problem.PASSWORD, problem(sealed.copyOf(sealed.size - 1), password))
    }

    private fun withKey(base: ByteArray, kind: Int, memory: Long, time: Int, parallel: Int) = base.copyOf().also {
        it[7] = kind.toByte()
        ByteBuffer.wrap(it, 8, 4).putInt(memory.toInt())
        it[12] = time.toByte()
        it[13] = parallel.toByte()
    }

    @Test
    fun refusesUnsafeKeySettingsBeforeAnyWork() {
        val base = BackupFormat.encode(json, password, Choice(Compression.XZ, quickArgon))
        val started = System.nanoTime()
        assertEquals(Problem.UNSAFE, problem(withKey(base, 2, 1024L * 1024 + 1, 3, 1), password))
        assertEquals(Problem.UNSAFE, problem(withKey(base, 2, 0xFFFFFFFFL, 3, 1), password))
        assertEquals(Problem.UNSAFE, problem(withKey(base, 2, 65536, 21, 1), password))
        assertEquals(Problem.UNSAFE, problem(withKey(base, 2, 65536, 3, 9), password))
        assertEquals(Problem.UNSAFE, problem(withKey(base, 2, 65536, 255, 255), password))
        assertEquals(Problem.UNSAFE, problem(withKey(base, 1, 10_000_001, 0, 0), password))
        assertTrue("refusing took real work", System.nanoTime() - started < 2_000_000_000L)
        assertEquals(Problem.DAMAGED, problem(withKey(base, 2, 65536, 0, 1), password))
        assertEquals(Problem.DAMAGED, problem(withKey(base, 2, 65536, 3, 0), password))
        assertEquals(Problem.DAMAGED, problem(withKey(base, 2, 7, 1, 1), password))
        assertEquals(Problem.DAMAGED, problem(withKey(base, 1, 0, 0, 0), password))
        assertEquals(Problem.DAMAGED, problem(withKey(base, 1, 1000, 3, 0), password))
        assertEquals(Problem.DAMAGED, problem(withKey(base, 0, 0, 0, 0), password))
        // At the limits the settings are accepted (and only fail because they aren't this file's key).
        assertEquals(Problem.PASSWORD, problem(withKey(base, 2, 256, 1, 8), password))
        assertEquals(Problem.PASSWORD, problem(withKey(base, 2, 64, 20, 1), password))
        try {
            BackupFormat.encode(json, password, Choice(Compression.XZ, Key(Key.ARGON2ID_KIND, 2 * 1024 * 1024, 3, 1)))
            fail("wrote a backup it would refuse to read")
        } catch (error: Failure) {
            assertEquals(Problem.UNSAFE, error.problem)
        }
    }

    @Test
    fun unknownValuesAreFromANewerVersion() {
        val base = BackupFormat.encode(json, password, Choice(Compression.XZ, quickArgon))
        for ((offset, value) in listOf(4 to 3, 5 to 0, 5 to 3, 6 to 2, 7 to 3, 14 to 1, 15 to 1)) {
            val changed = base.copyOf().also { it[offset] = value.toByte() }
            assertEquals("byte $offset = $value", Problem.NEWER, problem(changed, password))
        }
        assertEquals(Problem.NEWER, problem("FMB3".toByteArray() + base.copyOfRange(4, base.size), password))
        assertEquals(Problem.NOT_BACKUP, problem("PK\u0003\u0004 fixture".toByteArray(), password))
        assertEquals(Problem.NEEDS_PASSWORD, problem(base, ""))
    }

    @Test
    fun sizeLimits() {
        try {
            BackupFormat.encode(ByteArray(BackupFormat.MAX + 1), "", Choice(Compression.GZIP))
            fail("wrote more than the limit")
        } catch (error: Failure) {
            assertEquals(Problem.TOO_LARGE, error.problem)
        }
        // Expands past 64 MiB: refused while reading, not after.
        val bomb = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.GZIPOutputStream(out).use { zip -> val zeros = ByteArray(1 shl 20); repeat(65) { zip.write(zeros) } }
        }.toByteArray()
        val header = ByteBuffer.allocate(16).putInt(0x464D4232).put(2).put(1).put(0).put(0).putInt(0).put(0).put(0).putShort(0).array()
        val digest = java.security.MessageDigest.getInstance("SHA-256").run { update(header); update(bomb); digest() }
        assertEquals(Problem.TOO_LARGE, problem(header + bomb + digest, ""))
        assertEquals(Problem.TOO_LARGE, problem("FMB1".toByteArray() + byteArrayOf(0) + bomb, ""))
        val huge = java.io.ByteArrayInputStream(ByteArray(BackupFormat.MAX + 2048))
        try {
            BackupFormat.readFile(huge)
            fail("read a file larger than any backup")
        } catch (error: Failure) {
            assertEquals(Problem.TOO_LARGE, error.problem)
        }
    }
}
