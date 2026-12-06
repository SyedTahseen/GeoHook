package io.github.syedtahseen.geohook.xposed

import android.content.SharedPreferences
import io.github.syedtahseen.geohook.utils.PrefKeys
import io.github.syedtahseen.geohook.utils.ext.readLatitude
import io.github.syedtahseen.geohook.utils.ext.readLongitude

class Xshare(private val prefs: SharedPreferences) {

    val isStarted: Boolean
        get() = prefs.getBoolean(PrefKeys.START, false)

    val latitude: Double
        get() = prefs.readLatitude()

    val longitude: Double
        get() = prefs.readLongitude()

    val speedMps: Float
        get() = prefs.getFloat(PrefKeys.SPEED, 0f)

    val bearingDeg: Float
        get() = prefs.getFloat(PrefKeys.BEARING, PrefKeys.NO_BEARING)

    val isHookedSystem: Boolean
        get() = prefs.getBoolean(PrefKeys.HOOKED_SYSTEM, false)

    val isRandomPosition: Boolean
        get() = prefs.getBoolean(PrefKeys.RANDOM_POSITION, false)

    val accuracy: String?
        get() = prefs.getString(PrefKeys.ACCURACY, PrefKeys.DEFAULT_ACCURACY)
}
