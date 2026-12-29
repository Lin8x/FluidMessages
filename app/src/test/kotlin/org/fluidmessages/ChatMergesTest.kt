package org.fluidmessages

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Merged chats (ChatMerges): one person on several numbers or apps, with fictional people. */
class ChatMergesTest {
    @Test
    fun mergingAndUnmergingKeepsEveryChat() {
        val prefs = MergePrefs()
        ChatMerges.merge(prefs, "+19545550173", "@jordan:example.org")
        ChatMerges.merge(prefs, "+19545550173", "+13055550144")
        assertEquals("+19545550173", ChatMerges.group(prefs, "@jordan:example.org"))
        assertEquals(listOf("+19545550173", "@jordan:example.org", "+13055550144"), ChatMerges.members(prefs, "+19545550173"))
        assertTrue(ChatMerges.isMerged(prefs, "+13055550144"))
        // Merging a merged chat into another group brings its members along.
        ChatMerges.merge(prefs, "jordan@example.org", "@jordan:example.org")
        assertEquals("jordan@example.org", ChatMerges.group(prefs, "+19545550173"))
        assertEquals(4, ChatMerges.members(prefs, "jordan@example.org").size)
        ChatMerges.unmerge(prefs, "jordan@example.org")
        assertFalse(ChatMerges.isMerged(prefs, "+19545550173"))
        assertEquals("@jordan:example.org", ChatMerges.group(prefs, "@jordan:example.org"))
    }

    @Test
    fun suggestionsAreTheSameSavedNameAndNeverRepeatADismissal() {
        val chats = listOf(ChatMerges.Chat("+19545550173", "Jordan Ellis"), ChatMerges.Chat("@jordan:example.org", "Jordan Ellis"),
            ChatMerges.Chat("+19545550199", "Riley Park"), ChatMerges.Chat("72975", "72975"))
        val found = ChatMerges.suggest(chats, emptyMap(), emptySet())!!
        assertEquals("Jordan Ellis", found.name)
        assertEquals(listOf("+19545550173", "@jordan:example.org"), found.addresses)
        // Already merged, or said not to be the same: no suggestion.
        assertNull(ChatMerges.suggest(chats, mapOf("@jordan:example.org" to "+19545550173"), emptySet()))
        assertNull(ChatMerges.suggest(chats, emptyMap(), setOf("+19545550173|@jordan:example.org")))
    }
}

private class MergePrefs : SharedPreferences {
    val values = HashMap<String, Any?>()
    override fun getAll(): Map<String, *> = HashMap(values)
    override fun getString(key: String, defValue: String?) = values[key] as? String ?: defValue
    override fun getStringSet(key: String, defValues: Set<String>?) = defValues
    override fun getInt(key: String, defValue: Int) = values[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long) = values[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float) = values[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = values[key] as? Boolean ?: defValue
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        val changes = HashMap<String, Any?>()
        val removed = HashSet<String>()
        override fun putString(key: String, value: String?) = apply { changes[key] = value }
        override fun putStringSet(key: String, values: Set<String>?) = apply { changes[key] = values }
        override fun putInt(key: String, value: Int) = apply { changes[key] = value }
        override fun putLong(key: String, value: Long) = apply { changes[key] = value }
        override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
        override fun remove(key: String) = apply { removed += key; changes.remove(key) }
        override fun clear() = apply { removed += values.keys }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() { for (key in removed) values.remove(key); values.putAll(changes) }
    }
}
