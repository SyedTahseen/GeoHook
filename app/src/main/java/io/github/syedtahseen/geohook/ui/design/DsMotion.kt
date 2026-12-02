package io.github.syedtahseen.geohook.ui.design

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.AnimationUtils
import androidx.annotation.IntegerRes
import androidx.annotation.InterpolatorRes
import io.github.syedtahseen.geohook.R

/**
 * DESIGN SYSTEM · MOTION
 *
 * Every animation in the app goes through here (or through res/anim) so timing and easing stay
 * consistent. Durations come from res/values/motion.xml and easing from res/interpolator/.
 *
 *  - [dsPressable]  press feedback: the view dips slightly under the finger and springs back
 *  - [dsShow]/[dsHide]  appear / disappear with a fade, either rising a little or popping in
 *
 * Show/hide are safe to call repeatedly and in quick succession: a new call cancels the previous
 * one and carries on from the view's current state, so nothing flickers or gets stuck.
 */

/** How a view arrives / leaves. */
enum class DsEnter {
    /** Fade while drifting up from a small offset. Panels, cards. */
    RISE,

    /** Fade while scaling up from slightly smaller. Buttons. */
    POP,
}

private const val PRESS_SCALE = 0.94f
private const val POP_SCALE = 0.7f

private fun View.ms(@IntegerRes id: Int): Long = resources.getInteger(id).toLong()

private fun View.easing(@InterpolatorRes id: Int) = AnimationUtils.loadInterpolator(context, id)

private fun View.resetMotion() {
    alpha = 1f
    translationY = 0f
    scaleX = 1f
    scaleY = 1f
}

private fun View.cancelMotion() {
    (getTag(R.id.ds_motion_anim) as? Animator)?.cancel()
    setTag(R.id.ds_motion_anim, null)
}

private fun View.runMotion(
    alpha: Float,
    translationY: Float,
    scale: Float,
    durationMs: Long,
    @InterpolatorRes easingRes: Int,
    onEnd: (() -> Unit)?,
) {
    val view = this
    val set = AnimatorSet().apply {
        playTogether(
            ObjectAnimator.ofFloat(view, View.ALPHA, alpha),
            ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, translationY),
            ObjectAnimator.ofFloat(view, View.SCALE_X, scale),
            ObjectAnimator.ofFloat(view, View.SCALE_Y, scale),
        )
        duration = durationMs
        interpolator = view.easing(easingRes)
        addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (!cancelled) onEnd?.invoke()
            }
        })
    }
    setTag(R.id.ds_motion_anim, set)
    set.start()
}

/** Makes the view appear. [onEnd] runs once it has fully arrived (immediately when [animate] is false). */
fun View.dsShow(
    animate: Boolean = true,
    enter: DsEnter = DsEnter.RISE,
    onEnd: (() -> Unit)? = null,
) {
    cancelMotion()
    if (!animate) {
        resetMotion()
        visibility = View.VISIBLE
        onEnd?.invoke()
        return
    }
    if (visibility != View.VISIBLE) {
        alpha = 0f
        when (enter) {
            DsEnter.RISE -> translationY = resources.getDimension(R.dimen.ds_space_8)
            DsEnter.POP -> {
                scaleX = POP_SCALE
                scaleY = POP_SCALE
            }
        }
        visibility = View.VISIBLE
    }
    runMotion(
        alpha = 1f,
        translationY = 0f,
        scale = 1f,
        durationMs = ms(R.integer.ds_motion_enter),
        easingRes = R.interpolator.ds_decelerate,
        onEnd = onEnd,
    )
}

/** Makes the view disappear (GONE). [onEnd] runs once it is gone (immediately when [animate] is false). */
fun View.dsHide(
    animate: Boolean = true,
    enter: DsEnter = DsEnter.RISE,
    onEnd: (() -> Unit)? = null,
) {
    cancelMotion()
    if (!animate || visibility != View.VISIBLE) {
        visibility = View.GONE
        resetMotion()
        onEnd?.invoke()
        return
    }
    runMotion(
        alpha = 0f,
        translationY = 0f,
        scale = if (enter == DsEnter.POP) POP_SCALE else 1f,
        durationMs = ms(R.integer.ds_motion_exit),
        easingRes = R.interpolator.ds_accelerate,
        onEnd = {
            visibility = View.GONE
            resetMotion()
            onEnd?.invoke()
        },
    )
}

/**
 * Press feedback for tappable controls. Never consumes the touch, so click listeners, ripples
 * and scrolling containers keep working exactly as before.
 */
@SuppressLint("ClickableViewAccessibility")
fun View.dsPressable() {
    setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.pressTo(PRESS_SCALE)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.pressTo(1f)
        }
        false
    }
}

private fun View.pressTo(scale: Float) {
    animate()
        .scaleX(scale)
        .scaleY(scale)
        .setDuration(ms(R.integer.ds_motion_press))
        .setInterpolator(easing(R.interpolator.ds_standard))
        .start()
}
