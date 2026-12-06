package io.github.syedtahseen.geohook

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import dagger.hilt.android.HiltAndroidApp
import io.github.syedtahseen.geohook.utils.PrefManager
import io.github.syedtahseen.geohook.utils.RemotePrefs
import timber.log.Timber

lateinit var appInstance: App

@HiltAndroidApp
class App : Application() {

    override fun onCreate() {
        super.onCreate()
        appInstance = this
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        RemotePrefs.init()
        AppCompatDelegate.setDefaultNightMode(PrefManager.darkTheme)
    }
}
