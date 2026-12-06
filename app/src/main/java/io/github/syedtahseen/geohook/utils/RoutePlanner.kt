package io.github.syedtahseen.geohook.utils

import org.json.JSONObject
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Looks up the driving, cycling or walking routes between two points on OSRM and keeps the one the
 * user picked in the preview, so [RouteService] travels the same line. Vela asks for
 * `alternatives=3` the same way (SPEC 4.1).
 */
object RoutePlanner {
    data class Option(
        val points: List<Pair<Double, Double>>,
        val meters: Double,
        val seconds: Double,
    )

    private class Chosen(val key: String, val option: Option, val at: Long)

    @Volatile
    private var chosen: Chosen? = null

    private const val CHOICE_TTL_MS = 10 * 60 * 1000L
    private const val MAX_OPTIONS = 4

    // The FOSSGIS community server blips on mobile networks; Vela asks up to three times with a
    // short jittered backoff before giving up on it (RouteGeometry.OSRM_TRIES).
    private const val TRIES = 3

    fun key(start: Pair<Double, Double>, end: Pair<Double, Double>, mode: TravelMode): String =
        String.format(
            Locale.US, "%.5f,%.5f;%.5f,%.5f;%s",
            start.first, start.second, end.first, end.second, mode.id
        )

    fun remember(key: String, option: Option) {
        chosen = Chosen(key, option, System.currentTimeMillis())
    }

    /** The route picked in the preview for this trip, used once; null when none or it is stale. */
    fun takeChosen(key: String): Option? {
        val c = chosen ?: return null
        chosen = null
        return if (c.key == key && System.currentTimeMillis() - c.at < CHOICE_TTL_MS) c.option else null
    }

    /** Blocking; call off the main thread. Fastest first. Empty when no router answered. */
    fun fetch(start: Pair<Double, Double>, end: Pair<Double, Double>, mode: TravelMode): List<Option> {
        val query = "${start.second},${start.first};${end.second},${end.first}" +
            "?overview=full&geometries=geojson&alternatives=3"
        val urls = mutableListOf("https://routing.openstreetmap.de/${mode.routingProfile}/route/v1/driving/$query")
        if (mode == TravelMode.CAR) urls += "https://router.project-osrm.org/route/v1/driving/$query"
        for (address in urls) {
            for (attempt in 1..TRIES) {
                val result = try {
                    request(address)
                } catch (e: Exception) {
                    Timber.w(e, "Route lookup failed for $address (try $attempt)")
                    null
                }
                if (result == null) {
                    // A blip: wait a little, with jitter, and ask again.
                    if (attempt < TRIES) Thread.sleep(250L * attempt + (Math.random() * 250).toLong())
                    continue
                }
                if (result.isNotEmpty()) return result
                break // the server answered and there is no route: asking again will not change that
            }
        }
        return emptyList()
    }

    /** Null when the request failed and is worth repeating; empty when the router found no route. */
    private fun request(address: String): List<Option>? {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 12000
            connection.setRequestProperty("User-Agent", "GeoHook")
            val code = connection.responseCode
            // OSRM answers a route it cannot find with HTTP 200 or 400 and a code in the body.
            if (code != HttpURLConnection.HTTP_OK) {
                if (code != HttpURLConnection.HTTP_BAD_REQUEST) return null
                val body = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                return if (body.contains("NoRoute") || body.contains("NoSegment")) emptyList() else null
            }
            val root = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            when (root.optString("code")) {
                "Ok" -> {}
                "NoRoute", "NoSegment" -> return emptyList()
                else -> return null
            }
            val routes = root.getJSONArray("routes")
            val out = ArrayList<Option>()
            for (i in 0 until minOf(routes.length(), MAX_OPTIONS)) {
                val route = routes.getJSONObject(i)
                val coordinates = route.getJSONObject("geometry").getJSONArray("coordinates")
                if (coordinates.length() < 2) continue
                val points = List(coordinates.length()) {
                    val c = coordinates.getJSONArray(it)
                    c.getDouble(1) to c.getDouble(0)
                }
                out += Option(points, route.optDouble("distance", 0.0), route.optDouble("duration", 0.0))
            }
            return out
        } finally {
            connection.disconnect()
        }
    }
}
