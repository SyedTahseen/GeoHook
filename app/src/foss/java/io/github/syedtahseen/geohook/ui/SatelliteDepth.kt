package io.github.syedtahseen.geohook.ui

import io.github.syedtahseen.geohook.utils.Http
import io.github.syedtahseen.geohook.utils.Http.readBody
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import timber.log.Timber
import java.io.IOException
import java.net.HttpURLConnection

object SatelliteDepth {
    const val BASE_MAX = 19

    private const val FLOOR = 17

    suspend fun deepestLevel(lat: Double, lon: Double): Int? {
        return try {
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

    private fun tileExists(lat: Double, lon: Double, level: Int): Boolean {
        val n = 1 shl level
        val x = ((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
        val latRad = Math.toRadians(lat)
        val y = ((1.0 - Math.log(Math.tan(latRad) + 1.0 / Math.cos(latRad)) / Math.PI) / 2.0 * n)
            .toInt().coerceIn(0, n - 1)
        val url = "https://services.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tilemap/$level/$y/$x/1/1?f=json"
        return Http.open(url) { connection ->
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("tilemap ${connection.responseCode}")
            JSONObject(connection.readBody()).optJSONArray("data")?.optInt(0, 0) == 1
        }
    }
}
