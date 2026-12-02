package org.fluidmessages

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * Map links from any maps app, read into a place (coordinates, a search, or both) and written back out as a link for
 * any other maps app. The web app has the same rules in server/map-links.js; both read the cases in
 * app/src/test/resources/map-links.json.
 */
internal data class MapSpot(val latitude: Double?, val longitude: Double?, val name: String, val link: String, val short: Boolean = false) {
    val hasPoint get() = latitude != null && longitude != null
    /** "48.858370, 2.294481" or the place name; what Copy puts on the clipboard. */
    val label get() = if (hasPoint) MapLinks.coords(latitude!!, longitude!!).replace(",", ", ") else name
}

internal enum class MapApp(val title: String) { DEVICE("Maps app"), GOOGLE("Google Maps"), APPLE("Apple Maps"), OSM("OpenStreetMap"), WAZE("Waze") }

/** Settings → Media → Open map links in: the maps apps a map card offers. Every one is on unless turned off. */
internal fun mapAppKey(app: MapApp) = "mapApp." + app.name
internal fun mapAppShown(prefs: android.content.SharedPreferences, app: MapApp) = prefs.getBoolean(mapAppKey(app), true)

internal object MapLinks {
    private val token = Regex("""(?i)\bgeo:[^\s<>"]+|\bhttps?://[^\s<>"]+""")
    private val pair = Regex("""^\s*(-?\d{1,3}(?:\.\d+)?)\s*[,~]\s*(-?\d{1,3}(?:\.\d+)?)(?:\D.*)?$""")
    private val wholeCoords = Regex("""^\s*(-?\d{1,2}\.\d{3,})\s*,\s*(-?\d{1,3}\.\d{3,})\s*$""")
    private val googleHost = Regex("""^(?:maps\.)?google\.(?:com|[a-z]{2,3}|co\.[a-z]{2}|com\.[a-z]{2})$""")

    /** The first map link in a message, or a message that is only coordinates ("48.8584, 2.2945"). */
    @JvmStatic fun find(text: String): MapSpot? {
        for (match in token.findAll(text)) {
            var link = match.value.trimEnd('.', ',', '!', '?', ';', '\'', '"')
            // "(see https://…)" drops the closing bracket; geo:…(Label) keeps its own.
            while (link.endsWith(")") && link.count { it == ')' } > link.count { it == '(' }) link = link.dropLast(1).trimEnd('.', ',', '!', '?', ';')
            read(link)?.let { return it }
        }
        val whole = wholeCoords.find(text) ?: return null
        return point(whole.groupValues[1], whole.groupValues[2], "", text.trim())
    }

    /** Reads one link; null if it isn't a map link this knows. */
    @JvmStatic fun read(link: String): MapSpot? {
        if (link.startsWith("geo:", ignoreCase = true)) return geo(link)
        // Split by hand (not android.net.Uri) so the same code runs in JVM tests.
        val rest = Regex("""(?i)^https?://""").find(link)?.let { link.substring(it.range.last + 1) } ?: return null
        val hostEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
        val host = rest.substring(0, hostEnd).substringAfter('@').substringBefore(':').lowercase(Locale.ROOT).removePrefix("www.")
        val after = rest.substring(hostEnd)
        val path = after.substringBefore('#').substringBefore('?')
        val params = after.substringBefore('#').substringAfter('?', "").split('&').mapNotNull {
            val key = it.substringBefore('='); if (key.isEmpty() || !it.contains('=')) null else key to decode(it.substringAfter('='))
        }
        fun q(name: String) = params.firstOrNull { it.first == name }?.second?.takeIf { it.isNotBlank() }
        fun fromValues(vararg names: String): MapSpot? {
            for (name in names) {
                val value = q(name) ?: continue
                pair.find(value)?.let { m -> point(m.groupValues[1], m.groupValues[2], "", link)?.let { return it } }
            }
            return null
        }
        return when {
            host == "consent.google.com" -> q("continue")?.let { read(it) }
            host == "maps.app.goo.gl" || (host == "goo.gl" && path.startsWith("/maps")) -> MapSpot(null, null, "", link, short = true)
            host == "maps.apple" && path.startsWith("/p/") -> MapSpot(null, null, "", link, short = true)
            googleHost.matches(host) && (host.startsWith("maps.") || path.startsWith("/maps")) -> {
                val name = placeName(path)
                Regex("""!3d(-?\d{1,3}\.\d+)!4d(-?\d{1,3}\.\d+)""").find(link)?.let { point(it.groupValues[1], it.groupValues[2], name, link) }
                    ?: fromValues("q", "query", "ll", "destination", "daddr", "center")
                    ?: Regex("""/@(-?\d{1,3}\.\d+),(-?\d{1,3}\.\d+)""").find(path)?.let { point(it.groupValues[1], it.groupValues[2], name, link) }
                    ?: searchOnly(name.ifEmpty { q("q") ?: q("query") ?: q("destination") ?: q("daddr") ?: "" }, link)
            }
            host == "maps.apple.com" || host == "maps.apple" ->
                fromValues("ll", "coordinate", "q", "daddr", "sll", "center")?.let { it.copy(name = q("name") ?: q("q")?.takeIf { v -> pair.find(v) == null } ?: "") }
                    ?: searchOnly(q("q") ?: q("address") ?: q("daddr") ?: q("name") ?: "", link)
            host == "openstreetmap.org" || host.endsWith(".openstreetmap.org") -> {
                val lat = q("mlat"); val lon = q("mlon")
                (if (lat != null && lon != null) point(lat, lon, "", link) else null)
                    ?: Regex("""map=\d+/(-?\d{1,3}\.\d+)/(-?\d{1,3}\.\d+)""").find(link)?.let { point(it.groupValues[1], it.groupValues[2], "", link) }
                    ?: searchOnly(q("query") ?: "", link)
            }
            host == "waze.com" || host == "ul.waze.com" -> {
                fromValues("ll")
                    ?: q("to")?.removePrefix("ll.")?.let { pair.find(it) }?.let { point(it.groupValues[1], it.groupValues[2], "", link) }
                    ?: searchOnly(q("q") ?: "", link)
            }
            host == "bing.com" && path.startsWith("/maps") -> fromValues("cp", "sp")?.let { it.copy(name = q("q") ?: "") } ?: searchOnly(q("q") ?: q("where1") ?: "", link)
            host.endsWith("here.com") -> fromValues("map")
                ?: Regex("""/l/(-?\d{1,3}\.\d+),(-?\d{1,3}\.\d+)""").find(path)?.let { point(it.groupValues[1], it.groupValues[2], "", link) }
            host == "osmand.net" -> {
                val lat = q("lat"); val lon = q("lon")
                (if (lat != null && lon != null) point(lat, lon, "", link) else null)
                    ?: Regex("""#\d+/(-?\d{1,3}\.\d+)/(-?\d{1,3}\.\d+)""").find(link)?.let { point(it.groupValues[1], it.groupValues[2], "", link) }
            }
            else -> null
        }
    }

