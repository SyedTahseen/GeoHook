package io.github.syedtahseen.geohook.utils

object PrefKeys {

    const val START = "start"
    const val LATITUDE = "latitude"
    const val LONGITUDE = "longitude"

    // Full-precision copies. A Float holds about 1 m near 40 degrees, which swallows small joystick
    // and route steps, so the exact values are kept as strings. The Float keys above are still
    // written for older builds and are only read when these are missing.
    const val LATITUDE_D = "latitude_d"
    const val LONGITUDE_D = "longitude_d"

    // Motion of the fake position, so apps see a speed and heading that match how it moves.
    const val SPEED = "speed_mps"
    const val BEARING = "bearing_deg"
    const val NO_BEARING = -1f
    const val HOOKED_SYSTEM = "system_hooked"
    const val RANDOM_POSITION = "random_position"
    const val ACCURACY = "accuracy_level"

    const val MAP_TYPE = "map_type"
    const val DARK_THEME = "dark_theme"

    const val UPDATE_CHECK = "update_disabled"
    const val JOYSTICK = "joystick_enabled"

    const val ROUTE_START = "route_start"
    const val ROUTE_END = "route_end"
    const val ROUTE_SPEED = "route_speed"
    const val ROUTE_MODE = "route_mode"
    const val ROUTE_ROADS = "route_roads"
    const val ROUTE_LOOP = "route_loop"

    const val BACKUP_EXPORT = "backup_export"
    const val BACKUP_RESTORE = "backup_restore"
    const val ABOUT = "about"

    const val REMOTE_GROUP = "settings"

    const val DEFAULT_LAT = 40.7128f
    const val DEFAULT_LNG = -74.0060f
    const val DEFAULT_ACCURACY = "10"
}
