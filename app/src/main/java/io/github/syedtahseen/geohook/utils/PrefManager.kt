package io.github.syedtahseen.geohook.utils

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate
import io.github.syedtahseen.geohook.BuildConfig
import io.github.syedtahseen.geohook.gsApp
import io.github.syedtahseen.geohook.utils.PrefKeys.ACCURACY
import io.github.syedtahseen.geohook.utils.PrefKeys.DARK_THEME
import io.github.syedtahseen.geohook.utils.PrefKeys.DEFAULT_ACCURACY
import io.github.syedtahseen.geohook.utils.PrefKeys.DEFAULT_LAT
import io.github.syedtahseen.geohook.utils.PrefKeys.DEFAULT_LNG
import io.github.syedtahseen.geohook.utils.PrefKeys.HOOKED_SYSTEM
import io.github.syedtahseen.geohook.utils.PrefKeys.JOYSTICK
import io.github.syedtahseen.geohook.utils.PrefKeys.BEARING
import io.github.syedtahseen.geohook.utils.PrefKeys.LATITUDE
import io.github.syedtahseen.geohook.utils.PrefKeys.LATITUDE_D
import io.github.syedtahseen.geohook.utils.PrefKeys.LONGITUDE_D
import io.github.syedtahseen.geohook.utils.PrefKeys.NO_BEARING
import io.github.syedtahseen.geohook.utils.PrefKeys.SPEED
import io.github.syedtahseen.geohook.utils.PrefKeys.LONGITUDE
import io.github.syedtahseen.geohook.utils.PrefKeys.MAP_TYPE
import io.github.syedtahseen.geohook.utils.PrefKeys.RANDOM_POSITION
import io.github.syedtahseen.geohook.utils.PrefKeys.ROUTE_END
import io.github.syedtahseen.geohook.utils.PrefKeys.ROUTE_LOOP
import io.github.syedtahseen.geohook.utils.PrefKeys.ROUTE_MODE
import io.github.syedtahseen.geohook.utils.PrefKeys.ROUTE_ROADS
import io.github.syedtahseen.geohook.utils.PrefKeys.ROUTE_SPEED
import io.github.syedtahseen.geohook.utils.PrefKeys.ROUTE_START
import io.github.syedtahseen.geohook.utils.PrefKeys.START
import io.github.syedtahseen.geohook.utils.PrefKeys.UPDATE_CHECK
import org.json.JSONObject

object PrefManager {

    private val syncedKeys = setOf(
        START, LATITUDE, LONGITUDE, LATITUDE_D, LONGITUDE_D, SPEED, BEARING,
        HOOKED_SYSTEM, RANDOM_POSITION, ACCURACY
    )

