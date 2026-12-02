package io.github.syedtahseen.geohook.utils

/**
 * Preference keys and defaults shared by the app (PrefManager, settings screen) and by the
 * Xposed hooks (Xshare). One definition means the two processes can't drift apart.
 * Values are compile-time constants, so using them from the hooked process costs nothing.
 */
object PrefKeys {
    // read by the hooks (mirrored to the framework by RemotePrefs)
    const val START = "start"
    const val LATITUDE = "latitude"
    const val LONGITUDE = "longitude"
    const val HOOKED_SYSTEM = "system_hooked"
    const val RANDOM_POSITION = "random_position"
    const val ACCURACY = "accuracy_level"

    // app only
    const val MAP_TYPE = "map_type"
    const val DARK_THEME = "dark_theme"
    /** Despite the name, `true` means "check for updates" (the switch in Settings). */
    const val UPDATE_CHECK = "update_disabled"
    const val JOYSTICK = "joystick_enabled"

    /** Name of the remote-preferences group the app writes and the hooks read. */
    const val REMOTE_GROUP = "settings"

    const val DEFAULT_LAT = 40.7128f
    const val DEFAULT_LNG = -74.0060f
    const val DEFAULT_ACCURACY = "10"
}