    private fun geo(link: String): MapSpot? {
        val body = link.substring(4)
        val query = body.substringAfter('?', "")
        val head = body.substringBefore('?').substringBefore(';')
        val q = query.split('&').firstOrNull { it.startsWith("q=") }?.let { decode(it.substring(2)) }.orEmpty()
        val label = Regex("""\(([^)]*)\)\s*$""").find(q)?.groupValues?.get(1).orEmpty()
        pair.find(q)?.let { m -> point(m.groupValues[1], m.groupValues[2], label, link)?.let { return it } }
        val m = pair.find(head) ?: return searchOnly(q, link)
        if (m.groupValues[1].toDouble() == 0.0 && m.groupValues[2].toDouble() == 0.0 && q.isNotBlank()) return searchOnly(q, link)
        return point(m.groupValues[1], m.groupValues[2], label, link)
    }

    private fun placeName(path: String): String {
        val part = Regex("""/maps/(?:place|search)/([^/@]+)""").find(path)?.groupValues?.get(1) ?: return ""
        return decode(part.replace('+', ' ')).trim().takeIf { pair.find(it) == null }.orEmpty()
    }

    private fun decode(text: String) = runCatching { URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text).replace('+', ' ')

    private fun searchOnly(name: String, link: String): MapSpot? = name.trim().takeIf { it.isNotEmpty() && it.length <= 300 }?.let { MapSpot(null, null, it, link) }

    private fun point(lat: String, lon: String, name: String, link: String): MapSpot? {
        val a = lat.toDoubleOrNull() ?: return null
        val b = lon.toDoubleOrNull() ?: return null
        if (a !in -90.0..90.0 || b !in -180.0..180.0) return null
        return MapSpot(a, b, name, link)
    }

    /** Six decimals (about 10 cm), without trailing zeros. */
    @JvmStatic fun coords(lat: Double, lon: Double): String {
        fun one(value: Double) = String.format(Locale.ROOT, "%.6f", value).trimEnd('0').trimEnd('.')
        return one(lat) + "," + one(lon)
    }

    private fun enc(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    /** The same place as a link for [app]. */
    @JvmStatic fun linkFor(spot: MapSpot, app: MapApp): String {
        val c = if (spot.hasPoint) coords(spot.latitude!!, spot.longitude!!) else null
        val name = spot.name
        return when (app) {
            MapApp.DEVICE -> if (c != null) "geo:$c?q=" + enc(c + if (name.isNotEmpty()) "($name)" else "") else "geo:0,0?q=" + enc(name)
            MapApp.GOOGLE -> "https://www.google.com/maps/search/?api=1&query=" + (if (c != null) c else enc(name))
            MapApp.APPLE -> if (c != null) "https://maps.apple.com/?ll=$c&q=" + (if (name.isNotEmpty()) enc(name) else c) else "https://maps.apple.com/?q=" + enc(name)
            MapApp.OSM -> if (c != null) { val (a, b) = c.split(','); "https://www.openstreetmap.org/?mlat=$a&mlon=$b#map=17/$a/$b" }
                else "https://www.openstreetmap.org/search?query=" + enc(name)
            MapApp.WAZE -> if (c != null) "https://waze.com/ul?ll=$c&navigate=yes" else "https://waze.com/ul?q=" + enc(name)
        }
    }

    private val shortHosts = setOf("maps.app.goo.gl", "goo.gl", "maps.apple", "consent.google.com")

    /**
     * Follows a short link (maps.app.goo.gl, maps.apple/p/…) to the full link it stands for, only asking each address
     * where it points, through Tor when Tor is on. Runs off the main thread; null if it can't be read.
     */
    @JvmStatic fun expand(spot: MapSpot): MapSpot? {
        var url = spot.link
        repeat(5) {
            val host = runCatching { URL(url).host.lowercase(Locale.ROOT) }.getOrNull() ?: return null
            if (host !in shortHosts) return read(url)?.takeIf { !it.short }
            if (!url.startsWith("https://")) return null
            val connection = TorRoute.open(URL(url)) as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000; connection.readTimeout = 10_000
                connection.requestMethod = "GET"
                val code = connection.responseCode
                if (code !in 300..399) return if (host == "consent.google.com") read(url) else null
                url = URL(URL(url), connection.getHeaderField("Location") ?: return null).toString()
            } finally { connection.disconnect() }
            read(url)?.takeIf { !it.short && it.hasPoint }?.let { return it }
        }
        return null
    }
}
