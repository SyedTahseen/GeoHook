package io.github.syedtahseen.geohook.utils

import io.github.syedtahseen.geohook.room.Favorite
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Reads/writes the backup file: all settings plus every saved location, as JSON. */
object BackupManager {
    private const val APP = "geohook"
    private const val LEGACY_APP = "gps_setter" // backups made before the rename still restore
    private const val VERSION = 1

    /** e.g. geohook-2026-01-05.json */
    fun fileName(now: Date = Date()): String =
        "geohook-" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now) + ".json"

    fun build(favorites: List<Favorite>): String {
        val settings = JSONObject()
        PrefManager.exportSettings().forEach { (k, v) -> settings.put(k, v) }
        val places = JSONArray()
        favorites.forEach {
            places.put(JSONObject().put("name", it.address ?: "").put("lat", it.lat).put("lng", it.lng))
        }
        return JSONObject()
            .put("app", APP)
            .put("version", VERSION)
            .put("exported_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
            .put("settings", settings)
            .put("locations", places)
            .toString(2)
    }

    class Parsed(val settings: JSONObject, val favorites: List<Favorite>)

    /** @throws IllegalArgumentException if the text is not a valid backup of this app */
    fun parse(text: String): Parsed {
        val root = try { JSONObject(text) } catch (e: Exception) {
            throw IllegalArgumentException("Not a valid backup file")
        }
        require(root.optString("app") == APP || root.optString("app") == LEGACY_APP) { "Not a GeoHook backup" }
        require(root.optInt("version", 0) in 1..VERSION) { "Unsupported backup version" }
        val arr = root.optJSONArray("locations") ?: JSONArray()
        val list = ArrayList<Favorite>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val lat = o.optDouble("lat", Double.NaN)
            val lng = o.optDouble("lng", Double.NaN)
            if (lat.isNaN() || lng.isNaN() || lat !in -90.0..90.0 || lng !in -180.0..180.0) continue
            list.add(Favorite(id = null, address = o.optString("name"), lat = lat, lng = lng))
        }
        return Parsed(root.optJSONObject("settings") ?: JSONObject(), list)
    }
}
