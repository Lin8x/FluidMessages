package org.fluidmessages

import java.io.IOException
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Keep the last N, job ids and their migration, WebDAV dates, pre-restore checks, and file-server presets. */
class BackupDestinationsTest {
    private fun dated(day: Int, hex: String = "0000000$day".takeLast(8)) = "FluidMessages_2026-11-%02d_08-00-00_%s.fmb".format(day, hex)

    @Test fun keepsTheNewestDatedBackupsOnly() {
        val files = (1..7).map { BackupNames.Stored(dated(it), it * 1000L) } +
            BackupNames.Stored("Weekly.fmb", 0) + BackupNames.Stored("notes.txt", 0) +
            BackupNames.Stored("FluidMessages_2026-11-20_08-00-00-123456_abcdef12.fmb", 100_000)
        val doomed = BackupNames.prune(files, 3)
        assertEquals((1..5).map { dated(it) }.toSet(), doomed.toSet())
        assertFalse("Weekly.fmb" in doomed)
        assertEquals(emptyList<String>(), BackupNames.prune(files, 0))
        assertEquals(emptyList<String>(), BackupNames.prune(files, 50))
        // Equal times fall back to the name, the way restore picks the newest.
        assertEquals(listOf(dated(1)), BackupNames.prune(listOf(BackupNames.Stored(dated(1), 5), BackupNames.Stored(dated(2), 5)), 1))
        assertEquals("Keep every backup", BackupNames.keepLabel(0))
        assertEquals("Keep the last 10 backups", BackupNames.keepLabel(BackupNames.DEFAULT_KEEP))
    }

    @Test fun phoneAndServerDatedNamesMatch() {
        assertTrue(BackupNames.DATED.matcher("FluidMessages_2026-11-29_10-15-00_1a2b3c4d.fmb").matches())
        assertTrue(BackupNames.DATED.matcher("FluidMessages_2026-11-29_10-15-00-123456_1a2b3c4d.fmb").matches())
        assertFalse(BackupNames.DATED.matcher("FluidMessages_pending_1a2b.tmp").matches())
        assertFalse(BackupNames.DATED.matcher("My backup.fmb").matches())
    }

    @Test fun jobIdsNeverCollide() {
        // The original three FluidMessages Web destinations keep their ids, so their schedules run on unchanged.
        assertEquals(202, BackupNames.legacyCloudJob("onedrive"))
        assertEquals(203, BackupNames.legacyCloudJob("drive"))
        assertEquals(204, BackupNames.legacyCloudJob("s3"))
        assertEquals(-1, BackupNames.legacyCloudJob("dropbox"))
        // New ranges sit above every old file-server id (400 + hash % 5000) and below nothing else in use.
        val old = (0 until 2000).map { BackupNames.legacyServerJob("server-$it") }
        assertTrue(old.all { it in 400..5399 })
        assertTrue(BackupNames.CLOUD_FROM > 5399 && BackupNames.CLOUD_TO < BackupNames.SERVER_FROM)
        val fixed = setOf(61, 200, 201, 202, 203, 204, 205, 206, 207, 210)
        assertTrue(fixed.none { it in BackupNames.CLOUD_FROM..BackupNames.SERVER_TO })

        val ids = listOf("dropbox", "webdav", "sftp", "http", "b2")
        val assigned = BackupNames.assign(ids, mapOf("webdav" to 6000), BackupNames.CLOUD_FROM, BackupNames.CLOUD_TO)
        assertEquals(mapOf("dropbox" to 6001, "sftp" to 6002, "http" to 6003, "b2" to 6004), assigned)
        assertEquals(6000, BackupNames.free(listOf(6001), 6000, 6999))
        assertEquals(-1, BackupNames.free((6000..6002).toList(), 6000, 6002))
        assertEquals(1, BackupNames.assign(listOf("a", "b"), emptyMap(), 7000, 7000).size)
    }

    @Test fun fileServersMoveOffSharedHashedIds() {
        // Two servers whose ids hash to the same old job, which used to share one Android job.
        val ids = generateSequence(0) { it + 1 }.map { "s$it" }
        val pair = ids.take(20000).groupBy { BackupNames.legacyServerJob(it) }.values.first { it.size >= 2 }.take(2)
        assertEquals(BackupNames.legacyServerJob(pair[0]), BackupNames.legacyServerJob(pair[1]))
        val plan = BackupNames.planServerJobs(pair + "third", listOf(-1, -1, -1))
        assertEquals(listOf(7000, 7001, 7002), plan.values.toList())
        // Already migrated servers keep their slot; a duplicated or out-of-range slot gets a new one.
        val again = BackupNames.planServerJobs(listOf("a", "b", "c", "d"), listOf(7003, 7003, 450, 7000))
        assertEquals(mapOf("b" to 7001, "c" to 7002), again)
        assertEquals(emptyMap<String, Int>(), BackupNames.planServerJobs(listOf("a", "b"), listOf(7000, 7001)))
        assertEquals(7005, BackupNames.serverJob(7005, "x"))
        assertEquals(BackupNames.legacyServerJob("x"), BackupNames.serverJob(-1, "x"))
        assertEquals(BackupNames.legacyServerJob("x"), BackupNames.serverJob(6100, "x"))
    }

