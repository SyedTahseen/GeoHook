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

object PendingMessage {
    @Volatile
    var text: String? = null

    fun consume(context: Context) {
        val message = text ?: return
        text = null
        context.showToast(message)
    }
}

fun Context.isNetworkConnected(): Boolean {
    val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
    return capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
