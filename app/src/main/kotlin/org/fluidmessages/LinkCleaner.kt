package org.fluidmessages

import android.content.SharedPreferences

/**
 * Settings → Privacy and security → Remove tracking from links (off by default): links in messages you send lose the
 * parameters that only exist to track who clicked, like utm_source or fbclid, before they leave this phone. The rest
 * of the link stays exactly as typed. FluidMessages Web does the same (server/link-cleaner.js); both are checked
 * against app/src/test/resources/link-clean-vectors.json.
 */
object LinkCleaner {
    const val PREF = "cleanLinks"
    /**
     * Settings → Privacy and security → Server directory searches (on by default): Browse on a server asks it for its
     * public rooms or channels. Off, nothing is asked; joining by name still works.
     */
    const val DIRECTORY_SEARCH = "directorySearch"

    @JvmStatic
    fun directorySearch(prefs: SharedPreferences) = prefs.getBoolean(DIRECTORY_SEARCH, true)

    /** Parameter names removed wherever they appear. */
    private val NAMES = setOf(
        "fbclid", "gclid", "gclsrc", "dclid", "gbraid", "wbraid", "msclkid", "mc_cid", "mc_eid", "igshid", "igsh",
        "yclid", "twclid", "ttclid", "li_fat_id", "_hsenc", "_hsmi", "mkt_tok", "oly_enc_id", "oly_anon_id", "vero_id",
        "vero_conv", "rb_clickid", "scid", "srsltid", "_ga", "_gl", "wickedid", "s_cid", "ef_id", "epik", "spm",
    )
    /** Parameter name prefixes removed wherever they appear. */
    private val PREFIXES = listOf("utm_", "pk_", "mtm_", "hsa_", "__hs", "ga_")
    /** Parameters that only track on certain sites (share links). */
    private val BY_SITE = mapOf(
        "youtube.com" to setOf("si", "feature", "pp"), "youtu.be" to setOf("si", "feature"),
        "open.spotify.com" to setOf("si", "context"), "x.com" to setOf("s", "t", "ref_src"), "twitter.com" to setOf("s", "t", "ref_src"),
        "instagram.com" to setOf("igsh", "img_index"), "amazon.com" to setOf("ref", "ref_", "pd_rd_r", "pd_rd_w", "pd_rd_wg", "pf_rd_p", "pf_rd_r", "content-id"),
        "reddit.com" to setOf("share_id", "utm_name", "rdt"), "tiktok.com" to setOf("_r", "_t", "is_from_webapp", "sender_device"),
        "linkedin.com" to setOf("trk", "trackingId", "lipi"),
    )

    private val LINK = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    @JvmStatic
    fun enabled(prefs: SharedPreferences) = prefs.getBoolean(PREF, false)

    /** [text] with tracking parameters removed from each link, or unchanged when the setting is off. */
    @JvmStatic
    fun apply(prefs: SharedPreferences, text: String?): String? = if (text == null || !enabled(prefs)) text else clean(text)

    /** Every link in [text], cleaned. */
    @JvmStatic
    fun clean(text: String): String = LINK.replace(text) { match ->
        // Punctuation that ends a sentence isn't part of the link.
        val raw = match.value
        val trail = raw.takeLastWhile { it in ".,;:!?)" }
        cleanLink(raw.dropLast(trail.length)) + trail
    }

    @JvmStatic
    fun cleanLink(link: String): String {
        val hashAt = link.indexOf('#')
        val beforeHash = if (hashAt >= 0) link.substring(0, hashAt) else link
        val hash = if (hashAt >= 0) link.substring(hashAt) else ""
        val queryAt = beforeHash.indexOf('?')
        if (queryAt < 0) return link
        val base = beforeHash.substring(0, queryAt)
        val host = base.substringAfter("://").substringBefore('/').substringBefore(':').lowercase().removePrefix("www.").removePrefix("m.")
        val site = BY_SITE.entries.firstOrNull { (domain, _) -> host == domain || host.endsWith(".$domain") }?.value.orEmpty()
        val kept = beforeHash.substring(queryAt + 1).split('&').filter { part ->
            if (part.isEmpty()) return@filter false
            val name = part.substringBefore('=').lowercase()
            name !in NAMES && PREFIXES.none { name.startsWith(it) } && name !in site.map { it.lowercase() }
        }
        return base + (if (kept.isEmpty()) "" else "?" + kept.joinToString("&")) + hash
    }
}
