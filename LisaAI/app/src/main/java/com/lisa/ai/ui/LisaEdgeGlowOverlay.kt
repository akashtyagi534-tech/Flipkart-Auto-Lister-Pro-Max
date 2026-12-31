package com.lisa.ai.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator

class LisaEdgeGlowOverlay(private val context: Context) {
    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var glowView: EdgeGlowView? = null

    private val hideRunnable = Runnable {
        fadeOutAndHide()
    }

    /**
     * Sirf wake ("Hey Lisa") ya manual wake test par 3.2s ka pulse dikhakar auto-hide hoga.
     */
    fun showWakePulse(durationMs: Long = 3200L) {
        mainHandler.removeCallbacks(hideRunnable)
        mainHandler.post {
            val view = ensureView() ?: return@post
            view.animate().cancel()
            view.animate()
                .alpha(1f)
                .setDuration(180L)
                .start()
            view.pulseOnce()
            mainHandler.postDelayed(hideRunnable, durationMs)
        }
    }

    fun fadeOutAndHide() {
        mainHandler.removeCallbacks(hideRunnable)
        mainHandler.post {
            val view = glowView ?: return@post
            view.animate().cancel()
            view.animate()
                .alpha(0f)
                .setDuration(260L)
                .withEndAction {
                    removeViewNow()
                }
                .start()
        }
    }

    fun hideImmediate() {
        mainHandler.removeCallbacks(hideRunnable)
        mainHandler.post { removeViewNow() }
    }

    @Suppress("DEPRECATION")
    private fun ensureView(): EdgeGlowView? {
        glowView?.let { return it }

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
        }

        val view = EdgeGlowView(context).apply { alpha = 0f }
        return runCatching {
            windowManager.addView(view, params)
            glowView = view
            view
        }.getOrNull()
    }

    private fun removeViewNow() {
        glowView?.let { view ->
            view.stopAnimation()
            runCatching { windowManager.removeView(view) }
        }
        glowView = null
    }

    private class EdgeGlowView(ctx: Context) : View(ctx) {
        private var phase = 0f

        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 14f
        }

        private val sweepAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1600L
            repeatCount = 1 // 2 sweeps (pop-up pulse), permanent loop nahi
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
        }

        fun pulseOnce() {
            sweepAnimator.cancel()
            sweepAnimator.start()
        }

        fun stopAnimation() {
            sweepAnimator.cancel()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val shift = phase * w
            borderPaint.shader = LinearGradient(
                -shift,
                0f,
                w - shift,
                h,
                intArrayOf(
                    Color.parseColor("#00E5FF"),
                    Color.parseColor("#B388FF"),
                    Color.parseColor("#FF4081"),
                    Color.parseColor("#00E5FF"),
                ),
                null,
                Shader.TileMode.REPEAT,
            )
            canvas.drawRect(7f, 7f, w - 7f, h - 7f, borderPaint)
        }

        override fun onDetachedFromWindow() {
            stopAnimation()
            super.onDetachedFromWindow()
        }
    }
}
