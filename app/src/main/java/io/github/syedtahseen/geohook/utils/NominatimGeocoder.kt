package io.github.syedtahseen.geohook.utils

import org.json.JSONArray
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * OpenStreetMap's own geocoder. It finds house-number addresses Photon often misses, but its
 * public usage policy forbids search-as-you-type, so it is only used for a submitted search.
 */
object NominatimGeocoder {
    private const val BASE = "https://nominatim.openstreetmap.org/search"

    /** Blocking; call off the main thread. Null when the request failed, empty when nothing matched. */
    fun search(query: String, nearLat: Double?, nearLon: Double?, limit: Int = 5): List<PhotonGeocoder.Hit>? {
        val url = buildString {
            append(BASE).append("?q=").append(URLEncoder.encode(query, "UTF-8"))
            append("&format=jsonv2&addressdetails=0&limit=").append(limit)
            append("&accept-language=").append(Locale.getDefault().toLanguageTag())
            if (nearLat != null && nearLon != null && !(nearLat == 0.0 && nearLon == 0.0)) {
                // Soft preference only (bounded=0): results outside the box still come back.
                val d = 1.0
                append("&viewbox=").append(nearLon - d).append(',').append(nearLat + d)
                    .append(',').append(nearLon + d).append(',').append(nearLat - d)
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
            Timber.tag("Search").w(e, "Nominatim lookup failed")
            null
        } finally {
            connection.disconnect()
        }
    }

    internal fun parse(body: String): List<PhotonGeocoder.Hit> {
        val array = JSONArray(body)
        val hits = ArrayList<PhotonGeocoder.Hit>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val lat = item.optString("lat").toDoubleOrNull() ?: continue
            val lon = item.optString("lon").toDoubleOrNull() ?: continue
            val display = item.optString("display_name").trim()
            if (display.isEmpty()) continue
            val name = item.optString("name").trim()
            val title = name.ifEmpty { display.substringBefore(",").trim() }
            val subtitle = display.removePrefix(title).trimStart(',', ' ')
            hits += PhotonGeocoder.Hit(title, subtitle, lat, lon)
        }
        return hits.distinctBy { it.title + it.subtitle }
    }
}
