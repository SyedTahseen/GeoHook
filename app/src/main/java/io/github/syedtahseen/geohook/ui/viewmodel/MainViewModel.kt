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
import androidx.core.content.ContextCompat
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

    val latitude = PrefManager.latitude
    val longitude = PrefManager.longitude
    val isStarted = PrefManager.isStarted
    val mapType = PrefManager.mapType

    val allFavList: StateFlow<List<Favorite>> = favoriteRepository.allFavorites
        .catch { e -> Timber.e(e, "Failed to load saved places") }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _response = MutableLiveData<Long>()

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

    fun update(start: Boolean, la: Double, ln: Double) {
        PrefManager.update(start, la, ln)
    }

    private val _isXposed = MutableLiveData(true)
    val isXposed: LiveData<Boolean> = _isXposed

    fun updateXposedState() {
        onMain {
            if (!RemotePrefs.isConnected) delay(2000)
            _isXposed.value = RemotePrefs.isConnected
        }
    }

    suspend fun exportBackup(): String = withContext(Dispatchers.IO) {
        BackupManager.build(favoriteRepository.getAllOnce())
    }

    suspend fun importBackup(text: String): Int = withContext(Dispatchers.IO) {
        val parsed = BackupManager.parse(text)
        PrefManager.importSettings(parsed.settings)
        favoriteRepository.replaceAll(parsed.favorites)
        parsed.favorites.size
    }

    private val _availableUpdate = MutableStateFlow<UpdateChecker.Update?>(null)

    val availableUpdate: StateFlow<UpdateChecker.Update?> = _availableUpdate.asStateFlow()

    private val _downloadState = MutableStateFlow<State>(State.Idle)
    val downloadState: StateFlow<State> = _downloadState.asStateFlow()

    private var requestId: Long? = null
    private var downloadFile: File? = null
    private var downloadListenersRegistered = false

    fun startDownload(update: UpdateChecker.Update) {
        if (downloadListenersRegistered) return
        try {
            val folder = File(appContext.externalCacheDir, "updates").apply { mkdirs() }
            val file = File(folder, update.assetName).also { it.delete() }
            downloadFile = file
            ContextCompat.registerReceiver(
                appContext,
                downloadStateReceiver,
                IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                ContextCompat.RECEIVER_EXPORTED,
            )
            appContext.contentResolver.registerContentObserver(DOWNLOADS_URI, true, downloadObserver)
            downloadListenersRegistered = true
            val request = DownloadManager.Request(Uri.parse(update.assetUrl))
                .setDescription(appContext.getString(R.string.download_manager_description))
                .setTitle(appContext.getString(R.string.app_name))
                .setDestinationUri(Uri.fromFile(file))
            requestId = downloadManager.enqueue(request)
        } catch (e: Exception) {
            Timber.e(e, "Could not start the update download")
            requestId = null
            stopDownloadListeners()
            _downloadState.value = State.Failed
        }
    }

    fun cancelDownload() {
        requestId?.let { downloadManager.remove(it) }
        requestId = null
        stopDownloadListeners()
        _downloadState.value = State.Idle
    }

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
        runCatching { appContext.contentResolver.unregisterContentObserver(downloadObserver) }
    }

    private fun <T> queryDownload(id: Long, read: (Cursor) -> T): T? =
        downloadManager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
            if (cursor.moveToFirst()) read(cursor) else null
        }

    private val downloadStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val id = requestId ?: return
            if (intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) != id) return
            val success = runCatching {
                queryDownload(id) { cursor ->
                    cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) ==
                        DownloadManager.STATUS_SUCCESSFUL
                }
            }.getOrNull() == true
            stopDownloadListeners()
            val file = downloadFile
            val uri = if (success && file != null) {
                runCatching {
                    FileProvider.getUriForFile(appContext, BuildConfig.APPLICATION_ID + ".provider", file)
                }.onFailure { Timber.e(it, "Could not share the downloaded update") }.getOrNull()
            } else null
            _downloadState.value = if (uri != null) State.Done(uri) else State.Failed
        }
    }

    private val downloadObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            val id = requestId ?: return
            if (!downloadListenersRegistered) return
            val progress = runCatching {
                queryDownload(id) { cursor ->
                    val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val done = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    if (total > 0) (done * 100.0 / total).roundToInt() else 0
                }
            }.getOrNull() ?: 0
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
        viewModelScope.launch {
            withContext(Dispatchers.IO) { checkUpdates.clearCachedDownloads(appContext) }
            _availableUpdate.value = checkUpdates.fetchAvailableUpdate()
        }
    }

    companion object {
        const val SAVE_FAILED = -1L
        private val DOWNLOADS_URI: Uri = Uri.parse("content://downloads/my_downloads")
    }
}
