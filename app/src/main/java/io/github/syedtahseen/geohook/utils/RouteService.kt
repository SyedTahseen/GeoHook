package io.github.syedtahseen.geohook.utils

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import io.github.syedtahseen.geohook.R
import io.github.syedtahseen.geohook.utils.ext.showToast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Random
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class RouteStatus { IDLE, LOADING, MOVING, FINISHED }

data class RouteState(
    val status: RouteStatus = RouteStatus.IDLE,
    val totalMeters: Double = 0.0,
    val travelledMeters: Double = 0.0,
    val speedKmh: Double = 0.0,
    val targetKmh: Double = 0.0,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val forward: Boolean = true,
    val straightLine: Boolean = false
)

class RouteService : Service() {
    private data class Point(val lat: Double, val lon: Double)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val rand = Random()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val start = Point(intent.getDoubleExtra(EXTRA_START_LAT, 0.0), intent.getDoubleExtra(EXTRA_START_LON, 0.0))
        val end = Point(intent.getDoubleExtra(EXTRA_END_LAT, 0.0), intent.getDoubleExtra(EXTRA_END_LON, 0.0))
        val speedMps = max(intent.getDoubleExtra(EXTRA_SPEED_KMH, 0.0), 1.0) / 3.6
        val followRoads = intent.getBooleanExtra(EXTRA_FOLLOW_ROADS, true)
        val loop = intent.getBooleanExtra(EXTRA_LOOP, false)
        val mode = TravelMode.fromId(intent.getStringExtra(EXTRA_MODE))

        showForeground()
        running = true
        _state.value = RouteState(RouteStatus.LOADING, targetKmh = speedMps * 3.6)
        job?.cancel()
        job = scope.launch { travel(start, end, speedMps, followRoads, loop, mode) }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        PrefManager.clearMotion()
        _path.value = emptyList()
        if (_state.value.status != RouteStatus.FINISHED) _state.value = RouteState()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun travel(
        start: Point,
        end: Point,
        speedMps: Double,
        followRoads: Boolean,
        loop: Boolean,
        mode: TravelMode
    ) {
        val targetKmh = speedMps * 3.6
        val roadPath = if (followRoads) withContext(Dispatchers.IO) { fetchRoute(start, end, mode) } else null
        if (followRoads && roadPath == null) toast(R.string.route_fallback)
        val straight = roadPath == null
        val path = roadPath ?: listOf(start, end)
        _path.value = path.map { it.lat to it.lon }

        val cumulative = DoubleArray(path.size)
        for (i in 1 until path.size) cumulative[i] = cumulative[i - 1] + distance(path[i - 1], path[i])
        val total = cumulative.last()

        if (total < 1.0) {
            push(end, 0f, PrefKeys.NO_BEARING)
            _state.value = RouteState(RouteStatus.FINISHED, targetKmh = targetKmh, lat = end.lat, lon = end.lon)
            stopSelf()
            return
        }

        val profile = buildProfile(path, cumulative, speedMps)
        var travelled = 0.0
        var direction = 1
        var bearing = bearingAt(path, cumulative, 0.0, 1, 0.0)
        var noise = 0.0
        var last = System.nanoTime()
        push(path.first(), 0f, bearing.toFloat())

        while (scope.isActive) {
            delay(TICK_MS)
            val now = System.nanoTime()
            val dt = (now - last) / 1e9
            last = now
            // Speed follows the precomputed profile (pulling away, slowing for bends, braking at
            // the end) with a small smoothed wobble, so it changes the way a real trip does.
            noise = (noise * 0.9 + rand.nextGaussian() * 0.005).coerceIn(-0.04, 0.04)
            val speed = profile.at(travelled) * (1.0 + noise)
            travelled += direction * speed * dt

            var finished = false
            if (travelled >= total) {
                travelled = total
                if (loop) direction = -1 else finished = true
            } else if (travelled <= 0.0) {
                travelled = 0.0
                direction = 1
            }
            val position = pointAt(path, cumulative, travelled)
            bearing = bearingAt(path, cumulative, travelled, direction, bearing)
            val reported = if (finished) 0.0 else speed
            push(position, reported.toFloat(), bearing.toFloat())
            _state.value = RouteState(
                if (finished) RouteStatus.FINISHED else RouteStatus.MOVING,
                total, travelled, reported * 3.6, targetKmh,
                position.lat, position.lon, direction > 0, straight
            )
            if (finished) break
        }
        stopSelf()
    }

