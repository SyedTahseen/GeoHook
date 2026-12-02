package io.github.syedtahseen.geohook.utils

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import io.github.controlwear.virtual.joystick.android.JoystickView
import io.github.syedtahseen.geohook.R
import kotlin.math.cos
import kotlin.math.sin

/** Floating on-screen joystick that nudges the mocked location. */
class JoystickService : Service() {

    private var wm: WindowManager? = null
    private var joystickContainerView: View? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = windowManager
        val inflater = getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        val container = inflater.inflate(R.layout.joystick, null as ViewGroup?)
        joystickContainerView = container

        val joystick = container.findViewById<JoystickView>(R.id.joystickView_right)
        // On release, re-save the current position so the hooks pick up the final value.
        joystick.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                updateLocation(PrefManager.getLat, PrefManager.getLng)
            }
            false
        }
        joystick.setOnMoveListener { angle, strength, _ ->
            val radians = Math.toRadians(angle.toDouble())
            val step = strength / 30 // integer steps: weak pushes (< 30%) don't move
            updateLocation(
                lat = PrefManager.getLat + sin(radians) / 100000.0 * step,
                lon = PrefManager.getLng + cos(radians) / 100000.0 * step,
            )
        }

        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.LEFT }

        windowManager.addView(container, layoutParams)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        joystickContainerView?.let { wm?.removeView(it) }
        joystickContainerView = null
    }

    private fun updateLocation(lat: Double, lon: Double) {
        PrefManager.update(start = PrefManager.isStarted, la = lat, ln = lon)
    }
}
