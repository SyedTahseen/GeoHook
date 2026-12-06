package io.github.syedtahseen.geohook.xposed

import android.content.SharedPreferences
import io.github.syedtahseen.geohook.utils.PrefKeys

class Xshare(private val prefs: SharedPreferences) {

    val isStarted: Boolean
        get() = prefs.getBoolean(PrefKeys.START, false)

    val latitude: Double
        get() = prefs.getString(PrefKeys.LATITUDE_D, null)?.toDoubleOrNull()
            ?: prefs.getFloat(PrefKeys.LATITUDE, PrefKeys.DEFAULT_LAT).toDouble()

    val longitude: Double
        get() = prefs.getString(PrefKeys.LONGITUDE_D, null)?.toDoubleOrNull()
            ?: prefs.getFloat(PrefKeys.LONGITUDE, PrefKeys.DEFAULT_LNG).toDouble()

    /** Speed of the fake position in m/s; 0 when it is standing still. */
    val speedMps: Float
        get() = prefs.getFloat(PrefKeys.SPEED, 0f)

    /** Heading in degrees clockwise from north, or [PrefKeys.NO_BEARING] when there is none. */
    val bearingDeg: Float
        get() = prefs.getFloat(PrefKeys.BEARING, PrefKeys.NO_BEARING)

    val isHookedSystem: Boolean
        get() = prefs.getBoolean(PrefKeys.HOOKED_SYSTEM, false)

    val isRandomPosition: Boolean
        get() = prefs.getBoolean(PrefKeys.RANDOM_POSITION, false)

    val accuracy: String?
        get() = prefs.getString(PrefKeys.ACCURACY, PrefKeys.DEFAULT_ACCURACY)
}
