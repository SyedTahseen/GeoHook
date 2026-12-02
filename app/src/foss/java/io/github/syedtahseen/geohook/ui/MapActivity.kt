package io.github.syedtahseen.geohook.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import io.github.syedtahseen.geohook.R
import org.maplibre.android.MapLibre
import org.maplibre.android.WellKnownTileServer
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

/** Map screen for the "foss" flavor: MapLibre. Shared behaviour lives in [BaseMapActivity]. */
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
        val key = packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
            .metaData.getString("com.maplibre.AccessToken")
        MapLibre.getInstance(this, key, WellKnownTileServer.Mapbox)
        val mapFragment = SupportMapFragment.newInstance()
        supportFragmentManager.beginTransaction()
            .replace(R.id.map, mapFragment)
            .commit()
        mapFragment.getMapAsync(this)
    }

    private fun styleUrlFor(type: Int): String = when (type) {
        2 -> "mapbox://styles/mapbox/satellite-v9" // Satellite (imagery only)
        3 -> "mapbox://styles/mapbox/outdoors-v12" // Terrain
        4 -> "mapbox://styles/mapbox/satellite-streets-v12" // Hybrid (imagery + labels/roads)
        else -> "mapbox://styles/mapbox/streets-v12"
    }

    private fun hasLocationPermission(): Boolean =
        ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Shows the blue "my location" dot; [trackCamera] also makes the camera follow it. */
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

    override fun applyMapType(type: Int) {
        if (!::mMap.isInitialized) return
        mMap.setStyle(styleUrlFor(type)) { style ->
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

    override fun onMapReady(mapLibreMap: MapLibreMap) {
        mMap = mapLibreMap
        with(mMap) {
            setStyle(styleUrlFor(viewModel.mapType)) { style ->
                if (hasLocationPermission()) {
                    enableLocationComponent(style, trackCamera = true)
                } else {
                    ActivityCompat.requestPermissions(this@MapActivity, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 99)
                }
            }
            uiSettings.setAllGesturesEnabled(true)
            uiSettings.setCompassEnabled(true)
            // margins are in px: derive them from the same dp tokens as the Google map variant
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

            lat = viewModel.getLat
            lon = viewModel.getLng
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
    }
}
