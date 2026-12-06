package io.github.syedtahseen.geohook.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.view.animation.LinearInterpolator
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.LocationSource
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.Circle
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.CircleOptions
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.gms.maps.model.RoundCap
import io.github.syedtahseen.geohook.R
import io.github.syedtahseen.geohook.utils.MapPin
import io.github.syedtahseen.geohook.utils.PrefManager
import kotlin.math.max

/**
 * The Google Maps flavor. It mirrors the FOSS (MapLibre) flavor feature for feature: the same selection pin and blue
 * circle with the accuracy ring, the same sliding circle during a route, the same route line with
 * grey alternatives, category pins and the six map looks.
 */
class MapActivity : BaseMapActivity(), OnMapReadyCallback, GoogleMap.OnMapClickListener {
    private lateinit var mMap: GoogleMap

    // Everything drawn is kept as plain state too, so it can be redrawn once the map is ready.
    private var dot: Marker? = null
    private var ring: Circle? = null
    private var selectedMarker: Marker? = null
    private var drawn: LatLng? = null
    private var glide: ValueAnimator? = null

    private var routePoints: List<Pair<Double, Double>> = emptyList()
    private var routeCasing: Polyline? = null
    private var routeLine: Polyline? = null
    private var alternates: List<List<Pair<Double, Double>>> = emptyList()
    private val alternateLines = mutableListOf<Polyline>()
    private var pins: List<MapPin> = emptyList()
    private val pinMarkers = mutableListOf<Marker>()

    private val blueDot: BitmapDescriptor by lazy { dotIcon(BLUE) }
    private val selectPin: BitmapDescriptor by lazy { pinIcon() }

