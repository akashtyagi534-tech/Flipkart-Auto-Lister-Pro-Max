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
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator

class LisaEdgeGlowOverlay(private val context: Context) {
    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var glowView: EdgeGlowView? = null

    @Suppress("DEPRECATION")
    fun show(active: Boolean = true) {
        if (glowView == null) {
            val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.CENTER
            }

            val view = EdgeGlowView(context)
            runCatching {
                windowManager.addView(view, params)
                glowView = view
            }
        }
        glowView?.setActive(active)
    }

    fun hide() {
        glowView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        glowView = null
    }

    private class EdgeGlowView(ctx: Context) : View(ctx) {
        private var phase = 0f
        private var isActive = false

        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 18f * resources.displayMetrics.density
        }

        private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
        }

        fun setActive(active: Boolean) {
            isActive = active
            if (active && !animator.isRunning) {
                animator.start()
            } else if (!active && animator.isRunning) {
                animator.cancel()
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!isActive) return

            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val shift = phase * w
            val inset = borderPaint.strokeWidth / 2f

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
            canvas.drawRect(inset, inset, w - inset, h - inset, borderPaint)
        }

        override fun onDetachedFromWindow() {
            animator.cancel()
            super.onDetachedFromWindow()
        }
    }
}
