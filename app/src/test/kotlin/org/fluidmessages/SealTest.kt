package org.fluidmessages

import java.security.GeneralSecurityException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SealTest {
    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** draft-irtf-cfrg-xchacha-03, appendix A.3.1. */
    @Test fun xchachaKnownAnswer() {
        val key = hex("808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f")
        val nonce = hex("404142434445464748494a4b4c4d4e4f5051525354555657")
        val aad = hex("50515253c0c1c2c3c4c5c6c7")
        val sealed = hex("bd6d179d3e83d43b9576579493c0e939572a1700252bfaccbed2902c21396cbb731c7f1b0b4aa6440bf3a82f4eda7e39ae64c6708c54c216cb96b72e1213b4522f8c9ba40db5d945b11b69b982c1bb9e3f3fac2bc369488f76b2383565d3fff921f9664c97637da9768812f615c68b13b52e" +
            "c0875924c1c7987947deafd8780acf49")
        val plain = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it."
        assertEquals(plain, String(Seal.open(key, nonce + sealed, aad)))
    }

    @Test fun sealsAndRefusesChanges() {
        val key = Seal.randomBytes(32)
        val aad = "place".toByteArray()
        val sealed = Seal.seal(key, "fictional note".toByteArray(), aad)
        assertEquals(24 + 14 + 16, sealed.size)
        assertEquals("fictional note", String(Seal.open(key, sealed, aad)))
        assertNotEquals(sealed.toList(), Seal.seal(key, "fictional note".toByteArray(), aad).toList())
        for (index in listOf(0, 23, 24, sealed.size - 1)) {
            val changed = sealed.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            try { Seal.open(key, changed, aad); fail("changed byte $index opened") } catch (expected: GeneralSecurityException) {}
        }
        try { Seal.open(key, sealed, "other place".toByteArray()); fail("other place opened") } catch (expected: GeneralSecurityException) {}
        try { Seal.open(Seal.randomBytes(32), sealed, aad); fail("other key opened") } catch (expected: GeneralSecurityException) {}
    }

    /** Checked against Python's cryptography (OpenSSL), which also gives RFC 9106's own answer. */
    @Test fun argon2idKnownAnswer() {
        val key = Seal.argon2id("pässword", "somesaltsomesalt".toByteArray(), Seal.Stretch(64, 3, 1))
        assertArrayEquals(hex("59b50929d773a9e2a2d8e1dc0ccc15ff150b6b29fae8aa108fb241f1d8a401a0"), key)
    }

    @Test fun passcodes() {
        val small = Seal.Stretch(64, 1, 1)
        val stored = Seal.hashCode("4821", small)
        assertTrue(stored.startsWith("a2$64$1$1$"))
        assertTrue(Seal.checkCode(stored, "4821"))
        assertFalse(Seal.checkCode(stored, "4822"))
        assertFalse(Seal.checkCode(stored, ""))
        assertNotEquals(stored, Seal.hashCode("4821", small))
        // Only the current settings count as current, so older ones are saved again.
        assertFalse(Seal.currentCode(stored))
        assertTrue(Seal.currentCode("a2$" + Seal.Stretch.CODE + "\$abc\$def"))
        // Damaged, older, or greedy forms never match and never run.
        assertFalse(Seal.checkCode(stored.replace("a2$", "a3$"), "4821"))
        assertFalse(Seal.checkCode(stored.substringBeforeLast('$'), "4821"))
        assertFalse(Seal.checkCode("a2$4194304$1$1$" + stored.split('$')[4] + "$" + stored.split('$')[5], "4821"))
        assertFalse(Seal.checkCode("a2$64$0$1$" + stored.split('$')[4] + "$" + stored.split('$')[5], "4821"))
        assertFalse(Seal.checkCode("c2FsdA.aGFzaA", "4821"))
        val hash = stored.split('$')[5].toCharArray().also { it[0] = if (it[0] == 'A') 'B' else 'A' }
        assertFalse(Seal.checkCode(stored.substringBeforeLast('$') + "$" + String(hash), "4821"))
    }

    @Test fun backupMemoryFollowsTheAppsLimit() {
        assertEquals(Seal.Stretch(64 * 1024, 3, 1), Seal.Stretch.forBackups(128L shl 20))
        assertEquals(Seal.Stretch(170 * 1024, 3, 1), Seal.Stretch.forBackups(512L shl 20))
        assertEquals(Seal.Stretch(256 * 1024, 2, 1), Seal.Stretch.forBackups(1L shl 30))
        assertEquals(Seal.Stretch(256 * 1024, 2, 1), Seal.Stretch.forBackups(8L shl 30))
        assertNull(Seal.Stretch.parse("2000000$1$1"))
        assertEquals(Seal.Stretch.CODE, Seal.Stretch.parse(Seal.Stretch.CODE.toString()))
    }

    @Test fun fm2Texts() {
        val inner = byteArrayOf(1, 0, 0, 0, 0) + "See you at the fictional café".toByteArray()
        val blob = TextSeal.seal("ABCD-EFGH-JKLM-NPQR-STUV", inner)
        assertEquals(4 + 24 + inner.size + 16, blob.size)
        assertArrayEquals(inner, TextSeal.open("ABCD-EFGH-JKLM-NPQR-STUV", blob))
        assertNull(TextSeal.open("WXYZ-EFGH-JKLM-NPQR-STUV", blob))
        val changed = blob.copyOf().also { it[30] = (it[30].toInt() xor 1).toByte() }
        assertNull(TextSeal.open("ABCD-EFGH-JKLM-NPQR-STUV", changed))
        val otherId = blob.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertNull(TextSeal.open("ABCD-EFGH-JKLM-NPQR-STUV", otherId))
        assertNull(TextSeal.open("ABCD-EFGH-JKLM-NPQR-STUV", blob.copyOf(20)))
    }
}
