package io.github.syedtahseen.geohook.utils

import android.location.Location
import io.github.syedtahseen.geohook.utils.Http.readBody
import io.github.syedtahseen.geohook.utils.ext.formatDistance
import org.json.JSONObject
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.URLEncoder

object OverpassSearch {
    data class Place(val name: String, val detail: String, val lat: Double, val lon: Double, val meters: Double)

    private val ENDPOINTS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
    )
    private val RADII_M = listOf(3000, 10000)

    fun search(category: PlaceCategories.Category, lat: Double, lon: Double, limit: Int = 12): List<Place>? {
        var answered = false
        for (radius in RADII_M) {
            val query = buildString {
                append("[out:json][timeout:15];(")
                category.filters.forEach { append("nwr").append(it).append("(around:$radius,$lat,$lon);") }
                append(");out center 60;")
            }
            val body = fetch(query) ?: continue
            answered = true
            val places = parse(body, category, lat, lon).take(limit)
            if (places.isNotEmpty()) return places
        }
        return if (answered) emptyList() else null
    }

    private fun fetch(query: String): String? {
        val encoded = URLEncoder.encode(query, "UTF-8")
        for (endpoint in ENDPOINTS) {
            try {
                val body = Http.open("$endpoint?data=$encoded", connectTimeoutMs = 8000, readTimeoutMs = 20000) {
                    if (it.responseCode == HttpURLConnection.HTTP_OK) it.readBody() else null
                }
                if (body != null) return body
            } catch (e: Exception) {
                Timber.tag("Search").w(e, "Overpass failed at $endpoint")
            }
        }
        return null
    }

    internal fun parse(body: String, category: PlaceCategories.Category, lat: Double, lon: Double): List<Place> {
        val elements = JSONObject(body).optJSONArray("elements") ?: return emptyList()
        val out = ArrayList<Place>()
        for (i in 0 until elements.length()) {
            val e = elements.optJSONObject(i) ?: continue
            val center = e.optJSONObject("center")
            val pLat = if (e.has("lat")) e.getDouble("lat") else center?.optDouble("lat") ?: continue
            val pLon = if (e.has("lon")) e.getDouble("lon") else center?.optDouble("lon") ?: continue
            if (pLat.isNaN() || pLon.isNaN()) continue
            val tags = e.optJSONObject("tags")
            fun tag(key: String) = tags?.optString(key, "")?.trim().orEmpty()
            val name = tag("name").ifEmpty { tag("brand") }.ifEmpty { tag("operator") }.ifEmpty { category.label }
            val street = listOf(tag("addr:street"), tag("addr:housenumber")).filter { it.isNotEmpty() }.joinToString(" ")
            val result = FloatArray(1)
            Location.distanceBetween(lat, lon, pLat, pLon, result)
            val meters = result[0].toDouble()
            val detail = listOf(formatDistance(meters), street).filter { it.isNotEmpty() }.joinToString(" · ")
            out += Place(name, detail, pLat, pLon, meters)
        }
        return out.sortedBy { it.meters }.distinctBy { it.name to (it.meters / 25).toInt() }
    }
}
