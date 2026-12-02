package io.github.syedtahseen.geohook.update

import android.content.Context
import android.os.Parcelable
import io.github.syedtahseen.geohook.BuildConfig
import io.github.syedtahseen.geohook.utils.PrefManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import timber.log.Timber
import java.io.File
import javax.inject.Inject

class UpdateChecker @Inject constructor(private val gitHubService: GitHubService) {

    /**
     * Asks GitHub for the latest release. Returns it when update checks are switched on and the
     * release differs from the installed version; null when up to date, switched off, or the
     * request / response is unusable (offline, rate limited, incomplete release).
     */
    suspend fun fetchAvailableUpdate(): Update? = withContext(Dispatchers.IO) {
        if (!PrefManager.isUpdateCheckEnabled) return@withContext null
        val release = try {
            gitHubService.getLatestRelease().execute().body()
        } catch (e: Exception) {
            Timber.w(e, "Update check failed")
            null
        } ?: return@withContext null

        val tag = release.tagName
        if (tag == null || tag == "v" + BuildConfig.TAG_NAME) return@withContext null

        // Prefer the APK built for this flavor (full / foss); fall back to any APK in the release.
        val apks = release.assets?.filter { it.name?.endsWith(".apk") == true }
        val asset = apks?.firstOrNull { it.name?.contains("-${BuildConfig.FLAVOR}-") == true }
            ?: apks?.firstOrNull()
        Update(
            name = release.name ?: return@withContext null,
            changelog = release.body ?: return@withContext null,
            timestamp = release.publishedAt ?: return@withContext null,
            assetUrl = asset?.browserDownloadUrl ?: RELEASES_URL,
            assetName = asset?.name ?: DEFAULT_ASSET_NAME,
        )
    }

    fun clearCachedDownloads(context: Context) {
        File(context.externalCacheDir, "updates").deleteRecursively()
    }

    @Parcelize
    data class Update(
        val name: String,
        val changelog: String,
        val timestamp: String,
        val assetUrl: String,
        val assetName: String,
    ) : Parcelable

    private companion object {
        const val RELEASES_URL = "https://github.com/syedtahseen/GeoHook/releases"
        val DEFAULT_ASSET_NAME = "app-${BuildConfig.FLAVOR}-arm64-v8a-release.apk"
    }
}
