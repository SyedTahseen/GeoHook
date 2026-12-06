package io.github.syedtahseen.geohook.utils

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * Pulls a position out of something pasted into the search box: a `geo:` URI or a Google Maps
 * link, including the short share links. Pure string work except [resolve], which follows redirects.
 */
object MapLinkParser {
    private const val NUM = "[-+]?\\d{1,3}(?:\\.\\d+)?"
    private val URL_REGEX = Regex("(?i)(?:https?://|geo:)\\S+")
    private val PAIR = Regex("^($NUM)\\s*,\\s*($NUM)$")
    private val GEO = Regex("(?i)^geo:($NUM),($NUM)")
    private val PLACE_DATA = Regex("!3d($NUM)!4d($NUM)")
    private val VIEWPORT = Regex("@($NUM),($NUM)")
    private val PLACE_NAME = Regex("/maps/(?:place|search)/([^/@?]+)")
    private val PARAM_KEYS = listOf("q", "ll", "query", "destination", "daddr", "center", "sll", "continue")
    private val SHORT_HOSTS = setOf("maps.app.goo.gl", "goo.gl")

    /** The first link or `geo:` URI in [text], without trailing punctuation. */
    fun extractUrl(text: String): String? =
        URL_REGEX.find(text)?.value?.trimEnd('.', ',', ')', ';', '>')

    fun looksLikeLink(text: String): Boolean = extractUrl(text.trim()) != null

    /** The coordinates a link carries directly, or null (a short link, or a link with only a name). */
    fun parse(text: String, depth: Int = 0): Pair<Double, Double>? {
        val url = extractUrl(text) ?: return null
        GEO.find(url)?.let { m ->
            val p = pair(m.groupValues[1], m.groupValues[2])
            // geo:0,0?q=lat,lng is how apps send a pin with a label.
            if (p != null && !(p.first == 0.0 && p.second == 0.0)) return p
            param(url, "q")?.let { v -> PAIR.find(v.trim())?.let { pair(it.groupValues[1], it.groupValues[2]) } }
                ?.let { return it }
            return p
        }
        // The place's own coordinates beat the map's centre ("@").
        PLACE_DATA.find(url)?.let { m -> pair(m.groupValues[1], m.groupValues[2])?.let { return it } }
        VIEWPORT.find(url)?.let { m -> pair(m.groupValues[1], m.groupValues[2])?.let { return it } }
        for (key in PARAM_KEYS) {
            val value = param(url, key)?.trim() ?: continue
            PAIR.find(value)?.let { m -> pair(m.groupValues[1], m.groupValues[2])?.let { return it } }
            // Consent pages wrap the real link in "continue=".
            if (key == "continue" && depth < 2) parse(value, depth + 1)?.let { return it }
        }
        return null
    }

    /** A place name taken from a `/maps/place/Name/` path, for a link that has no coordinates. */
    fun placeName(text: String): String? {
        val url = extractUrl(text) ?: return null
        val raw = PLACE_NAME.find(url)?.groupValues?.get(1) ?: return null
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun isShortLink(text: String): Boolean {
        val url = extractUrl(text) ?: return false
        val host = runCatching { URL(url).host.lowercase() }.getOrNull() ?: return false
        return host in SHORT_HOSTS
    }

    /** Follows a short link's redirects (no cookies, no body) and returns the last address. Blocking. */
    fun resolve(text: String): String? {
        var current = extractUrl(text) ?: return null
        repeat(6) {
            val connection = try {
                URL(current).openConnection() as HttpURLConnection
            } catch (e: Exception) {
                return null
            }
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 6000
                connection.readTimeout = 8000
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) GeoHook")
                val code = connection.responseCode
                val next = connection.getHeaderField("Location")
                if (code in 300..399 && next != null) {
                    current = URL(URL(current), next).toString()
                    if (parse(current) != null) return current
                } else {
                    return current
                }
            } catch (e: Exception) {
                return null
            } finally {
                connection.disconnect()
            }
        }
        return current
    }

    private fun param(url: String, key: String): String? {
        val m = Regex("[?&]$key=([^&#]*)").find(url) ?: return null
        return runCatching { URLDecoder.decode(m.groupValues[1], "UTF-8") }.getOrNull()
    }

    private fun pair(a: String, b: String): Pair<Double, Double>? {
        val lat = a.toDoubleOrNull() ?: return null
        val lon = b.toDoubleOrNull() ?: return null
        return if (lat in -90.0..90.0 && lon in -180.0..180.0) lat to lon else null
    }
}
