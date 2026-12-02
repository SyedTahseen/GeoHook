package io.github.syedtahseen.geohook.utils

import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import timber.log.Timber

object RemotePrefs {
    @Volatile
    private var service: XposedService? = null

    val isConnected: Boolean
        get() = service != null

    fun init() {
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                this@RemotePrefs.service = service
                sync()
            }

            override fun onServiceDied(service: XposedService) {
                this@RemotePrefs.service = null
            }
        })
    }

    fun sync() {
        val s = service ?: return
        try {
            val edit = s.getRemotePreferences(PrefKeys.REMOTE_GROUP).edit()
            PrefManager.syncSnapshot().forEach { (key, value) ->
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Float -> edit.putFloat(key, value)
                    is String -> edit.putString(key, value)
                }
            }
            edit.apply()
        } catch (e: Exception) {
            Timber.e(e, "Failed to sync remote preferences")
        }
    }
}
