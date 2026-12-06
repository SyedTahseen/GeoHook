package io.github.syedtahseen.geohook.ui

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.lifecycle.lifecycleScope
import io.github.syedtahseen.geohook.utils.MapPin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.view.animation.LinearInterpolator
import io.github.syedtahseen.geohook.R
import io.github.syedtahseen.geohook.utils.PrefManager
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.OnMapReadyCallback
import org.maplibre.android.maps.Style
import org.maplibre.android.maps.SupportMapFragment
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.Point
import kotlin.math.cos

class MapActivity : BaseMapActivity(), OnMapReadyCallback, MapLibreMap.OnMapClickListener {

    private lateinit var mMap: MapLibreMap
    // The pin, the accuracy ring and the route line are layers on the map style instead of the
    // deprecated Marker annotation. Switching the map type replaces the whole style and drops
    // them, so [ensureOverlay] adds them back after every style load from the state kept here.
    private var drawn: LatLng? = null
    private var routePoints: List<Pair<Double, Double>> = emptyList()
    private var glide: ValueAnimator? = null
    private var alternates: List<List<Pair<Double, Double>>> = emptyList()
    private var pins: List<MapPin> = emptyList()

    override fun showPlaceMarkers(pins: List<MapPin>) {
        this.pins = pins
        mapStyle()?.let { pushPins(it) }
    }

    override fun showRouteAlternates(routes: List<List<Pair<Double, Double>>>) {
        alternates = routes
        mapStyle()?.let { pushAlternates(it) }
    }

