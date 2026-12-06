package io.github.syedtahseen.geohook.ui

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.animation.LinearInterpolator

object MapGraphics {
    val BLUE = Color.parseColor("#1A66FF")
    val PLACE_RED = Color.parseColor("#EA4335")

    private const val PIN_WIDTH = 60
    private const val PIN_HEIGHT = 80

    fun selectionPin(scale: Float = 1f): Bitmap {
        val bitmap = Bitmap.createBitmap(
            (PIN_WIDTH * scale).toInt(), (PIN_HEIGHT * scale).toInt(), Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        val cx = PIN_WIDTH / 2f
        val headR = PIN_WIDTH * 0.38f
        val headCy = headR + 4f
        val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PLACE_RED }
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val tail = Path().apply {
            moveTo(cx - headR * 0.72f, headCy + headR * 0.70f)
            lineTo(cx + headR * 0.72f, headCy + headR * 0.70f)
            lineTo(cx, PIN_HEIGHT - 3f)
            close()
        }
        canvas.drawPath(tail, red)
        canvas.drawCircle(cx, headCy, headR, red)
        canvas.drawCircle(cx, headCy, headR * 0.40f, white)
        return bitmap
    }

    class CircleGlide(private val draw: (latitude: Double, longitude: Double) -> Unit) {
        private var animator: ValueAnimator? = null

        fun cancel() {
            animator?.cancel()
            animator = null
        }

        fun slide(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double) {
            cancel()
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1000L
                interpolator = LinearInterpolator()
                addUpdateListener {
                    val f = it.animatedFraction.toDouble()
                    draw(fromLat + (toLat - fromLat) * f, fromLon + (toLon - fromLon) * f)
                }
                start()
            }
        }
    }
}
