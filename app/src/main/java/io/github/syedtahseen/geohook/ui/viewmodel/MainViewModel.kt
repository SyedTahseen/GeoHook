package io.github.syedtahseen.geohook.ui.viewmodel

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.syedtahseen.geohook.BuildConfig
import io.github.syedtahseen.geohook.R
import io.github.syedtahseen.geohook.repository.FavoriteRepository
import io.github.syedtahseen.geohook.room.Favorite
import io.github.syedtahseen.geohook.update.UpdateChecker
import io.github.syedtahseen.geohook.utils.BackupManager
import io.github.syedtahseen.geohook.utils.PrefManager
import io.github.syedtahseen.geohook.utils.RemotePrefs
import io.github.syedtahseen.geohook.utils.ext.onIO
import io.github.syedtahseen.geohook.utils.ext.onMain
import io.github.syedtahseen.geohook.utils.ext.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class MainViewModel @Inject constructor(
    private val favoriteRepository: FavoriteRepository,
    private val checkUpdates: UpdateChecker,
    private val downloadManager: DownloadManager,
    @ApplicationContext private val appContext: Context
) : ViewModel() {

    val getLat = PrefManager.getLat
    val getLng = PrefManager.getLng
    val isStarted = PrefManager.isStarted
    val mapType = PrefManager.mapType

    // ---- saved places

    /** Saved places, newest first. Collected once and shared, so re-creating the screen never adds a collector. */
    val allFavList: StateFlow<List<Favorite>> = favoriteRepository.allFavorites
        .catch { e -> Timber.e(e, "Failed to load saved places") }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _response = MutableLiveData<Long>()

    /** Result of the last [storeFavorite]: the new row id, or [SAVE_FAILED]. */
    val response: LiveData<Long> = _response

    fun storeFavorite(address: String, lat: Double, lon: Double) = onIO {
        try {
            val id = favoriteRepository.getNextId()
            _response.postValue(favoriteRepository.addFavorite(Favorite(id = id, address = address, lat = lat, lng = lon)))
        } catch (e: Exception) {
            Timber.e(e, "Failed to save favorite")
            _response.postValue(SAVE_FAILED)
        }
    }

    fun renameFavorite(favorite: Favorite, newName: String) = onIO {
        favoriteRepository.updateFavorite(favorite.copy(address = newName))
    }

    fun deleteFavorite(favorite: Favorite) = onIO {
        favoriteRepository.deleteFavorite(favorite)
    }

    // ---- mocked location

    fun update(start: Boolean, la: Double, ln: Double) {
        PrefManager.update(start, la, ln)
    }

    // ---- Xposed module state

    private val _isXposed = MutableLiveData(true)
    val isXposed: LiveData<Boolean> = _isXposed

    fun updateXposedState() {
        onMain {
            // the framework connects shortly after launch; only report "missing" if it never does
            if (!RemotePrefs.isConnected) delay(2000)
            _isXposed.value = RemotePrefs.isConnected
        }
    }

    // ---- backup

    suspend fun exportBackup(): String = withContext(Dispatchers.IO) {
        BackupManager.build(favoriteRepository.getAllOnce())
    }

    /** Applies the backup; returns how many places were restored. */
    suspend fun importBackup(text: String): Int = withContext(Dispatchers.IO) {
        val parsed = BackupManager.parse(text)
        PrefManager.importSettings(parsed.settings)
        favoriteRepository.replaceAll(parsed.favorites)
        parsed.favorites.size
    }

    // ---- app updates

    private val _availableUpdate = MutableStateFlow<UpdateChecker.Update?>(null)

    /** The newer release found on GitHub, or null. */
    val availableUpdate: StateFlow<UpdateChecker.Update?> = _availableUpdate.asStateFlow()

    private val _downloadState = MutableStateFlow<State>(State.Idle)
    val downloadState: StateFlow<State> = _downloadState.asStateFlow()

    private var requestId: Long? = null
    private var downloadFile: File? = null
    private var downloadListenersRegistered = false

    // Got idea from https://github.com/KieronQuinn/DarQ for Check Update
    fun startDownload(update: UpdateChecker.Update) {
        if (downloadListenersRegistered) return // already downloading
        val folder = File(appContext.externalCacheDir, "updates").apply { mkdirs() }
        val file = File(folder, update.assetName)
        downloadFile = file
        appContext.registerReceiver(downloadStateReceiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
        appContext.contentResolver.registerContentObserver(DOWNLOADS_URI, true, downloadObserver)
        downloadListenersRegistered = true
        val request = DownloadManager.Request(Uri.parse(update.assetUrl))
            .setDescription(appContext.getString(R.string.download_manager_description))
            .setTitle(appContext.getString(R.string.app_name))
            .setDestinationUri(Uri.fromFile(file))
        requestId = downloadManager.enqueue(request)
    }

    /** Aborts a running download (if any) and returns to [State.Idle]. */
    fun cancelDownload() {
        requestId?.let { downloadManager.remove(it) }
        requestId = null
        stopDownloadListeners()
        _downloadState.value = State.Idle
    }

    /** Called once the update has been handed to the installer: forget it. */
    fun clearUpdate() {
        _availableUpdate.value = null
        _downloadState.value = State.Idle
    }

    fun openPackageInstaller(context: Context, uri: Uri) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                setDataAndType(uri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        }.onFailure {
            Timber.e(it, "Could not open the package installer")
            context.showToast(context.getString(R.string.app_update_failed))
        }
    }

    private fun stopDownloadListeners() {
        if (!downloadListenersRegistered) return
        downloadListenersRegistered = false
        runCatching { appContext.unregisterReceiver(downloadStateReceiver) }
        appContext.contentResolver.unregisterContentObserver(downloadObserver)
    }

    private fun <T> queryDownload(id: Long, read: (Cursor) -> T): T? =
        downloadManager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
            if (cursor.moveToFirst()) read(cursor) else null
        }

    private val downloadStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val id = requestId ?: return
            // ignore other apps' (or other) downloads finishing
            if (intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) != id) return
            val success = queryDownload(id) { cursor ->
                cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) ==
                    DownloadManager.STATUS_SUCCESSFUL
            } == true
            stopDownloadListeners()
            val file = downloadFile
            _downloadState.value = if (success && file != null) {
                State.Done(FileProvider.getUriForFile(appContext, BuildConfig.APPLICATION_ID + ".provider", file))
            } else {
                State.Failed
            }
        }
    }

    private val downloadObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            val id = requestId ?: return
            if (!downloadListenersRegistered) return // finished or cancelled while this change was queued
            val progress = queryDownload(id) { cursor ->
                val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                val done = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                if (total > 0) (done * 100.0 / total).roundToInt() else 0
            } ?: 0
            _downloadState.value = State.Downloading(progress)
        }
    }

    sealed class State {
        data object Idle : State()
        data class Downloading(val progress: Int) : State()
        data class Done(val fileUri: Uri) : State()
        data object Failed : State()
    }

    override fun onCleared() {
        stopDownloadListeners()
        super.onCleared()
    }

    init {
        // Runs last so every property it touches is already initialised.
        viewModelScope.launch {
            withContext(Dispatchers.IO) { checkUpdates.clearCachedDownloads(appContext) }
            _availableUpdate.value = checkUpdates.fetchAvailableUpdate()
        }
    }

    companion object {
        /** Value of [response] when saving a place failed. */
        const val SAVE_FAILED = -1L
        private val DOWNLOADS_URI: Uri = Uri.parse("content://downloads/my_downloads")
    }
}
