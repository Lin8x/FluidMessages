package org.fluidmessages

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupFitTest {
    @Test fun smallBackupKeepsEveryFile() {
        val files = JSONObject().put("photo:new", "AAAA").put("photo:old", "BBBB")
        val backup = JSONObject().put("protocols", JSONObject().put("messages", JSONArray()).put("files", files))
        val json = JSONObject(String(Backup.fit(backup)))
        assertEquals(2, json.getJSONObject("protocols").getJSONObject("files").length())
    }

    @Test fun largeBackupDropsTheOldestFilesFirst() {
        val chunk = "A".repeat(20 * 1024 * 1024)
        val files = JSONObject().put("photo:newest", chunk).put("file:middle", chunk).put("photo:older", chunk).put("photo:oldest", chunk)
        val messages = JSONArray(listOf("newest", "middle", "older", "oldest").map { JSONObject().put("id", it) })
        val backup = JSONObject().put("protocols", JSONObject().put("messages", messages).put("files", files))
        val bytes = Backup.fit(backup)
        assertTrue(bytes.size <= BackupFormat.MAX)
        val kept = JSONObject(String(bytes)).getJSONObject("protocols").getJSONObject("files")
        assertTrue(kept.has("photo:newest") && kept.has("file:middle") && kept.has("photo:older"))
        assertTrue(!kept.has("photo:oldest"))
    }
}
