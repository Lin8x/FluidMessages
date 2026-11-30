package org.fluidmessages

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The phone's own Telegram (DirectTelegram): chat targets and TDLib's chat ids, Secret Chats staying on this phone,
 * starting chats, plain-words errors, and the UnifiedPush choice. TDLib itself only runs on a phone. Fictional data.
 */
class TelegramDirectTest {
    @Test fun targetsMatchFluidMessagesWeb() {
        assertEquals("user" to 4242L, TelegramRules.parse("user:4242"))
        assertEquals("chat" to 77L, TelegramRules.parse("chat:77"))
        assertEquals("channel" to 1234567890L, TelegramRules.parse("channel:1234567890"))
        assertEquals("secret" to 9L, TelegramRules.parse("secret:9"))
        for (bad in listOf("", "user:", "user:0", "user:-5", "group:1", "secret:abc", "user:1 ", " user:1x", "@maya_chen"))
            assertFalse(bad, TelegramRules.parse(bad) != null && bad.trim() == bad)
        assertNull(TelegramRules.parse("user:-5"))
        assertTrue(TelegramRules.secret("secret:9"))
        assertFalse(TelegramRules.secret("user:9"))
        assertTrue(TelegramRules.group("chat:1") && TelegramRules.group("channel:1"))
        assertFalse(TelegramRules.group("user:1") || TelegramRules.group("secret:1"))
        // The same words as MessageRequests' Telegram chat ids, plus secret: on this phone.
        assertEquals("user:5", TelegramRules.user(5))
        assertEquals("chat:5", TelegramRules.basicGroup(5))
        assertEquals("channel:5", TelegramRules.supergroup(5))
        assertEquals("secret:5", TelegramRules.secretChat(5))
    }

    @Test fun chatIdsFollowTdlib() {
        // td/telegram/DialogId.cpp: users as is, basic groups negative, channels below -10^12, Secret Chats below -2·10^12.
        assertEquals(4242L, TelegramRules.chatId("user:4242"))
        assertEquals(-77L, TelegramRules.chatId("chat:77"))
        assertEquals(-1001234567890L, TelegramRules.chatId("channel:1234567890"))
        assertEquals(-1999999999991L, TelegramRules.chatId("secret:9"))
        assertEquals(0L, TelegramRules.chatId("nonsense"))
        // Record ids are stable per chat and message, and stay inside Backup's id rule.
        val id = TelegramRules.recordId("secret:9", 1048576)
        assertEquals(id, TelegramRules.recordId("secret:9", 1048576))
        assertTrue(id.matches(Regex("[A-Za-z0-9_-]{1,100}")))
        assertFalse(id == TelegramRules.recordId("user:9", 1048576))
    }

    @Test fun startingChats() {
        assertEquals(TelegramRules.Typed("maya_chen", null), TelegramRules.typed("@maya_chen"))
        assertEquals(TelegramRules.Typed("maya_chen", null), TelegramRules.typed("maya_chen"))
        assertEquals(TelegramRules.Typed(null, "+12025550123"), TelegramRules.typed("+1 202 555 0123"))
        assertNull(TelegramRules.typed("@a"))
        assertNull(TelegramRules.typed("hello there"))
        // "Start new chats as Secret Chats" (on by default) makes one-to-one chats secret; groups can't be.
        assertTrue(TelegramRules.startSecret(true, false))
        assertFalse(TelegramRules.startSecret(true, true))
        assertFalse(TelegramRules.startSecret(false, false))
        assertTrue(TelegramSettings.secretDefault(Prefs(emptyMap())))
        assertTrue(TelegramRules.secretTitle("Maya Chen").startsWith("🔒 "))
        assertEquals("🔒 Secret Chat", TelegramRules.secretTitle(""))
        assertTrue(TelegramRules.SECRET_NOTICE.contains("end-to-end encrypted") && TelegramRules.SECRET_NOTICE.contains("only on this phone"))
    }

    @Test fun placeholderMatchesTheServer() {
        assertEquals(27140651, TelegramRules.PLACEHOLDER_API_ID)
        assertEquals("5f0c9b7e2d4a41a8b3e6c1d07a9f2e54", TelegramRules.PLACEHOLDER_API_HASH)
        val server = java.io.File("../server/telegram_client.py").takeIf { it.isFile }?.readText()
        if (server != null) assertTrue(server.contains("27140651") && server.contains("5f0c9b7e2d4a41a8b3e6c1d07a9f2e54"))
    }

    @Test fun plainErrors() {
        assertTrue(TelegramRules.plainError(400, "API_ID_INVALID").contains("Advanced"))
        assertTrue(TelegramRules.plainError(400, "PHONE_NUMBER_INVALID").contains("country code"))
        assertTrue(TelegramRules.plainError(400, "PHONE_CODE_INVALID").contains("code isn’t right"))
        assertTrue(TelegramRules.plainError(400, "PHONE_CODE_EXPIRED").contains("expired"))
        assertTrue(TelegramRules.plainError(400, "PASSWORD_HASH_INVALID").contains("password"))
        assertEquals("Telegram asks to wait 2 minutes before trying again.", TelegramRules.plainError(429, "Too Many Requests: retry after 90"))
        assertEquals("Telegram asks to wait 1 minutes before trying again.", TelegramRules.plainError(420, "FLOOD_WAIT_5"))
        assertTrue(TelegramRules.plainError(500, null).startsWith("Telegram couldn’t be reached"))
    }

