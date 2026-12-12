package com.mukhsad.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

// The glowing circle: its colour shows what the assistant is doing
class OrbView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    var color = Color.parseColor("#4ADE80")
        set(value) { field = value; invalidate() }

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1800
        repeatCount = ValueAnimator.INFINITE
        interpolator = null
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); animator.start() }
    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val max = minOf(x, y)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max * 0.025f
        for (i in 0..2) {
            val p = (phase + i / 3f) % 1f
            paint.color = color
            paint.alpha = ((1 - p) * 170).toInt()
            canvas.drawCircle(x, y, max * (0.42f + 0.55f * p), paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = 255
        canvas.drawCircle(x, y, max * 0.4f, paint)
        paint.color = Color.parseColor("#0B1020")
        paint.textSize = max * 0.45f
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        canvas.drawText("M", x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }
}
