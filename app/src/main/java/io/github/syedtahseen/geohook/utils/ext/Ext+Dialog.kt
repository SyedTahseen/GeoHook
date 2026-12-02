package io.github.syedtahseen.geohook.utils.ext

import android.content.Context
import android.view.LayoutInflater
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.syedtahseen.geohook.BuildConfig
import io.github.syedtahseen.geohook.R

/**
 * Every dialog in the app goes through here so they all share exactly the same surface as the
 * three-dot popup menu (see drawable/bg_dialog.xml), instead of Material's computed tint.
 */
fun AlertDialog.applyAppStyle(): AlertDialog {
    window?.setBackgroundDrawableResource(R.drawable.bg_dialog)
    return this
}

fun MaterialAlertDialogBuilder.createStyled(): AlertDialog = create().applyAppStyle()

fun MaterialAlertDialogBuilder.showStyled(): AlertDialog = createStyled().also { it.show() }

/** The one About dialog (opened from Settings): app name, version and credits. */
fun Context.showAboutDialog(): AlertDialog {
    val view = LayoutInflater.from(this).inflate(R.layout.about, null).apply {
        findViewById<TextView>(R.id.design_about_title).text = getString(R.string.app_name)
        findViewById<TextView>(R.id.design_about_version).text = BuildConfig.VERSION_NAME
        findViewById<TextView>(R.id.design_about_info).text = getString(R.string.about_info)
    }
    return MaterialAlertDialogBuilder(this).setView(view).showStyled()
}
