package io.github.syedtahseen.geohook.xposed

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.SystemClock
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.syedtahseen.geohook.BuildConfig
import io.github.syedtahseen.geohook.utils.PrefKeys
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Executable
import java.util.Random
import java.util.function.Function
import kotlin.math.cos

class LocationHook(
    private val module: XposedModule,
    private val settings: Xshare
) {
    /**
     * Everything one spoofed fix needs, built in one go and published as a unit so a caller never
     * sees a latitude from one update and a longitude from the next. [bearing] is negative when the
     * position is standing still and has no heading.
     */
    private class Snapshot(
        val lat: Double,
        val lng: Double,
        val accuracy: Float,
        val speed: Float,
        val bearing: Float,
    )

    @Volatile
    private var snap = Snapshot(45.0, 0.0, 0f, 0f, PrefKeys.NO_BEARING)

    @Volatile
    private var mLastUpdated: Long = 0
    private val rand: Random = Random()
    private val ignorePkg = listOf("com.android.location.fused", BuildConfig.APPLICATION_ID)

    // Random drift is a slow random walk (metres north/east of the chosen spot), not a fresh
    // random offset per call, so the position wanders like a real receiver instead of teleporting.
    private val driftLock = Any()
    private var driftNorth = 0.0
    private var driftEast = 0.0
    private var lastDriftStep = 0L

    private companion object {
        const val TAG = "GeoHook"
        const val EARTH = 6378137.0
        const val DRIFT_STEP_MS = 1000L
        const val DRIFT_DECAY = 0.92
        const val DRIFT_SIGMA_M = 0.9
        const val DRIFT_MAX_M = 8.0
        const val DEFAULT_ACCURACY_M = 10f
        const val SPEED_ACCURACY_MPS = 0.5f
        const val BEARING_ACCURACY_DEG = 5f
        const val VERTICAL_ACCURACY_M = 5f
    }

    private fun log(msg: String) = module.log(Log.INFO, TAG, msg)

    private fun stepDrift(nowMs: Long) = synchronized(driftLock) {
        if (nowMs - lastDriftStep < DRIFT_STEP_MS) return@synchronized
        lastDriftStep = nowMs
        driftNorth = (driftNorth * DRIFT_DECAY + rand.nextGaussian() * DRIFT_SIGMA_M)
            .coerceIn(-DRIFT_MAX_M, DRIFT_MAX_M)
        driftEast = (driftEast * DRIFT_DECAY + rand.nextGaussian() * DRIFT_SIGMA_M)
            .coerceIn(-DRIFT_MAX_M, DRIFT_MAX_M)
    }

    private fun updateLocation() {
        try {
            val nowMs = System.currentTimeMillis()
            mLastUpdated = nowMs
            val baseLat = settings.latitude
            val baseLng = settings.longitude
            var lat = baseLat
            var lng = baseLng
            if (settings.isRandomPosition) {
                stepDrift(nowMs)
                val (north, east) = synchronized(driftLock) { driftNorth to driftEast }
                lat += Math.toDegrees(north / EARTH)
                lng += Math.toDegrees(east / (EARTH * cos(Math.toRadians(baseLat))))
            }
            val speed = settings.speedMps.coerceAtLeast(0f)
            val bearing = settings.bearingDeg
            snap = Snapshot(
                lat = lat,
                lng = lng,
                accuracy = settings.accuracy?.toFloatOrNull() ?: DEFAULT_ACCURACY_M,
                speed = speed,
                bearing = if (bearing >= 0f) bearing % 360f else PrefKeys.NO_BEARING,
            )
        } catch (e: Exception) {
            module.log(Log.ERROR, TAG, "Failed to read settings", e)
        }
    }

    private fun refresh(intervalMs: Long) {
        if (System.currentTimeMillis() - mLastUpdated > intervalMs) updateLocation()
    }

    private fun unsetMockFlag(location: Location) {
        try {
            HiddenApiBypass.invoke(location.javaClass, location, "setIsFromMockProvider", false)
        } catch (e: Exception) {
            module.log(Log.WARN, TAG, "Unable to clear the mock flag", e)
        }
    }

    /** Writes the snapshot's position and motion onto a fresh [Location]. */
    private fun fill(location: Location, s: Snapshot) {
        location.latitude = s.lat
        location.longitude = s.lng
        location.accuracy = s.accuracy
        location.altitude = 0.0
        location.verticalAccuracyMeters = VERTICAL_ACCURACY_M
        location.speed = s.speed
        location.speedAccuracyMetersPerSecond = SPEED_ACCURACY_MPS
        if (s.bearing >= 0f) {
            location.bearing = s.bearing
            location.bearingAccuracyDegrees = BEARING_ACCURACY_DEG
        }
    }

    private fun spoofedFrom(origin: Location?): Location {
        val s = snap
        val location = Location(origin?.provider ?: LocationManager.GPS_PROVIDER)
        // Keep the real fix's clock when it has one; a fix with no elapsed-realtime stamp looks
        // arbitrarily old to apps that check how fresh a location is.
        location.time = origin?.time?.takeIf { it > 0 } ?: (System.currentTimeMillis() - 300)
        location.elapsedRealtimeNanos =
            origin?.elapsedRealtimeNanos?.takeIf { it > 0 } ?: SystemClock.elapsedRealtimeNanos()
        fill(location, s)
        log("GS: lat: ${location.latitude}, lon: ${location.longitude}")
        unsetMockFlag(location)
        return location
    }

    private fun spoofedLastKnown(provider: String): Location {
        val s = snap
        val location = Location(provider)
        location.time = System.currentTimeMillis() - 300
        location.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - 300_000_000L
        fill(location, s)
        return location
    }

    private fun rewriteInPlace(location: Location) {
        refresh(80)
        val s = snap
        location.latitude = s.lat
        location.longitude = s.lng
        if (location.hasAccuracy()) location.accuracy = s.accuracy
        if (location.hasAltitude()) location.altitude = 0.0
        location.speed = s.speed
        if (location.hasSpeedAccuracy()) location.speedAccuracyMetersPerSecond = SPEED_ACCURACY_MPS
        if (s.bearing >= 0f) {
            location.bearing = s.bearing
        } else if (location.hasBearing()) {
            // No heading to report: drop the real one instead of leaking it.
            location.removeBearing()
        }
    }

    private inline fun intercept(target: Executable, crossinline body: (XposedInterface.Chain) -> Any?) {
        try {
            module.hook(target).intercept(XposedInterface.Hooker { chain -> body(chain) })
        } catch (e: Throwable) {
            module.log(Log.ERROR, TAG, "Failed to hook $target", e)
        }
    }

    private fun systemActive() = settings.isStarted && settings.isHookedSystem

    @SuppressLint("NewApi")
    fun hookSystemServer(classLoader: ClassLoader) {
        log("Hooking system server")
        try {
            if (Build.VERSION.SDK_INT < 31) hookSystemServerLegacy(classLoader)
            else hookSystemServerModern(classLoader)
        } catch (e: Throwable) {
            module.log(Log.ERROR, TAG, "Failed to hook system server", e)
        }
    }

    private fun hookSystemServerLegacy(classLoader: ClassLoader) {
        val service = listOf(
            "com.android.server.location.LocationManagerService",
            "com.android.server.LocationManagerService",
        ).firstNotNullOfOrNull { runCatching { classLoader.loadClass(it) }.getOrNull() }
            ?: throw ClassNotFoundException("LocationManagerService")

        for (method in service.declaredMethods) {
            if (method.name == "getLastLocation" && method.returnType == Location::class.java &&
                method.parameterTypes.firstOrNull() == LocationRequest::class.java
            ) {
                intercept(method) { chain ->
                    if (!systemActive()) chain.proceed()
                    else {
                        refresh(200)
                        spoofedLastKnown(LocationManager.GPS_PROVIDER)
                    }
                }
            }
        }

        for (method in service.declaredMethods) {
            if (method.returnType == Boolean::class.java &&
                (method.name == "addGnssBatchingCallback" ||
                    method.name == "addGnssMeasurementsListener" ||
                    method.name == "addGnssNavigationMessageListener")
            ) {
                intercept(method) { chain -> if (systemActive()) false else chain.proceed() }
            }
        }

        val receiver = classLoader.loadClass(service.name + "\$Receiver")
        intercept(receiver.getDeclaredMethod("callLocationChangedLocked", Location::class.java)) { chain ->
            if (!systemActive()) chain.proceed()
            else {
                refresh(200)
                chain.proceed(arrayOf<Any?>(spoofedFrom(chain.getArg(0) as Location?)))
            }
        }
    }

    private fun hookSystemServerModern(classLoader: ClassLoader) {
        val service = classLoader.loadClass("com.android.server.location.LocationManagerService")

        for (method in service.declaredMethods) {
            if (method.name == "getLastLocation" && method.returnType == Location::class.java) {
                intercept(method) { chain ->
                    if (!systemActive()) chain.proceed()
                    else {
                        refresh(200)
                        spoofedLastKnown(LocationManager.GPS_PROVIDER)
                    }
                }
            } else if (method.returnType == Void::class.java || method.returnType == Void.TYPE) {
                if (method.name == "startGnssBatch" ||
                    method.name == "addGnssAntennaInfoListener" ||
                    method.name == "addGnssMeasurementsListener" ||
                    method.name == "addGnssNavigationMessageListener"
                ) {
                    intercept(method) { chain -> if (systemActive()) null else chain.proceed() }
                }
            }
        }

        try {
            intercept(service.getDeclaredMethod("injectLocation", Location::class.java)) { chain ->
                if (!systemActive()) chain.proceed()
                else {
                    refresh(200)
                    chain.proceed(arrayOf<Any?>(spoofedFrom(chain.getArg(0) as Location?)))
                }
            }
        } catch (e: Throwable) {
            module.log(Log.ERROR, TAG, "Failed to hook injectLocation", e)
        }

        hookProviderDelivery(classLoader)
    }

    private fun hookProviderDelivery(classLoader: ClassLoader) {
        try {
            val manager = classLoader.loadClass("com.android.server.location.provider.LocationProviderManager")
            var hooked = 0
            for (method in manager.declaredMethods) {
                if (method.name != "onReportLocation" || method.parameterTypes.size != 1) continue
                if (method.parameterTypes[0].name != "android.location.LocationResult") continue
                intercept(method) { chain ->
                    if (!systemActive()) chain.proceed()
                    else {
                        refresh(200)
                        chain.proceed(arrayOf<Any?>(spoofResult(chain.getArg(0))))
                    }
                }
                hooked++
            }
            if (hooked == 0) module.log(Log.ERROR, TAG, "onReportLocation not found; live system hook inactive")
        } catch (e: Throwable) {
            module.log(Log.ERROR, TAG, "Failed to hook provider delivery", e)
        }
    }

    private fun spoofResult(result: Any?): Any? {
        if (result == null) return null
        return try {
            val mapper = Function<Location, Location> { spoofedFrom(it) }
            result.javaClass.getMethod("map", Function::class.java).invoke(result, mapper)
        } catch (e: Throwable) {
            module.log(Log.ERROR, TAG, "Failed to rewrite LocationResult", e)
            result
        }
    }

    fun hookApp(packageName: String) {
        if (ignorePkg.contains(packageName)) return
        val interval = 80L

        for (method in Location::class.java.declaredMethods) {
            when (method.name) {
                "getLatitude" -> intercept(method) { chain ->
                    refresh(interval)
                    if (settings.isStarted) snap.lat else chain.proceed()
                }
                "getLongitude" -> intercept(method) { chain ->
                    refresh(interval)
                    if (settings.isStarted) snap.lng else chain.proceed()
                }
                "getAccuracy" -> intercept(method) { chain ->
                    refresh(interval)
                    if (settings.isStarted) snap.accuracy else chain.proceed()
                }
                "getAltitude" -> intercept(method) { chain ->
                    if (settings.isStarted) 0.0 else chain.proceed()
                }
                "getSpeed" -> intercept(method) { chain ->
                    refresh(interval)
                    if (settings.isStarted) snap.speed else chain.proceed()
                }
                "getSpeedAccuracyMetersPerSecond" -> intercept(method) { chain ->
                    if (settings.isStarted) SPEED_ACCURACY_MPS else chain.proceed()
                }
                "getBearing" -> intercept(method) { chain ->
                    refresh(interval)
                    if (settings.isStarted) snap.bearing.coerceAtLeast(0f) else chain.proceed()
                }
            }
        }

        try {
            intercept(Location::class.java.getDeclaredMethod("set", Location::class.java)) { chain ->
                refresh(interval)
                if (settings.isStarted) chain.proceed(arrayOf<Any?>(spoofedFrom(chain.getArg(0) as Location?)))
                else chain.proceed()
            }
            intercept(
                LocationManager::class.java.getDeclaredMethod("getLastKnownLocation", String::class.java)
            ) { chain ->
                refresh(interval)
                if (settings.isStarted) {
                    val location = spoofedLastKnown(chain.getArg(0) as String)
                    log("GS: lat: ${location.latitude}, lon: ${location.longitude}")
                    unsetMockFlag(location)
                    location
                } else chain.proceed()
            }
        } catch (e: Throwable) {
            module.log(Log.ERROR, TAG, "Failed to hook app $packageName", e)
        }

        hookParcelDelivery(packageName)
        hookRawGnss(packageName)
    }

    private fun hookParcelDelivery(packageName: String) {
        try {
            val creator = Location::class.java.getField("CREATOR").get(null) ?: return
            for (method in creator.javaClass.declaredMethods) {
                if (method.name != "createFromParcel" || method.returnType != Location::class.java) continue
                intercept(method) { chain ->
                    val location = chain.proceed()
                    if (settings.isStarted && location is Location) rewriteInPlace(location)
                    location
                }
            }
        } catch (e: Throwable) {
            module.log(Log.ERROR, TAG, "Failed to hook Location parcel creation for $packageName", e)
        }
    }

    private fun hookRawGnss(packageName: String) {
        val names = setOf(
            "addNmeaListener",
            "registerGnssMeasurementsCallback",
            "registerGnssNavigationMessageCallback",
            "registerGnssAntennaInfoListener",
        )
        try {
            for (method in LocationManager::class.java.declaredMethods) {
                if (method.name !in names) continue
                val returnsBoolean = method.returnType == Boolean::class.javaPrimitiveType
                intercept(method) { chain ->
                    if (!settings.isStarted) chain.proceed()
                    else if (returnsBoolean) false
                    else null
                }
            }
        } catch (e: Throwable) {
            module.log(Log.ERROR, TAG, "Failed to hook raw GNSS for $packageName", e)
        }
    }
}
