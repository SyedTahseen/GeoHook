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

class JoystickService : Service() {

    private var wm: WindowManager? = null
    private var joystickContainerView: View? = null
    private var lastMoveNanos = 0L

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        running = true
        val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = windowManager
        val inflater = getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        val container = inflater.inflate(R.layout.joystick, null as ViewGroup?)
        joystickContainerView = container

        val joystick = container.findViewById<JoystickView>(R.id.joystickView_right)
        joystick.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) {
                lastMoveNanos = 0L
                // Let go: stay where we are, but no longer moving.
                PrefManager.update(PrefManager.isStarted, PrefManager.latitude, PrefManager.longitude)
            }
            false
        }
        joystick.setOnMoveListener { angle, strength, _ ->
            val now = System.nanoTime()
            // Real elapsed time, so the speed does not depend on how often the view reports.
            val dt = if (lastMoveNanos == 0L) 0.0 else ((now - lastMoveNanos) / 1e9).coerceAtMost(0.5)
            lastMoveNanos = now
            if (strength < DEADZONE) return@setOnMoveListener

            // The view reports the angle counter-clockwise from east; a compass heading is
            // clockwise from north.
            val radians = Math.toRadians(angle.toDouble())
            val speed = strength / 100.0 * MAX_SPEED_MPS
            val metres = speed * dt
            val lat = PrefManager.latitude
            val dLat = Math.toDegrees(metres * sin(radians) / EARTH_RADIUS_M)
            val dLon = Math.toDegrees(metres * cos(radians) / (EARTH_RADIUS_M * cos(Math.toRadians(lat))))
            val bearing = ((90.0 - angle + 360.0) % 360.0).toFloat()
            PrefManager.update(
                start = PrefManager.isStarted,
                la = lat + dLat,
                ln = PrefManager.longitude + dLon,
                speedMps = speed.toFloat(),
                bearingDeg = bearing,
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
        running = false
        super.onDestroy()
        joystickContainerView?.let { wm?.removeView(it) }
        joystickContainerView = null
    }

    companion object {
        private const val MAX_SPEED_MPS = 8.0
        private const val DEADZONE = 5
        private const val EARTH_RADIUS_M = 6378137.0

        @Volatile
        var running = false
            private set
    }
}
