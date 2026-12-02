package io.github.syedtahseen.geohook.xposed

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.util.Log
import io.github.syedtahseen.geohook.BuildConfig
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Executable
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos

/**
 * Location hooks, written against the modern libxposed API.
 * Behaviour is unchanged from the legacy version, except that "is the spoof active?" is now
 * checked each time a hooked method runs instead of once when the hook is installed.
 */
class LocationHook(
    private val module: XposedModule,
    private val settings: Xshare
) {

    private var newlat: Double = 45.0000
    private var newlng: Double = 0.0000
    private var accuracy: Float = 0.0f
    private val rand: Random = Random()
    private var mLastUpdated: Long = 0
    private val ignorePkg = listOf("com.android.location.fused", BuildConfig.APPLICATION_ID)

    private companion object {
        const val TAG = "GeoHook"
        const val EARTH = 6378137.0
    }

    private fun log(msg: String) = module.log(Log.INFO, TAG, msg)

    private fun updateLocation() {
        try {
            mLastUpdated = System.currentTimeMillis()
            val x = (rand.nextInt(50) - 15).toDouble()
            val y = (rand.nextInt(50) - 15).toDouble()
            val dlat = x / EARTH
            val dlng = y / (EARTH * cos(PI * settings.getLat / 180.0))
            newlat =
                if (settings.isRandomPosition) settings.getLat + (dlat * 180.0 / PI) else settings.getLat
            newlng =
                if (settings.isRandomPosition) settings.getLng + (dlng * 180.0 / PI) else settings.getLng
            accuracy = settings.accuracy!!.toFloat()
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
            log("LocationHook: unable to set mock $e")
        }
    }

    /** A fresh location at the spoofed position, based on [origin] when there is one. */
    private fun spoofedFrom(origin: Location?): Location {
        val location: Location
        if (origin == null) {
            location = Location(LocationManager.GPS_PROVIDER)
            location.time = System.currentTimeMillis() - 300
        } else {
            location = Location(origin.provider)
            location.time = origin.time
            location.accuracy = accuracy
            location.bearing = origin.bearing
            location.bearingAccuracyDegrees = origin.bearingAccuracyDegrees
            location.elapsedRealtimeNanos = origin.elapsedRealtimeNanos
            location.verticalAccuracyMeters = origin.verticalAccuracyMeters
        }
        location.latitude = newlat
        location.longitude = newlng
        location.altitude = 0.0
        location.speed = 0F
        location.speedAccuracyMetersPerSecond = 0F
        log("GS: lat: ${location.latitude}, lon: ${location.longitude}")
        unsetMockFlag(location)
        return location
    }

    /** The location returned by "last known location" style calls. */
    private fun spoofedLastKnown(provider: String, withAccuracy: Boolean): Location {
        val location = Location(provider)
        location.time = System.currentTimeMillis() - 300
        location.latitude = newlat
        location.longitude = newlng
        location.altitude = 0.0
        location.speed = 0F
        if (withAccuracy) location.accuracy = accuracy
        location.speedAccuracyMetersPerSecond = 0F
        return location
    }

    private inline fun intercept(target: Executable, crossinline body: (XposedInterface.Chain) -> Any?) {
        try {
            module.hook(target).intercept(XposedInterface.Hooker { chain -> body(chain) })
        } catch (e: Throwable) {
            module.log(Log.ERROR, TAG, "Failed to hook $target", e)
        }
    }

    private fun systemActive() = settings.isStarted && settings.isHookedSystem

    // ---------------------------------------------------------------- system_server

    @SuppressLint("NewApi")
    fun hookSystemServer(classLoader: ClassLoader) {
        log("Hooking system server")
        try {
            if (Build.VERSION.SDK_INT < 34) hookSystemServerLegacy(classLoader)
            else hookSystemServerModern(classLoader)
        } catch (e: Throwable) {
            module.log(Log.ERROR, TAG, "Failed to hook system server", e)
        }
    }

    private fun hookSystemServerLegacy(classLoader: ClassLoader) {
        val service = classLoader.loadClass("com.android.server.LocationManagerService")

        intercept(
            service.getDeclaredMethod("getLastLocation", LocationRequest::class.java, String::class.java)
        ) { chain ->
            if (!systemActive()) chain.proceed()
            else {
                refresh(200)
                spoofedLastKnown(LocationManager.GPS_PROVIDER, true)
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

        val receiver = classLoader.loadClass("com.android.server.LocationManagerService\$Receiver")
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
                // params: String, LastLocationRequest, String, String
                intercept(method) { chain ->
                    if (!systemActive()) chain.proceed()
                    else {
                        refresh(200)
                        spoofedLastKnown(LocationManager.GPS_PROVIDER, true)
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

        intercept(service.getDeclaredMethod("injectLocation", Location::class.java)) { chain ->
            if (!systemActive()) chain.proceed()
            else {
                refresh(200)
                chain.proceed(arrayOf<Any?>(spoofedFrom(chain.getArg(0) as Location?)))
            }
        }
    }

    // ---------------------------------------------------------------- app processes

    fun hookApp(packageName: String) {
        if (ignorePkg.contains(packageName)) return
        val interval = 80L

        for (method in Location::class.java.declaredMethods) {
            when (method.name) {
                "getLatitude" -> intercept(method) { chain ->
                    refresh(interval)
                    if (settings.isStarted) newlat else chain.proceed()
                }
                "getLongitude" -> intercept(method) { chain ->
                    refresh(interval)
                    if (settings.isStarted) newlng else chain.proceed()
                }
                "getAccuracy" -> intercept(method) { chain ->
                    refresh(interval)
                    if (settings.isStarted) accuracy else chain.proceed()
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
                    val location = spoofedLastKnown(chain.getArg(0) as String, false)
                    log("GS: lat: ${location.latitude}, lon: ${location.longitude}")
                    unsetMockFlag(location)
                    location
                } else chain.proceed()
            }
        } catch (e: Throwable) {
            module.log(Log.ERROR, TAG, "Failed to hook app $packageName", e)
        }
    }
}
