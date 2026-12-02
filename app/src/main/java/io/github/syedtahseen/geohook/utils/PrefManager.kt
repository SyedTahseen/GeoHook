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
import io.github.syedtahseen.geohook.utils.PrefKeys.LATITUDE
import io.github.syedtahseen.geohook.utils.PrefKeys.LONGITUDE
import io.github.syedtahseen.geohook.utils.PrefKeys.MAP_TYPE
import io.github.syedtahseen.geohook.utils.PrefKeys.RANDOM_POSITION
import io.github.syedtahseen.geohook.utils.PrefKeys.START
import io.github.syedtahseen.geohook.utils.PrefKeys.UPDATE_CHECK
import org.json.JSONObject

object PrefManager {

    // keys the Xposed hooks read (mirrored by RemotePrefs)
    private val syncedKeys = setOf(
        START, LATITUDE, LONGITUDE, HOOKED_SYSTEM, RANDOM_POSITION, ACCURACY
    )

    // must stay referenced, SharedPreferences only holds listeners weakly
    private val syncListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in syncedKeys) RemotePrefs.sync()
    }

    private val pref: SharedPreferences by lazy {
        gsApp.getSharedPreferences("${BuildConfig.APPLICATION_ID}_prefs", Context.MODE_PRIVATE).also {
            it.registerOnSharedPreferenceChangeListener(syncListener)
        }
    }

    /**
     * Current value of every key the hooks read, falling back to the app's own defaults, so the
     * hooks always see exactly what the Settings screen shows (not their own separate defaults).
     */
    fun syncSnapshot(): Map<String, Any?> = mapOf(
        START to isStarted,
        LATITUDE to pref.getFloat(LATITUDE, DEFAULT_LAT),
        LONGITUDE to pref.getFloat(LONGITUDE, DEFAULT_LNG),
        HOOKED_SYSTEM to isSystemHooked,
        RANDOM_POSITION to isRandomPosition,
        ACCURACY to accuracy,
    )

    val isStarted: Boolean
        get() = pref.getBoolean(START, false)

    val getLat: Double
        get() = pref.getFloat(LATITUDE, DEFAULT_LAT).toDouble()

    val getLng: Double
        get() = pref.getFloat(LONGITUDE, DEFAULT_LNG).toDouble()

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

    /** The "Check for updates" switch. (The stored key keeps its old name so settings and backups carry over.) */
    var isUpdateCheckEnabled: Boolean
        get() = pref.getBoolean(UPDATE_CHECK, false)
        set(value) = pref.edit().putBoolean(UPDATE_CHECK, value).apply()

    var isJoystickEnabled: Boolean
        get() = pref.getBoolean(JOYSTICK, false)
        set(value) = pref.edit().putBoolean(JOYSTICK, value).apply()

    /** Settings that are included in a backup (not the currently mocked location). */
    fun exportSettings(): Map<String, Any?> = mapOf(
        DARK_THEME to darkTheme,
        MAP_TYPE to mapType,
        ACCURACY to accuracy,
        HOOKED_SYSTEM to isSystemHooked,
        RANDOM_POSITION to isRandomPosition,
        UPDATE_CHECK to isUpdateCheckEnabled,
    )

    fun importSettings(o: JSONObject) {
        if (o.has(DARK_THEME)) darkTheme = o.getInt(DARK_THEME)
        if (o.has(MAP_TYPE)) mapType = o.getInt(MAP_TYPE)
        if (o.has(ACCURACY)) accuracy = o.getString(ACCURACY)
        if (o.has(HOOKED_SYSTEM)) isSystemHooked = o.getBoolean(HOOKED_SYSTEM)
        if (o.has(RANDOM_POSITION)) isRandomPosition = o.getBoolean(RANDOM_POSITION)
        if (o.has(UPDATE_CHECK)) isUpdateCheckEnabled = o.getBoolean(UPDATE_CHECK)
    }

    /** Stores the mocked location and whether spoofing is on. [apply][SharedPreferences.Editor.apply] persists asynchronously. */
    fun update(start: Boolean, la: Double, ln: Double) {
        pref.edit()
            .putFloat(LATITUDE, la.toFloat())
            .putFloat(LONGITUDE, ln.toFloat())
            .putBoolean(START, start)
            .apply()
    }
}
