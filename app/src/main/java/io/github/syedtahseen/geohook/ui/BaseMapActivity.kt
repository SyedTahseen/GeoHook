package io.github.syedtahseen.geohook.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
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
import androidx.core.view.WindowCompat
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
import io.github.syedtahseen.geohook.utils.ext.createStyled
import io.github.syedtahseen.geohook.utils.ext.showStyled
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
import io.github.syedtahseen.geohook.utils.JoystickService
import io.github.syedtahseen.geohook.utils.NotificationsChannel
import io.github.syedtahseen.geohook.utils.PrefManager
import io.github.syedtahseen.geohook.utils.ext.*
import io.github.syedtahseen.geohook.update.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

@AndroidEntryPoint
abstract class BaseMapActivity: AppCompatActivity() {

    /** The position currently selected on the map (what Start will apply). */
    protected var lat: Double = PrefManager.getLat
    protected var lon: Double = PrefManager.getLng
    protected val viewModel by viewModels<MainViewModel>()
    protected val binding by lazy { ActivityMapBinding.inflate(layoutInflater) }

    private val notificationsChannel by lazy { NotificationsChannel() }
    private val favListAdapter = FavListAdapter()
    private var xposedDialog: AlertDialog? = null
    private var updateDialog: AlertDialog? = null
    private val fusedLocationClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(this)
    }

    // ---- implemented by the map-library specific MapActivity (src/full, src/foss)

    /** True while no position marker is shown (nothing selected yet, or spoofing was stopped). */
    protected abstract fun isMarkerHidden(): Boolean
    protected abstract fun initializeMap()

    /** Moves the camera to [lat]/[lon] (zoomed in) and puts the marker there. */
    protected abstract fun moveMapToNewLocation()

    /** Shows the marker at the given position, creating it if needed. */
    protected abstract fun placeMarker(latitude: Double, longitude: Double)

    /** Hides / removes the marker. */
    protected abstract fun clearMarker()
    protected open fun applyMapType(type: Int) {}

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
            showToast(getString(if (it == MainViewModel.SAVE_FAILED) R.string.cant_save else R.string.save))
        }
        if (PrefManager.isJoystickEnabled) {
            startService(Intent(this, JoystickService::class.java))
        }
        binding.root.post { PendingMessage.consume(this) }
    }

    private fun setupNavView(savedTab: Int) {

        binding.mapContainer.map.setOnApplyWindowInsetsListener { _, insets ->
            val topInset: Int = insets.systemWindowInsetTop
            val bottomInset: Int = insets.systemWindowInsetBottom
            val extraTop = resources.getDimensionPixelSize(R.dimen.ds_space_8)
            binding.topBar.setPadding(0, topInset + extraTop, 0, 0)
            binding.youPanel.setPadding(0, topInset + extraTop, 0, 0)
            binding.settingsPanel.setPadding(0, topInset + extraTop, 0, 0)
            binding.bottomNav.setPadding(0, 0, 0, bottomInset)
            insets.consumeSystemWindowInsets()
        }

        setupMapTypeChips()
        setupBottomNav(savedTab)
        setupYouPanel()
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

    /** Wires the floating buttons: save place, my location, start / stop spoofing. */
    private fun setupButtons() {
        binding.addfavorite.setOnClickListener { addFavoriteDialog() }
        binding.getlocation.setOnClickListener { getLastLocation() }

        if (viewModel.isStarted) {
            binding.startButton.visibility = View.GONE
            binding.stopButton.visibility = View.VISIBLE
        }

        binding.startButton.setOnClickListener {
            val latitude = lat
            val longitude = lon
            viewModel.update(true, latitude, longitude)
            placeMarker(latitude, longitude)
            binding.startButton.dsHide(enter = DsEnter.POP)
            binding.stopButton.dsShow(enter = DsEnter.POP)
            lifecycleScope.launch {
                val address = getAddress(latitude, longitude)
                showStartNotification(address.ifEmpty { formatCoordinates(latitude, longitude) })
            }
            showToast(getString(R.string.location_set))
        }
        binding.stopButton.setOnClickListener {
            viewModel.update(false, lat, lon)
            clearMarker()
            binding.stopButton.dsHide(enter = DsEnter.POP)
            binding.startButton.dsShow(enter = DsEnter.POP)
            cancelNotification()
            showToast(getString(R.string.location_unset))
        }
    }

    /** Looks [input] up (as "lat, lon" or as an address) and moves the map there. */
    private fun search(input: String) {
        val coordinates = parseCoordinates(input)
        if (coordinates == null && !isNetworkConnected()) {
            showToast(getString(R.string.no_internet))
            return
        }
        lifecycleScope.launch {
            val progress = binding.search.searchProgress
            progress.visibility = View.VISIBLE
            val result = if (coordinates != null) {
                SearchResult.Found(coordinates.first, coordinates.second)
            } else {
                geocodeSearch(input)
            }
            progress.visibility = View.GONE
            when (result) {
                is SearchResult.Found -> {
                    lat = result.lat
                    lon = result.lon
                    moveMapToNewLocation()
                }
                is SearchResult.Failed -> showToast(result.message)
            }
        }
    }

    private suspend fun geocodeSearch(address: String): SearchResult = withContext(Dispatchers.IO) {
        try {
            @Suppress("DEPRECATION")
            val match = Geocoder(this@BaseMapActivity).getFromLocationName(address, 1)?.firstOrNull()
            if (match != null) SearchResult.Found(match.latitude, match.longitude)
            else SearchResult.Failed(getString(R.string.address_not_found))
        } catch (e: IOException) {
            SearchResult.Failed(getString(R.string.no_internet))
        } catch (e: IllegalArgumentException) {
            SearchResult.Failed(getString(R.string.address_not_found))
        }
    }

    private sealed interface SearchResult {
        data class Found(val lat: Double, val lon: Double) : SearchResult
        data class Failed(val message: String) : SearchResult
    }

    /** Same press feedback on every floating control (see ui/design/DsMotion.kt). */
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

    // ---- Search suggestions (like Google Maps) ----
    private data class Suggestion(val title: String, val subtitle: String, val lat: Double, val lon: Double)

    private var suggestionJob: Job? = null
    private var suppressSuggestions = false

    private fun setupSearchSuggestions() {
        val box = binding.search.searchBox
        box.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (suppressSuggestions) return
                val query = s?.toString()?.trim().orEmpty()
                suggestionJob?.cancel()
                if (query.length < 3 || COORDINATE_REGEX.matches(query)) {
                    hideSuggestions()
                    return
                }
                suggestionJob = lifecycleScope.launch {
                    delay(400) // debounce while typing
                    val results = fetchSuggestions(query)
                    if (results.isEmpty()) hideSuggestions() else showSuggestions(results)
                }
            }
        })
        box.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) hideSuggestions() }
    }

    private suspend fun fetchSuggestions(query: String): List<Suggestion> = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent() || !isNetworkConnected()) return@withContext emptyList()
        try {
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

    /** Shows the tapped map position as "lat, lon" in the search bar (without triggering suggestions). */
    protected fun showCoordinatesInSearch(latitude: Double, longitude: Double) {
        hideSuggestions()
        val box = binding.search.searchBox
        suppressSuggestions = true
        box.setText(formatCoordinates(latitude, longitude))
        box.setSelection(box.text.length)
        suppressSuggestions = false
        box.clearFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(box.windowToken, 0)
    }

    /** A position was picked on the map: remember it, show the marker and echo it in the search bar. */
    protected fun selectPosition(latitude: Double, longitude: Double) {
        lat = latitude
        lon = longitude
        placeMarker(latitude, longitude)
        showCoordinatesInSearch(latitude, longitude)
    }

    private fun onSuggestionSelected(sug: Suggestion) {
        hideSuggestions()
        suppressSuggestions = true
        binding.search.searchBox.setText(sug.title)
        binding.search.searchBox.setSelection(binding.search.searchBox.text.length)
        suppressSuggestions = false
        binding.search.searchBox.clearFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(binding.search.searchBox.windowToken, 0)
        lat = sug.lat
        lon = sug.lon
        moveMapToNewLocation()
    }

    private val mapTypeChips by lazy {
        mapOf(
            1 to binding.chipDefault,
            2 to binding.chipSatellite,
            3 to binding.chipTerrain,
            4 to binding.chipHybrid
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

    // Highlights the selected pill and applies the map style if it changed
    // (also picks up changes made from the Settings screen).
    private fun syncMapType() {
        val type = PrefManager.mapType.coerceIn(1, 4)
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

    private fun isNightMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    // Status bar icons: always light over the map (blue / satellite), dark only on the
    // white You/Settings panels in light theme. Nav bar follows the light bottom bar.
    private fun updateSystemBarIcons(tabId: Int) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val onMap = tabId == R.id.nav_explore
        controller.isAppearanceLightStatusBars = !onMap && !isNightMode()
        controller.isAppearanceLightNavigationBars = !isNightMode()
    }

    // The first call (restoring the saved tab at start-up) is instant; every later switch animates.
    private var tabsReady = false

    private fun showTab(tabId: Int) {
        updateSystemBarIcons(tabId)
        val animate = tabsReady
        tabsReady = true

        val panels = listOf(binding.youPanel, binding.settingsPanel)
        val target = when (tabId) {
            R.id.nav_you -> binding.youPanel
            R.id.nav_settings -> binding.settingsPanel
            else -> null
        }
        if (target != null) {
            // The incoming panel fades in on top of the outgoing one; the outgoing panel is only
            // removed once the new one is fully opaque, so the map never peeks through.
            target.bringToFront()
            target.dsShow(animate) { panels.filter { it !== target }.forEach { it.dsHide(animate = false) } }
        } else {
            panels.forEach { it.dsHide(animate) }
        }
        if (tabId != R.id.nav_explore) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(binding.root.windowToken, 0)
        }
    }

    private fun setupBottomNav(savedTab: Int) {
        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_explore, R.id.nav_you, R.id.nav_settings -> {
                    showTab(item.itemId)
                    true
                }
                else -> false
            }
        }
        binding.bottomNav.selectedItemId = if (savedTab == R.id.nav_you || savedTab == R.id.nav_settings) savedTab else R.id.nav_explore
    }

    companion object {
        private const val STATE_TAB = "selected_tab"
        private const val PERMISSION_ID = 42
        private val COORDINATE_REGEX = Regex("[-+]?\\d{1,3}([.]\\d+)?, *[-+]?\\d{1,3}([.]\\d+)?")

        /** "lat, lon" -> pair, or null when [text] isn't a coordinate pair within valid ranges. */
        private fun parseCoordinates(text: String): Pair<Double, Double>? {
            if (!COORDINATE_REGEX.matches(text)) return null
            val (latitude, longitude) = text.split(",").map { it.trim().toDouble() }
            return if (latitude in -90.0..90.0 && longitude in -180.0..180.0) latitude to longitude else null
        }
    }

    private fun checkModuleEnabled(){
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

    protected fun addFavoriteDialog() {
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
            // Confirm in place (the dialog sits above any snackbar): the icon turns into a check, then reverts.
            copyButton.setImageResource(R.drawable.ic_check)
            copyButton.announceForAccessibility(getString(R.string.coordinates_copied))
            copyButton.removeCallbacks(revertCopyIcon)
            copyButton.postDelayed(revertCopyIcon, resources.getInteger(R.integer.ds_motion_confirm).toLong())
        }
        // Title + Cancel / Save come from the standard dialog so this matches every other dialog.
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
        // Title and Cancel come from the standard dialog; the layout only holds the progress bar.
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
                        showToast(getString(R.string.bs_update_download_failed))
                        viewModel.cancelDownload() // back to Idle so the next attempt starts clean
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

    protected fun showStartNotification(address: String){
        notificationsChannel.showNotification(this){
            it.setSmallIcon(R.drawable.ic_stop)
            it.setColor(ContextCompat.getColor(this, R.color.ds_primary))
            it.setContentTitle(getString(R.string.location_set))
            it.setContentText(address)
            it.setAutoCancel(true)
            it.setCategory(Notification.CATEGORY_EVENT)
            it.priority = NotificationCompat.PRIORITY_HIGH
        }
    }

    protected fun cancelNotification(){
        notificationsChannel.cancelAllNotifications(this)
    }

    // Get current location
    @SuppressLint("MissingPermission")
    protected fun getLastLocation() {
        if (!checkPermissions()) {
            requestPermissions()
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
        }
    }

    private fun isLocationEnabled(): Boolean {
        val locationManager: LocationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) || locationManager.isProviderEnabled(
            LocationManager.NETWORK_PROVIDER
        )
    }

    private fun checkPermissions(): Boolean =
        listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION).all {
            ActivityCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

    private fun requestPermissions() {
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION),
            PERMISSION_ID
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            getLastLocation()
        }
    }
}
