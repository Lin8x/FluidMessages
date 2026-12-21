package org.fluidmessages

import android.content.Context
import android.content.SharedPreferences

/**
 * Keeps each computer or server reachable when its address changes (mockups/pairing): its IP address changed on the
 * Wi-Fi, or this phone left home and can reach it only through its .onion name (Reach this computer from anywhere).
 *
 * When a sync can't reach the address in use, [recover] tries the link's other addresses (Companions.Link.alternates),
 * home ones first, then looks on this Wi-Fi for the same certificate fingerprint (LanPairing.find), and switches to the
 * first that answers with this phone's token. While it's using a .onion name, [preferHome] checks now and then whether
 * a home address answers again, since that's much faster. Every check is pinned to the link's fingerprint, so another
 * computer can't stand in for it.
 */
object CompanionReach {
    private const val HOME_TRIES = "companions.homeTries"
    // How often, at most, a link on a .onion name checks for a home address again.
    private const val HOME_EVERY = 5 * 60_000L

    /** Whether [origin] is a .onion name, reached through Tor. */
    @JvmStatic
    fun onion(origin: String): Boolean = TorRoute.onion(try { java.net.URI(origin).host } catch (error: Exception) { null })

    /**
     * The order to try a link's other addresses in: home ones (IP addresses, names) before .onion ones, each kind in the
     * order they were saved, never [current]. Pure, for the tests.
     */
    @JvmStatic
    fun order(current: String, alternates: List<String>): List<String> {
        val others = alternates.filter { it != current }.distinct()
        return others.filterNot { onion(it) } + others.filter { onion(it) }
    }

    /** Whether the one at [origin] answers with [link]'s token and fingerprint. */
    private fun answers(link: Companions.Link, origin: String): Boolean {
        val connection = try {
            CompanionTls.open("$origin/api/backups", origin, link.pin.ifEmpty { null }, null)
        } catch (error: Exception) { return false }
        val slow = onion(origin)
        return try {
            connection.instanceFollowRedirects = false
            // Through Tor, the first connection to an onion service takes a while; home addresses answer quickly or not at all.
            connection.connectTimeout = if (slow) 45_000 else 3000
            connection.readTimeout = if (slow) 45_000 else 6000
            connection.setRequestProperty("Authorization", "Bearer " + link.token)
            connection.responseCode == 200
        } catch (error: Exception) { false } finally { connection.disconnect() }
    }

    /**
     * [id]'s address in use didn't answer: tries its other addresses, then the Wi-Fi, and switches to the first that
     * answers. Returns the address to use now (the same .onion name, once Tor connected), or null when nothing answered.
     * Off the main thread.
     */
    @JvmStatic
    fun recover(context: Context, prefs: SharedPreferences, id: String): String? {
        val link = Companions.all(prefs).firstOrNull { it.id == id } ?: return null
        // Through Tor, the usual reason is a slow first connection: the same .onion name, given time, answers.
        if (onion(link.origin) && answers(link, link.origin)) return link.origin
        val tried = HashSet<String>()
        for (origin in order(link.origin, link.alternates)) {
            if (Thread.currentThread().isInterrupted) return null
            tried += origin
            if (answers(link, origin)) return switchTo(prefs, link, origin)
        }
        // Its address on this Wi-Fi changed: found again by its certificate, which only it has.
        if (link.pin.isNotEmpty()) {
            for (origin in LanPairing.find(context, link.pin, 6000)) {
                if (origin == link.origin || origin in tried) continue
                if (answers(link, origin)) return switchTo(prefs, link, origin)
            }
        }
        return null
    }

    /**
     * While [id] syncs through its .onion name, checks (at most every few minutes) whether a home address answers again,
     * and switches back to it. Returns the new address, or null. Off the main thread.
     */
    @JvmStatic
    fun preferHome(context: Context, prefs: SharedPreferences, id: String): String? {
        val link = Companions.all(prefs).firstOrNull { it.id == id } ?: return null
        if (!onion(link.origin)) return null
        val now = System.currentTimeMillis()
        val key = "$HOME_TRIES.$id"
        if (now - prefs.getLong(key, 0) < HOME_EVERY) return null
        prefs.edit().putLong(key, now).apply()
        for (origin in order(link.origin, link.alternates).filterNot { onion(it) }) {
            if (answers(link, origin)) return switchTo(prefs, link, origin)
        }
        if (link.pin.isNotEmpty()) {
            for (origin in LanPairing.find(context, link.pin, 4000)) {
                if (answers(link, origin)) return switchTo(prefs, link, origin)
            }
        }
        return null
    }

    private fun switchTo(prefs: SharedPreferences, link: Companions.Link, origin: String): String {
        Companions.switchOrigin(prefs, link.id, origin)
        return origin
    }
}
