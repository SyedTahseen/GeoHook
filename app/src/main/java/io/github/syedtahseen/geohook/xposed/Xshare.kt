package io.github.syedtahseen.geohook.xposed

import android.content.SharedPreferences
import io.github.syedtahseen.geohook.utils.PrefKeys

/**
 * Reads the app's settings inside the hooked process. [prefs] are the module's remote
 * preferences (see RemotePrefs in the app), which update live when the app changes them.
 */
class Xshare(private val prefs: SharedPreferences) {

    val isStarted: Boolean
        get() = prefs.getBoolean(PrefKeys.START, false)

    val getLat: Double
        get() = prefs.getFloat(PrefKeys.LATITUDE, PrefKeys.DEFAULT_LAT).toDouble()

    val getLng: Double
        get() = prefs.getFloat(PrefKeys.LONGITUDE, PrefKeys.DEFAULT_LNG).toDouble()

    val isHookedSystem: Boolean
        get() = prefs.getBoolean(PrefKeys.HOOKED_SYSTEM, false)

    val isRandomPosition: Boolean
        get() = prefs.getBoolean(PrefKeys.RANDOM_POSITION, false)

    val accuracy: String?
        get() = prefs.getString(PrefKeys.ACCURACY, PrefKeys.DEFAULT_ACCURACY)
}
