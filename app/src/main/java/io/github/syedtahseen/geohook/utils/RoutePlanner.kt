package io.github.syedtahseen.geohook.utils

import io.github.syedtahseen.geohook.utils.Http.readBody
import org.json.JSONObject
import timber.log.Timber
import java.net.HttpURLConnection

object RoutePlanner {
    private const val TRIES = 3

    fun fetch(start: Pair<Double, Double>, end: Pair<Double, Double>, mode: TravelMode): List<Pair<Double, Double>> {
        val query = "${start.second},${start.first};${end.second},${end.first}" +
            "?overview=full&geometries=geojson&alternatives=false"
        val url = "https://routing.openstreetmap.de/${mode.routingProfile}/route/v1/driving/$query"
        for (attempt in 1..TRIES) {
            val result = try {
                request(url)
            } catch (e: Exception) {
                Timber.w(e, "Route lookup failed (try $attempt)")
                null
            }
            if (result == null) {
                if (attempt < TRIES) Thread.sleep(250L * attempt + (Math.random() * 250).toLong())
                continue
            }
            return result
        }
        return emptyList()
    }

    private fun request(url: String): List<Pair<Double, Double>>? =
        Http.open(url, connectTimeoutMs = 8000, readTimeoutMs = 12000) { connection ->
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                if (code != HttpURLConnection.HTTP_BAD_REQUEST) return@open null
                val body = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                return@open if (body.contains("NoRoute") || body.contains("NoSegment")) emptyList() else null
            }
            val root = JSONObject(connection.readBody())
            when (root.optString("code")) {
                "Ok" -> parseRoute(root)
                "NoRoute", "NoSegment" -> emptyList()
                else -> null
            }
        }

    private fun parseRoute(root: JSONObject): List<Pair<Double, Double>> {
        val routes = root.getJSONArray("routes")
        if (routes.length() == 0) return emptyList()
        val coordinates = routes.getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates")
        if (coordinates.length() < 2) return emptyList()
        return List(coordinates.length()) {
            val c = coordinates.getJSONArray(it)
            c.getDouble(1) to c.getDouble(0)
        }
    }
}
