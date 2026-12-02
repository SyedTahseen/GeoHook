package io.github.syedtahseen.geohook.xposed

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import io.github.syedtahseen.geohook.utils.PrefKeys

/** Modern libxposed module entry point; listed in META-INF/xposed/java_init.list. */
class HookEntry : XposedModule() {

    private val hooks by lazy { LocationHook(this, Xshare(getRemotePreferences(PrefKeys.REMOTE_GROUP))) }

    override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        hooks.hookSystemServer(param.classLoader)
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        hooks.hookApp(param.packageName)
    }
}
