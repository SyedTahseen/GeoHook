package io.github.syedtahseen.geohook.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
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
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.gms.maps.model.RoundCap
import io.github.syedtahseen.geohook.R
import io.github.syedtahseen.geohook.utils.MapPin
import io.github.syedtahseen.geohook.utils.MapTypes
import io.github.syedtahseen.geohook.utils.PrefManager
import kotlin.math.max

class MapActivity : BaseMapActivity(), OnMapReadyCallback, GoogleMap.OnMapClickListener {
    private lateinit var mMap: GoogleMap

    private var dot: Marker? = null
    private var ring: Circle? = null
    private var selectedMarker: Marker? = null
    private var drawn: LatLng? = null
    private val glide = MapGraphics.CircleGlide { latitude, longitude -> drawCircle(latitude, longitude) }

    private var routePoints: List<Pair<Double, Double>> = emptyList()
    private var routeCasing: Polyline? = null
    private var routeLine: Polyline? = null
    private var pins: List<MapPin> = emptyList()
    private val pinMarkers = mutableListOf<Marker>()

    private val blueDot: BitmapDescriptor by lazy { dotIcon(MapGraphics.BLUE) }
    private val selectPin: BitmapDescriptor by lazy { pinIcon() }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    override fun renderCircle(pos: Pair<Double, Double>?, animate: Boolean) {
        glide.cancel()
        if (pos == null) {
            drawn = null
            hideCircle()
            return
        }
        val (latitude, longitude) = pos
        val from = drawn
        val to = LatLng(latitude, longitude)
        if (!animate || from == null || !::mMap.isInitialized || distanceBetween(from, to) > 500f) {
            drawCircle(latitude, longitude)
            return
        }
        glide.slide(from.latitude, from.longitude, latitude, longitude)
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
        routeLine = mMap.addPolyline(styled(PolylineOptions().addAll(latLngs), MapGraphics.BLUE, 5f, 2.5f))
    }

    private fun styled(options: PolylineOptions, color: Int, widthDp: Float, z: Float): PolylineOptions =
        options.color(color).width(dp(widthDp)).zIndex(z)
            .startCap(RoundCap()).endCap(RoundCap()).jointType(JointType.ROUND)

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
        if (PrefManager.mapType > MapTypes.HYBRID) PrefManager.mapType = MapTypes.DEFAULT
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

    override fun resetNorth() {
        if (!::mMap.isInitialized) return
        mMap.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder(mMap.cameraPosition).bearing(0f).tilt(0f).build()
            )
        )
    }

    override fun followMap(latitude: Double, longitude: Double) {
        if (!::mMap.isInitialized) return
        mMap.animateCamera(CameraUpdateFactory.newLatLng(LatLng(latitude, longitude)), 1000, null)
    }

    override fun onMapReady(googleMap: GoogleMap) {
        mMap = googleMap
        with(mMap) {
            if (hasLocationPermission()) enableMyLocation() else requestLocationPermission()
            isTrafficEnabled = true
            uiSettings.isMyLocationButtonEnabled = false
            uiSettings.isZoomControlsEnabled = false
            uiSettings.isCompassEnabled = false
            setPadding(
                0,
                resources.getDimensionPixelSize(R.dimen.ds_map_inset_top),
                0,
                resources.getDimensionPixelSize(R.dimen.ds_map_inset_bottom),
            )
            applyMapType(PrefManager.mapType.coerceIn(MapTypes.DEFAULT, MapTypes.HYBRID))

            lat = PrefManager.latitude
            lon = PrefManager.longitude
            placeMarker(lat, lon)
            animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), DEFAULT_ZOOM))

            setOnMapClickListener(this@MapActivity)
            setOnCameraMoveListener { onMapBearingChanged(cameraPosition.bearing.toDouble()) }
            setOnCameraIdleListener { onMapBearingChanged(cameraPosition.bearing.toDouble()) }
            setOnMarkerClickListener { marker ->
                if (marker.tag == PIN_TAG) pickAt(marker.position)
                true
            }
        }
        drawRoute()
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

    override fun applyMapType(type: Int) {
        if (!::mMap.isInitialized) return
        mMap.mapType = when (type) {
            MapTypes.SATELLITE -> GoogleMap.MAP_TYPE_SATELLITE
            MapTypes.TERRAIN -> GoogleMap.MAP_TYPE_TERRAIN
            MapTypes.HYBRID -> GoogleMap.MAP_TYPE_HYBRID
            else -> GoogleMap.MAP_TYPE_NORMAL
        }
    }

    private fun pinIcon(): BitmapDescriptor =
        BitmapDescriptorFactory.fromBitmap(MapGraphics.selectionPin(1.15f * resources.displayMetrics.density / 2.6f))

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
        paint.color = MapGraphics.PLACE_RED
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
    }
}
