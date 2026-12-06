package io.github.syedtahseen.geohook.ui

import android.graphics.Color
import android.graphics.RectF
import android.view.View
import androidx.lifecycle.lifecycleScope
import io.github.syedtahseen.geohook.R
import io.github.syedtahseen.geohook.utils.MapPin
import io.github.syedtahseen.geohook.utils.MapTypes
import io.github.syedtahseen.geohook.utils.PrefManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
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
import org.maplibre.geojson.Point
import kotlin.math.cos

class MapActivity : BaseMapActivity(), OnMapReadyCallback, MapLibreMap.OnMapClickListener {

    private lateinit var mMap: MapLibreMap
    private var drawn: LatLng? = null
    private var routePoints: List<Pair<Double, Double>> = emptyList()
    private val glide = MapGraphics.CircleGlide { latitude, longitude -> drawCircle(latitude, longitude) }
    private var pins: List<MapPin> = emptyList()

    override fun showPlaceMarkers(pins: List<MapPin>) {
        this.pins = pins
        mapStyle()?.let { pushPins(it) }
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

    override fun renderCircle(pos: Pair<Double, Double>?, animate: Boolean) {
        glide.cancel()
        if (pos == null) {
            drawn = null
            clearCircleSource()
            return
        }
        val (latitude, longitude) = pos
        updateAccuracyRing(latitude)
        val from = drawn
        val to = LatLng(latitude, longitude)
        if (!animate || from == null || !::mMap.isInitialized || mMap.style == null || from.distanceTo(to) > 500.0) {
            drawCircle(latitude, longitude)
            return
        }
        glide.slide(from.latitude, from.longitude, latitude, longitude)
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
                    PropertyFactory.lineColor(MapGraphics.BLUE),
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
                    PropertyFactory.circleColor(MapGraphics.BLUE),
                    PropertyFactory.circleOpacity(0.15f),
                    PropertyFactory.circleStrokeColor(MapGraphics.BLUE),
                    PropertyFactory.circleStrokeWidth(1f),
                    PropertyFactory.circleStrokeOpacity(0.4f),
                )
            )
            style.addLayer(
                CircleLayer(PIN_LAYER, PIN_SRC).withProperties(
                    PropertyFactory.circleRadius(8f),
                    PropertyFactory.circleColor(MapGraphics.BLUE),
                    PropertyFactory.circleStrokeColor(Color.WHITE),
                    PropertyFactory.circleStrokeWidth(3f),
                )
            )
        }
        if (style.getSource(SELECT_SRC) == null) {
            style.addImage(SELECT_IMAGE, MapGraphics.selectionPin())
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
                    PropertyFactory.circleColor(MapGraphics.PLACE_RED),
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
        pushPins(style)
        pushRoute(style)
        redrawMarkers()
    }

    override fun initializeMap() {
        if (PrefManager.mapType == MapTypes.HYBRID) PrefManager.mapType = MapTypes.SATELLITE
        binding.chipHybrid.visibility = View.GONE
        binding.chipTerrain.setText(R.string.map_type_bright)
        binding.chipLight.visibility = View.VISIBLE
        binding.chipDark.visibility = View.VISIBLE
        MapLibre.getInstance(this)
        val mapFragment = SupportMapFragment.newInstance()
        supportFragmentManager.beginTransaction()
            .replace(R.id.map, mapFragment)
            .commit()
        mapFragment.getMapAsync(this)
    }

    override val maxMapType: Int = MapTypes.DARK
    private var appliedType = MapTypes.DEFAULT

    private fun styleFor(type: Int): Style.Builder = when (type) {
        MapTypes.TERRAIN -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/bright")
        MapTypes.LIGHT -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/positron")
        MapTypes.DARK -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/dark")
        else -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")
    }

    private fun onStyleLoaded(style: Style) {
        if (appliedType !in MapTypes.SATELLITE..MapTypes.DARK) GoogleLook.apply(style, isNightMode())
        if (isSatellite) {
            ensureSatellite(style)
            satProbeBox = null
        }
        ensureOverlay(style)
    }

    private val isSatellite: Boolean
        get() = appliedType == MapTypes.SATELLITE

    private var satMax = SatelliteDepth.BASE_MAX
    private var satProbeBox: DoubleArray? = null
    private var satProbeJob: Job? = null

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

    private fun rebuildSatellite(style: Style) {
        runCatching { style.removeLayer(SAT_ROADS_LAYER) }
        runCatching { style.removeLayer(SAT_LAYER) }
        runCatching { style.removeSource(SAT_SRC) }
        ensureSatellite(style)
    }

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
                ?: return@launch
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

    override fun resetNorth() {
        if (!::mMap.isInitialized) return
        mMap.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder(mMap.cameraPosition).bearing(0.0).tilt(0.0).build()
            )
        )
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
            uiSettings.setCompassEnabled(false)
            val edge = resources.getDimensionPixelSize(R.dimen.ds_screen_edge)
            uiSettings.setLogoEnabled(true)
            uiSettings.setLogoMargins(edge, 0, 0, resources.getDimensionPixelSize(R.dimen.ds_map_logo_bottom))
            uiSettings.setAttributionEnabled(false)

            lat = PrefManager.latitude
            lon = PrefManager.longitude
            placeMarker(lat, lon)
            animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), DEFAULT_ZOOM))

            addOnMapClickListener(this@MapActivity)
            addOnCameraMoveListener { onMapBearingChanged(cameraPosition.bearing) }
            addOnCameraIdleListener {
                onMapBearingChanged(cameraPosition.bearing)
                refreshSatelliteDepth()
            }
        }
    }

    override fun onMapClick(latLng: LatLng): Boolean {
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
        const val PLACES_SRC = "geohook-places-src"
        const val PLACES_LAYER = "geohook-places"
        const val PLACES_LABEL_LAYER = "geohook-places-label"
        const val PIN_SRC = "geohook-pin-src"
        const val ACCURACY_LAYER = "geohook-accuracy"
        const val PIN_LAYER = "geohook-pin"
        const val SELECT_SRC = "geohook-select-src"
        const val SELECT_LAYER = "geohook-select"
        const val SELECT_IMAGE = "geohook-select-img"
        const val EQUATOR_M_PER_PX = 156543.03392
        const val SAT_SRC = "geohook-sat-src"
        const val SAT_LAYER = "geohook-sat"
        const val SAT_ROADS_LAYER = "geohook-sat-roads"
        const val SAT_PROBE_ZOOM = 16.0
        const val ESRI_IMAGERY =
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
    }
}
