package io.github.syedtahseen.geohook.utils

import org.json.JSONObject
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Place search on Photon (photon.komoot.io), Komoot's keyless OpenStreetMap geocoder built for
 * search-as-you-type. Unlike Android's [android.location.Geocoder] it needs no Google or system
 * backend, so it works on de-Googled phones. Same service Vela uses.
 */
object PhotonGeocoder {
    data class Hit(val title: String, val subtitle: String, val lat: Double, val lon: Double)

    private const val BASE = "https://photon.komoot.io/api/"
    private val LANGS = setOf("en", "de", "fr")

    /**
     * Blocking; call off the main thread. Results are ranked toward ([nearLat], [nearLon]) when
     * given. Returns null when the request failed, and an empty list when nothing matched.
     */
    fun search(
        query: String,
        nearLat: Double?,
        nearLon: Double?,
        limit: Int = 5,
        hardBox: Boolean = false,
    ): List<Hit>? {
        // 0,0 is "no location yet", not a real place to rank around.
        val hasNear = nearLat != null && nearLon != null && !(nearLat == 0.0 && nearLon == 0.0)
        val url = buildString {
            append(BASE).append("?q=").append(URLEncoder.encode(query, "UTF-8"))
            append("&limit=").append(limit)
            val lang = Locale.getDefault().language
            if (lang in LANGS) append("&lang=").append(lang)
            if (hasNear) {
                if (hardBox) {
                    // A partial house address ("123 main st") otherwise matches a famous street
                    // far away before any nearby one; a ~60 km box keeps it local.
                    val dLat = 0.55
                    val dLon = 0.55 / Math.cos(Math.toRadians(nearLat!!)).coerceAtLeast(0.2)
                    append("&bbox=").append(nearLon!! - dLon).append(',').append(nearLat - dLat)
                        .append(',').append(nearLon + dLon).append(',').append(nearLat + dLat)
                } else {
                    append("&lat=").append(nearLat).append("&lon=").append(nearLon)
                }
            }
        }
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            connection.setRequestProperty("User-Agent", "GeoHook")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            parse(connection.inputStream.bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            Timber.tag("Search").w(e, "Photon lookup failed")
            null
        } finally {
            connection.disconnect()
        }
    }

    private val NUMBER_FIRST = Regex("""^\d+[a-zA-Z]?\s+\S+""")
    private val NUMBER_LAST = Regex("""^[^,\d]*\p{L}\.?\s+\d{1,5}[a-zA-Z]?(\s*,.*)?$""")

    /** Reads as a street address ("123 Main St", "Hauptstraße 42")? Those rank badly without a box. */
    fun looksLikeAddress(query: String): Boolean {
        val q = query.trim()
        return NUMBER_FIRST.containsMatchIn(q) || NUMBER_LAST.matches(q)
    }

    internal fun parse(body: String): List<Hit> {
        val features = JSONObject(body).optJSONArray("features") ?: return emptyList()
        val hits = ArrayList<Hit>()
        for (i in 0 until features.length()) {
            val feature = features.optJSONObject(i) ?: continue
            val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            if (coords.length() < 2) continue
            val props = feature.optJSONObject("properties") ?: continue

            fun text(key: String) = props.optString(key, "").trim()
            val street = listOf(text("street"), text("housenumber")).filter { it.isNotEmpty() }.joinToString(" ")
            val title = text("name").ifEmpty { street }.ifEmpty { text("city") }
                .ifEmpty { text("district") }.ifEmpty { text("county") }
                .ifEmpty { text("state") }.ifEmpty { text("country") }
            if (title.isEmpty()) continue
            val subtitle = listOf(
                if (text("name").isNotEmpty()) street else "",
                text("district"), text("city"), text("state"), text("postcode"), text("country"),
            ).filter { it.isNotEmpty() && it != title }.distinct().joinToString(", ")
            hits += Hit(title, subtitle, coords.getDouble(1), coords.getDouble(0))
        }
        return hits.distinctBy { it.title + it.subtitle }
    }
}