    @Test fun messagesWithoutText() {
        assertEquals("Photo", TelegramRules.describe("photo", ""))
        assertEquals("Look at this", TelegramRules.describe("photo", " Look at this "))
        assertEquals("Sticker 👍", TelegramRules.describe("sticker", "👍"))
        assertEquals("Voice message", TelegramRules.describe("voice", null))
        assertTrue(TelegramRules.describe("dice", "").contains("Open Telegram"))
    }

    @Test fun unifiedPushChoice() {
        assertNull(TelegramRules.distributor(null, emptyList()))
        assertEquals("org.example.push", TelegramRules.distributor(null, listOf("org.example.push", "org.example.other")))
        assertEquals("org.example.other", TelegramRules.distributor("org.example.other", listOf("org.example.push", "org.example.other")))
        // The one picked before was uninstalled: the first one left.
        assertEquals("org.example.push", TelegramRules.distributor("org.example.gone", listOf("org.example.push")))
        assertTrue(TelegramSettings.notifications("Example Push", false).contains("Example Push"))
        assertTrue(TelegramSettings.notifications("", false).contains("UnifiedPush"))
        assertTrue(TelegramSettings.notifications("", true).contains("Stay connected"))
    }

    private fun prefsWith(routes: JSONArray) = Prefs(mapOf(DirectProtocols.ROUTES to routes.toString()))

    private fun routes() = JSONArray()
        .put(JSONObject().put("address", "telegram-a1").put("protocol", "telegram").put("target", "secret:9").put("title", "🔒 Maya Chen")
            .put("secret", true).put("direct", true))
        .put(JSONObject().put("address", "telegram-b2").put("protocol", "telegram").put("target", "user:4242").put("title", "Maya Chen")
            .put("direct", true))
        // A link from before "secret" was stored: its target still says so.
        .put(JSONObject().put("address", "telegram-c3").put("protocol", "telegram").put("target", "secret:10").put("direct", true))

    @Test fun secretChatsNeverLeaveThePhone() {
        val prefs = prefsWith(routes())
        assertTrue(DirectTelegram.secretChat(prefs, "telegram-a1"))
        assertTrue(DirectTelegram.secretChat(prefs, "telegram-c3"))
        assertFalse(DirectTelegram.secretChat(prefs, "telegram-b2"))
        assertFalse(DirectTelegram.secretChat(prefs, "+12025550123"))
        fun row(address: String, protocol: String = "telegram") = JSONObject().put("id", "r-$address").put("address", address).put("protocol", protocol)
        assertTrue(DirectTelegram.secretRecord(prefs, row("telegram-a1")))
        // Flagged on the message itself (it was sent before its link was saved) counts too.
        assertTrue(DirectTelegram.secretRecord(prefs, row("telegram-b2").put("secret", true)))
        assertFalse(DirectTelegram.secretRecord(prefs, row("telegram-b2")))
        assertFalse(DirectTelegram.secretRecord(prefs, row("telegram-a1", "xmpp")))
        val kept = DirectTelegram.withoutSecrets(prefs, JSONArray().put(row("telegram-a1")).put(row("telegram-b2")).put(row("telegram-c3")))
        assertEquals(1, kept.length())
        assertEquals("telegram-b2", kept.getJSONObject(0).getString("address"))
        // Sync (SyncMerge items) treats Secret Chats like the private folder: nothing about them leaves.
        assertTrue(PhoneSyncItems.privateChat(prefs, "telegram-a1"))
        assertFalse(PhoneSyncItems.privateChat(prefs, "telegram-b2"))
        assertFalse(TelegramRules.leavesPhone(true))
        assertTrue(TelegramRules.leavesPhone(false))
    }

    @Test fun backupsLeaveSecretChatsOut() {
        // Backup.exportProtocols skips them, and a restore never brings in a row marked secret.
        val source = java.io.File("src/main/java/org/fluidmessages/Backup.java").readText()
        assertTrue(source.contains("if (DirectTelegram.secretRecord(preferences, message)) continue;"))
        assertTrue(source.contains("message.optBoolean(\"secret\")"))
    }
}

private class Prefs(private val values: Map<String, Any>) : SharedPreferences {
    override fun getAll(): Map<String, *> = values
    override fun getString(key: String, defValue: String?) = values[key] as? String ?: defValue
    override fun getStringSet(key: String, defValues: Set<String>?) = defValues
    override fun getInt(key: String, defValue: Int) = values[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long) = values[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float) = values[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = values[key] as? Boolean ?: defValue
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException()
}
