package com.arbook.viewer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.min

/** قاب راهنمای اسکن با گوشه‌ها و خط اسکن متحرک؛ فقط جنبهٔ نمایشی دارد و لمس را نمی‌گیرد. */
class ScanFrameView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    private val dp = resources.displayMetrics.density
    private val corner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f * dp
        strokeCap = Paint.Cap.ROUND
    }
    private val scan = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 3f * dp
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()
    private var t = 0f

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1700
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        interpolator = AccelerateDecelerateInterpolator()
        addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val side = min(w, h) * 0.66f
        val cx = w / 2f
        val cy = h / 2f
        rect.set(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2)
        scan.shader = LinearGradient(
            rect.left, 0f, rect.right, 0f,
            intArrayOf(0x00FFC857, 0xFFFFC857.toInt(), 0x00FFC857),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val len = rect.width() * 0.16f
        val l = rect.left; val r = rect.right; val tp = rect.top; val b = rect.bottom
        // چهار گوشه
        canvas.drawLine(l, tp, l + len, tp, corner); canvas.drawLine(l, tp, l, tp + len, corner)
        canvas.drawLine(r, tp, r - len, tp, corner); canvas.drawLine(r, tp, r, tp + len, corner)
        canvas.drawLine(l, b, l + len, b, corner); canvas.drawLine(l, b, l, b - len, corner)
        canvas.drawLine(r, b, r - len, b, corner); canvas.drawLine(r, b, r, b - len, corner)
        // خط اسکن
        val y = tp + t * rect.height()
        canvas.drawLine(l + 8 * dp, y, r - 8 * dp, y, scan)
    }
}
