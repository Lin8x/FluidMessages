package org.fluidmessages

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.provider.ContactsContract
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Decoy mode's ready-made pretend chats (server/shared/decoy-stories.json, the same ones FluidMessages Web uses):
 * ordinary conversations with family, friends, work, and a couple of businesses, so the decoy inbox looks lived in
 * without any setup. With "Use names from my contacts" on, the personal chats take first names from this phone's
 * contacts (nothing leaves the phone). Their times move each time decoy mode starts, so the newest chat is always a
 * few minutes old. Pretend chats you made yourself are never changed. Nothing in them is ever sent.
 */
object DecoyStories {
    private const val GENERATED = "generated"
    const val CONTACT_NAMES = "decoyContactNames"
    /** Settings → Privacy and security → Decoy mode → Always open in decoy mode (MainActivity.openInDecoy). */
    const val OPEN_IN_DECOY = "decoyOnOpen"

    @JvmStatic
    fun openInDecoy(prefs: SharedPreferences) = prefs.getBoolean(OPEN_IN_DECOY, false)
    private val random = SecureRandom()

    private data class Line(val me: Boolean, val text: String)
    private data class Story(val name: String, val person: Boolean, val lines: List<Line>)

    private fun stories(context: Context): List<Story> = runCatching {
        val chats = JSONObject(context.assets.open("decoy-stories.json").bufferedReader().readText()).getJSONArray("chats")
        (0 until chats.length()).map { index ->
            val chat = chats.getJSONObject(index)
            val lines = chat.getJSONArray("lines")
            Story(chat.getString("name"), chat.optBoolean("person"),
                (0 until lines.length()).map { at -> lines.getJSONObject(at).let { Line(it.optBoolean("me"), it.getString("text")) } })
        }
    }.getOrDefault(emptyList())

    @JvmStatic
    fun useContactNames(prefs: SharedPreferences) = prefs.getBoolean(CONTACT_NAMES, true)

    /** First names from this phone's contacts, shuffled, when the setting is on and contacts may be read. */
    private fun contactFirstNames(context: Context, prefs: SharedPreferences): List<String> {
        if (!useContactNames(prefs) || context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val names = LinkedHashSet<String>()
        runCatching {
            context.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                null, null, null)?.use { cursor ->
                while (cursor.moveToNext() && names.size < 200) {
                    val first = cursor.getString(0)?.trim()?.split(' ')?.firstOrNull().orEmpty()
                    if (first.length in 2..20 && first.all { it.isLetter() || it == '-' || it == '\'' }) names += first
                }
            }
        }
        return names.shuffled(random)
    }

    /** Whether the ready-made chats are in the decoy inbox. */
    @JvmStatic
    fun present(prefs: SharedPreferences) = Privacy.decoys(prefs).any { it.optBoolean(GENERATED) }

    /**
     * Puts the ready-made chats in the decoy inbox, replacing earlier ready-made ones (pretend chats you made stay).
     * Contact names are used for the personal chats when that's on.
     */
    @JvmStatic
    fun fill(context: Context, prefs: SharedPreferences) {
        val kept = Privacy.decoys(prefs).filter { !it.optBoolean(GENERATED) }
        val taken = kept.map { it.optString("address") }.toMutableSet()
        val names = ArrayDeque(contactFirstNames(context, prefs))
        val rows = kept.toMutableList()
        for (story in stories(context)) {
            var name = if (story.person && names.isNotEmpty()) names.removeFirst() else story.name
            if (Privacy.DECOY + name in taken) name = story.name
            if (Privacy.DECOY + name in taken) continue
            taken += Privacy.DECOY + name
            story.lines.forEachIndexed { index, line ->
                rows += JSONObject().put("id", "decoy-" + java.lang.Long.toHexString(random.nextLong()))
                    .put("address", Privacy.DECOY + name).put("body", line.text).put("date", 0L).put("type", if (line.me) 2 else 1)
                    .put("read", 1).put("protocol", "sms").put("status", if (line.me) "Sent" else "").put(GENERATED, true)
                    .put("position", index)
            }
        }
        Privacy.saveDecoys(prefs, freshened(rows))
    }

    /** New times for the ready-made chats: the newest a few minutes ago, the others spread over the last few days. */
    @JvmStatic
    fun freshen(prefs: SharedPreferences) {
        val rows = Privacy.decoys(prefs)
        if (rows.none { it.optBoolean(GENERATED) }) return
        Privacy.saveDecoys(prefs, freshened(rows))
    }

    private fun freshened(rows: List<JSONObject>): List<JSONObject> {
        val now = System.currentTimeMillis()
        val minute = 60_000L
        // How long ago each chat's last message was, newest chat first: minutes, an hour or two, this evening, days ago.
        val agos = listOf(4L + random.nextInt(14), 50L + random.nextInt(60), 180L + random.nextInt(180), 22 * 60L + random.nextInt(120),
            40 * 60L + random.nextInt(300), 3 * 1440L + random.nextInt(600), 5 * 1440L + random.nextInt(900), 9 * 1440L + random.nextInt(900))
        val chats = rows.filter { it.optBoolean(GENERATED) }.groupBy { it.optString("address") }.values.shuffled(random)
        chats.forEachIndexed { index, lines ->
            val last = now - agos.getOrElse(index) { (12 + index) * 1440L } * minute
            val ordered = lines.sortedBy { it.optInt("position") }
            ordered.forEachIndexed { at, row -> row.put("date", last - (ordered.size - 1 - at) * (2 + random.nextInt(6)) * minute) }
        }
        return rows
    }
}