    private val syncListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in syncedKeys) RemotePrefs.sync()
    }

    private val pref: SharedPreferences by lazy {
        gsApp.getSharedPreferences("${BuildConfig.APPLICATION_ID}_prefs", Context.MODE_PRIVATE).also {
            it.registerOnSharedPreferenceChangeListener(syncListener)
        }
    }

    fun syncSnapshot(): Map<String, Any?> = mapOf(
        START to isStarted,
        LATITUDE_D to latitude.toString(),
        LONGITUDE_D to longitude.toString(),
        LATITUDE to latitude.toFloat(),
        LONGITUDE to longitude.toFloat(),
        SPEED to pref.getFloat(SPEED, 0f),
        BEARING to pref.getFloat(BEARING, NO_BEARING),
        HOOKED_SYSTEM to isSystemHooked,
        RANDOM_POSITION to isRandomPosition,
        ACCURACY to accuracy,
    )

    val isStarted: Boolean
        get() = pref.getBoolean(START, false)

    val latitude: Double
        get() = pref.getString(LATITUDE_D, null)?.toDoubleOrNull()
            ?: pref.getFloat(LATITUDE, DEFAULT_LAT).toDouble()

    val longitude: Double
        get() = pref.getString(LONGITUDE_D, null)?.toDoubleOrNull()
            ?: pref.getFloat(LONGITUDE, DEFAULT_LNG).toDouble()

    var isSystemHooked: Boolean
        get() = pref.getBoolean(HOOKED_SYSTEM, false)
        set(value) = pref.edit().putBoolean(HOOKED_SYSTEM, value).apply()

    var isRandomPosition: Boolean
        get() = pref.getBoolean(RANDOM_POSITION, false)
        set(value) = pref.edit().putBoolean(RANDOM_POSITION, value).apply()

    var accuracy: String?
        get() = pref.getString(ACCURACY, DEFAULT_ACCURACY)
        set(value) = pref.edit().putString(ACCURACY, value).apply()

    var mapType: Int
        get() = pref.getInt(MAP_TYPE, 1)
        set(value) = pref.edit().putInt(MAP_TYPE, value).apply()

    var darkTheme: Int
        get() = pref.getInt(DARK_THEME, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        set(value) = pref.edit().putInt(DARK_THEME, value).apply()

    var isUpdateCheckEnabled: Boolean
        get() = pref.getBoolean(UPDATE_CHECK, false)
        set(value) = pref.edit().putBoolean(UPDATE_CHECK, value).apply()

    var isJoystickEnabled: Boolean
        get() = pref.getBoolean(JOYSTICK, false)
        set(value) = pref.edit().putBoolean(JOYSTICK, value).apply()

    var routeStart: String
        get() = pref.getString(ROUTE_START, "") ?: ""
        set(value) = pref.edit().putString(ROUTE_START, value).apply()

    var routeEnd: String
        get() = pref.getString(ROUTE_END, "") ?: ""
        set(value) = pref.edit().putString(ROUTE_END, value).apply()

    var routeSpeed: String
        get() = pref.getString(ROUTE_SPEED, TravelMode.CAR.defaultSpeedKmh) ?: TravelMode.CAR.defaultSpeedKmh
        set(value) = pref.edit().putString(ROUTE_SPEED, value).apply()

    var routeMode: TravelMode
        get() = TravelMode.fromId(pref.getString(ROUTE_MODE, null))
        set(value) = pref.edit().putString(ROUTE_MODE, value.id).apply()

    var routeFollowRoads: Boolean
        get() = pref.getBoolean(ROUTE_ROADS, true)
        set(value) = pref.edit().putBoolean(ROUTE_ROADS, value).apply()

    var routeLoop: Boolean
        get() = pref.getBoolean(ROUTE_LOOP, false)
        set(value) = pref.edit().putBoolean(ROUTE_LOOP, value).apply()

    fun exportSettings(): Map<String, Any?> = mapOf(
        DARK_THEME to darkTheme,
        MAP_TYPE to mapType,
        ACCURACY to accuracy,
        HOOKED_SYSTEM to isSystemHooked,
        RANDOM_POSITION to isRandomPosition,
        UPDATE_CHECK to isUpdateCheckEnabled,
        ROUTE_START to routeStart,
        ROUTE_END to routeEnd,
        ROUTE_SPEED to routeSpeed,
        ROUTE_MODE to routeMode.id,
        ROUTE_ROADS to routeFollowRoads,
        ROUTE_LOOP to routeLoop,
    )

    fun importSettings(o: JSONObject) {
        if (o.has(DARK_THEME)) darkTheme = o.getInt(DARK_THEME)
        if (o.has(MAP_TYPE)) mapType = o.getInt(MAP_TYPE)
        if (o.has(ACCURACY)) accuracy = o.getString(ACCURACY)
        if (o.has(HOOKED_SYSTEM)) isSystemHooked = o.getBoolean(HOOKED_SYSTEM)
        if (o.has(RANDOM_POSITION)) isRandomPosition = o.getBoolean(RANDOM_POSITION)
        if (o.has(UPDATE_CHECK)) isUpdateCheckEnabled = o.getBoolean(UPDATE_CHECK)
        if (o.has(ROUTE_START)) routeStart = o.getString(ROUTE_START)
        if (o.has(ROUTE_END)) routeEnd = o.getString(ROUTE_END)
        if (o.has(ROUTE_SPEED)) routeSpeed = o.getString(ROUTE_SPEED)
        if (o.has(ROUTE_MODE)) routeMode = TravelMode.fromId(o.getString(ROUTE_MODE))
        if (o.has(ROUTE_ROADS)) routeFollowRoads = o.getBoolean(ROUTE_ROADS)
        if (o.has(ROUTE_LOOP)) routeLoop = o.getBoolean(ROUTE_LOOP)
    }

    /** Marks the fake position as standing still, without moving it. */
    fun clearMotion() {
        pref.edit().putFloat(SPEED, 0f).putFloat(BEARING, NO_BEARING).apply()
    }

    /**
     * Sets the fake position. [speedMps] and [bearingDeg] describe how it is moving; leave them at
     * their defaults for a position that is standing still (no heading is reported then).
     */
    fun update(
        start: Boolean,
        la: Double,
        ln: Double,
        speedMps: Float = 0f,
        bearingDeg: Float = NO_BEARING,
    ) {
        pref.edit()
            .putString(LATITUDE_D, la.toString())
            .putString(LONGITUDE_D, ln.toString())
            .putFloat(LATITUDE, la.toFloat())
            .putFloat(LONGITUDE, ln.toFloat())
            .putFloat(SPEED, speedMps)
            .putFloat(BEARING, bearingDeg)
            .putBoolean(START, start)
            .apply()
    }
}
