package io.github.syedtahseen.geohook.ui

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.URL

/**
 * How deep Esri's World Imagery really goes at a spot. Past its last level Esri does not answer
 * 404: it serves a grey "Map data not yet available" tile, and rural imagery often ends at 17 or
 * 18. Ported from Vela (MapViewModel.refreshSatDeep, issues #244 and #1018): ask Esri's own
 * `tilemap` availability index, so the map can stop asking for levels that hold no imagery and
 * stretch the last real one instead.
 */
object SatelliteDepth {
    /** The level the base imagery source was always capped at. */
    const val BASE_MAX = 19

    /** Imagery levels below this are not told apart: Esri covers 17 nearly everywhere. */
    private const val FLOOR = 17

    /**
     * Suspend; call from [kotlinx.coroutines.Dispatchers.IO]. The deepest level with native
     * imagery at ([lat], [lon]), between 17 and 22, or null when Esri could not be asked (so
     * nothing is cached and the next idle tries again). Checks coroutine cancellation between
     * every HTTP request so a job cancelled by a map pan stops making network calls immediately,
     * matching Vela's `ensureActive` pattern in `MapViewModel.refreshSatDeep`.
     */
    suspend fun deepestLevel(lat: Double, lon: Double): Int? {
        return try {
            // Bottom-up from 20: everywhere Esri stops at 19 (most of the world outside cities)
            // one request settles it. Only areas that do have 20 pay for the 21 and 22 checks.
            var found = -1
            for (level in intArrayOf(20, 21, 22)) {
                currentCoroutineContext().ensureActive()
                if (!tileExists(lat, lon, level)) break
                found = level
            }
            if (found < 0) {
                currentCoroutineContext().ensureActive()
                found = if (tileExists(lat, lon, 19)) 19 else {
                    currentCoroutineContext().ensureActive()
                    if (tileExists(lat, lon, 18)) 18 else FLOOR
                }
            }
            found
        } catch (e: Exception) {
            Timber.tag("Map").w(e, "Esri imagery probe failed")
            null
        }
    }

    /** One cell of the `tilemap` index: 1 = a native tile exists at this level here. Throws when it cannot tell. */
    private fun tileExists(lat: Double, lon: Double, level: Int): Boolean {
        val n = 1 shl level
        val x = ((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
        val latRad = Math.toRadians(lat)
        val y = ((1.0 - Math.log(Math.tan(latRad) + 1.0 / Math.cos(latRad)) / Math.PI) / 2.0 * n)
            .toInt().coerceIn(0, n - 1)
        val url = "https://services.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tilemap/$level/$y/$x/1/1?f=json"
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            connection.setRequestProperty("User-Agent", "GeoHook")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw java.io.IOException("tilemap ${connection.responseCode}")
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(body).optJSONArray("data")?.optInt(0, 0) == 1
        } finally {
            connection.disconnect()
        }
    }
}
