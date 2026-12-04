package io.github.syedtahseen.geohook.ui

import io.github.syedtahseen.geohook.R
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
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

class MapActivity : BaseMapActivity(), OnMapReadyCallback, MapLibreMap.OnMapClickListener {

    private lateinit var mMap: MapLibreMap
    private var mMarker: Marker? = null

    override fun isMarkerHidden(): Boolean = mMarker == null

    override fun placeMarker(latitude: Double, longitude: Double) {
        if (!::mMap.isInitialized) return
        val position = LatLng(latitude, longitude)
        val marker = mMarker
        if (marker == null) {
            mMarker = mMap.addMarker(MarkerOptions().position(position))
        } else {
            marker.position = position
        }
    }

    override fun clearMarker() {
        mMarker?.remove()
        mMarker = null
    }

    override fun initializeMap() {
        MapLibre.getInstance(this)
        val mapFragment = SupportMapFragment.newInstance()
        supportFragmentManager.beginTransaction()
            .replace(R.id.map, mapFragment)
            .commit()
        mapFragment.getMapAsync(this)
    }

    private fun styleFor(type: Int): Style.Builder = when (type) {
        MAP_TYPE_SATELLITE, MAP_TYPE_HYBRID -> Style.Builder().fromJson(rasterStyle(ESRI_IMAGERY, "Esri"))
        MAP_TYPE_TERRAIN -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/bright")
        else -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")
    }

    private fun rasterStyle(tiles: String, attribution: String): String = """
        {"version":8,
         "sources":{"r":{"type":"raster","tiles":["$tiles"],"tileSize":256,"maxzoom":19,"attribution":"$attribution"}},
         "layers":[{"id":"r","type":"raster","source":"r"}]}
    """.trimIndent()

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
        mMap.setStyle(styleFor(type)) { style ->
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
        mMap.animateCamera(CameraUpdateFactory.newLatLng(LatLng(latitude, longitude)))
    }

    override fun onMapReady(mapLibreMap: MapLibreMap) {
        mMap = mapLibreMap
        with(mMap) {
            setStyle(styleFor(viewModel.mapType)) { style ->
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
        }
    }

    override fun onMapClick(latLng: LatLng): Boolean {
        mMap.animateCamera(CameraUpdateFactory.newLatLng(latLng))
        selectPosition(latLng.latitude, latLng.longitude)
        return true
    }

    private companion object {
        const val DEFAULT_ZOOM = 12.0
        const val MAP_TYPE_SATELLITE = 2
        const val MAP_TYPE_TERRAIN = 3
        const val MAP_TYPE_HYBRID = 4
        const val ESRI_IMAGERY =
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
    }
}
