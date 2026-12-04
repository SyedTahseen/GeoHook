package io.github.syedtahseen.geohook.ui

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.LocationSource
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import io.github.syedtahseen.geohook.R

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

    override fun followMap(latitude: Double, longitude: Double) {
        if (!::mMap.isInitialized) return
        mMap.animateCamera(CameraUpdateFactory.newLatLng(LatLng(latitude, longitude)))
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
            mapType = viewModel.mapType

            lat = viewModel.latitude
            lon = viewModel.longitude
            val saved = LatLng(lat, lon)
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
