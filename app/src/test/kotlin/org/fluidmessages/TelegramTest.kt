package org.fluidmessages

import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Telegram: its place in every list (the same order as the server's), its colors, the sign-in checks, and that this
 * phone can connect to it itself (DirectTelegram; more in TelegramDirectTest).
 */
class TelegramTest {
    @Test fun comesAfterIrcEverywhere() {
        val protocols = MessageProtocol.values().toList()
        assertEquals(protocols.indexOf(MessageProtocol.IRC) + 1, protocols.indexOf(MessageProtocol.TELEGRAM))
        assertEquals("Telegram", MessageProtocol.TELEGRAM.label)
        assertEquals(MessageProtocol.TELEGRAM, MessageProtocol.parse("telegram"))
        assertEquals("protocolTELEGRAM", MessageProtocol.TELEGRAM.key())
        assertFalse(MessageProtocol.TELEGRAM.isText())
        // The inbox filter sits right after IRC, as in main.py and sync_merge.py INBOX_FILTERS.
        val ids = InboxFilters.ALL.map { it.id }
        assertEquals(ids.indexOf("irc") + 1, ids.indexOf("telegram"))
        assertEquals("TELEGRAM", InboxFilters.ALL.first { it.id == "telegram" }.service)
        assertEquals(listOf("matrix", "xmpp", "email", "irc", "telegram"), AccountKeys.services)
        assertTrue("protocolTELEGRAM" in QuickSetup.SERVICES)
        assertTrue("protocolTELEGRAM" in Backup.PROTOCOLS && TelegramSettings.SECRET_DEFAULT in Backup.PROTOCOLS)
    }

    @Test fun connectsFromThisPhone() {
        for (protocol in listOf(MessageProtocol.MATRIX, MessageProtocol.XMPP, MessageProtocol.EMAIL, MessageProtocol.IRC,
                MessageProtocol.TELEGRAM, MessageProtocol.NEARBY))
            assertTrue(protocol.name, DirectProtocols.supported(protocol))
        // On this phone once its switch is on and an account is saved; FluidMessages Web then leaves Telegram out.
        val prefs = FixedPrefs(mapOf(DirectProtocols.key(MessageProtocol.TELEGRAM) to true, "direct.account.TELEGRAM" to "sealed"))
        assertTrue(DirectProtocols.on(prefs, MessageProtocol.TELEGRAM))
        assertTrue(DirectProtocols.anyOn(prefs))
        assertFalse(DirectProtocols.on(FixedPrefs(mapOf(DirectProtocols.key(MessageProtocol.TELEGRAM) to true)), MessageProtocol.TELEGRAM))
        // Cloud chats: words and replies, groups, encrypted on the way only (Secret Chats are end to end, per chat).
        val capabilities = MessageProtocol.TELEGRAM.transport().capabilities
        assertTrue(capabilities.groups && capabilities.nativeReplies)
        assertEquals(Encryption.IN_TRANSIT, capabilities.encryption)
    }

    @Test fun secretChatsAreOnByDefault() {
        assertEquals("telegramSecretDefault", TelegramSettings.SECRET_DEFAULT)
        assertTrue(TelegramSettings.secretDefault(FixedPrefs(emptyMap())))
        assertFalse(TelegramSettings.secretDefault(FixedPrefs(mapOf(TelegramSettings.SECRET_DEFAULT to false))))
        assertFalse(TelegramSettings.SECRET_LINE.contains("later update"))
        assertTrue(TelegramSettings.SECRET_LINE.contains("this phone"))
    }

    @Test fun showsTheSharedDisclaimer() {
        assertEquals("Telegram isn’t an open standard: its servers and rules belong to one company and can change at any time, " +
            "so Telegram in FluidMessages may stop working until an update. Secret Chats work on the phone only.", TelegramSettings.DISCLAIMER)
        assertTrue(TelegramSettings.NEEDS_WEB.contains("this phone"))
    }

    @Test fun colorsAreAppendedAndReadable() {
        // Fluid has no theme colors, so tint() uses Telegram's own sky blue; the others append it after Nearby.
        assertNull(MessageStyle.Theme.FLUID.protocol(MessageProtocol.TELEGRAM, false))
        assertEquals(0xff1e96c8.toInt(), MessageStyle.TELEGRAM_LIGHT)
        assertEquals(0xff3db2e6.toInt(), MessageStyle.TELEGRAM_DARK)
        assertEquals(0xff1e96c8.toInt(), MessageStyle.Theme.MIDNIGHT.protocol(MessageProtocol.TELEGRAM, false))
        // Appending kept every earlier color where it was.
        assertEquals(0xff00c8b3.toInt(), MessageStyle.Theme.MIDNIGHT.protocol(MessageProtocol.NEARBY, false))
        assertEquals(0xffff383c.toInt(), MessageStyle.Theme.MIDNIGHT.protocol(MessageProtocol.IRC, false))
        val others = listOf(MessageProtocol.MATRIX, MessageProtocol.XMPP, MessageProtocol.EMAIL, MessageProtocol.IRC, MessageProtocol.NEARBY)
        for (theme in MessageStyle.Theme.values()) for (dark in listOf(false, true)) {
            val base = theme.protocol(MessageProtocol.TELEGRAM, dark) ?: if (dark) MessageStyle.TELEGRAM_DARK else MessageStyle.TELEGRAM_LIGHT
            for (protocol in others) assertNotEquals("${theme.label}: Telegram matches ${protocol.label}", theme.protocol(protocol, dark), base)
            theme.colors(dark)?.let { assertNotEquals("${theme.label}: Telegram matches its texts", 0xff000000.toInt() or it.sms(), base) }
            val fill = accessibleBubbleFill(Color(base))
            assertEquals(Color.White, bubbleTextColor(Color(base)))
            assertTrue("${theme.label} dark=$dark", 1.05 / (fill.luminance() + .05) >= 4.49)
        }
    }

    @Test fun addressesAndAccounts() {
        assertEquals(MessageProtocol.TELEGRAM, NewAddress.protocol("telegram"))
        assertEquals("Telegram", NewAddress.label("telegram"))
        // A Telegram chat is an id from FluidMessages Web, so nothing typed is read as Telegram.
        for (typed in listOf("@maya_chen", "maya_chen", "+1 202 555 0123", "user:123"))
            assertTrue(typed, NewAddress.detect(typed).none { it.service == "telegram" })
        assertTrue("telegram" in ContactMapping.SERVICES)
        val row = ContactMapping.row(ChatAddress("telegram", "@maya_chen"))
        assertEquals("Telegram", row.custom)
        assertEquals(ChatAddress("telegram", "@maya_chen"), ContactMapping.address(row))
        // The account's public name is its phone number, as accounts.identity on the server.
        assertEquals("+12025550123", AccountKeys.identity("telegram", mapOf("phone" to "+1 (202) 555-0123")))
        assertEquals("telegram:+12025550123", AccountKeys.id("telegram", mapOf("phone" to "12025550123")))
        assertEquals("Telegram", AccountKeys.serverName("telegram:+12025550123"))
        assertEquals("", AccountKeys.identity("telegram", emptyMap()))
    }

    @Test fun signInChecks() {
        assertEquals("+12025550123", TelegramSettings.phone("+1 202 555 0123"))
        assertEquals("+12025550123", TelegramSettings.phone("+1 (202) 555-0123"))
        assertNull(TelegramSettings.phone("12345"))
        assertNull(TelegramSettings.phone("maya"))
        assertNull(TelegramSettings.phone(""))
        assertEquals("12345", TelegramSettings.code("12 345"))
        assertEquals("12345", TelegramSettings.code("123-45"))
        assertNull(TelegramSettings.code("12a45"))
        assertNull(TelegramSettings.code("1"))
        assertNull(TelegramSettings.apiProblem("", ""))
        assertNull(TelegramSettings.apiProblem("1234567", "0123456789abcdef0123456789ABCDEF"))
        assertTrue(TelegramSettings.apiProblem("12ab", "") != null)
        assertTrue(TelegramSettings.apiProblem("", "short") != null)
    }

    @Test fun requestsAndEncryptionWords() {
        // A chat id is a person or group; anything else is Telegram itself (message_requests.network_service).
        assertFalse(MessageRequests.networkService("TELEGRAM", "user:4242"))
        assertFalse(MessageRequests.networkService("TELEGRAM", "channel:4242"))
        assertTrue(MessageRequests.networkService("TELEGRAM", "Telegram"))
        assertTrue(MessageRequests.networkService("TELEGRAM", ""))
        assertTrue(QuickSetup.sendRefused(true, MessageProtocol.TELEGRAM, Encryption.IN_TRANSIT).contains("Telegram cloud chats"))
        assertEquals("", QuickSetup.sendRefused(true, MessageProtocol.TELEGRAM, Encryption.FLUIDMESSAGES))
        assertTrue(QuickSetup.serviceMark(true, MessageProtocol.TELEGRAM).startsWith("Can't encrypt"))
        assertEquals(TorChat.Choice(true, ""), TorChat.choice(MessageProtocol.TELEGRAM, TorChat.Handler.WEB, false, "", "Telegram"))
        // One name for all of Telegram on this phone, so its Tor switch covers every Telegram chat.
        assertEquals(listOf(DirectTelegram.HOST), TorChat.hosts(MessageProtocol.TELEGRAM, mapOf("phone" to "+12025550123")))
    }
}

/** Read-only settings for these checks. */
private class FixedPrefs(private val values: Map<String, Any>) : SharedPreferences {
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
