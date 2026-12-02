package io.github.syedtahseen.geohook.utils.ext

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.View
import android.widget.Toast
import com.google.android.material.snackbar.Snackbar
import io.github.syedtahseen.geohook.R

/**
 * Transient feedback. Every message in the app goes through here so it is shown the same way:
 * a themed snackbar (see Widget.DS.Snackbar) floating just above the bottom navigation.
 * Falls back to a system toast only when there is no visible activity to host it
 * (e.g. called from a service).
 */
fun Context.showToast(msg: String) {
    val activity = generateSequence<Context>(this) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>()
        .firstOrNull()
        ?.takeIf { !it.isFinishing && !it.isDestroyed }
    val host = activity?.findViewById<View>(android.R.id.content)
    if (activity == null || host == null) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        return
    }
    Snackbar.make(host, msg, Snackbar.LENGTH_LONG).apply {
        activity.findViewById<View>(R.id.bottomNav)?.let { setAnchorView(it) }
    }.show()
}

/**
 * A message to show once the next activity instance is up. Lets a screen say something and then
 * call recreate() without the snackbar being torn down with the old instance.
 */
object PendingMessage {
    @Volatile
    var text: String? = null

    fun consume(context: Context) {
        val message = text ?: return
        text = null
        context.showToast(message)
    }
}

/** True when the active network can reach the internet. */
fun Context.isNetworkConnected(): Boolean {
    val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
    return capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
