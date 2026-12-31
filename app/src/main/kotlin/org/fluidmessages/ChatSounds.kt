package org.fluidmessages

import android.content.SharedPreferences
import org.json.JSONObject

/**
 * A chat's own send and receive sounds (chat details → Sounds), when someone wants one chat to sound different. Each
 * is a MessageFeedback choice ("fluid", "default", "silent", or a device tone); no entry means the chat uses the sounds
 * from Settings → Sounds and notifications. Incoming sounds play through the notification channel for that choice.
 * They sync with FluidMessages Web as "sound:<address>" = "<send>|<receive>" (empty for the usual sound).
 */
object ChatSounds {
    const val PREF = "chatSounds"
    private const val MOST = 300

    data class Choice(val send: String?, val receive: String?) {
        val isEmpty get() = send.isNullOrEmpty() && receive.isNullOrEmpty()
        /** The sync item value. */
        fun encode() = (send ?: "") + "|" + (receive ?: "")
    }

    private fun all(prefs: SharedPreferences): JSONObject = runCatching { JSONObject(prefs.getString(PREF, "{}") ?: "{}") }.getOrDefault(JSONObject())

    @JvmStatic
    fun read(prefs: SharedPreferences, address: String?): Choice {
        if (address.isNullOrEmpty()) return Choice(null, null)
        val entry = all(prefs).optJSONObject(address) ?: return Choice(null, null)
        return Choice(entry.optString("send").ifEmpty { null }, entry.optString("receive").ifEmpty { null })
    }

    /** Every chat with its own sounds. */
    @JvmStatic
    fun everything(prefs: SharedPreferences): Map<String, Choice> {
        val json = all(prefs)
        return json.keys().asSequence().associateWith { read(prefs, it) }.filterValues { !it.isEmpty }
    }

    @JvmStatic
    fun write(prefs: SharedPreferences, address: String, choice: Choice) {
        val json = all(prefs)
        if (choice.isEmpty) json.remove(address)
        else if (json.has(address) || json.length() < MOST) json.put(address, JSONObject().apply {
            choice.send?.let { put("send", it) }
            choice.receive?.let { put("receive", it) }
        })
        prefs.edit().putString(PREF, json.toString()).apply()
    }

    /** Whether this phone can play [value]; FluidMessages Web's own sounds (pop, ding…) play the usual sound here. */
    @JvmStatic
    fun playable(value: String?) = value == "fluid" || value == "classic" || value == "default" || value == "silent" || value?.startsWith("tone:") == true

    /** The sound sending in [address] plays: its own, or the usual one. */
    @JvmStatic
    fun send(prefs: SharedPreferences, address: String?) = read(prefs, address).send?.takeIf(::playable) ?: MessageFeedback.selection(prefs, false)

    /** The sound a new message in [address] makes: its own, or the usual one. */
    @JvmStatic
    fun receive(prefs: SharedPreferences, address: String?) = read(prefs, address).receive?.takeIf(::playable) ?: MessageFeedback.selection(prefs, true)

    /**
     * A sync item's value back into a Choice ("<send>|<receive>"). Names this phone doesn't play are kept as they are,
     * so the item stays the same both ways, and play the usual sound here.
     */
    @JvmStatic
    fun decode(value: String?): Choice {
        val parts = (value ?: "").split('|')
        fun clean(part: String?) = part?.takeIf { it.isNotEmpty() && it.length <= 220 && Regex("[a-z]{1,10}(:.+)?").matches(it) }
        return Choice(clean(parts.getOrNull(0)), clean(parts.getOrNull(1)))
    }
}
