package com.mukhsad.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

// The glowing circle: its colour shows what the assistant is doing
class OrbView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private val logo = BitmapFactory.decodeResource(resources, R.drawable.logo)
    private val clip = Path()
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
        // The logo sits in the middle, inside a ring of the status colour
        val r = max * 0.46f
        clip.reset()
        clip.addCircle(x, y, r, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        paint.alpha = 255
        val wide = r * 1.14f
        canvas.drawBitmap(logo, null, RectF(x - wide, y - wide, x + wide, y + wide), paint)
        canvas.restore()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max * 0.04f
        paint.color = color
        canvas.drawCircle(x, y, r, paint)
    }
}
