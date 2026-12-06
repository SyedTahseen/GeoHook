package io.github.syedtahseen.geohook.utils.ext

import android.content.SharedPreferences
import io.github.syedtahseen.geohook.utils.PrefKeys

fun SharedPreferences.readLatitude(): Double =
    getString(PrefKeys.LATITUDE_D, null)?.toDoubleOrNull()
        ?: getFloat(PrefKeys.LATITUDE, PrefKeys.DEFAULT_LAT).toDouble()

fun SharedPreferences.readLongitude(): Double =
    getString(PrefKeys.LONGITUDE_D, null)?.toDoubleOrNull()
        ?: getFloat(PrefKeys.LONGITUDE, PrefKeys.DEFAULT_LNG).toDouble()
