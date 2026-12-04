package io.github.syedtahseen.geohook.xposed

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.syedtahseen.geohook.BuildConfig
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Executable
import java.util.Random
import java.util.function.Function
import kotlin.math.PI
import kotlin.math.cos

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
            val dlng = y / (EARTH * cos(PI * settings.latitude / 180.0))
            newlat =
                if (settings.isRandomPosition) settings.latitude + (dlat * 180.0 / PI) else settings.latitude
            newlng =
                if (settings.isRandomPosition) settings.longitude + (dlng * 180.0 / PI) else settings.longitude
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
            module.log(Log.WARN, TAG, "Unable to clear the mock flag", e)
        }
    }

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

    private fun rewriteInPlace(location: Location) {
        refresh(80)
        location.latitude = newlat
        location.longitude = newlng
        if (location.hasAccuracy()) location.accuracy = accuracy
        if (location.hasAltitude()) location.altitude = 0.0
        if (location.hasSpeed()) location.speed = 0f
        if (location.hasSpeedAccuracy()) location.speedAccuracyMetersPerSecond = 0f
        if (location.hasBearing()) location.bearing = 0f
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
                        spoofedLastKnown(LocationManager.GPS_PROVIDER, true)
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
                "getAltitude" -> intercept(method) { chain ->
                    if (settings.isStarted) 0.0 else chain.proceed()
                }
                "getSpeed" -> intercept(method) { chain ->
                    if (settings.isStarted) 0f else chain.proceed()
                }
                "getSpeedAccuracyMetersPerSecond" -> intercept(method) { chain ->
                    if (settings.isStarted) 0f else chain.proceed()
                }
                "getBearing" -> intercept(method) { chain ->
                    if (settings.isStarted) 0f else chain.proceed()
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
