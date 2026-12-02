package io.github.syedtahseen.geohook.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import io.github.syedtahseen.geohook.R

/** Map screen for the "full" flavor: Google Maps. Shared behaviour lives in [BaseMapActivity]. */
class MapActivity : BaseMapActivity(), OnMapReadyCallback, GoogleMap.OnMapClickListener {

    private lateinit var mMap: GoogleMap
    private var mMarker: Marker? = null

    override fun isMarkerHidden(): Boolean = mMarker?.isVisible != true

    override fun placeMarker(latitude: Double, longitude: Double) {
        mMarker?.apply {
            position = LatLng(latitude, longitude)
            isVisible = true
        }
    }

    override fun clearMarker() {
        mMarker?.isVisible = false
    }

    override fun initializeMap() {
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

    override fun onMapReady(googleMap: GoogleMap) {
        mMap = googleMap
        with(mMap) {
            if (ActivityCompat.checkSelfPermission(this@MapActivity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                isMyLocationEnabled = true
            } else {
                ActivityCompat.requestPermissions(this@MapActivity, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 99)
            }
            isTrafficEnabled = true
            uiSettings.isMyLocationButtonEnabled = false
            uiSettings.isZoomControlsEnabled = false
            uiSettings.isCompassEnabled = false
            // keep map controls clear of the search bar / chips (top) and the FAB column (bottom)
            setPadding(
                0,
                resources.getDimensionPixelSize(R.dimen.ds_map_inset_top),
                0,
                resources.getDimensionPixelSize(R.dimen.ds_map_inset_bottom),
            )
            mapType = viewModel.mapType

            lat = viewModel.getLat
            lon = viewModel.getLng
            val saved = LatLng(lat, lon)
            // the marker only shows while a location is actually being set
            mMarker = addMarker(
                MarkerOptions()
                    .position(saved)
                    .draggable(false)
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED))
                    .visible(viewModel.isStarted)
            )
            animateCamera(CameraUpdateFactory.newLatLngZoom(saved, DEFAULT_ZOOM))

            setOnMapClickListener(this@MapActivity)
        }
    }

    override fun onMapClick(latLng: LatLng) {
        mMap.animateCamera(CameraUpdateFactory.newLatLng(latLng))
        selectPosition(latLng.latitude, latLng.longitude)
    }

    override fun applyMapType(type: Int) {
        if (::mMap.isInitialized) mMap.mapType = type
    }

    private companion object {
        const val DEFAULT_ZOOM = 12.0f
    }
}
