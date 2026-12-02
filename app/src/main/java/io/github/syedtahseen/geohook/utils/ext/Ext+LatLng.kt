package io.github.syedtahseen.geohook.utils.ext

import android.content.Context
import android.location.Geocoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.Locale

fun formatCoordinates(latitude: Double, longitude: Double): String =
    String.format(Locale.US, "%.6f, %.6f", latitude, longitude)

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