    override fun fitRoute(points: List<Pair<Double, Double>>) {
        if (!::mMap.isInitialized || points.size < 2) return
        val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.first, it.second) }).build()
        val pad = resources.getDimensionPixelSize(R.dimen.ds_space_16) * 6
        mMap.easeCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad), 800)
    }

    private fun pushPins(style: Style) {
        val source = style.getSource(PLACES_SRC) as? GeoJsonSource ?: return
        source.setGeoJson(
            FeatureCollection.fromFeatures(
                pins.map {
                    Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)).apply { addStringProperty("name", it.name) }
                }
            )
        )
    }

    private fun pushAlternates(style: Style) {
        val source = style.getSource(ALT_SRC) as? GeoJsonSource ?: return
        val lines = alternates.filter { it.size >= 2 }
        if (lines.isEmpty()) {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
        } else {
            source.setGeoJson(
                Feature.fromGeometry(
                    MultiLineString.fromLngLats(lines.map { line -> line.map { Point.fromLngLat(it.second, it.first) } })
                )
            )
        }
    }

    override fun renderCircle(pos: Pair<Double, Double>?, animate: Boolean) {
        if (pos == null) {
            glide?.cancel()
            drawn = null
            clearCircleSource()
            return
        }
        val (latitude, longitude) = pos
        updateAccuracyRing(latitude)
        val from = drawn
        val to = LatLng(latitude, longitude)
        if (!animate || from == null || !::mMap.isInitialized || mMap.style == null || from.distanceTo(to) > 500.0) {
            glide?.cancel()
            drawCircle(latitude, longitude)
            return
        }
        glide?.cancel()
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

    private fun clearCircleSource() {
        (mapStyle()?.getSource(PIN_SRC) as? GeoJsonSource)
            ?.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
    }

    private fun mapStyle(): Style? = if (::mMap.isInitialized) mMap.style else null

    private fun drawCircle(latitude: Double, longitude: Double) {
        drawn = LatLng(latitude, longitude)
        val source = mapStyle()?.getSource(PIN_SRC) as? GeoJsonSource ?: return
        source.setGeoJson(Feature.fromGeometry(Point.fromLngLat(longitude, latitude)))
    }

    override fun renderSelected(pos: Pair<Double, Double>?) {
        val source = mapStyle()?.getSource(SELECT_SRC) as? GeoJsonSource ?: return
        if (pos == null) {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
        } else {
            source.setGeoJson(Feature.fromGeometry(Point.fromLngLat(pos.second, pos.first)))
        }
    }

    /** Vela's pin, drawn the same way: red head, triangular tail, white centre dot (60x80). */
    private fun pinBitmap(): Bitmap {
        val w = 60
        val h = 80
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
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
        return bmp
    }

    /** The ring is the accuracy GeoHook reports, in real metres, so it scales with the zoom. */
    private fun updateAccuracyRing(latitude: Double) {
        val layer = mapStyle()?.getLayer(ACCURACY_LAYER) as? CircleLayer ?: return
        val metres = accuracyMeters()
        val metresPerPixelAtZoom0 = EQUATOR_M_PER_PX * cos(Math.toRadians(latitude)).coerceAtLeast(0.05)
        val r0 = metres / metresPerPixelAtZoom0
        layer.setProperties(
            PropertyFactory.circleRadius(
                Expression.interpolate(
                    Expression.exponential(2),
                    Expression.zoom(),
                    Expression.stop(0, r0),
                    Expression.stop(22, r0 * (1L shl 22).toDouble()),
                )
            )
        )
    }

    override fun showRoutePath(points: List<Pair<Double, Double>>) {
        routePoints = points
        mapStyle()?.let { pushRoute(it) }
    }

    private fun pushRoute(style: Style) {
        val source = style.getSource(ROUTE_SRC) as? GeoJsonSource ?: return
        if (routePoints.size < 2) {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
        } else {
            source.setGeoJson(
                Feature.fromGeometry(LineString.fromLngLats(routePoints.map { Point.fromLngLat(it.second, it.first) }))
            )
        }
    }

    private fun ensureOverlay(style: Style) {
        if (style.getSource(ALT_SRC) == null) {
            style.addSource(GeoJsonSource(ALT_SRC))
            style.addLayer(
                LineLayer(ALT_LAYER, ALT_SRC).withProperties(
                    PropertyFactory.lineColor(Color.parseColor("#8A94A6")),
                    PropertyFactory.lineWidth(5f),
                    PropertyFactory.lineOpacity(0.85f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
        }
        if (style.getSource(ROUTE_SRC) == null) {
            style.addSource(GeoJsonSource(ROUTE_SRC))
            style.addLayer(
                LineLayer(ROUTE_CASING_LAYER, ROUTE_SRC).withProperties(
                    PropertyFactory.lineColor(Color.WHITE),
                    PropertyFactory.lineWidth(8f),
                    PropertyFactory.lineOpacity(0.9f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
            style.addLayer(
                LineLayer(ROUTE_LAYER, ROUTE_SRC).withProperties(
                    PropertyFactory.lineColor(BLUE),
                    PropertyFactory.lineWidth(5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
        }
        if (style.getSource(PIN_SRC) == null) {
            style.addSource(GeoJsonSource(PIN_SRC))
            style.addLayer(
                CircleLayer(ACCURACY_LAYER, PIN_SRC).withProperties(
                    PropertyFactory.circleColor(BLUE),
                    PropertyFactory.circleOpacity(0.15f),
                    PropertyFactory.circleStrokeColor(BLUE),
                    PropertyFactory.circleStrokeWidth(1f),
                    PropertyFactory.circleStrokeOpacity(0.4f),
                )
            )
            style.addLayer(
                CircleLayer(PIN_LAYER, PIN_SRC).withProperties(
                    PropertyFactory.circleRadius(8f),
                    PropertyFactory.circleColor(BLUE),
                    PropertyFactory.circleStrokeColor(Color.WHITE),
                    PropertyFactory.circleStrokeWidth(3f),
                )
            )
        }
        if (style.getSource(SELECT_SRC) == null) {
            style.addImage(SELECT_IMAGE, pinBitmap())
            style.addSource(GeoJsonSource(SELECT_SRC))
            style.addLayer(
                SymbolLayer(SELECT_LAYER, SELECT_SRC).withProperties(
                    PropertyFactory.iconImage(SELECT_IMAGE),
                    PropertyFactory.iconSize(1.15f),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                )
            )
        }
        if (style.getSource(PLACES_SRC) == null) {
            style.addSource(GeoJsonSource(PLACES_SRC))
            style.addLayer(
                CircleLayer(PLACES_LAYER, PLACES_SRC).withProperties(
                    PropertyFactory.circleRadius(7f),
                    PropertyFactory.circleColor(PLACE_RED),
                    PropertyFactory.circleStrokeColor(Color.WHITE),
                    PropertyFactory.circleStrokeWidth(2f),
                )
            )
            style.addLayer(
                SymbolLayer(PLACES_LABEL_LAYER, PLACES_SRC).withProperties(
                    PropertyFactory.textField(Expression.get("name")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                    PropertyFactory.textSize(12f),
                    PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                    PropertyFactory.textOffset(arrayOf(0f, 0.9f)),
                    PropertyFactory.textMaxWidth(8f),
                    PropertyFactory.textColor(Color.parseColor("#202124")),
                    PropertyFactory.textHaloColor(Color.WHITE),
                    PropertyFactory.textHaloWidth(1.6f),
                )
            )
        }
        pushAlternates(style)
        pushPins(style)
        pushRoute(style)
        redrawMarkers()
    }

    override fun initializeMap() {
        // Vector looks only exist in this flavor. Hybrid would be identical to Satellite here
        // (there is no label overlay), and "Terrain" has always been OpenFreeMap Bright.
        if (PrefManager.mapType == MAP_TYPE_HYBRID) PrefManager.mapType = MAP_TYPE_SATELLITE
        binding.chipHybrid.visibility = android.view.View.GONE
        binding.chipTerrain.setText(R.string.map_type_bright)
        binding.chipLight.visibility = android.view.View.VISIBLE
        binding.chipDark.visibility = android.view.View.VISIBLE
        MapLibre.getInstance(this)
        val mapFragment = SupportMapFragment.newInstance()
        supportFragmentManager.beginTransaction()
            .replace(R.id.map, mapFragment)
            .commit()
        mapFragment.getMapAsync(this)
    }

    // The map looks are OpenFreeMap's styles, as in Vela: Default is Liberty repainted with the
    // Google Maps colours ([GoogleLook]), the others load as OpenFreeMap serves them.
    override val maxMapType: Int = MAP_TYPE_DARK
    private var appliedType = 1

    private fun styleFor(type: Int): Style.Builder = when (type) {
        // Satellite is the Liberty vector style with the imagery laid over its geometry, so the
        // road lines and every label still draw on top, as in Vela.
        MAP_TYPE_TERRAIN -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/bright")
        MAP_TYPE_LIGHT -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/positron")
        MAP_TYPE_DARK -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/dark")
        else -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")
    }

    private fun isNight(): Boolean =
        (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    /** Runs once a style has loaded: the Google colours on Default, then our own layers on top. */
    private fun onStyleLoaded(style: Style) {
        // Types 2 to 6 are other looks; anything else is Default (Liberty).
        if (appliedType !in MAP_TYPE_SATELLITE..MAP_TYPE_DARK) GoogleLook.apply(style, isNight())
        if (appliedType == MAP_TYPE_SATELLITE || appliedType == MAP_TYPE_HYBRID) {
            ensureSatellite(style)
            satProbeBox = null
        }
        ensureOverlay(style)
    }

    private val isSatellite: Boolean
        get() = appliedType == MAP_TYPE_SATELLITE || appliedType == MAP_TYPE_HYBRID

    /** The deepest imagery level to ask Esri for; see [SatelliteDepth]. */
    private var satMax = SatelliteDepth.BASE_MAX
    private var satProbeBox: DoubleArray? = null
    private var satProbeJob: Job? = null

    /**
     * Esri World Imagery over the vector map's geometry, under its labels (Vela's `ensureSatellite`):
     * dimmed a touch so street names stay readable, with the roads drawn back over the photo as
     * faint white lines (yellow for motorways) and every label white on a dark halo.
     */
    private fun ensureSatellite(style: Style) {
        if (style.getLayer(SAT_LAYER) != null) return
        if (style.getSource(SAT_SRC) == null) {
            val tiles = TileSet("2.2.0", ESRI_IMAGERY).apply {
                maxZoom = satMax.toFloat()
                attribution = "Esri"
            }
            style.addSource(RasterSource(SAT_SRC, tiles, 256))
        }
        val layer = RasterLayer(SAT_LAYER, SAT_SRC).withProperties(
            PropertyFactory.rasterBrightnessMax(0.80f),
            PropertyFactory.rasterSaturation(-0.1f),
        )
        // Above the building stack, where the basemap's geometry ends and its labels begin.
        val geomTop = style.getLayer("building-3d") ?: style.getLayer("building")
        when {
            geomTop != null -> style.addLayerAbove(layer, geomTop.id)
            else -> style.layers.lastOrNull { it !is SymbolLayer }?.let { style.addLayerAbove(layer, it.id) }
                ?: style.addLayer(layer)
        }
        val basemap = if (style.getSource("openmaptiles") != null) "openmaptiles" else null
        if (basemap != null && style.getLayer(SAT_ROADS_LAYER) == null) {
            val roads = LineLayer(SAT_ROADS_LAYER, basemap).apply {
                sourceLayer = "transportation"
                setProperties(
                    PropertyFactory.lineColor(
                        Expression.match(
                            Expression.get("class"),
                            Expression.literal("motorway"), Expression.literal("#F7DD7C"),
                            Expression.literal("trunk"), Expression.literal("#F7DD7C"),
                            Expression.literal("#FFFFFF"),
                        )
                    ),
                    PropertyFactory.lineOpacity(
                        Expression.match(
                            Expression.get("class"),
                            Expression.literal("motorway"), Expression.literal(0.55f),
                            Expression.literal("trunk"), Expression.literal(0.50f),
                            Expression.literal(0.38f),
                        )
                    ),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    PropertyFactory.lineWidth(
                        Expression.interpolate(
                            Expression.exponential(1.5f), Expression.zoom(),
                            Expression.stop(
                                8,
                                Expression.match(
                                    Expression.get("class"),
                                    Expression.literal("motorway"), Expression.literal(1.6f),
                                    Expression.literal("trunk"), Expression.literal(1.4f),
                                    Expression.literal(0.6f),
                                )
                            ),
                            Expression.stop(
                                18,
                                Expression.match(
                                    Expression.get("class"),
                                    Expression.literal("motorway"), Expression.literal(14f),
                                    Expression.literal("trunk"), Expression.literal(12f),
                                    Expression.literal("primary"), Expression.literal(10f),
                                    Expression.literal(7f),
                                )
                            ),
                        )
                    ),
                )
            }
            style.addLayerAbove(roads, SAT_LAYER)
        }
        // Over imagery, white text with a dark halo is the only look that reads on both dark
        // tree cover and bright rooftops. Shield layers keep theirs: the text sits inside an icon.
        style.layers.forEach { layer ->
            if (layer is SymbolLayer && !layer.id.contains("shield")) {
                layer.setProperties(
                    PropertyFactory.textColor("#FFFFFF"),
                    PropertyFactory.textHaloColor("#000000"),
                    PropertyFactory.textHaloWidth(1.8f),
                )
            }
        }
    }

    /** Takes the imagery down so [ensureSatellite] can put it back with a different deepest level. */
    private fun rebuildSatellite(style: Style) {
        runCatching { style.removeLayer(SAT_ROADS_LAYER) }
        runCatching { style.removeLayer(SAT_LAYER) }
        runCatching { style.removeSource(SAT_SRC) }
        ensureSatellite(style)
    }

    /**
     * Past its last level Esri draws a grey "Map data not yet available" tile instead of answering
     * 404, and imagery often ends at 17 or 18 outside cities. Once zoomed in close, ask Esri how
     * deep it goes here and cap the source at that level, so the map stretches the last real
     * tile and never asks for the empty ones. Cached per area, like Vela.
     */
    private fun refreshSatelliteDepth() {
        if (!::mMap.isInitialized || !isSatellite) {
            satProbeJob?.cancel()
            return
        }
        val camera = mMap.cameraPosition
        val centre = camera.target ?: return
        if (camera.zoom < SAT_PROBE_ZOOM) return
        satProbeBox?.let { b ->
            val insLat = (b[2] - b[0]) * 0.25
            val insLon = (b[3] - b[1]) * 0.25
            if (centre.latitude in (b[0] + insLat)..(b[2] - insLat) && centre.longitude in (b[1] + insLon)..(b[3] - insLon)) return
        }
        val bounds = mMap.projection.visibleRegion.latLngBounds
        satProbeJob?.cancel()
        satProbeJob = lifecycleScope.launch {
            delay(350)
            val level = withContext(Dispatchers.IO) { SatelliteDepth.deepestLevel(centre.latitude, centre.longitude) }
                ?: return@launch // Esri could not be asked: cache nothing, try again on the next idle
            val padLat = (bounds.latitudeNorth - bounds.latitudeSouth) * 0.5
            val padLon = (bounds.longitudeEast - bounds.longitudeWest) * 0.5
            satProbeBox = doubleArrayOf(
                bounds.latitudeSouth - padLat, bounds.longitudeWest - padLon,
                bounds.latitudeNorth + padLat, bounds.longitudeEast + padLon,
            )
            if (level != satMax) {
                satMax = level
                mMap.style?.let { if (isSatellite) rebuildSatellite(it) }
            }
        }
    }

    private fun enableLocationComponent(style: Style, trackCamera: Boolean) {
        val locationComponent = mMap.locationComponent
        locationComponent.activateLocationComponent(
            LocationComponentActivationOptions.builder(this, style)
                .useDefaultLocationEngine(true)
                .build()
        )
        locationComponent.isLocationComponentEnabled = true
        if (trackCamera) locationComponent.cameraMode = CameraMode.TRACKING
        locationComponent.renderMode = RenderMode.COMPASS
    }

    override fun onLocationPermissionGranted() {
        if (!::mMap.isInitialized) return
        mMap.style?.let { enableLocationComponent(it, trackCamera = true) }
    }

    override fun applyMapType(type: Int) {
        if (!::mMap.isInitialized) return
        appliedType = type
        satProbeBox = null
        mMap.setStyle(styleFor(type)) { style ->
            onStyleLoaded(style)
            if (hasLocationPermission()) enableLocationComponent(style, trackCamera = false)
        }
    }

    override fun moveMapToNewLocation() {
        if (!::mMap.isInitialized) return
        mMap.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(lat, lon))
                    .zoom(DEFAULT_ZOOM)
                    .bearing(0.0)
                    .tilt(0.0)
                    .build()
            )
        )
        placeMarker(lat, lon)
    }

    override fun followMap(latitude: Double, longitude: Double) {
        if (!::mMap.isInitialized) return
        mMap.easeCamera(CameraUpdateFactory.newLatLng(LatLng(latitude, longitude)), 1000)
    }

    override fun onMapReady(mapLibreMap: MapLibreMap) {
        mMap = mapLibreMap
        with(mMap) {
            appliedType = PrefManager.mapType
            setStyle(styleFor(appliedType)) { style ->
                onStyleLoaded(style)
                if (hasLocationPermission()) {
                    enableLocationComponent(style, trackCamera = true)
                } else {
                    requestLocationPermission()
                }
            }
            uiSettings.setAllGesturesEnabled(true)
            uiSettings.setCompassEnabled(true)
            val edge = resources.getDimensionPixelSize(R.dimen.ds_screen_edge)
            uiSettings.setCompassMargins(
                0,
                resources.getDimensionPixelSize(R.dimen.ds_map_inset_top) + resources.getDimensionPixelSize(R.dimen.ds_space_8),
                edge,
                0,
            )
            uiSettings.setLogoEnabled(true)
            uiSettings.setLogoMargins(edge, 0, 0, resources.getDimensionPixelSize(R.dimen.ds_map_logo_bottom))
            uiSettings.setAttributionEnabled(false)

            lat = viewModel.latitude
            lon = viewModel.longitude
            placeMarker(lat, lon)
            animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), DEFAULT_ZOOM))

            addOnMapClickListener(this@MapActivity)
            addOnCameraIdleListener { refreshSatelliteDepth() }
        }
    }

    override fun onMapClick(latLng: LatLng): Boolean {
        // A tap on a search-result pin picks the pin's own spot, not the pixel under the finger.
        val screen = mMap.projection.toScreenLocation(latLng)
        val slop = resources.displayMetrics.density * 24f
        val box = RectF(screen.x - slop, screen.y - slop, screen.x + slop, screen.y + slop)
        val hit = mMap.queryRenderedFeatures(box, PLACES_LAYER).firstOrNull()?.geometry() as? Point
        val target = if (hit != null) LatLng(hit.latitude(), hit.longitude()) else latLng
        mMap.animateCamera(CameraUpdateFactory.newLatLng(target))
        selectPosition(target.latitude, target.longitude)
        return true
    }

    private companion object {
        const val DEFAULT_ZOOM = 12.0
        const val ROUTE_SRC = "geohook-route-src"
        const val ROUTE_CASING_LAYER = "geohook-route-casing"
        const val ROUTE_LAYER = "geohook-route"
        const val ALT_SRC = "geohook-route-alt-src"
        const val ALT_LAYER = "geohook-route-alt"
        const val PLACES_SRC = "geohook-places-src"
        const val PLACES_LAYER = "geohook-places"
        const val PLACES_LABEL_LAYER = "geohook-places-label"
        val PLACE_RED = Color.parseColor("#EA4335")
        const val PIN_SRC = "geohook-pin-src"
        const val ACCURACY_LAYER = "geohook-accuracy"
        const val PIN_LAYER = "geohook-pin"
        const val SELECT_SRC = "geohook-select-src"
        const val SELECT_LAYER = "geohook-select"
        const val SELECT_IMAGE = "geohook-select-img"
        const val EQUATOR_M_PER_PX = 156543.03392
        val BLUE = Color.parseColor("#1A66FF")
        const val MAP_TYPE_SATELLITE = 2
        const val MAP_TYPE_TERRAIN = 3
        const val MAP_TYPE_HYBRID = 4
        const val MAP_TYPE_LIGHT = 5
        const val MAP_TYPE_DARK = 6
        const val SAT_SRC = "geohook-sat-src"
        const val SAT_LAYER = "geohook-sat"
        const val SAT_ROADS_LAYER = "geohook-sat-roads"
        const val SAT_PROBE_ZOOM = 16.0
        const val ESRI_IMAGERY =
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
    }
}
