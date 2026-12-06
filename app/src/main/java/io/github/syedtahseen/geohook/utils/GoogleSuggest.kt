package io.github.syedtahseen.geohook.utils

import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Google Maps' own search-as-you-type answer, keyless: the request the maps web page fires on
 * every keystroke. Ported from Vela (SuggestParser, GoogleMapsDataSource.suggest, GoogleSession).
 * It is the same autocomplete the Google app shows, so it knows addresses and businesses that
 * OpenStreetMap-based geocoders do not.
 *
 * The endpoint is undocumented: it can change or stop answering without notice. Every failure
 * returns null/empty so callers fall back to [PhotonGeocoder].
 */
object GoogleSuggest {
    /** Turn the whole thing off without touching the callers. */
    const val ENABLED = true

    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36"
    private const val SEC_CH_UA = "\"Google Chrome\";v=\"159\", \"Not/A)Brand\";v=\"8\", \"Chromium\";v=\"159\""
    private const val MAPS_REFERER = "https://www.google.com/maps/"
    private const val WARM_URL = "https://www.google.com/maps?hl=en&gl=us"
    private const val ENDPOINT = "https://www.google.com/s?tbm=map&gs_ri=maps&suggest=p&authuser=0"
    private const val PB = "!2i5!4m12!1m3!1d{SPAN}!2d{LNG}!3d{LAT}!2m3!1f0!2f0!3f0!3m2!1i{W}!2i{H}!4f13.1" +
        "!7i20!10b1!12m6!1m2!18b1!30b1!2m2!1i203!2i100!19m4!1m3!1i1!2i1!3i1!20m1!1e1"
    private const val VIEW_W = 1920
    private const val VIEW_H = 945
    private const val DEFAULT_SPAN_M = 20_000.0
    private const val ADDRESS_SPAN_M = 40_000.0
    private const val PLACE_KIND = 0

    private val FEATURE_ID = Regex("^0x[0-9a-f]+:0x[0-9a-f]+$")
    private val ech = AtomicInteger()

    // Consent cookies pre-seeded so EU requests are not redirected to a consent wall, plus
    // whatever google.com sets on the warm-up request.
    private val cookies = LinkedHashMap<String, String>().apply {
        put("SOCS", "CAESHAgBEhIaAB")
        put("CONSENT", "YES+")
    }

    @Volatile private var warmed = false

    /**
     * Blocking; call off the main thread. Places Google suggests around ([nearLat], [nearLon]),
     * best first. Null when the request failed or the answer could not be read, an empty list
     * when Google had nothing.
     */
    fun suggest(query: String, nearLat: Double?, nearLon: Double?, addressLike: Boolean = false): List<PhotonGeocoder.Hit>? {
        if (!ENABLED) return null
        val hasNear = nearLat != null && nearLon != null && !(nearLat == 0.0 && nearLon == 0.0)
        val atLat = if (hasNear) nearLat!! else DEFAULT_LAT
        val atLon = if (hasNear) nearLon!! else DEFAULT_LON
        return try {
            warmUp()
            val span = jitter(if (addressLike) ADDRESS_SPAN_M else DEFAULT_SPAN_M)
            val pb = PB.replace("{SPAN}", span).replace("{LNG}", atLon.toString()).replace("{LAT}", atLat.toString())
                .replace("{W}", VIEW_W.toString()).replace("{H}", VIEW_H.toString())
            val locale = Locale.getDefault()
            val hl = locale.language.lowercase().takeIf { it.length == 2 } ?: "en"
            val gl = locale.country.lowercase().takeIf { it.length == 2 } ?: "us"
            val url = "$ENDPOINT&hl=$hl&gl=$gl&pb=${enc(pb)}&q=${enc(query)}&tch=1&ech=${ech.incrementAndGet()}"
            val body = get(url) ?: return null
            val hits = parse(body)
            Timber.tag("Search").i("Google suggest: %d chars -> %s", query.length, hits?.size ?: "unreadable")
            hits
        } catch (e: Exception) {
            Timber.tag("Search").w(e, "Google suggest failed")
            null
        }
    }

    private const val DEFAULT_LAT = 37.7749
    private const val DEFAULT_LON = -122.4194