    override val maxMapType: Int = MAP_TYPE_DARK

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    override fun renderCircle(pos: Pair<Double, Double>?, animate: Boolean) {
        if (pos == null) {
            glide?.cancel()
            drawn = null
            hideCircle()
            return
        }
        val (latitude, longitude) = pos
        val from = drawn
        val to = LatLng(latitude, longitude)
        glide?.cancel()
        if (!animate || from == null || !::mMap.isInitialized || distanceBetween(from, to) > 500f) {
            drawCircle(latitude, longitude)
            return
        }
        // Route positions arrive once a second; slide between them instead of jumping.
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000L
            interpolator = LinearInterpolator()
            addUpdateListener {
                val f = it.animatedFraction.toDouble()
                drawCircle(
                    from.latitude + (latitude - from.latitude) * f,
                    from.longitude + (longitude - from.longitude) * f,
                )
            }
            start()
        }
    }

    private fun hideCircle() {
        dot?.isVisible = false
        ring?.isVisible = false
    }

    override fun renderSelected(pos: Pair<Double, Double>?) {
        if (pos == null || !::mMap.isInitialized) {
            selectedMarker?.isVisible = false
            return
        }
        val at = LatLng(pos.first, pos.second)
        val marker = selectedMarker ?: mMap.addMarker(
            MarkerOptions().position(at).anchor(0.5f, 1f).icon(selectPin).zIndex(4f)
        ).also { selectedMarker = it }
        marker?.apply {
            position = at
            isVisible = true
        }
    }

    private fun distanceBetween(a: LatLng, b: LatLng): Float {
        val out = FloatArray(1)
        Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, out)
        return out[0]
    }

    private fun drawCircle(latitude: Double, longitude: Double) {
        val here = LatLng(latitude, longitude)
        drawn = here
        if (!::mMap.isInitialized) return
        // This runs every animation frame while a route moves. Only the position may change per
        // frame: re-setting the icon, visibility or radius makes Google Maps rebuild the marker
        // and the dot blinks.
        val marker = dot ?: mMap.addMarker(
            MarkerOptions().position(here).anchor(0.5f, 0.5f).icon(blueDot).zIndex(3f)
        ).also { dot = it }
        marker?.let {
            it.position = here
            if (!it.isVisible) it.isVisible = true
        }
        val circle = ring ?: mMap.addCircle(
            CircleOptions()
                .center(here)
                .radius(accuracyMeters())
                .fillColor(Color.argb(38, 26, 102, 255))
                .strokeColor(Color.argb(102, 26, 102, 255))
                .strokeWidth(dp(1f))
                .zIndex(1f)
        ).also { ring = it }
        circle.center = here
        val metres = accuracyMeters()
        if (circle.radius != metres) circle.radius = metres
        if (!circle.isVisible) circle.isVisible = true
    }

    override fun showRoutePath(points: List<Pair<Double, Double>>) {
        routePoints = points
        drawRoute()
    }

    private fun drawRoute() {
        routeCasing?.remove()
        routeLine?.remove()
        routeCasing = null
        routeLine = null
        if (!::mMap.isInitialized || routePoints.size < 2) return
        val latLngs = routePoints.map { LatLng(it.first, it.second) }
        routeCasing = mMap.addPolyline(styled(PolylineOptions().addAll(latLngs), Color.argb(230, 255, 255, 255), 8f, 2f))
        routeLine = mMap.addPolyline(styled(PolylineOptions().addAll(latLngs), BLUE, 5f, 2.5f))
    }

    override fun showRouteAlternates(routes: List<List<Pair<Double, Double>>>) {
        alternates = routes
        drawAlternates()
    }

    private fun drawAlternates() {
        alternateLines.forEach { it.remove() }
        alternateLines.clear()
        if (!::mMap.isInitialized) return
        alternates.filter { it.size >= 2 }.forEach { line ->
            val options = PolylineOptions().addAll(line.map { LatLng(it.first, it.second) })
            alternateLines += mMap.addPolyline(styled(options, Color.argb(217, 138, 148, 166), 5f, 1f))
        }
    }

    private fun styled(options: PolylineOptions, color: Int, widthDp: Float, z: Float): PolylineOptions =
        options.color(color).width(dp(widthDp)).zIndex(z)
            .startCap(RoundCap()).endCap(RoundCap()).jointType(JointType.ROUND)

    override fun fitRoute(points: List<Pair<Double, Double>>) {
        if (!::mMap.isInitialized || points.size < 2) return
        val bounds = LatLngBounds.Builder().apply { points.forEach { include(LatLng(it.first, it.second)) } }.build()
        val pad = resources.getDimensionPixelSize(R.dimen.ds_space_16) * 6
        runCatching { mMap.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad)) }
    }

    override fun showPlaceMarkers(pins: List<MapPin>) {
        this.pins = pins
        drawPins()
    }

    private fun drawPins() {
        pinMarkers.forEach { it.remove() }
        pinMarkers.clear()
        if (!::mMap.isInitialized) return
        pins.forEach { place ->
            val (icon, anchorY) = labelIcon(place.name)
            val marker = mMap.addMarker(
                MarkerOptions()
                    .position(LatLng(place.lat, place.lon))
                    .anchor(0.5f, anchorY)
                    .icon(icon)
                    .zIndex(2f)
            ) ?: return@forEach
            marker.tag = PIN_TAG
            pinMarkers += marker
        }
    }

    override fun initializeMap() {
        // Light is a FOSS-only look. A saved Light choice falls back to Default here.
        if (PrefManager.mapType == MAP_TYPE_LIGHT) PrefManager.mapType = 1
        binding.chipDark.visibility = android.view.View.VISIBLE
        val mapFragment = SupportMapFragment.newInstance()
        supportFragmentManager.beginTransaction()
            .replace(R.id.map, mapFragment)
            .commit()
        mapFragment.getMapAsync(this)
    }

    override fun moveMapToNewLocation() {
        if (!::mMap.isInitialized) return
        mMap.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(lat, lon))
                    .zoom(DEFAULT_ZOOM)
                    .bearing(0f)
                    .tilt(0f)
                    .build()
            )
        )
        placeMarker(lat, lon)
    }

    override fun followMap(latitude: Double, longitude: Double) {
        if (!::mMap.isInitialized) return
        mMap.animateCamera(CameraUpdateFactory.newLatLng(LatLng(latitude, longitude)), 1000, null)
    }

    override fun onMapReady(googleMap: GoogleMap) {
        mMap = googleMap
        with(mMap) {
            if (hasLocationPermission()) enableMyLocation() else requestLocationPermission()
            uiSettings.isMyLocationButtonEnabled = false
            uiSettings.isZoomControlsEnabled = false
            uiSettings.isCompassEnabled = true
            setPadding(
                0,
                resources.getDimensionPixelSize(R.dimen.ds_map_inset_top),
                0,
                resources.getDimensionPixelSize(R.dimen.ds_map_inset_bottom),
            )
            applyMapType(PrefManager.mapType.coerceIn(1, MAP_TYPE_DARK))

            lat = viewModel.latitude
            lon = viewModel.longitude
            placeMarker(lat, lon)
            animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), DEFAULT_ZOOM))

            setOnMapClickListener(this@MapActivity)
            setOnMarkerClickListener { marker ->
                if (marker.tag == PIN_TAG) pickAt(marker.position)
                true
            }
        }
        // State that arrived before the map was ready.
        drawRoute()
        drawAlternates()
        drawPins()
    }

    private fun enableMyLocation() {
        if (!::mMap.isInitialized) return
        mMap.setLocationSource(deviceLocationSource)
        mMap.isMyLocationEnabled = true
    }

    override fun onLocationPermissionGranted() = enableMyLocation()

    private val deviceLocationSource = object : LocationSource {
        private var listener: LocationListener? = null

        @SuppressLint("MissingPermission")
        override fun activate(callback: LocationSource.OnLocationChangedListener) {
            val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val l = LocationListener { location: Location -> callback.onLocationChanged(location) }
            listener = l
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { manager.isProviderEnabled(it) }
            providers.forEach { provider ->
                manager.getLastKnownLocation(provider)?.let(callback::onLocationChanged)
                manager.requestLocationUpdates(provider, 1000L, 0f, l, Looper.getMainLooper())
            }
        }

        override fun deactivate() {
            val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            listener?.let(manager::removeUpdates)
            listener = null
        }
    }

    override fun onMapClick(latLng: LatLng) = pickAt(latLng)

    private fun pickAt(target: LatLng) {
        mMap.animateCamera(CameraUpdateFactory.newLatLng(target))
        selectPosition(target.latitude, target.longitude)
    }

    /**
     * 1 Default (the night look follows the phone), 2 Satellite, 3 Terrain, 4 Hybrid, 5 Light, 6 Dark.
     * Styles only apply to the normal road map.
     */
    override fun applyMapType(type: Int) {
        if (!::mMap.isInitialized) return
        mMap.mapType = when (type) {
            MAP_TYPE_SATELLITE -> GoogleMap.MAP_TYPE_SATELLITE
            MAP_TYPE_TERRAIN -> GoogleMap.MAP_TYPE_TERRAIN
            MAP_TYPE_HYBRID -> GoogleMap.MAP_TYPE_HYBRID
            else -> GoogleMap.MAP_TYPE_NORMAL
        }
        val style = when {
            type == MAP_TYPE_DARK -> R.raw.map_style_dark
            type == 1 && isNightMode() -> R.raw.map_style_dark
            else -> null
        }
        mMap.setMapStyle(style?.let { MapStyleOptions.loadRawResourceStyle(this, it) })
    }

    /** Vela's pin, drawn the same way (red head, triangular tail, white centre dot) at Vela's 1.15 size. */
    private fun pinIcon(): BitmapDescriptor {
        val scale = 1.15f * resources.displayMetrics.density / 2.6f
        val w = 60
        val h = 80
        val bmp = Bitmap.createBitmap((w * scale).toInt(), (h * scale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(scale, scale)
        val cx = w / 2f
        val headR = w * 0.38f
        val headCy = headR + 4f
        val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEA4335.toInt() }
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        val tail = Path().apply {
            moveTo(cx - headR * 0.72f, headCy + headR * 0.70f)
            lineTo(cx + headR * 0.72f, headCy + headR * 0.70f)
            lineTo(cx, h - 3f)
            close()
        }
        canvas.drawPath(tail, red)
        canvas.drawCircle(cx, headCy, headR, red)
        canvas.drawCircle(cx, headCy, headR * 0.40f, white)
        return BitmapDescriptorFactory.fromBitmap(bmp)
    }

    /** A coloured dot with a white edge, the same pin the FOSS flavor draws. */
    private fun dotIcon(color: Int): BitmapDescriptor {
        val radius = dp(8f)
        val stroke = dp(3f)
        val size = ((radius + stroke) * 2).toInt() + 2
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        canvas.drawCircle(c, c, radius + stroke / 2f, paint)
        paint.color = color
        canvas.drawCircle(c, c, radius - stroke / 2f, paint)
        return BitmapDescriptorFactory.fromBitmap(bitmap)
    }

    /** A red dot with the place's name under it, as the FOSS flavor labels category results. */
    private fun labelIcon(name: String): Pair<BitmapDescriptor, Float> {
        val radius = dp(7f)
        val stroke = dp(2f)
        val dotArea = (radius + stroke) * 2
        val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = dp(12f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val label = TextUtils.ellipsize(name, text, dp(120f), TextUtils.TruncateAt.END).toString()
        val textWidth = text.measureText(label)
        val width = max(textWidth + dp(8f), dotArea + 2f).toInt()
        val metrics = text.fontMetrics
        val textHeight = metrics.descent - metrics.ascent
        val height = (dotArea + dp(2f) + textHeight + dp(3f)).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = width / 2f
        val cy = dotArea / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        canvas.drawCircle(cx, cy, radius + stroke / 2f, paint)
        paint.color = PLACE_RED
        canvas.drawCircle(cx, cy, radius - stroke / 2f, paint)
        val baseline = dotArea + dp(2f) - metrics.ascent
        text.style = Paint.Style.STROKE
        text.strokeWidth = dp(3f)
        text.color = Color.WHITE
        canvas.drawText(label, cx - textWidth / 2f, baseline, text)
        text.style = Paint.Style.FILL
        text.color = Color.parseColor("#202124")
        canvas.drawText(label, cx - textWidth / 2f, baseline, text)
        return BitmapDescriptorFactory.fromBitmap(bitmap) to (cy / height)
    }

    private companion object {
        const val DEFAULT_ZOOM = 12.0f
        const val PIN_TAG = "geohook-place"
        const val MAP_TYPE_SATELLITE = 2
        const val MAP_TYPE_TERRAIN = 3
        const val MAP_TYPE_HYBRID = 4
        const val MAP_TYPE_LIGHT = 5
        const val MAP_TYPE_DARK = 6
        val BLUE = Color.parseColor("#1A66FF")
        val PLACE_RED = Color.parseColor("#EA4335")
    }
}