    @Test fun webDavNewestGoesByModificationTime() {
        val listing = """<?xml version="1.0"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response><d:href>/remote.php/dav/files/sam/FluidMessages/</d:href>
                <d:propstat><d:prop><d:getlastmodified>Sun, 29 Nov 2026 09:00:00 GMT</d:getlastmodified></d:prop></d:propstat></d:response>
              <d:response><d:href>/remote.php/dav/files/sam/FluidMessages/Zebra%20backup.fmb</d:href>
                <d:propstat><d:prop><d:getlastmodified>Fri, 27 Nov 2026 09:00:00 GMT</d:getlastmodified></d:prop></d:propstat></d:response>
              <d:response><d:href>/remote.php/dav/files/sam/FluidMessages/Alpha.fmb</d:href>
                <d:propstat><d:prop><d:getlastmodified>Sat, 28 Nov 2026 18:30:00 GMT</d:getlastmodified></d:prop></d:propstat></d:response>
              <D:response xmlns:D="DAV:"><D:href>https://nas.example.test/home/Old.fmb</D:href>
                <D:propstat><D:prop><D:getlastmodified>2026-11-01T08:00:00Z</D:getlastmodified></D:prop></D:propstat></D:response>
              <d:response><d:href>/remote.php/dav/files/sam/FluidMessages/NoDate.fmb</d:href></d:response>
              <d:response><d:href>/remote.php/dav/files/sam/FluidMessages/notes.txt</d:href></d:response>
            </d:multistatus>"""
        val found = FileServers.davListing(listing)
        // Oldest first; the newest by time is Alpha even though Zebra sorts last by name.
        assertEquals(listOf("NoDate.fmb", "Old.fmb", "Zebra backup.fmb", "Alpha.fmb"), found.map { it.name() })
        assertEquals(java.time.Instant.parse("2026-11-28T18:30:00Z").toEpochMilli(), found.last().modified())
        assertEquals(0L, FileServers.davDate("not a date"))
        assertEquals(java.time.Instant.parse("2026-11-29T09:00:00Z").toEpochMilli(), FileServers.davDate(" Sun, 29 Nov 2026 09:00:00 GMT "))
    }

    private fun v2(version: Int = 2, compression: Int = 1, encryption: Int = 1, kdf: Int = 2, memory: Int = 65536,
                   time: Int = 3, lanes: Int = 1, reserved: Int = 0): ByteArray =
        ByteBuffer.allocate(44).put("FMB2".toByteArray()).put(version.toByte()).put(compression.toByte()).put(encryption.toByte())
            .put(kdf.toByte()).putInt(memory).put(time.toByte()).put(lanes.toByte()).putShort(reserved.toShort()).array()

    private fun refused(head: ByteArray, size: Long, words: String) {
        try {
            BackupNames.check(head, size)
            fail("Accepted a bad header")
        } catch (error: IOException) {
            assertTrue(error.message, error.message!!.contains(words))
        }
    }

    @Test fun checksHeadersBeforeRestoring() {
        BackupNames.check("FMB1".toByteArray() + byteArrayOf(0, 0x1f), 7)
        BackupNames.check("FMB1".toByteArray() + ByteArray(60) { 1 }, 200)
        for (compression in 1..2) {
            BackupNames.check(v2(compression = compression), 500)
            BackupNames.check(v2(compression = compression, kdf = 1, memory = 600_000, time = 0, lanes = 0), 500)
            BackupNames.check(v2(compression = compression, encryption = 0, kdf = 0, memory = 0, time = 0, lanes = 0), 100)
        }
        BackupNames.check(v2(memory = 1024 * 1024, time = 20, lanes = 8), 500)
        refused("FMB3".toByteArray() + ByteArray(40), 100, "newer")
        refused(v2(version = 3), 500, "newer")
        refused(v2(compression = 3), 500, "newer")
        refused(v2(kdf = 3), 500, "newer")
        refused(v2(memory = 2 * 1024 * 1024), 500, "damaged")
        refused(v2(time = 21), 500, "damaged")
        refused(v2(lanes = 9), 500, "damaged")
        refused(v2(reserved = 1), 500, "damaged")
        refused(v2(encryption = 0), 500, "damaged")
        refused(v2(kdf = 0), 500, "damaged")
        refused(v2(), 50, "damaged")
        refused("PK\u0003\u0004".toByteArray() + ByteArray(40), 100, "damaged")
        refused("FMB1".toByteArray() + byteArrayOf(1), 6, "damaged")
        refused(v2(), BackupNames.MAX_BYTES + 1L, "64 MiB")
    }

    @Test fun presetsFillTheirAddresses() {
        assertEquals("cloud.example.com/remote.php/dav/files/sam%20lee", FileServerPresets.address("nextcloud", "cloud.example.com", "sam lee"))
        assertEquals("https://cloud.example.com/remote.php/dav/files/sam", FileServerPresets.address("nextcloud", "https://cloud.example.com/", "sam"))
        // An address that already has a path is left alone.
        assertEquals("cloud.example.com/dav", FileServerPresets.address("nextcloud", "cloud.example.com/dav", "sam"))
        assertEquals("cloud.example.com/remote.php/webdav", FileServerPresets.address("owncloud", "cloud.example.com", "sam"))
        assertEquals("u123456.your-storagebox.de", FileServerPresets.address("hetzner", "", "u123456"))
        assertEquals("u123456.your-storagebox.de", FileServerPresets.address("hetzner", "", "u123456-sub2"))
        assertEquals("", FileServerPresets.address("hetzner", "", "sam"))
        assertEquals("files.example.com", FileServerPresets.address(null, " files.example.com ", "sam"))
        val hetzner = FileServerPresets.find("hetzner")!!
        assertEquals(FileServers.SFTP, hetzner.kind)
        assertEquals(23, hetzner.port)
        assertEquals(5006, FileServerPresets.find("synology")!!.port)
        assertEquals(FileServers.WEBDAV, FileServerPresets.find("nextcloud")!!.kind)
        assertEquals(FileServers.FTPS, FileServerPresets.find("ftps")!!.kind)
        assertNull(FileServerPresets.find("nowhere"))
        assertEquals(FileServerPresets.all.size, FileServerPresets.all.map { it.id }.toSet().size)
    }
}
