package org.fluidmessages

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Chats merged into one: one person on several numbers, a number and a Matrix, XMPP, Telegram, IRC, or email address,
 * or the same chat split by mistake. Each chat keeps its own address and messages; the inbox shows the group as one
 * chat, and replies go the way the person last wrote (Reply by switches it). Nothing is deleted, and unmerging splits
 * them again. The same phone number in any form is one chat without merging (PhoneKeys). Approved in mockups/merge.
 *
 * Stored as {"member": "group"}, where the group is one member's address; that member has no entry of its own.
 */
object ChatMerges {
    const val KEY = "chatMerges"
    /** Pairs you said aren't the same person, "a|b" in sorted order, so they're never suggested again. */
    const val DISMISSED = "chatMergeDismissed"

    @Volatile private var cachedRaw: String? = null
    @Volatile private var cached: Map<String, String> = emptyMap()

    @JvmStatic
    fun read(prefs: SharedPreferences): Map<String, String> {
        val raw = prefs.getString(KEY, "{}") ?: "{}"
        if (raw == cachedRaw) return cached
        val map = runCatching {
            val json = JSONObject(raw)
            json.keys().asSequence().associateWith { json.getString(it) }
        }.getOrDefault(emptyMap())
        cached = map
        cachedRaw = raw
        return map
    }

    private fun write(prefs: SharedPreferences, map: Map<String, String>) {
        prefs.edit().putString(KEY, JSONObject(map).toString()).apply()
    }

    /** The group [address] belongs to: its own address when it isn't merged. */
    @JvmStatic
    fun group(prefs: SharedPreferences, address: String): String = read(prefs)[address] ?: address

    /** Every chat in [group], the group's own address first. */
    @JvmStatic
    fun members(prefs: SharedPreferences, group: String): List<String> =
        (listOf(group) + read(prefs).filterValues { it == group }.keys).distinct()

    @JvmStatic
    fun isMerged(prefs: SharedPreferences, address: String): Boolean = members(prefs, group(prefs, address)).size > 1

    /** Merges [other]'s chat (and anything already merged with it) into [into]'s. Returns the group. */
    @JvmStatic
    fun merge(prefs: SharedPreferences, into: String, other: String): String {
        val map = read(prefs).toMutableMap()
        val target = map[into] ?: into
        val moving = map[other] ?: other
        if (target == moving) return target
        for ((member, group) in map.toMap()) if (group == moving) map[member] = target
        map[moving] = target
        map.remove(target)
        write(prefs, map)
        return target
    }

    /** Splits [group] back into its separate chats. */
    @JvmStatic
    fun unmerge(prefs: SharedPreferences, group: String) {
        val map = read(prefs).filterValues { it != group }
        write(prefs, map)
    }

    private fun pair(a: String, b: String) = listOf(a, b).sorted().joinToString("|")

    @JvmStatic
    fun dismiss(prefs: SharedPreferences, addresses: List<String>) {
        val done = dismissedPairs(prefs).toMutableSet()
        for (a in addresses) for (b in addresses) if (a < b) done += pair(a, b)
        prefs.edit().putString(DISMISSED, JSONArray(done.toList()).toString()).apply()
    }

    @JvmStatic
    fun dismissedPairs(prefs: SharedPreferences): Set<String> = runCatching {
        val array = JSONArray(prefs.getString(DISMISSED, "[]"))
        (0 until array.length()).map { array.getString(it) }.toSet()
    }.getOrDefault(emptySet())

    /** A chat in the inbox, for suggestions: its group's address and the name shown for it. */
    data class Chat(val address: String, val name: String)

    /** Chats that look like the same person, by the same saved name, and not already merged or dismissed. */
    data class Candidate(val name: String, val addresses: List<String>)

    /**
     * The first group of [chats] with the same name from your contacts (a name, not just the number shown again),
     * none of them merged with each other, and no pair of them dismissed.
     */
    @JvmStatic
    fun suggest(chats: List<Chat>, groups: Map<String, String>, dismissed: Set<String>): Candidate? {
        val byName = LinkedHashMap<String, MutableList<String>>()
        for (chat in chats) {
            val name = chat.name.trim()
            if (name.isEmpty() || name == chat.address || name.none(Char::isLetter)) continue
            byName.getOrPut(name.lowercase()) { mutableListOf() }.let { list ->
                val group = groups[chat.address] ?: chat.address
                if (list.none { (groups[it] ?: it) == group }) list += chat.address
            }
        }
        for ((key, addresses) in byName) {
            if (addresses.size < 2) continue
            val open = addresses.filter { a -> addresses.any { b -> a != b && pair(a, b) !in dismissed } }
            if (open.size < 2) continue
            val name = chats.first { it.name.trim().lowercase() == key }.name.trim()
            return Candidate(name, open.take(4))
        }
        return null
    }
}
