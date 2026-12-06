package io.github.syedtahseen.geohook.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import dagger.hilt.android.AndroidEntryPoint
import io.github.syedtahseen.geohook.R
import io.github.syedtahseen.geohook.adapter.FavListAdapter
import io.github.syedtahseen.geohook.databinding.ActivityMapBinding
import io.github.syedtahseen.geohook.room.Favorite
import io.github.syedtahseen.geohook.ui.design.DsEnter
import io.github.syedtahseen.geohook.ui.design.dsHide
import io.github.syedtahseen.geohook.ui.design.dsPressable
import io.github.syedtahseen.geohook.ui.design.dsShow
import io.github.syedtahseen.geohook.ui.viewmodel.MainViewModel
import io.github.syedtahseen.geohook.update.UpdateChecker
import io.github.syedtahseen.geohook.utils.JoystickService
import io.github.syedtahseen.geohook.utils.MapLinkParser
import io.github.syedtahseen.geohook.utils.MapPin
import io.github.syedtahseen.geohook.utils.OverpassSearch
import io.github.syedtahseen.geohook.utils.PlaceCategories
import io.github.syedtahseen.geohook.utils.RoutePlanner
import io.github.syedtahseen.geohook.utils.GoogleSuggest
import io.github.syedtahseen.geohook.utils.NominatimGeocoder
import io.github.syedtahseen.geohook.utils.PhotonGeocoder
import io.github.syedtahseen.geohook.utils.NotificationsChannel
import io.github.syedtahseen.geohook.utils.PrefManager
import io.github.syedtahseen.geohook.utils.RouteService
import io.github.syedtahseen.geohook.utils.RouteState
import io.github.syedtahseen.geohook.utils.RouteStatus
import io.github.syedtahseen.geohook.utils.TravelMode
import io.github.syedtahseen.geohook.utils.ext.PendingMessage
import io.github.syedtahseen.geohook.utils.ext.createStyled
import io.github.syedtahseen.geohook.utils.ext.formatCoordinates
import io.github.syedtahseen.geohook.utils.ext.formatDistance
import io.github.syedtahseen.geohook.utils.ext.formatDuration
import io.github.syedtahseen.geohook.utils.ext.getAddress
import io.github.syedtahseen.geohook.utils.ext.isNetworkConnected
import io.github.syedtahseen.geohook.utils.ext.showStyled
import io.github.syedtahseen.geohook.utils.ext.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
import java.util.Locale
import kotlin.math.abs

@AndroidEntryPoint
abstract class BaseMapActivity : AppCompatActivity() {
    protected var lat: Double = PrefManager.latitude
    protected var lon: Double = PrefManager.longitude
    protected val viewModel by viewModels<MainViewModel>()
    protected val binding by lazy { ActivityMapBinding.inflate(layoutInflater) }

