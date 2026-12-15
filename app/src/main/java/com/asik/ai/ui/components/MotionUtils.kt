package com.asik.ai.ui.components

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ProgressBar

object MotionUtils {

    private val decelerate = DecelerateInterpolator(2.3f)
    private val overshoot = OvershootInterpolator(1.7f)

    fun animateStaggeredEntrance(views: List<View>, baseDelayMs: Long = 25L, stepMs: Long = 60L) {
        views.forEachIndexed { index, view ->
            view.animate().cancel()
            view.alpha = 0f
            view.translationY = 30f
            view.scaleX = 0.985f
            view.scaleY = 0.985f
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(baseDelayMs + (index * stepMs))
                .setDuration(420L)
                .setInterpolator(decelerate)
                .start()
        }
    }

    fun animatePopIn(view: View) {
        view.animate().cancel()
        if (view.visibility != View.VISIBLE) {
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.translationY = 12f
            view.scaleX = 0.96f
            view.scaleY = 0.96f
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(260L)
                .setInterpolator(decelerate)
                .start()
        }
    }

    fun animatePopOut(view: View) {
        view.animate().cancel()
        if (view.visibility == View.VISIBLE) {
            view.animate()
                .alpha(0f)
                .translationY(8f)
                .setDuration(180L)
                .withEndAction {
                    view.visibility = View.GONE
                    view.alpha = 1f
                    view.translationY = 0f
                }
                .start()
        }
    }

    fun animateProgress(bar: ProgressBar, targetProgress: Int, delayMs: Long = 0L) {
        bar.progress = 0
        ObjectAnimator.ofInt(bar, "progress", 0, targetProgress.coerceIn(0, 100)).apply {
            startDelay = delayMs
            duration = 620L
            interpolator = decelerate
            start()
        }
    }

    fun pulseAttention(view: View) {
        view.animate().cancel()
        view.animate()
            .scaleX(1.04f)
            .scaleY(1.04f)
            .setDuration(130L)
            .setInterpolator(decelerate)
            .withEndAction {
                view.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(220L)
                    .setInterpolator(overshoot)
                    .start()
            }
            .start()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachSpringPress(view: View, pressedScale: Float = 0.96f) {
        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(pressedScale)
                        .scaleY(pressedScale)
                        .setDuration(105L)
                        .setInterpolator(decelerate)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(240L)
                        .setInterpolator(overshoot)
                        .start()
                }
            }
            false
        }
    }
}