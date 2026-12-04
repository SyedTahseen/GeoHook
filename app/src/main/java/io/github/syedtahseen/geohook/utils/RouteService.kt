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
import org.json.JSONObject
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.URL
import java.util.Random
import kotlin.math.max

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
        val roadPath = if (followRoads) fetchRoute(start, end, mode) else null
        if (followRoads && roadPath == null) toast(R.string.route_fallback)
        val straight = roadPath == null
        val path = roadPath ?: listOf(start, end)

        val cumulative = DoubleArray(path.size)
        for (i in 1 until path.size) cumulative[i] = cumulative[i - 1] + distance(path[i - 1], path[i])
        val total = cumulative.last()

        if (total < 1.0) {
            push(end)
            _state.value = RouteState(RouteStatus.FINISHED, targetKmh = targetKmh, lat = end.lat, lon = end.lon)
            stopSelf()
            return
        }

        var travelled = 0.0
        var direction = 1
        var last = System.nanoTime()
        push(path.first())

        while (scope.isActive) {
            delay(TICK_MS)
            val now = System.nanoTime()
            val dt = (now - last) / 1e9
            last = now
            val speed = speedMps * (0.92 + rand.nextDouble() * 0.16)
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
            push(position)
            _state.value = RouteState(
                if (finished) RouteStatus.FINISHED else RouteStatus.MOVING,
                total, travelled, if (finished) 0.0 else speed * 3.6, targetKmh,
                position.lat, position.lon, direction > 0, straight
            )
            if (finished) break
        }
        stopSelf()
    }

    private fun push(p: Point) {
        if (!running) return
        PrefManager.update(start = true, la = p.lat, ln = p.lon)
    }

    private fun pointAt(path: List<Point>, cumulative: DoubleArray, d: Double): Point {
        var i = 1
        while (i < cumulative.size - 1 && cumulative[i] < d) i++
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
        val query = "${a.lon},${a.lat};${b.lon},${b.lat}?overview=full&geometries=geojson"
        val urls = mutableListOf("https://routing.openstreetmap.de/${mode.routingProfile}/route/v1/driving/$query")
        if (mode == TravelMode.CAR) urls += "https://router.project-osrm.org/route/v1/driving/$query"
        for (address in urls) {
            val result = try {
                requestRoute(address)
            } catch (e: Exception) {
                Timber.w(e, "Route lookup failed for $address")
                null
            }
            if (result != null) return result
        }
        return null
    }

    private fun requestRoute(address: String): List<Point>? {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 12000
            connection.setRequestProperty("User-Agent", "GeoHook")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            if (root.optString("code") != "Ok") return null
            val coordinates = root.getJSONArray("routes").getJSONObject(0)
                .getJSONObject("geometry").getJSONArray("coordinates")
            if (coordinates.length() < 2) return null
            return List(coordinates.length()) {
                val c = coordinates.getJSONArray(it)
                Point(c.getDouble(1), c.getDouble(0))
            }
        } finally {
            connection.disconnect()
        }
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

        private val _state = MutableStateFlow(RouteState())
        val state: StateFlow<RouteState> = _state.asStateFlow()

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