    private val notificationsChannel by lazy { NotificationsChannel() }
    private val favListAdapter = FavListAdapter()
    private var xposedDialog: AlertDialog? = null
    private var updateDialog: AlertDialog? = null
    private val fusedLocationClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(this)
    }

    protected abstract fun initializeMap()

    protected abstract fun moveMapToNewLocation()

    protected abstract fun followMap(latitude: Double, longitude: Double)

    /** Draws the pin for the tapped spot at [pos] (latitude, longitude), or removes it when null. */
    protected abstract fun renderSelected(pos: Pair<Double, Double>?)

    /**
     * Draws the blue active-location circle with its accuracy ring at [pos], or removes it when
     * null. With [animate] the flavor may slide from where the circle was drawn last.
     */
    protected abstract fun renderCircle(pos: Pair<Double, Double>?, animate: Boolean)

    protected open fun applyMapType(type: Int) {}

    /** The highest map type this flavor offers (the FOSS build adds Light and Dark). */
    protected open val maxMapType: Int = 4

    /** Draws the line the running route follows, or removes it when [points] is empty. */
    protected open fun showRoutePath(points: List<Pair<Double, Double>>) {}

    // What the map shows. [selectedPos] is the tapped spot (a pin); [circlePos] is where GeoHook
    // is spoofing (the blue circle). The two decisions live here once, the flavors only draw.
    private var selectedPos: Pair<Double, Double>? = null
    private var circlePos: Pair<Double, Double>? = null

    protected fun isMarkerHidden(): Boolean = selectedPos == null && circlePos == null

    /** Shows [latitude], [longitude] as the circle when it is the active location, else as a pin. */
    protected fun placeMarker(latitude: Double, longitude: Double) {
        val here = latitude to longitude
        if (isApplied(latitude, longitude)) {
            selectedPos = null
            circlePos = here
        } else {
            selectedPos = here
            circlePos = if (PrefManager.isStarted) PrefManager.latitude to PrefManager.longitude else null
        }
        redrawMarkers()
    }

    /** Moves the circle to a new spot during a route; maps may animate it. */
    protected fun glideMarker(latitude: Double, longitude: Double) {
        selectedPos = null
        circlePos = latitude to longitude
        renderSelected(null)
        renderCircle(circlePos, animate = true)
    }

    protected fun clearMarker() {
        selectedPos = null
        circlePos = null
        redrawMarkers()
    }

    /** Draws the current state again, e.g. after a map style reload dropped the overlays. */
    protected fun redrawMarkers() {
        renderSelected(selectedPos)
        renderCircle(circlePos, animate = false)
    }

    /** Is the spoofed location set to exactly this spot? Compared to about a centimetre. */
    private fun isApplied(latitude: Double, longitude: Double): Boolean =
        PrefManager.isStarted &&
            abs(PrefManager.latitude - latitude) < APPLIED_EPSILON &&
            abs(PrefManager.longitude - longitude) < APPLIED_EPSILON

    /** The accuracy GeoHook reports, in metres, drawn as the ring round the circle. */
    protected fun accuracyMeters(): Double =
        PrefManager.accuracy?.toFloatOrNull()?.toDouble()?.coerceAtLeast(1.0) ?: 10.0

    /** Draws category search results as pins; an empty list removes them. */
    protected open fun showPlaceMarkers(pins: List<MapPin>) {}

    /** Draws the routes not picked in the preview in grey; an empty list removes them. */
    protected open fun showRouteAlternates(routes: List<List<Pair<Double, Double>>>) {}

    /** Frames [points] on the map. */
    protected open fun fitRoute(points: List<Pair<Double, Double>>) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))

        setContentView(binding.root)
        initializeMap()
        checkModuleEnabled()
        checkUpdates()
        setupNavView(savedInstanceState?.getInt(STATE_TAB, R.id.nav_explore) ?: R.id.nav_explore)
        setupButtons()
        viewModel.response.observe(this) {
            showToast(getString(if (it == MainViewModel.SAVE_FAILED) R.string.cant_save else R.string.place_saved))
        }
        if (PrefManager.isJoystickEnabled) {
            startService(Intent(this, JoystickService::class.java))
        }
        binding.root.post { PendingMessage.consume(this) }
    }

    private fun setupNavView(savedTab: Int) {
        ViewCompat.setOnApplyWindowInsetsListener(binding.mapContainer.map) { _, windowInsets ->
            val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val topInset = bars.top
            val bottomInset = bars.bottom
            val extraTop = resources.getDimensionPixelSize(R.dimen.ds_space_8)
            binding.topBar.setPadding(0, topInset + extraTop, 0, 0)
            binding.youPanel.setPadding(0, topInset + extraTop, 0, 0)
            binding.settingsPanel.setPadding(0, topInset + extraTop, 0, 0)
            binding.routePanel.setPadding(0, topInset + extraTop, 0, 0)
            binding.bottomNav.setPadding(0, 0, 0, bottomInset)
            WindowInsetsCompat.CONSUMED
        }

        setupMapTypeChips()
        setupBottomNav(savedTab)
        setupYouPanel()
        setupRoutePanel()
        setupPressFeedback()

        binding.search.searchBox.setOnEditorActionListener { v, actionId, _ ->
            if (actionId != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            hideSuggestions()
            val input = v.text.toString().trim()
            if (input.isNotEmpty()) search(input)
            true
        }

        setupSearchSuggestions()
    }

    private fun setupButtons() {
        binding.addfavorite.setOnClickListener { addFavoriteDialog() }
        binding.getlocation.setOnClickListener { getLastLocation() }
        binding.moveButton.setOnClickListener { moveActiveLocation() }

        if (viewModel.isStarted) {
            binding.startButton.visibility = View.GONE
            binding.stopButton.visibility = View.VISIBLE
        }

        binding.startButton.setOnClickListener {
            val latitude = lat
            val longitude = lon
            viewModel.update(true, latitude, longitude)
            Timber.tag("Location").i("Spoofing started at %.6f, %.6f", latitude, longitude)
            placeMarker(latitude, longitude)
            moveMapToNewLocation()
            binding.startButton.dsHide(enter = DsEnter.POP)
            binding.stopButton.dsShow(enter = DsEnter.POP)
            notifyLocationSet(latitude, longitude)
            showToast(getString(R.string.location_set))
        }
        binding.stopButton.setOnClickListener {
            if (RouteService.running) RouteService.stop(this)
            viewModel.update(false, lat, lon)
            Timber.tag("Location").i("Spoofing stopped")
            clearMarker()
            hideMoveButton()
            binding.stopButton.dsHide(enter = DsEnter.POP)
            binding.startButton.dsShow(enter = DsEnter.POP)
            cancelNotification()
            showToast(getString(R.string.location_unset))
        }
    }

    private val modeButtons = mapOf(
        TravelMode.WALK to R.id.modeWalk,
        TravelMode.BIKE to R.id.modeBike,
        TravelMode.CAR to R.id.modeCar,
    )

    private fun selectedMode(): TravelMode =
        modeButtons.entries.firstOrNull { it.value == binding.routeMode.checkedButtonId }?.key ?: TravelMode.CAR

    private var pickTarget: EditText? = null
    private var pickTapped = false
    private var followRoute = RouteService.running

    private fun setupRoutePanel() {
        binding.routeStart.setText(PrefManager.routeStart)
        binding.routeEnd.setText(PrefManager.routeEnd)
        binding.routeSpeed.setText(PrefManager.routeSpeed)
        binding.routeRoads.isChecked = PrefManager.routeFollowRoads
        binding.routeLoop.isChecked = PrefManager.routeLoop
        binding.routeStart.doAfterTextChanged { PrefManager.routeStart = it.toString() }
        binding.routeEnd.doAfterTextChanged { PrefManager.routeEnd = it.toString() }
        binding.routeSpeed.doAfterTextChanged { PrefManager.routeSpeed = it.toString() }
        binding.routeRoads.setOnCheckedChangeListener { _, checked -> PrefManager.routeFollowRoads = checked }
        binding.routeLoop.setOnCheckedChangeListener { _, checked -> PrefManager.routeLoop = checked }

        var currentMode = PrefManager.routeMode
        binding.routeMode.check(modeButtons.getValue(currentMode))
        binding.routeMode.addOnButtonCheckedListener { _, _, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val newMode = selectedMode()
            val typed = binding.routeSpeed.text.toString().trim()
            if (typed.isEmpty() || typed == currentMode.defaultSpeedKmh) {
                binding.routeSpeed.setText(newMode.defaultSpeedKmh)
            }
            currentMode = newMode
            PrefManager.routeMode = newMode
        }

        binding.routeStartPin.setOnClickListener { startPicking(binding.routeStart, R.string.route_pick_start) }
        binding.routeEndPin.setOnClickListener { startPicking(binding.routeEnd, R.string.route_pick_end) }
        binding.pickConfirm.setOnClickListener { confirmPicking() }
        binding.pickCancel.setOnClickListener {
            endPicking()
            binding.bottomNav.selectedItemId = R.id.nav_route
        }

        binding.routeToggle.dsPressable()
        binding.routeToggle.setOnClickListener { toggleRoute() }
        binding.routePreview.dsPressable()
        binding.routePreview.setOnClickListener { previewRoutes() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { RouteService.state.collect { renderRoute(it) } }
                launch { RouteService.path.collect { showRoutePath(it) } }
            }
        }
    }

    private var previewJob: Job? = null

    /** Fetches the routes between the two fields, draws them and lets the user pick one. */
    private fun previewRoutes() {
        if (RouteService.running) {
            showToast(getString(R.string.route_preview_busy))
            return
        }
        val start = parseCoordinates(binding.routeStart.text.toString().trim())
        val end = parseCoordinates(binding.routeEnd.text.toString().trim())
        if (start == null || end == null) {
            showToast(getString(R.string.route_invalid))
            return
        }
        if (!isNetworkConnected()) {
            showToast(getString(R.string.no_internet))
            return
        }
        val mode = selectedMode()
        val speedKmh = binding.routeSpeed.text.toString().trim().toDoubleOrNull()?.takeIf { it > 0.0 }
        previewJob?.cancel()
        binding.routePreview.isEnabled = false
        previewJob = lifecycleScope.launch {
            val options = withContext(Dispatchers.IO) { RoutePlanner.fetch(start, end, mode) }
            binding.routePreview.isEnabled = true
            if (options.isEmpty()) {
                showToast(getString(R.string.route_preview_failed))
                return@launch
            }
            showRouteOptions(start, end, mode, options, speedKmh)
        }
    }

    private fun showRouteOptions(
        start: Pair<Double, Double>,
        end: Pair<Double, Double>,
        mode: TravelMode,
        options: List<RoutePlanner.Option>,
        speedKmh: Double?,
    ) {
        var selected = 0
        fun draw() {
            showRoutePath(options[selected].points)
            showRouteAlternates(options.filterIndexed { i, _ -> i != selected }.map { it.points })
        }
        fun clear() {
            showRoutePath(emptyList())
            showRouteAlternates(emptyList())
        }
        draw()
        fitRoute(options[0].points)
        val labels = options.mapIndexed { i, o ->
            // The trip runs at the speed set in the panel, not at the router's own road speeds.
            val seconds = if (speedKmh != null) o.meters / (speedKmh / 3.6) else o.seconds
            getString(R.string.route_option, i + 1, formatDuration(seconds), formatDistance(o.meters))
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.route_preview_title)
            .setSingleChoiceItems(labels, 0) { _, which ->
                selected = which
                draw()
            }
            .setPositiveButton(R.string.route_use) { _, _ ->
                RoutePlanner.remember(RoutePlanner.key(start, end, mode), options[selected])
                showRouteAlternates(emptyList())
                showToast(getString(R.string.route_chosen))
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> clear() }
            .setOnCancelListener { clear() }
            .show()
    }

    private fun toggleRoute() {
        if (RouteService.running) {
            RouteService.stop(this)
            showToast(getString(R.string.route_stopped))
            return
        }
        val start = parseCoordinates(binding.routeStart.text.toString().trim())
        val end = parseCoordinates(binding.routeEnd.text.toString().trim())
        val speed = binding.routeSpeed.text.toString().trim().toDoubleOrNull()
        if (start == null || end == null || speed == null || speed <= 0.0) {
            showToast(getString(R.string.route_invalid))
            return
        }
        RouteService.start(
            this, start, end, speed,
            binding.routeRoads.isChecked, binding.routeLoop.isChecked, selectedMode()
        )
        lat = start.first
        lon = start.second
        followRoute = true
        placeMarker(lat, lon)
        moveMapToNewLocation()
        binding.startButton.visibility = View.GONE
        binding.stopButton.visibility = View.VISIBLE
        showToast(getString(R.string.route_started))
    }

    private fun startPicking(target: EditText, message: Int) {
        pickTarget = target
        // A pin or circle that is already on the map counts as a choice, so Confirm works
        // right away; tapping the map just moves it.
        pickTapped = !isMarkerHidden()
        binding.pickText.setText(message)
        binding.pickBar.dsShow()
        binding.bottomNav.selectedItemId = R.id.nav_explore
        binding.pickBar.bringToFront()
    }

    private fun confirmPicking() {
        val target = pickTarget ?: return
        if (!pickTapped || isMarkerHidden()) {
            showToast(getString(R.string.route_pick_tap))
            return
        }
        target.setText(formatCoordinates(lat, lon))
        endPicking()
        binding.bottomNav.selectedItemId = R.id.nav_route
    }

    private fun endPicking() {
        pickTarget = null
        pickTapped = false
        binding.pickBar.dsHide()
    }

    private fun followRoutePosition(state: RouteState) {
        if (!followRoute) return
        if (state.status != RouteStatus.MOVING && state.status != RouteStatus.FINISHED) return
        lat = state.lat
        lon = state.lon
        glideMarker(lat, lon)
        followMap(lat, lon)
    }

    private fun renderRoute(state: RouteState) {
        followRoutePosition(state)
        val none = getString(R.string.route_none)
        val idle = state.status == RouteStatus.IDLE || state.status == RouteStatus.LOADING
        val active = state.status == RouteStatus.MOVING || state.status == RouteStatus.LOADING

        val background = ContextCompat.getColor(this, if (active) R.color.ds_danger else R.color.ds_primary)
        val foreground = ContextCompat.getColor(this, if (active) R.color.ds_on_danger else R.color.ds_on_primary)
        binding.routeToggle.apply {
            setText(if (active) R.string.route_stop_travel else R.string.route_begin)
            setIconResource(if (active) R.drawable.ic_stop else R.drawable.ic_play)
            backgroundTintList = ColorStateList.valueOf(background)
            setTextColor(foreground)
            iconTint = ColorStateList.valueOf(foreground)
        }

        binding.routeStatus.setText(
            when (state.status) {
                RouteStatus.IDLE -> R.string.route_status_idle
                RouteStatus.LOADING -> R.string.route_status_loading
                RouteStatus.MOVING ->
                    if (state.forward) R.string.route_status_moving else R.string.route_status_moving_back
                RouteStatus.FINISHED -> R.string.route_status_finished
            }
        )
        binding.routeProgress.isIndeterminate = state.status == RouteStatus.LOADING
        if (state.status != RouteStatus.LOADING) {
            val fraction = if (state.totalMeters > 0) state.travelledMeters / state.totalMeters else 0.0
            val shown = if (state.forward) fraction else 1.0 - fraction
            binding.routeProgress.setProgressCompat((shown.coerceIn(0.0, 1.0) * 1000).toInt(), true)
        }

        val details = listOf(
            binding.routeDistance, binding.routeRemaining, binding.routeEta,
            binding.routeSpeedNow, binding.routePosition, binding.routePathType
        )
        if (idle || state.totalMeters <= 0.0) {
            details.forEach { it.text = none }
            return
        }
        val remaining = if (state.forward) state.totalMeters - state.travelledMeters else state.travelledMeters
        binding.routeDistance.text = "${formatDistance(state.travelledMeters)} / ${formatDistance(state.totalMeters)}"
        binding.routeRemaining.text = formatDistance(remaining)
        binding.routeEta.text =
            if (state.status == RouteStatus.MOVING) formatDuration(remaining / (state.targetKmh / 3.6)) else none
        binding.routeSpeedNow.text = String.format(Locale.US, "%.1f km/h", state.speedKmh)
        binding.routePosition.text = formatCoordinates(state.lat, state.lon)
        binding.routePathType.setText(if (state.straightLine) R.string.route_mode_straight else R.string.route_mode_roads)
    }

    private fun search(input: String) {
        // Coordinates and links that already carry them need no network.
        val direct = parseCoordinates(input) ?: MapLinkParser.parse(input)
        if (direct == null && !isNetworkConnected()) {
            showToast(getString(R.string.no_internet))
            return
        }
        lifecycleScope.launch {
            val progress = binding.search.searchProgress
            progress.visibility = View.VISIBLE
            val result = when {
                direct != null -> SearchResult.Found(direct.first, direct.second)
                MapLinkParser.looksLikeLink(input) -> resolveLink(input)
                else -> geocodeSearch(input)
            }
            progress.visibility = View.GONE
            when (result) {
                is SearchResult.Found -> {
                    lat = result.lat
                    lon = result.lon
                    moveMapToNewLocation()
                    offerMoveWhileActive()
                }
                is SearchResult.Failed -> showToast(result.message)
            }
        }
    }

    private suspend fun resolveLink(input: String): SearchResult {
        if (MapLinkParser.isShortLink(input)) {
            val finalUrl = withContext(Dispatchers.IO) { MapLinkParser.resolve(input) }
            MapLinkParser.parse(finalUrl.orEmpty())?.let { return SearchResult.Found(it.first, it.second) }
            MapLinkParser.placeName(finalUrl.orEmpty())?.let { return geocodeSearch(it) }
            return SearchResult.Failed(getString(R.string.address_not_found))
        }
        // A link with a place name but no coordinates: look the name up.
        val name = MapLinkParser.placeName(input) ?: return SearchResult.Failed(getString(R.string.address_not_found))
        return geocodeSearch(name)
    }

    private suspend fun geocodeSearch(address: String): SearchResult = withContext(Dispatchers.IO) {
        // "pharmacy near me": the nearest match around the map centre, from OpenStreetMap.
        PlaceCategories.match(address)?.let { category ->
            OverpassSearch.search(category, lat, lon)?.firstOrNull()?.let {
                return@withContext SearchResult.Found(it.lat, it.lon)
            }
        }
        GoogleSuggest.suggest(address, lat, lon, PhotonGeocoder.looksLikeAddress(address))?.firstOrNull()?.let {
            return@withContext SearchResult.Found(it.lat, it.lon)
        }
        var hits: List<PhotonGeocoder.Hit>? = if (PhotonGeocoder.looksLikeAddress(address)) PhotonGeocoder.search(address, lat, lon, 1, hardBox = true) else null
        hits?.firstOrNull()?.let { return@withContext SearchResult.Found(it.lat, it.lon) }
        hits = PhotonGeocoder.search(address, lat, lon, 1)
        hits?.firstOrNull()?.let { return@withContext SearchResult.Found(it.lat, it.lon) }
        // Photon found nothing: OpenStreetMap's Nominatim is better at exact house numbers.
        val osm = NominatimGeocoder.search(address, lat, lon, 1)
        osm?.firstOrNull()?.let { return@withContext SearchResult.Found(it.lat, it.lon) }
        val unreachable = hits == null && osm == null
        // Still nothing: try the phone's own geocoder if it has one.
        try {
            @Suppress("DEPRECATION")
            val match = Geocoder(this@BaseMapActivity).getFromLocationName(address, 1)?.firstOrNull()
            if (match != null) SearchResult.Found(match.latitude, match.longitude)
            else SearchResult.Failed(getString(if (unreachable) R.string.no_internet else R.string.address_not_found))
        } catch (e: IOException) {
            Timber.tag("Search").w(e, "Geocoding failed for '%s'", address)
            SearchResult.Failed(getString(R.string.no_internet))
        } catch (e: IllegalArgumentException) {
            SearchResult.Failed(getString(R.string.address_not_found))
        }
    }

    private sealed interface SearchResult {
        data class Found(val lat: Double, val lon: Double) : SearchResult
        data class Failed(val message: String) : SearchResult
    }

    private fun setupPressFeedback() {
        mapTypeChips.values.forEach { it.dsPressable() }
        listOf(
            binding.addfavorite,
            binding.getlocation,
            binding.startButton,
            binding.stopButton,
            binding.sortButton,
        ).forEach { it.dsPressable() }
    }

    private data class Suggestion(val title: String, val subtitle: String, val lat: Double, val lon: Double)

    private var suggestionJob: Job? = null
    private var suppressSuggestions = false
    private var pinsShown = false

    private fun setupSearchSuggestions() {
        val box = binding.search.searchBox
        box.doAfterTextChanged { text ->
            if (suppressSuggestions) return@doAfterTextChanged
            val query = text?.toString()?.trim().orEmpty()
            suggestionJob?.cancel()
            if (query.isEmpty() && pinsShown) {
                pinsShown = false
                showPlaceMarkers(emptyList())
            }
            if (query.length < 3 || COORDINATE_REGEX.matches(query) || MapLinkParser.looksLikeLink(query)) {
                hideSuggestions()
                return@doAfterTextChanged
            }
            suggestionJob = lifecycleScope.launch {
                delay(SUGGESTION_DEBOUNCE_MS)
                val results = fetchSuggestions(query)
                if (results.isEmpty()) hideSuggestions() else showSuggestions(results)
            }
        }
        box.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) hideSuggestions() }
    }

    private suspend fun fetchSuggestions(query: String): List<Suggestion> = withContext(Dispatchers.IO) {
        if (!isNetworkConnected()) return@withContext emptyList()
        val category = PlaceCategories.match(query)
        val places = category?.let { OverpassSearch.search(it, lat, lon)?.take(CATEGORY_RESULTS) }.orEmpty()
        withContext(Dispatchers.Main) {
            if (places.isNotEmpty() || pinsShown) {
                pinsShown = places.isNotEmpty()
                showPlaceMarkers(places.map { MapPin(it.name, it.lat, it.lon) })
            }
        }
        val nearby = places.map { Suggestion(it.name, it.detail, it.lat, it.lon) }
        val limit = if (nearby.isEmpty()) 5 else 2
        val addressLike = PhotonGeocoder.looksLikeAddress(query)
        // Google's own autocomplete leads, as in Vela: it knows addresses and businesses that
        // OpenStreetMap does not. Photon fills in behind it, and covers for it when it is down.
        val google = GoogleSuggest.suggest(query, lat, lon, addressLike).orEmpty().take(limit)
        val photonLimit = if (google.isEmpty()) limit else (limit - google.size).coerceAtLeast(0)
        var photonHits: List<PhotonGeocoder.Hit>? = null
        if (photonLimit > 0) {
            // Address-shaped text gets the local box first, then the normal ranked search fills up.
            val local = if (addressLike) PhotonGeocoder.search(query, lat, lon, photonLimit, hardBox = true) else null
            val ranked = if (local == null || local.size < photonLimit) PhotonGeocoder.search(query, lat, lon, photonLimit) else null
            photonHits = if (local == null && ranked == null) null else (local.orEmpty() + ranked.orEmpty()).take(photonLimit)
        }
        val fromNetwork = (google + photonHits.orEmpty())
            .distinctBy { it.title.lowercase() + "|" + "%.3f,%.3f".format(it.lat, it.lon) }
            .map { Suggestion(it.title, it.subtitle, it.lat, it.lon) }
        // Nothing from either: the phone's own geocoder gets a go too.
        (nearby + fromNetwork).ifEmpty { geocoderSuggestions(query) }
    }

    /** Fallback for when Photon cannot be reached. */
    private fun geocoderSuggestions(query: String): List<Suggestion> {
        if (!Geocoder.isPresent()) return emptyList()
        return try {
            @Suppress("DEPRECATION")
            val list: List<Address> = Geocoder(this@BaseMapActivity).getFromLocationName(query, 5) ?: emptyList()
            list.mapNotNull { a ->
                val line = a.getAddressLine(0) ?: return@mapNotNull null
                val title = a.featureName?.takeIf { it.isNotBlank() && !it.matches(Regex("\\d+")) }
                    ?: line.substringBefore(",")
                val subtitle = if (line.startsWith(title)) line.removePrefix(title).trimStart(',', ' ') else line
                Suggestion(title, subtitle, a.latitude, a.longitude)
            }.distinctBy { it.title + it.subtitle }
        } catch (e: IOException) {
            Timber.tag("Search").w(e, "Suggestion lookup failed")
            emptyList()
        } catch (e: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun showSuggestions(items: List<Suggestion>) {
        val card = binding.suggestionsCard
        card.removeAllViews()
        items.forEach { sug ->
            val row = layoutInflater.inflate(R.layout.item_suggestion, card, false)
            row.findViewById<TextView>(R.id.suggestion_title).text = sug.title
            row.findViewById<TextView>(R.id.suggestion_subtitle).apply {
                text = sug.subtitle
                visibility = if (sug.subtitle.isEmpty()) View.GONE else View.VISIBLE
            }
            row.setOnClickListener { onSuggestionSelected(sug) }
            card.addView(row)
        }
        card.dsShow()
    }

    private fun hideSuggestions() {
        suggestionJob?.cancel()
        binding.suggestionsCard.dsHide()
    }

    private fun setSearchText(text: String) {
        hideSuggestions()
        val box = binding.search.searchBox
        suppressSuggestions = true
        box.setText(text)
        box.setSelection(box.text.length)
        suppressSuggestions = false
        box.clearFocus()
        hideKeyboard(box)
    }

    private fun hideKeyboard(view: View) {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun offerMoveWhileActive() {
        val differs = abs(viewModel.latitude - lat) >= SAME_SPOT_EPS ||
            abs(viewModel.longitude - lon) >= SAME_SPOT_EPS
        val show = viewModel.isStarted && !RouteService.running && pickTarget == null && differs
        if (show) binding.moveButton.dsShow(enter = DsEnter.POP) else hideMoveButton()
    }

    private fun hideMoveButton() {
        if (binding.moveButton.visibility == View.VISIBLE) binding.moveButton.dsHide(enter = DsEnter.POP)
    }

    private fun moveActiveLocation() {
        val targetLat = lat
        val targetLon = lon

        viewModel.update(true, targetLat, targetLon)
        placeMarker(targetLat, targetLon)
        hideMoveButton()
        notifyLocationSet(targetLat, targetLon)
        showToast(getString(R.string.location_moved))
    }

    protected fun selectPosition(latitude: Double, longitude: Double) {
        followRoute = false
        pickTapped = true
        lat = latitude
        lon = longitude
        placeMarker(latitude, longitude)
        setSearchText(formatCoordinates(latitude, longitude))
        offerMoveWhileActive()
    }

    private fun onSuggestionSelected(sug: Suggestion) {
        setSearchText(sug.title)
        lat = sug.lat
        lon = sug.lon
        moveMapToNewLocation()
        offerMoveWhileActive()
    }

    private val mapTypeChips by lazy {
        mapOf(
            1 to binding.chipDefault,
            2 to binding.chipSatellite,
            3 to binding.chipTerrain,
            4 to binding.chipHybrid,
            5 to binding.chipLight,
            6 to binding.chipDark
        )
    }
    private var shownMapType = -1

    private fun setupMapTypeChips() {
        mapTypeChips.forEach { (type, chip) ->
            chip.setOnClickListener {
                PrefManager.mapType = type
                syncMapType()
            }
        }
        syncMapType()
    }

    private fun syncMapType() {
        val type = PrefManager.mapType.coerceIn(1, maxMapType)
        mapTypeChips.forEach { (t, chip) -> chip.isSelected = (t == type) }
        if (type != shownMapType) {
            shownMapType = type
            applyMapType(type)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, binding.bottomNav.selectedItemId)
    }

    protected fun isNightMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun updateSystemBarIcons(tabId: Int) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val onMap = tabId == R.id.nav_explore
        controller.isAppearanceLightStatusBars = !onMap && !isNightMode()
        controller.isAppearanceLightNavigationBars = !isNightMode()
    }

    private var tabsReady = false

    private fun showTab(tabId: Int) {
        updateSystemBarIcons(tabId)
        if (tabId != R.id.nav_explore && pickTarget != null) endPicking()
        val animate = tabsReady
        tabsReady = true

        val panels = listOf(binding.youPanel, binding.settingsPanel, binding.routePanel)
        val target = when (tabId) {
            R.id.nav_you -> binding.youPanel
            R.id.nav_settings -> binding.settingsPanel
            R.id.nav_route -> binding.routePanel
            else -> null
        }
        if (target != null) {
            target.bringToFront()
            target.dsShow(animate) { panels.filter { it !== target }.forEach { it.dsHide(animate = false) } }
        } else {
            panels.forEach { it.dsHide(animate) }
        }
        if (tabId != R.id.nav_explore) {
            hideKeyboard(binding.root)
        }
    }

    private fun setupBottomNav(savedTab: Int) {
        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_explore, R.id.nav_route, R.id.nav_you, R.id.nav_settings -> {
                    showTab(item.itemId)
                    true
                }
                else -> false
            }
        }
        binding.bottomNav.selectedItemId = if (savedTab == R.id.nav_you || savedTab == R.id.nav_settings || savedTab == R.id.nav_route) savedTab else R.id.nav_explore
    }

    companion object {
        private const val STATE_TAB = "selected_tab"
        private const val SAME_SPOT_EPS = 5e-5
        private const val SUGGESTION_DEBOUNCE_MS = 400L
        private const val CATEGORY_RESULTS = 6
        private const val APPLIED_EPSILON = 1e-7
        private const val PERMISSION_ID = 42
        private val LOCATION_PERMISSIONS =
            arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        private val COORDINATE_REGEX = Regex("[-+]?\\d{1,3}([.]\\d+)?, *[-+]?\\d{1,3}([.]\\d+)?")

        private fun parseCoordinates(text: String): Pair<Double, Double>? {
            if (!COORDINATE_REGEX.matches(text)) return null
            val (latitude, longitude) = text.split(",").map { it.trim().toDouble() }
            return if (latitude in -90.0..90.0 && longitude in -180.0..180.0) latitude to longitude else null
        }
    }

    private fun checkModuleEnabled() {
        viewModel.isXposed.observe(this) { isXposed ->
            xposedDialog?.dismiss()
            xposedDialog = null
            if (!isXposed) {
                xposedDialog = MaterialAlertDialogBuilder(this).run {
                    setTitle(R.string.error_xposed_module_missing)
                    setMessage(R.string.error_xposed_module_missing_desc)
                    setCancelable(true)
                    showStyled()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.updateXposedState()
        if (shownMapType != -1) syncMapType()
    }

    private fun addFavoriteDialog() {
        if (isMarkerHidden()) {
            showToast(getString(R.string.location_not_select))
            return
        }
        val saveLat = lat
        val saveLon = lon
        val coords = formatCoordinates(saveLat, saveLon)
        val view = layoutInflater.inflate(R.layout.dialog_save_place, null)
        val editText = view.findViewById<EditText>(R.id.search_edittxt)
        view.findViewById<TextView>(R.id.coordsText).text = coords
        val copyButton = view.findViewById<ImageView>(R.id.copyCoords)
        val revertCopyIcon = Runnable { copyButton.setImageResource(R.drawable.ic_copy) }
        copyButton.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("coordinates", coords))
            copyButton.setImageResource(R.drawable.ic_check)
            copyButton.announceForAccessibility(getString(R.string.coordinates_copied))
            copyButton.removeCallbacks(revertCopyIcon)
            copyButton.postDelayed(revertCopyIcon, resources.getInteger(R.integer.ds_motion_confirm).toLong())
        }
        val saveDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.add_fav_dialog_title)
            .setView(view)
            .setPositiveButton(R.string.dialog_button_save) { _, _ ->
                val name = editText.text.toString().trim().ifEmpty { coords }
                viewModel.storeFavorite(name, saveLat, saveLon)
            }
            .setNegativeButton(R.string.dialog_button_cancel, null)
            .createStyled()
        saveDialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        saveDialog.show()
        editText.requestFocus()
    }

    private var favItems: List<Favorite> = emptyList()
    private var favSort = FavSort.NEWEST

    private enum class FavSort { NEWEST, OLDEST, NAME }

    private fun setupYouPanel() {
        val rcv = binding.favoritesList
        rcv.layoutManager = LinearLayoutManager(this)
        rcv.adapter = favListAdapter

        favListAdapter.onItemClick = { goToFavorite(it) }
        favListAdapter.onItemEdit = { showRenameDialog(it) }
        favListAdapter.onItemMore = { anchor, fav ->
            PopupMenu(this, anchor).apply {
                menu.add(0, 1, 0, R.string.go_to_location)
                menu.add(0, 2, 1, R.string.rename_favorite)
                menu.add(0, 3, 2, R.string.delete_favorite_item)
                setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        1 -> goToFavorite(fav)
                        2 -> showRenameDialog(fav)
                        3 -> viewModel.deleteFavorite(fav)
                    }
                    true
                }
                show()
            }
        }

        binding.sortButton.setOnClickListener { anchor ->
            PopupMenu(this, anchor).apply {
                menu.add(0, 1, 0, R.string.sort_newest)
                menu.add(0, 2, 1, R.string.sort_oldest)
                menu.add(0, 3, 2, R.string.sort_name)
                setOnMenuItemClickListener { item ->
                    favSort = when (item.itemId) {
                        2 -> FavSort.OLDEST
                        3 -> FavSort.NAME
                        else -> FavSort.NEWEST
                    }
                    renderFavorites()
                    true
                }
                show()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.bottomNav.selectedItemId != R.id.nav_explore) {
                    binding.bottomNav.selectedItemId = R.id.nav_explore
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.allFavList.collect {
                    favItems = it
                    renderFavorites()
                }
            }
        }
    }

    private fun renderFavorites() {
        val sorted = when (favSort) {
            FavSort.NEWEST -> favItems.sortedByDescending { it.id ?: 0L }
            FavSort.OLDEST -> favItems.sortedBy { it.id ?: 0L }
            FavSort.NAME -> favItems.sortedBy { it.address?.lowercase().orEmpty() }
        }
        favListAdapter.submitList(sorted)
        binding.placesCount.text =
            resources.getQuantityString(R.plurals.places_count, sorted.size, sorted.size)
        binding.emptyText.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun goToFavorite(fav: Favorite) {
        val la = fav.lat ?: return
        val ln = fav.lng ?: return
        lat = la
        lon = ln
        binding.bottomNav.selectedItemId = R.id.nav_explore
        moveMapToNewLocation()
        offerMoveWhileActive()
    }

    private fun showRenameDialog(fav: Favorite) {
        val view = layoutInflater.inflate(R.layout.dialog, null)
        val editText = view.findViewById<EditText>(R.id.search_edittxt)
        editText.setText(fav.address)
        editText.setSelection(editText.text.length)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.rename_dialog_title)
            .setView(view)
            .setPositiveButton(R.string.dialog_button_save) { _, _ ->
                val name = editText.text.toString().trim()
                if (name.isNotEmpty()) viewModel.renameFavorite(fav, name)
            }
            .setNegativeButton(R.string.dialog_button_cancel, null)
            .showStyled()
    }

    private fun checkUpdates() {
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.availableUpdate.collect { update ->
                    if (update != null) showUpdateDialog(update)
                }
            }
        }
    }

    private fun showUpdateDialog(update: UpdateChecker.Update) {
        if (updateDialog?.isShowing == true) return
        updateDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.update_available)
            .setMessage(update.changelog)
            .setPositiveButton(R.string.update_button) { _, _ -> showDownloadDialog(update) }
            .showStyled()
    }

    private fun showDownloadDialog(update: UpdateChecker.Update) {
        val view = layoutInflater.inflate(R.layout.update_dialog, null)
        val progress = view.findViewById<LinearProgressIndicator>(R.id.update_download_progress)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.download_manager_description)
            .setView(view)
            .setNegativeButton(R.string.dialog_button_cancel) { _, _ -> viewModel.cancelDownload() }
            .createStyled()
        val stateJob = lifecycleScope.launch {
            viewModel.downloadState.collect { state ->
                when (state) {
                    is MainViewModel.State.Downloading -> if (state.progress > 0) {
                        progress.isIndeterminate = false
                        progress.progress = state.progress
                    }
                    is MainViewModel.State.Done -> {
                        viewModel.openPackageInstaller(this@BaseMapActivity, state.fileUri)
                        viewModel.clearUpdate()
                        dialog.dismiss()
                    }
                    is MainViewModel.State.Failed -> {
                        showToast(getString(R.string.update_download_failed))
                        viewModel.cancelDownload()
                        dialog.dismiss()
                    }
                    MainViewModel.State.Idle -> {}
                }
            }
        }
        dialog.setOnDismissListener { stateJob.cancel() }
        dialog.show()
        viewModel.startDownload(update)
    }

    private fun notifyLocationSet(latitude: Double, longitude: Double) {
        lifecycleScope.launch {
            val address = getAddress(latitude, longitude)
            showStartNotification(address.ifEmpty { formatCoordinates(latitude, longitude) })
        }
    }

    private fun showStartNotification(address: String) {
        notificationsChannel.showNotification(this) {
            it.setSmallIcon(R.drawable.ic_stop)
            it.setColor(ContextCompat.getColor(this, R.color.ds_primary))
            it.setContentTitle(getString(R.string.location_set))
            it.setContentText(address)
            it.setAutoCancel(true)
            it.setCategory(Notification.CATEGORY_EVENT)
            it.priority = NotificationCompat.PRIORITY_HIGH
        }
    }

    private fun cancelNotification() {
        notificationsChannel.cancelAllNotifications(this)
    }

    @SuppressLint("MissingPermission")
    private fun getLastLocation() {
        if (!hasLocationPermission()) {
            requestLocationPermission()
            return
        }
        if (!isLocationEnabled()) {
            showToast(getString(R.string.turn_on_location))
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            return
        }
        fusedLocationClient.lastLocation.addOnCompleteListener(this) { task ->
            val location: Location? = if (task.isSuccessful) task.result else null
            if (location == null) {
                requestNewLocationData()
            } else {
                lat = location.latitude
                lon = location.longitude
                moveMapToNewLocation()
                offerMoveWhileActive()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestNewLocationData() {
        val request = LocationRequest()
        request.priority = LocationRequest.PRIORITY_HIGH_ACCURACY
        request.interval = 0
        request.fastestInterval = 0
        request.numUpdates = 1
        fusedLocationClient.requestLocationUpdates(request, locationCallback, Looper.myLooper())
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(locationResult: LocationResult) {
            val location = locationResult.lastLocation ?: return
            lat = location.latitude
            lon = location.longitude
            moveMapToNewLocation()
            offerMoveWhileActive()
        }
    }

    private fun isLocationEnabled(): Boolean {
        val locationManager: LocationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) || locationManager.isProviderEnabled(
            LocationManager.NETWORK_PROVIDER
        )
    }

    protected fun hasLocationPermission(): Boolean =
        LOCATION_PERMISSIONS.any {
            ActivityCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

    protected fun requestLocationPermission() {
        ActivityCompat.requestPermissions(this, LOCATION_PERMISSIONS, PERMISSION_ID)
    }

    protected open fun onLocationPermissionGranted() {}

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_ID && hasLocationPermission()) {
            onLocationPermissionGranted()
            getLastLocation()
        }
    }
}