    private fun push(p: Point, speedMps: Float, bearingDeg: Float) {
        if (!running) return
        PrefManager.update(start = true, la = p.lat, ln = p.lon, speedMps = speedMps, bearingDeg = bearingDeg)
    }

    /** Speed along the path in m/s, sampled every [GRID_M] metres. */
    private class Profile(val speeds: DoubleArray) {
        fun at(d: Double): Double {
            val x = (d / GRID_M).coerceIn(0.0, (speeds.size - 1).toDouble())
            val i = x.toInt()
            if (i >= speeds.size - 1) return speeds.last()
            return speeds[i] + (speeds[i + 1] - speeds[i]) * (x - i)
        }
    }

    private fun buildProfile(path: List<Point>, cumulative: DoubleArray, cruise: Double): Profile {
        val total = cumulative.last()
        val n = ceil(total / GRID_M).toInt() + 1
        val v = DoubleArray(n) { cruise }
        // Bends cap the speed: the heading change over a short window either side of each point.
        for (i in 0 until n) {
            val d = i * GRID_M
            if (d - TURN_WINDOW_M < 0.0 || d + TURN_WINDOW_M > total) continue
            val here = pointAt(path, cumulative, d)
            val before = pointAt(path, cumulative, d - TURN_WINDOW_M)
            val after = pointAt(path, cumulative, d + TURN_WINDOW_M)
            if (distance(before, here) < 1.0 || distance(here, after) < 1.0) continue
            var turn = abs(bearing(here, after) - bearing(before, here))
            if (turn > 180.0) turn = 360.0 - turn
            v[i] = min(v[i], turnSpeed(turn))
        }
        val crawl = min(CRAWL_MPS, cruise)
        v[0] = crawl
        v[n - 1] = crawl
        for (i in n - 2 downTo 0) v[i] = min(v[i], sqrt(v[i + 1] * v[i + 1] + 2 * BRAKE_MPS2 * GRID_M))
        for (i in 1 until n) v[i] = min(v[i], sqrt(v[i - 1] * v[i - 1] + 2 * ACCEL_MPS2 * GRID_M))
        return Profile(v)
    }

    private fun turnSpeed(deg: Double): Double = when {
        deg < 18.0 -> Double.MAX_VALUE
        deg < 40.0 -> 13.0
        deg < 70.0 -> 8.0
        deg < 120.0 -> 5.0
        else -> 3.0
    }

    /** Heading of travel at distance [d], clockwise from north; [previous] if the path is too short to tell. */
    private fun bearingAt(path: List<Point>, cumulative: DoubleArray, d: Double, direction: Int, previous: Double): Double {
        val total = cumulative.last()
        val from = pointAt(path, cumulative, (d - direction * LOOK_M).coerceIn(0.0, total))
        val to = pointAt(path, cumulative, (d + direction * LOOK_M).coerceIn(0.0, total))
        return if (distance(from, to) < 0.5) previous else bearing(from, to)
    }

