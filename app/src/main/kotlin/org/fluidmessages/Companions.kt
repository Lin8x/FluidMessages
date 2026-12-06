package org.fluidmessages

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection

/**
 * Every computer and server this phone syncs to (mockups/linked-devices). The first one, where settings come from,
 * stays in the keys it always used ("server", "token", CompanionTls.PIN, "syncSms"), so backups, merging, cloud
 * backups, and older code keep working unchanged. Any others are kept sealed in [EXTRAS]. There's no limit; syncs
 * go to a few at a time (SyncJob).
 */
object Companions {
    const val PRIMARY = "primary"
    private const val EXTRAS = "companions.extra"
    private const val STATUS = "companions.status"

    data class Link(val id: String, val origin: String, val token: String, val pin: String, val messaging: Boolean,
                    val primary: Boolean, val name: String)

    data class Status(val lastOk: Long, val lastTry: Long, val error: String, val name: String)

    enum class State { OK, STALE, DOWN }

    @JvmStatic
    fun primary(prefs: SharedPreferences): Link? {
        val origin = prefs.getString("server", "").orEmpty()
        val token = Privacy.token(prefs)
        if (!CloudBackup.paired(origin, token)) return null
        return Link(PRIMARY, origin, token, prefs.getString(CompanionTls.PIN, "").orEmpty(), prefs.getBoolean("syncSms", true), true,
            status(prefs, PRIMARY).name)
    }

