package org.fluidmessages

import android.content.SharedPreferences

/**
 * Chats marked unread (Mark unread from here, or Mark as unread on an inbox row), like Discord or email: the chat
 * shows its unread dot and counts on the tab badge, even when your own reply is its newest message, until it's opened
 * again. The messages themselves are marked unread too (MainActivity.markUnreadFrom).
 */
object MarkedUnread {
    private const val PREF = "markedUnread"

    @JvmStatic
    fun all(prefs: SharedPreferences): Set<String> = prefs.getStringSet(PREF, emptySet()).orEmpty()

    @JvmStatic
    fun has(prefs: SharedPreferences, address: String?) = address != null && address in all(prefs)

    @JvmStatic
    fun mark(prefs: SharedPreferences, address: String) {
        prefs.edit().putStringSet(PREF, (all(prefs) + address).toList().takeLast(500).toSet()).apply()
    }

    @JvmStatic
    fun clear(prefs: SharedPreferences, address: String?) {
        if (address == null || address !in all(prefs)) return
        prefs.edit().putStringSet(PREF, all(prefs) - address).apply()
    }
}