    private fun jitter(meters: Double): String =
        (meters * (1 + (Math.random() - 0.5) * 0.004)).toString()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun cookieHeader(): String = synchronized(cookies) {
        cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun storeCookies(connection: HttpURLConnection) {
        connection.headerFields?.get("Set-Cookie")?.forEach { line ->
            val pair = line.substringBefore(';')
            val name = pair.substringBefore('=').trim()
            val value = pair.substringAfter('=', "")
            if (name.isEmpty()) return@forEach
            // Do not let Google downgrade the pre-seeded consent to a pending value.
            if (name == "CONSENT" && !value.startsWith("YES")) return@forEach
            synchronized(cookies) { cookies[name] = value }
        }
    }

    private fun acceptLanguage(): String {
        val tag = Locale.getDefault().toLanguageTag().takeIf { it != "und" } ?: "en-US"
        val base = tag.substringBefore('-')
        return if (base == tag) "$tag;q=0.9" else "$tag,$base;q=0.9"
    }

    /** One visit to the maps page so google.com sets its session cookies, as a browser's first load does. */
    private fun warmUp() {
        if (warmed) return
        warmed = true // like Vela, a failed warm-up is not retried on every keystroke
        val connection = URL(WARM_URL).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            applyHeaders(connection, referer = null, dest = "document", mode = "navigate", site = "none",
                accept = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            connection.responseCode
            storeCookies(connection)
            val buffer = ByteArray(8192)
            connection.inputStream.use { while (it.read(buffer) >= 0) { /* drain */ } }
        } catch (e: Exception) {
            Timber.tag("Search").w(e, "Google warm-up failed")
        } finally {
            connection.disconnect()
        }
    }

    private fun applyHeaders(
        connection: HttpURLConnection,
        referer: String?,
        dest: String,
        mode: String,
        site: String,
        accept: String,
    ) {
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty("Accept", accept)
        connection.setRequestProperty("Accept-Language", acceptLanguage())
        connection.setRequestProperty("Sec-CH-UA", SEC_CH_UA)
        connection.setRequestProperty("Sec-CH-UA-Mobile", "?0")
        connection.setRequestProperty("Sec-CH-UA-Platform", "\"Windows\"")
        connection.setRequestProperty("Sec-Fetch-Dest", dest)
        connection.setRequestProperty("Sec-Fetch-Mode", mode)
        connection.setRequestProperty("Sec-Fetch-Site", site)
        if (referer != null) {
            connection.setRequestProperty("Referer", referer)
            connection.setRequestProperty("Downlink", "10")
            connection.setRequestProperty("RTT", "50")
        }
        connection.setRequestProperty("Cookie", cookieHeader())
    }

    private fun get(url: String): String? {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            applyHeaders(connection, MAPS_REFERER, dest = "empty", mode = "cors", site = "same-origin", accept = "*/*")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                Timber.tag("Search").w("Google suggest HTTP %d", connection.responseCode)
                warmed = false // the session may have gone stale; warm again next time
                return null
            }
            storeCookies(connection)
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    // ---- Response parsing (positional; see Vela's SuggestParser for the layout) ----------------
    //
    // The body is {"c":0,"d":")]}'\n<json>"} followed by a comment-style tail. <json> is
    //   [[query, [suggestion...]], ...]
    // and each suggestion is a row whose content block holds: 0: [title], 1: [primary],
    // 2: [secondary], 3: kind (0 place/address, 2 search, 3 chain), 11: [_, _, lat, lng],
    // 13: [[featureId, title, _, [_, _, lat, lng]]].

    internal fun parse(body: String): List<PhotonGeocoder.Hit>? {
        val payload = unwrap(body) ?: return null
        val root = try { JSONArray(stripGuard(payload)) } catch (e: Exception) { return null }
        val rows = root.at(0, 1) as? JSONArray ?: return null
        val hits = ArrayList<PhotonGeocoder.Hit>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONArray(i) ?: continue
            val block = (0 until row.length()).asSequence().mapNotNull { row.optJSONArray(it) }.firstOrNull { el ->
                el.optJSONArray(0)?.opt(0) is String
            } ?: continue
            val title = block.at(0, 0).str() ?: continue
            val primary = block.at(1, 0).str() ?: title
            val secondary = block.at(2, 0).str()
            val lat = block.at(11, 2).num() ?: block.at(13, 0, 3, 2).num()
            val lng = block.at(11, 3).num() ?: block.at(13, 0, 3, 3).num()
            val fid = block.at(13, 0, 0).str()?.takeIf { FEATURE_ID.matches(it) }
            val kind = block.at(3).num()?.toInt()
            // No location, or a search/chain row without a feature id, is a bare query ("Starbucks"
            // + "See locations"), not a place: GeoHook has nothing to jump to, so it is skipped.
            if (lat == null || lng == null || (fid == null && kind != null && kind != PLACE_KIND)) continue
            hits += PhotonGeocoder.Hit(primary, secondary?.takeIf { it != primary }.orEmpty(), lat, lng)
        }
        return hits.distinctBy { it.title + it.subtitle }
    }

    private fun stripGuard(s: String): String {
        for (g in listOf(")]}'\n", ")]}',\n", ")]}'", ")]}")) {
            if (s.startsWith(g)) return s.substring(g.length).trimStart('\n', '\r')
        }
        return s
    }

    /** The `d` string out of the first JSON object only: the app's request also gets a second object after the tail. */
    internal fun unwrap(body: String): String? {
        val end = firstObjectEnd(body) ?: return null
        return try { JSONObject(stripGuard(body.substring(0, end + 1))).optString("d").takeIf { it.isNotEmpty() } } catch (e: Exception) { null }
    }

    private fun firstObjectEnd(s: String): Int? {
        val start = s.indexOf('{').takeIf { it >= 0 } ?: return null
        var depth = 0
        var inString = false
        var i = start
        while (i < s.length) {
            val c = s[i]
            when {
                inString -> when (c) {
                    '\\' -> i++
                    '"' -> inString = false
                }
                c == '"' -> inString = true
                c == '{' -> depth++
                c == '}' -> { depth--; if (depth == 0) return i }
            }
            i++
        }
        return null
    }

    /** Null-safe positional walk: any wrong or missing step yields null instead of throwing. */
    private fun Any?.at(vararg path: Int): Any? {
        var cur: Any? = this
        for (i in path) {
            val arr = cur as? JSONArray ?: return null
            cur = arr.opt(i)
        }
        return cur?.takeUnless { it === JSONObject.NULL }
    }

    private fun Any?.str(): String? = (this as? String)?.takeIf { it.isNotBlank() }
    private fun Any?.num(): Double? = (this as? Number)?.toDouble()
}