    @JvmStatic
    fun extras(prefs: SharedPreferences): List<Link> {
        val stored = prefs.getString(EXTRAS, "").orEmpty()
        if (stored.isEmpty()) return emptyList()
        return try {
            val array = JSONArray(Privacy.open(prefs, stored))
            (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map {
                Link(it.optString("id"), it.optString("origin"), it.optString("token"), it.optString("pin"), it.optBoolean("messaging", true),
                    false, it.optString("name"))
            }.filter { CloudBackup.paired(it.origin, it.token) }
        } catch (error: Exception) { emptyList() }
    }

    @JvmStatic
    fun all(prefs: SharedPreferences): List<Link> = listOfNotNull(primary(prefs)) + extras(prefs)

    private fun saveExtras(prefs: SharedPreferences, links: List<Link>) {
        val array = JSONArray()
        for (link in links) array.put(JSONObject().put("id", link.id).put("origin", link.origin).put("token", link.token)
            .put("pin", link.pin).put("messaging", link.messaging).put("name", link.name))
        prefs.edit().putString(EXTRAS, Privacy.seal(prefs, array.toString())).apply()
    }

    /** Adds another computer or server. Returns what's wrong, or null once it's saved. */
    @JvmStatic
    fun add(prefs: SharedPreferences, origin: String, token: String, pin: String, messaging: Boolean): String? {
        if (all(prefs).any { CompanionAddress.check(it.origin)?.origin == CompanionAddress.check(origin)?.origin }) {
            return "This phone already syncs to that one"
        }
        saveExtras(prefs, extras(prefs) + Link("c" + java.util.UUID.randomUUID().toString().take(12), origin, token.trim(), pin, messaging, false, ""))
        return null
    }

    @JvmStatic
    fun setMessaging(prefs: SharedPreferences, id: String, on: Boolean) {
        if (id == PRIMARY) prefs.edit().putBoolean("syncSms", on).apply()
        else saveExtras(prefs, extras(prefs).map { if (it.id == id) it.copy(messaging = on) else it })
    }

    /**
     * Settings come from here: [id] takes the first place (its keys), and the one before becomes an extra. Merging
     * with the new one starts fresh, as with any newly linked FluidMessages Web.
     */
    @JvmStatic
    fun makePrimary(prefs: SharedPreferences, id: String) {
        if (id == PRIMARY) return
        val chosen = extras(prefs).firstOrNull { it.id == id } ?: return
        val old = primary(prefs)
        val rest = extras(prefs).filter { it.id != id } + listOfNotNull(old?.copy(id = "c" + java.util.UUID.randomUUID().toString().take(12), primary = false))
        // The old first one's status moves with it.
        val statuses = statuses(prefs)
        old?.let { previous -> statuses.optJSONObject(PRIMARY)?.let { statuses.put(rest.last().id, it) } }
        statuses.optJSONObject(id)?.let { statuses.put(PRIMARY, it) } ?: statuses.remove(PRIMARY)
        statuses.remove(id)
        val editor = prefs.edit().putString("server", chosen.origin).putString("token", Privacy.seal(prefs, chosen.token))
            .putBoolean("syncSms", chosen.messaging).remove(CompanionTls.CHANGED).remove("merge.pending").putString(STATUS, statuses.toString())
        if (chosen.pin.isEmpty()) editor.remove(CompanionTls.PIN) else editor.putString(CompanionTls.PIN, chosen.pin)
        editor.apply()
        saveExtras(prefs, rest)
    }

    /** Removes these. Removing the first one makes the next one first, so there's always one where settings come from. */
    @JvmStatic
    fun remove(prefs: SharedPreferences, ids: Collection<String>) {
        val keep = extras(prefs).filter { it.id !in ids }
        saveExtras(prefs, keep)
        val statuses = statuses(prefs)
        ids.forEach { statuses.remove(it) }
        prefs.edit().putString(STATUS, statuses.toString()).apply()
        if (PRIMARY in ids) {
            prefs.edit().remove("server").remove("token").remove(CompanionTls.PIN).remove(CompanionTls.CHANGED).remove("merge.pending").apply()
            WebContacts.forget(prefs)
            keep.firstOrNull()?.let { makePrimary(prefs, it.id) }
        }
    }

    /** Opens [url] on the one at [origin], trusting only its own pinned certificate when it has one. */
    @JvmStatic
    fun open(prefs: SharedPreferences, origin: String, url: String): HttpURLConnection {
        if (origin == prefs.getString("server", "")) return CompanionTls.open(prefs, url)
        val link = extras(prefs).firstOrNull { it.origin == origin }
        return CompanionTls.open(url, origin, link?.pin?.ifEmpty { null }, null)
    }

    // How each one's last sync went, so Settings can show a dot and "Synced 2 min ago".

    @Synchronized
    private fun statuses(prefs: SharedPreferences): JSONObject =
        try { JSONObject(prefs.getString(STATUS, "{}").orEmpty()) } catch (error: Exception) { JSONObject() }

    @JvmStatic
    fun status(prefs: SharedPreferences, id: String): Status {
        val entry = statuses(prefs).optJSONObject(id) ?: return Status(0, 0, "", "")
        return Status(entry.optLong("ok"), entry.optLong("try"), entry.optString("error"), entry.optString("name"))
    }

    @JvmStatic
    @Synchronized
    fun note(prefs: SharedPreferences, id: String, error: String?, name: String?) {
        val statuses = statuses(prefs)
        val entry = statuses.optJSONObject(id) ?: JSONObject()
        val now = System.currentTimeMillis()
        entry.put("try", now)
        if (error == null) entry.put("ok", now).put("error", "") else entry.put("error", error.take(200))
        if (!name.isNullOrBlank()) entry.put("name", name.take(80))
        statuses.put(id, entry)
        prefs.edit().putString(STATUS, statuses.toString()).apply()
    }

    @JvmStatic
    fun state(status: Status, now: Long = System.currentTimeMillis()): State = when {
        status.error.isNotEmpty() && status.lastTry > status.lastOk -> State.DOWN
        status.lastOk == 0L || now - status.lastOk > 6 * 3600_000L -> State.STALE
        else -> State.OK
    }

    /** A name for the list: what the server calls itself, else its address's host. */
    @JvmStatic
    fun label(prefs: SharedPreferences, link: Link): String =
        status(prefs, link.id).name.ifBlank { link.name }.ifBlank { android.net.Uri.parse(link.origin).host ?: link.origin }

    /** Plain words for why a sync or test failed. */
    @JvmStatic
    fun problem(error: Throwable): String = when {
        CompanionTls.changed(error) -> "Its certificate changed. If you reinstalled it, pair again"
        error is java.net.SocketTimeoutException -> "It didn’t answer in time"
        error.message?.contains("HTTP 401") == true || error.message?.contains("HTTP 403") == true -> "It didn’t accept the link code"
        error is java.io.IOException -> "Couldn’t reach it"
        else -> "Something went wrong"
    }
}