    private fun bearing(a: Point, b: Point): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    private fun pointAt(path: List<Point>, cumulative: DoubleArray, d: Double): Point {
        var lo = 1
        var hi = cumulative.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cumulative[mid] < d) lo = mid + 1 else hi = mid
        }
        val i = lo
        val segment = cumulative[i] - cumulative[i - 1]
        val t = if (segment <= 0.0) 0.0 else ((d - cumulative[i - 1]) / segment).coerceIn(0.0, 1.0)
        val a = path[i - 1]
        val b = path[i]
        return Point(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    }

    private fun distance(a: Point, b: Point): Double {
        val result = FloatArray(1)
        Location.distanceBetween(a.lat, a.lon, b.lat, b.lon, result)
        return result[0].toDouble()
    }

    private fun fetchRoute(a: Point, b: Point, mode: TravelMode): List<Point>? {
        val from = a.lat to a.lon
        val to = b.lat to b.lon
        // The route picked in the preview, else the fastest one.
        val option = RoutePlanner.takeChosen(RoutePlanner.key(from, to, mode))
            ?: RoutePlanner.fetch(from, to, mode).firstOrNull()
        return option?.points?.map { Point(it.first, it.second) }
    }

    private fun toast(res: Int) {
        Handler(Looper.getMainLooper()).post { applicationContext.showToast(getString(res)) }
    }

    @SuppressLint("InlinedApi")
    private fun showForeground() {
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, RouteService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationsChannel().createNotification(
            this,
            channelId = CHANNEL_ID,
            channelName = getString(R.string.route_channel),
            channelDescription = null,
            importance = NotificationManager.IMPORTANCE_LOW
        ) {
            it.setSmallIcon(R.drawable.ic_route)
            it.setContentTitle(getString(R.string.route_running))
            it.setOngoing(true)
            it.addAction(R.drawable.ic_stop, getString(R.string.route_stop), stopIntent)
        }
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val ACTION_STOP = "io.github.syedtahseen.geohook.ROUTE_STOP"
        private const val EXTRA_START_LAT = "start_lat"
        private const val EXTRA_START_LON = "start_lon"
        private const val EXTRA_END_LAT = "end_lat"
        private const val EXTRA_END_LON = "end_lon"
        private const val EXTRA_SPEED_KMH = "speed_kmh"
        private const val EXTRA_FOLLOW_ROADS = "follow_roads"
        private const val EXTRA_LOOP = "loop"
        private const val EXTRA_MODE = "mode"

        private const val CHANNEL_ID = "route.travel"
        private const val NOTIFICATION_ID = 124
        private const val TICK_MS = 1000L

        // Speed profile, in the spirit of Vela's DemoTrace.
        private const val GRID_M = 5.0
        private const val ACCEL_MPS2 = 1.8
        private const val BRAKE_MPS2 = 2.2
        private const val CRAWL_MPS = 1.0
        private const val TURN_WINDOW_M = 12.0
        private const val LOOK_M = 6.0

        private val _state = MutableStateFlow(RouteState())
        val state: StateFlow<RouteState> = _state.asStateFlow()

        private val _path = MutableStateFlow<List<Pair<Double, Double>>>(emptyList())

        /** The line the current route follows as (latitude, longitude) pairs; empty when none. */
        val path: StateFlow<List<Pair<Double, Double>>> = _path.asStateFlow()

        @Volatile
        var running = false
            private set

        fun start(
            context: Context,
            start: Pair<Double, Double>,
            end: Pair<Double, Double>,
            speedKmh: Double,
            followRoads: Boolean,
            loop: Boolean,
            mode: TravelMode
        ) {
            val intent = Intent(context, RouteService::class.java)
                .putExtra(EXTRA_START_LAT, start.first)
                .putExtra(EXTRA_START_LON, start.second)
                .putExtra(EXTRA_END_LAT, end.first)
                .putExtra(EXTRA_END_LON, end.second)
                .putExtra(EXTRA_SPEED_KMH, speedKmh)
                .putExtra(EXTRA_FOLLOW_ROADS, followRoads)
                .putExtra(EXTRA_LOOP, loop)
                .putExtra(EXTRA_MODE, mode.id)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            running = false
            context.startService(Intent(context, RouteService::class.java).setAction(ACTION_STOP))
        }
    }
}
