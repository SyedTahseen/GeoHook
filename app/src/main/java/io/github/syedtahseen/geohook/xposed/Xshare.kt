package io.github.syedtahseen.geohook.xposed

import android.content.SharedPreferences
import io.github.syedtahseen.geohook.utils.PrefKeys

class Xshare(private val prefs: SharedPreferences) {

    val isStarted: Boolean
        get() = prefs.getBoolean(PrefKeys.START, false)

    val latitude: Double
        get() = prefs.getFloat(PrefKeys.LATITUDE, PrefKeys.DEFAULT_LAT).toDouble()

    val longitude: Double
        get() = prefs.getFloat(PrefKeys.LONGITUDE, PrefKeys.DEFAULT_LNG).toDouble()

    val isHookedSystem: Boolean
        get() = prefs.getBoolean(PrefKeys.HOOKED_SYSTEM, false)

    val isRandomPosition: Boolean
        get() = prefs.getBoolean(PrefKeys.RANDOM_POSITION, false)

    val accuracy: String?
        get() = prefs.getString(PrefKeys.ACCURACY, PrefKeys.DEFAULT_ACCURACY)
}
