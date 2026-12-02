package io.github.syedtahseen.geohook.utils.ext

import android.content.Context
import android.location.Geocoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.Locale

fun formatCoordinates(latitude: Double, longitude: Double): String =
    String.format(Locale.US, "%.6f, %.6f", latitude, longitude)

fun formatDistance(meters: Double): String =
    if (meters >= 1000) String.format(Locale.US, "%.2f km", meters / 1000.0)
    else String.format(Locale.US, "%d m", meters.toInt())

fun formatDuration(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    return if (h > 0) String.format(Locale.US, "%dh %02dm", h, m)
    else String.format(Locale.US, "%dm %02ds", m, total % 60)
}

@Suppress("DEPRECATION")
suspend fun Context.getAddress(latitude: Double, longitude: Double): String = withContext(Dispatchers.IO) {
    try {
        val line = Geocoder(this@getAddress, Locale.getDefault())
            .getFromLocation(latitude, longitude, 1)
            ?.firstOrNull()
            ?.getAddressLine(0)
            ?: return@withContext ""
        val comma = line.indexOf(',')
        if (comma < 0) {
            line
        } else {
            val street = line.substring(0, comma)
            val rest = line.substring(comma + 1).trimStart()
            if (rest.isEmpty()) street else "$street\n$rest"
        }
    } catch (e: Exception) {
        Timber.w(e, "Reverse geocoding failed")
        ""
    }
}
